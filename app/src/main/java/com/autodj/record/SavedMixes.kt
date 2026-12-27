package com.autodj.record

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/** A recorded mix, as a file in the phone's Music folder. */
data class SavedMix(val uri: Uri, val title: String, val durationMs: Long, val bytes: Long, val savedAt: Long)

/**
 * The mixes kept for offline playback. They are ordinary .m4a files in Music/BPM.ai, so any
 * music player can play them and they outlive the app.
 */
object SavedMixes {
    private const val TAG = "AutoDJ"
    private val FOLDER = "${Environment.DIRECTORY_MUSIC}/BPM.ai/"

    /** Where versions before the app's new name put them; still listed. */
    private val OLD_FOLDER = "${Environment.DIRECTORY_MUSIC}/FireTheDJ/"

    private val _version = MutableStateFlow(0)

    /** Bumps whenever a mix is saved or deleted. */
    val version: StateFlow<Int> = _version

    /** Whether there is a saved mix, after rescuing any recording an earlier version was cut off in. Blocking. */
    fun any(context: Context): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && runCatching {
        if (!recovered) {
            recovered = true
            recover(context)
        }
        list(context).isNotEmpty()
    }.getOrDefault(false)

    @Volatile private var recovered = false

    /** Where earlier versions kept recordings while they ran. */
    private fun unfinished(context: Context) = File(context.filesDir, "recordings").apply { mkdirs() }

    /** Saves what earlier recordings left behind when the app was killed during them. Blocking; only while none runs. */
    @RequiresApi(Build.VERSION_CODES.Q)
    fun recover(context: Context) {
        unfinished(context).listFiles().orEmpty().forEach { f ->
            if (f.extension == "aac") runCatching { finish(context, f) }.onFailure { Log.w(TAG, "couldn't recover ${f.name}: ${it.message}") }
            else f.delete()
        }
    }

    /**
     * Turns a finished recording into an .m4a in the Music folder. The recording is only deleted once
     * that worked. Returns false when there was too little in it to keep. Blocking.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    fun finish(context: Context, recording: File): Boolean {
        val m4a = File(recording.path.removeSuffix(".aac") + ".m4a")
        try {
            val frames = mux(recording, m4a)
            if (frames * Adts.SAMPLES_PER_FRAME / Adts.RATE < SHORTEST_SEC) {
                recording.delete()
                return false
            }
            publish(context, m4a, recording.nameWithoutExtension, frames * 1000L * Adts.SAMPLES_PER_FRAME / Adts.RATE)
            recording.delete()
            _version.value++
            return true
        } finally {
            m4a.delete()
        }
    }

    private fun mux(from: File, to: File): Int {
        // No frames, no file: a muxer can't be stopped without having written any.
        if (from.length() <= Adts.HEADER) return 0
        val muxer = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val track = muxer.addTrack(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, Adts.RATE, 2).apply {
                setByteBuffer("csd-0", ByteBuffer.wrap(Adts.CONFIG))
            })
            muxer.start()
            val info = MediaCodec.BufferInfo()
            var n = 0L
            val frames = from.inputStream().buffered(256 * 1024).use { input ->
                Adts.frames(input) { frame ->
                    info.set(0, frame.size, n++ * Adts.SAMPLES_PER_FRAME * 1_000_000 / Adts.RATE, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    muxer.writeSampleData(track, ByteBuffer.wrap(frame), info)
                }
            }
            if (frames > 0) muxer.stop()
            return frames
        } finally {
            muxer.release()
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun publish(context: Context, file: File, title: String, durationMs: Long) {
        val resolver = context.contentResolver
        val uri = resolver.insert(collection(), ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, "$title.m4a")
            put(MediaStore.Audio.Media.TITLE, title)
            put(MediaStore.Audio.Media.ARTIST, "BPM.ai")
            put(MediaStore.Audio.Media.ALBUM, "BPM.ai mixes")
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
            put(MediaStore.Audio.Media.RELATIVE_PATH, FOLDER)
            put(MediaStore.Audio.Media.IS_MUSIC, 1)
            put(MediaStore.Audio.Media.DURATION, durationMs)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }) ?: throw IOException("Android wouldn't make the file")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("Android wouldn't open the file")).use { out -> file.inputStream().use { it.copyTo(out, 256 * 1024) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    /** Every saved mix, newest first. Blocking. */
    @RequiresApi(Build.VERSION_CODES.Q)
    fun list(context: Context): List<SavedMix> {
        val columns = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE, MediaStore.Audio.Media.DATE_ADDED,
        )
        val out = mutableListOf<SavedMix>()
        context.contentResolver.query(
            collection(), columns, "${MediaStore.Audio.Media.RELATIVE_PATH} IN (?, ?)", arrayOf(FOLDER, OLD_FOLDER), "${MediaStore.Audio.Media.DATE_ADDED} DESC",
        )?.use { c ->
            while (c.moveToNext()) {
                out += SavedMix(ContentUris.withAppendedId(collection(), c.getLong(0)), c.getString(1).orEmpty().removeSuffix(".m4a"), c.getLong(2), c.getLong(3), c.getLong(4) * 1000)
            }
        }
        return out
    }

    /** Deletes a mix for good. False when Android refuses (a file from an earlier install of the app). Blocking. */
    fun delete(context: Context, mix: SavedMix): Boolean {
        val gone = runCatching { context.contentResolver.delete(mix.uri, null, null) > 0 }.getOrDefault(false)
        if (gone) _version.value++
        return gone
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun collection() = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    private const val SHORTEST_SEC = 5
}
