package com.autodj.dj

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import com.autodj.dj.fx.FxPlan
import com.autodj.model.TrackInfo
import com.autodj.remote.StreamStore
import com.autodj.remote.YouTubeMedia
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.pow

/**
 * One turntable: an ExoPlayer with tempo control (pitch preserved) and an effects chain.
 * Volume, EQ and effects all come from the deck's [FxPlan], on top of the song's own level
 * ([TrackInfo.levelTrimDb]); the player's own volume stays at 1.
 */
@UnstableApi
class Deck(context: Context, audioSession: Int) {
    val fx = FxProcessor()
    private val streams = StreamStore.get(context)

    private val renderers = object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean,
        ): AudioSink = DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(fx)).build()
    }

    // Index seeking makes seeks in VBR MP3s land where the analysis says they should.
    private val extractors = DefaultExtractorsFactory()
        .setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)

    val player: ExoPlayer = ExoPlayer.Builder(context, renderers)
        // YouTube watch links are resolved to their audio as the deck opens them.
        .setMediaSourceFactory(DefaultMediaSourceFactory(YouTubeMedia.dataSourceFactory(context), extractors))
        // Music on the media stream; audio focus is held by the engine for both decks (MixFocus).
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
            false,
        )
        // Keeps the CPU awake while this deck plays with the screen off.
        .setWakeMode(C.WAKE_MODE_LOCAL)
        .build()
        // Shared by both decks, for equalizer apps (EqualizerLink).
        .apply { if (audioSession > 0) audioSessionId = audioSession }

    var track: TrackInfo? = null
        private set
    var speed = 1.0
        private set

    /** The listener's own tempo, over whatever [speed] the mix asks for; the same on both decks, so their beats stay together. */
    var trim = 1.0
        set(value) {
            if (value == field) return
            field = value
            applyParameters()
        }

    /** How fast the song really runs: [speed] with the listener's [trim]. */
    val rate get() = speed * trim

    /** Key shift in semitones, independent of tempo. */
    var pitchSemis = 0
        private set
    var plan: FxPlan
        get() = fx.plan
        set(value) {
            fx.plan = value
        }

    val positionSec: Double get() = player.currentPosition / 1000.0

    private var retiring: Job? = null

    /** Why the player stopped producing audio (a decoder or source failure), or null while it is fine. */
    var error: String? = null
        private set

    /** Times this track has been restarted after a failure. */
    var retries = 0
        private set

    private var lastPos = -1.0
    private var lastMove = 0L

    /** When the song was last opened again, and where it was then. */
    private var retriedAt = 0L
    private var retriedPos = 0.0

    /** Plays from the internet, not from a file. */
    val streamed get() = track?.let(::isStreamed) == true
    fun isStreamed(t: TrackInfo) = t.uri.startsWith("http") && streams.fileFor(t.uri) == null

    /** It has played on well past its last trouble. */
    val settled get() = positionSec > retriedPos + SETTLED_SEC

    /** What is wrong with the deck, or null: an error, or no movement for too long while [live]. A song from the internet may stop to load. */
    fun trouble(now: Long, live: Boolean): String? {
        error?.let { return it }
        if (!live) return null
        val still = stuckMs(now)
        if (retries > 0 && still == 0L && settled) {
            retries = 0
            faults = 0
        }
        val limit = if (player.playbackState == Player.STATE_BUFFERING && streamed) Patience.STREAM_STALL_MS else STALL_MS
        return if (still > limit) "stuck at ${positionSec.toInt()} s" else null
    }

    /** The tries that count against the song: those made with a connection, or on a file. */
    var faults = 0
        private set
    private var retriedOnline = true

    /** Whether it's time to try again: after a while, or at once when the connection is back. */
    fun mayRetry(now: Long, online: Boolean) = retries == 0 || online && !retriedOnline || now - retriedAt >= Patience.waitMs(retries - 1)

    init {
        player.addListener(object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                error = "${e.errorCodeName}: ${e.message}"
            }
        })
    }

    /**
     * How long the deck has been meant to play without its position moving (a source that
     * stopped delivering, a player that hung), in ms; 0 while it moves or isn't meant to play.
     */
    private fun stuckMs(now: Long): Long {
        val pos = positionSec
        if (pos != lastPos || !player.playWhenReady || player.playbackState == Player.STATE_ENDED || track == null) {
            lastPos = pos
            lastMove = now
        }
        return now - lastMove
    }

    /** Jumps to [sec], taking the effects' clock along: without that the plan would run out of step with the sound. */
    fun seek(sec: Double) {
        fx.seekTo(sec)
        player.seekTo((sec * 1000).toLong())
    }

    /** Opens the track again where it was, after a failure or a stall. */
    fun retry(online: Boolean) {
        // The first tries after an outage come quickly again.
        if (online && !retriedOnline) retries = 0
        retriedOnline = online
        if (online || !streamed) faults++
        val pos = positionSec
        retries++
        retriedAt = android.os.SystemClock.uptimeMillis()
        retriedPos = pos
        error = null
        seek(pos)
        player.prepare()
        lastMove = android.os.SystemClock.uptimeMillis()
    }

    /** Over everything the deck does: the sleep timer's fade. A deck fading out on its own takes it along. */
    var volume = 1f
        set(value) {
            if (value == field) return
            field = value
            if (retiring?.isActive != true) player.volume = value
        }

    /** Fades the deck out over [FADE_MS] before stopping it, so a stop is never heard as a cut. */
    fun fadeOutThenUnload(scope: CoroutineScope) {
        retiring?.cancel()
        retiring = scope.launch {
            for (i in 1..FADE_STEPS) {
                player.volume = volume * (1f - i.toFloat() / FADE_STEPS)
                delay(FADE_MS / FADE_STEPS)
            }
            unload()
        }
    }

    fun load(t: TrackInfo, startSec: Double, speed: Double, plan: FxPlan, pitchSemis: Int = 0) {
        retiring?.cancel()
        retiring = null
        player.volume = volume
        track = t
        error = null
        retries = 0
        faults = 0
        retriedOnline = true
        retriedPos = startSec
        lastPos = -1.0
        fx.seekTo(startSec)
        fx.plan = plan
        fx.trackUri = t.uri
        fx.trim = 10.0.pow(t.levelTrimDb / 20).toFloat()
        Log.i("AutoDJ", "level \"${t.title}\": ${"%.1f".format(t.loudnessDb)} dB, turned ${"%+.1f".format(t.levelTrimDb)} dB")
        // A streamed track plays from its downloaded copy when there is one.
        val source = streams.fileFor(t.uri)?.let { Uri.fromFile(it) } ?: Uri.parse(t.uri)
        player.setMediaItem(MediaItem.fromUri(source), (startSec * 1000).toLong())
        // Loaded ahead of its mix, it must wait for play(): a deck that played before keeps
        // playWhenReady through stop(), and would start under the other song seconds early.
        player.playWhenReady = false
        player.prepare()
        this.pitchSemis = pitchSemis
        this.speed = speed
        applyParameters()
    }

    fun setSpeed(s: Double) {
        if (s == speed && player.playbackParameters.speed == (s * trim).toFloat()) return
        speed = s
        applyParameters()
    }

    /** Shifts the key while playing (the tempo stays): a key lift. Goes through the same stretcher as speed changes, so it's seamless. */
    fun setPitch(semis: Int) {
        if (semis == pitchSemis) return
        pitchSemis = semis
        applyParameters()
    }

    private fun applyParameters() {
        player.playbackParameters = PlaybackParameters(rate.toFloat(), 2.0.pow(pitchSemis / 12.0).toFloat())
    }

    fun unload() {
        player.playWhenReady = false
        player.stop()
        player.volume = volume
        player.clearMediaItems()
        track = null
        error = null
        fx.trackUri = null
        fx.plan = FxPlan.EMPTY
        pitchSemis = 0
        speed = 1.0
        applyParameters()
    }

    fun release() = player.release()

    private companion object {
        const val FADE_MS = 250L
        const val FADE_STEPS = 10
        const val STALL_MS = 4000L
        const val SETTLED_SEC = 15.0
    }
}
