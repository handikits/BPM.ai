package com.autodj.dj

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.autodj.analysis.AnalysisJobs
import com.autodj.lyrics.LyricsStore
import com.autodj.openAppIntent
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Foreground media service: keeps the process alive and shows the playback notification and
 * lock-screen controls while a set is playing. Media3 moves it in and out of the foreground
 * as the session player starts and stops.
 *
 * It is also a media library, which is how Android Auto lists BPM.ai in the car: the
 * browse tree is the genre crates, playlists, moods and songs, and picking one starts a set from it.
 */
@UnstableApi
class MixService : MediaLibraryService() {
    private val scope = MainScope()
    private lateinit var engine: MixEngine
    private lateinit var crates: CrateLibrary
    private lateinit var keeper: SetKeeper
    private var session: MediaLibrarySession? = null

    /** Pause instead of blasting the mix out of the speaker when headphones are unplugged. */
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val s = engine.state.value
            if (s.running && !s.paused) engine.togglePause()
        }
    }

    override fun onCreate() {
        super.onCreate()
        engine = EngineHolder.get(this)
        LyricsStore.init(this)
        crates = CrateLibrary(this)
        // The car can start a set with the app's screens never opened.
        AnalysisJobs.init(this)
        keeper = SetKeeper(applicationContext, engine, scope, crates).also { it.watch() }
        val openApp = PendingIntent.getActivity(
            this,
            0,
            openAppIntent(),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaLibrarySession.Builder(this, EnginePlayer(engine, scope, keeper.preparing, keeper::play), LibraryCallback())
            .setSessionActivity(openApp)
            .build()
            // Media3 only draws the notification and lock-screen player for sessions it knows;
            // without a controller connecting (the app never connects one) it never learns of it.
            .also(::addSession)
        ContextCompat.registerReceiver(
            this,
            noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    /** Root → a tab each for crates, moods, playlists and songs; everything in them starts a set. */
    private inner class LibraryCallback : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(LibraryResult.ofItem(root(), params))

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val items = withContext(Dispatchers.IO) {
                when (parentId) {
                    CrateLibrary.ROOT -> TABS.map { (id, title) -> tab(id, title) }
                    TAB_MIXES -> crates.crates().map(::crateItem)
                    TAB_MOODS -> crates.moods().map(::crateItem)
                    TAB_PLAYLISTS -> listOfNotNull(
                        if (LearnedTaste.profile.value.favourites.size < OnTheGo.TASTE_SEEDS) null
                        else playable(SetKeeper.TASTE, "Made from your taste", "Songs like your favourites", MediaMetadata.MEDIA_TYPE_PLAYLIST),
                    ) + crates.playlists().map { playable(SetKeeper.LIST + it.link, it.name, "${it.tracks.size} songs", MediaMetadata.MEDIA_TYPE_PLAYLIST) }
                    TAB_SONGS -> crates.songs().sortedWith(compareBy({ !Taste.isLiked(it) }, { it.title.lowercase() })).map { songItem(SongPick(it)) }
                    else -> emptyList()
                }
            }
            LibraryResult.ofItemList(ImmutableList.copyOf(page(items, page, pageSize)), params)
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            TABS.firstOrNull { it.first == mediaId }?.let { (id, title) -> return@future LibraryResult.ofItem(tab(id, title), null) }
            val crate = withContext(Dispatchers.IO) { crates.crate(mediaId) }
            if (crate != null) LibraryResult.ofItem(crateItem(crate), null) else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
        }

        // Crate items carry no URI; the player starts the set from the id itself.
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
            // "Play … on BPM.ai" comes with the words alone.
            mediaItems.map { item ->
                if (item.mediaId.isNotEmpty()) item
                else item.buildUpon().setMediaId(SetKeeper.WORDS + item.requestMetadata.searchQuery.orEmpty()).build()
            }.toMutableList(),
        )

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> {
            scope.launch {
                val songs = withContext(Dispatchers.IO) { keeper.search(query) }
                results = query to songs
                session.notifySearchResultChanged(browser, query, songs.size, params)
            }
            return Futures.immediateFuture(LibraryResult.ofVoid(params))
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val songs = results.takeIf { it.first == query }?.second ?: withContext(Dispatchers.IO) { keeper.search(query) }
            LibraryResult.ofItemList(ImmutableList.copyOf(page(songs.map(::songItem), page, pageSize)), params)
        }
    }

    /** The last search and what it found. */
    private var results: Pair<String, List<SongPick>> = "" to emptyList()

    private fun <T> page(items: List<T>, page: Int, size: Int): List<T> {
        val from = page.toLong() * size
        return if (from >= items.size) emptyList() else items.drop(from.toInt()).take(size)
    }

    private fun tab(id: String, title: String) = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setIsBrowsable(true).setIsPlayable(false).setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED).build())
        .build()

    private fun songItem(p: SongPick) = playable(SetKeeper.SONG + p.uri, p.title, p.artist.ifBlank { "Mix from this song" }, MediaMetadata.MEDIA_TYPE_MUSIC)

    private fun playable(id: String, title: String, subtitle: String, type: Int) = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setSubtitle(subtitle).setArtist(subtitle).setIsBrowsable(false).setIsPlayable(true).setMediaType(type).build())
        .build()

    private fun root() = MediaItem.Builder()
        .setMediaId(CrateLibrary.ROOT)
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle("BPM.ai").setIsBrowsable(true).setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED).build(),
        )
        .build()

    private fun crateItem(crate: CrateLibrary.Crate) = MediaItem.Builder()
        .setMediaId(crate.mediaId)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(crate.label)
                .setSubtitle("AI mix · ${crate.tracks.size} tracks" + if (crate.family == CrateLibrary.YOUR_SET) " · your set" else "")
                // Android Auto takes the second line from the artist.
                .setArtist("${crate.tracks.size} songs")
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                .build(),
        )
        .build()

    /**
     * Android protects an app playing music from being closed, but Media3 gives that up on every pause,
     * and from the background it can't be had back: a set paused by a call would never play on. It is
     * kept through a call, and for a while after any pause.
     */
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        val s = engine.state.value
        if (!s.paused || !s.running) pausedAt = 0 else if (pausedAt == 0L) {
            pausedAt = SystemClock.elapsedRealtime()
            letGo?.cancel()
            letGo = scope.launch {
                do delay(PAUSE_KEPT_MS) while (engine.interrupted)
                if (engine.state.value.paused) release(session)
            }
        }
        val keep = pausedAt != 0L && (engine.interrupted || SystemClock.elapsedRealtime() - pausedAt < PAUSE_KEPT_MS)
        super.onUpdateNotification(session, startInForegroundRequired || keep)
    }

    private fun release(session: MediaSession) = super.onUpdateNotification(session, false)

    private var pausedAt = 0L
    private var letGo: Job? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Clearing the recent apps doesn't end a set that plays, on the phone or in the car.
        val s = engine.state.value
        if (s.running && (!s.paused || engine.interrupted) || keeper.preparing.value != null) return
        engine.stop()
        stopSelf()
    }

    private companion object {
        const val TAB_MIXES = "tab:mixes"
        const val TAB_MOODS = "tab:moods"
        const val TAB_PLAYLISTS = "tab:playlists"
        const val TAB_SONGS = "tab:songs"

        /** Android Auto shows at most four tabs. */
        val TABS = listOf(TAB_MIXES to "Mixes", TAB_PLAYLISTS to "Playlists", TAB_MOODS to "Moods", TAB_SONGS to "Mix from")
        const val PAUSE_KEPT_MS = 10 * 60_000L
    }

    override fun onDestroy() {
        unregisterReceiver(noisyReceiver)
        session?.run {
            player.release()
            release()
        }
        session = null
        scope.cancel()
        super.onDestroy()
    }
}
