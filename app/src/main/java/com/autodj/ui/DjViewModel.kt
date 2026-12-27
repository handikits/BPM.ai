package com.autodj.ui

import kotlinx.coroutines.delay
import com.autodj.sync.SyncHost
import com.autodj.sync.DriveSync
import kotlinx.coroutines.sync.withLock
import com.autodj.dj.SetLength
import com.autodj.dj.LearnedTaste
import com.autodj.dj.SetPlanner
import com.autodj.dj.SetOrder
import com.autodj.dj.Alike
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import com.autodj.BuildConfig
import com.autodj.analysis.AnalysisJobs
import com.autodj.analysis.ArtworkRepository
import com.autodj.analysis.FolderScanner
import com.autodj.analysis.Genres
import com.autodj.analysis.Languages
import com.autodj.lyrics.LyricsStore
import com.autodj.analysis.TrackAnalyzer
import com.autodj.dj.EngineHolder
import com.autodj.dj.MixEngine
import com.autodj.dj.MixMode
import com.autodj.dj.MixService
import com.autodj.dj.SetBuilder
import com.autodj.dj.SetEnergy
import com.autodj.dj.SfxDressing
import com.autodj.dj.OnTheGo
import com.autodj.dj.SetKeeper
import com.autodj.dj.SongPick
import com.autodj.dj.Taste
import com.autodj.dj.TempoRange
import com.autodj.dj.VibePreview
import com.autodj.model.TrackInfo
import com.autodj.remote.ImportResult
import com.autodj.remote.PlaylistImporter
import com.autodj.remote.PlaylistUrlValidator
import com.autodj.remote.RemoteLibrary
import com.autodj.remote.RemotePlaylist
import com.autodj.remote.StreamProviders
import com.autodj.remote.StreamStore
import com.autodj.remote.TrackSink
import com.autodj.remote.RemoteTrack
import com.autodj.remote.YtMusicSearch
import com.autodj.remote.YouTubeStreams
import com.autodj.ui.vis.VisualizerStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AnalysisStatus { QUEUED, ANALYZING, READY, FAILED }

data class LibraryItem(
    val uri: String,
    val name: String,
    val status: AnalysisStatus,
    val info: TrackInfo? = null,
    val error: String? = null,
    /** The language it's sung in, once known (see [com.autodj.analysis.Languages]). */
    val language: String? = null,
)

/**
 * A source to mix from, alongside the genre crates: a folder the user picked, or ([remote])
 * a streaming playlist imported from a link, keyed by that link.
 */
data class MusicFolder(val uri: String, val name: String, val tracks: Set<String>, val remote: Boolean = false)

/** Progress of importing a playlist link. */
sealed interface ImportState {
    data object Idle : ImportState
    data object Working : ImportState
    data class Done(val name: String, val tracks: Int, val missing: Int = 0, val link: String? = null) : ImportState
    data class Failed(val reason: String) : ImportState
}

/** Source filter value for "every track in the library". */
const val ALL_SOURCES = "all"

@UnstableApi
class DjViewModel(app: Application) : AndroidViewModel(app), TrackSink {
    private val prefs = app.getSharedPreferences("library", 0)
    private val artworkRepo = ArtworkRepository(app)
    private val remoteLibrary = RemoteLibrary(app.filesDir)
    private val streamStore = StreamStore.get(app)
    private val importer = PlaylistImporter(PlaylistUrlValidator(StreamProviders.default(jamendoClientId = BuildConfig.JAMENDO_CLIENT_ID)), this)
    private val artworkQueue = Channel<TrackInfo>(Channel.UNLIMITED)

    private val _library = MutableStateFlow<List<LibraryItem>>(emptyList())
    val library: StateFlow<List<LibraryItem>> = _library

    private val _folders = MutableStateFlow<List<MusicFolder>>(emptyList())
    val folders: StateFlow<List<MusicFolder>> = _folders

    /** Track uri → cover art file path. */
    private val _artwork = MutableStateFlow<Map<String, String>>(emptyMap())
    val artwork: StateFlow<Map<String, String>> = _artwork

    private val _importState = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = _importState

    private val _mode = MutableStateFlow(
        MixMode.entries.firstOrNull { it.name == prefs.getString(KEY_MODE, null) } ?: MixMode.SMOOTH,
    )
    val mode: StateFlow<MixMode> = _mode

    fun setMode(m: MixMode) {
        _mode.value = m
        prefs.edit().putString(KEY_MODE, m.name).apply()
    }

    private val _onlyBangers = MutableStateFlow(prefs.getBoolean(KEY_BANGERS, false))

    /** Start sets with their big songs only. */
    val onlyBangers: StateFlow<Boolean> = _onlyBangers

    fun setOnlyBangers(on: Boolean) {
        _onlyBangers.value = on
        prefs.edit().putBoolean(KEY_BANGERS, on).apply()
        // Big songs only is a mood of its own.
        if (on && _mood.value != SetEnergy.PLANNED) setMood(SetEnergy.PLANNED)
    }

    private val _mood = MutableStateFlow(SetEnergy.MOODS.firstOrNull { it.name == prefs.getString(KEY_MOOD, null) } ?: SetEnergy.PLANNED)

    /** The mood sets start in; as planned is the party arc. */
    val mood: StateFlow<SetEnergy> = _mood

    fun setMood(m: SetEnergy) {
        _mood.value = m
        prefs.edit().putString(KEY_MOOD, m.name).apply()
        if (m != SetEnergy.PLANNED && _onlyBangers.value) setOnlyBangers(false)
    }

    private val _tempo = MutableStateFlow(TempoRange(prefs.getInt(KEY_TEMPO_MIN, TempoRange.LOWEST), prefs.getInt(KEY_TEMPO_MAX, TempoRange.HIGHEST)))

    /** The tempos sets are started with. */
    val tempo: StateFlow<TempoRange> = _tempo

    fun setTempo(t: TempoRange) {
        _tempo.value = t
        prefs.edit().putInt(KEY_TEMPO_MIN, t.min).putInt(KEY_TEMPO_MAX, t.max).apply()
    }

    private val _vibeTempo = MutableStateFlow(TempoRange.ANY)

    /** The tempos of the set playing now. */
    val vibeTempo: StateFlow<TempoRange> = _vibeTempo

    private val _vibeLanguages = MutableStateFlow<Set<String>>(emptySet())

    /** The languages picked in Change the vibe; empty means all of them. */
    val vibeLanguages: StateFlow<Set<String>> = _vibeLanguages

    private fun vibeKeep(languages: Set<String>, tempo: TempoRange): (TrackInfo) -> Boolean {
        if (languages.isEmpty()) return { tempo.has(it.bpm) }
        val by = _library.value.associate { it.uri to it.language }
        return { by[it.uri] in languages && tempo.has(it.bpm) }
    }

    /** The commonest languages among the songs still to come. */
    fun vibeLanguageChoices(): List<String> {
        val by = _library.value.associate { it.uri to it.language }
        return engine.vibePool().mapNotNull { by[it.uri] }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(4).map { it.key }
    }

    suspend fun vibePreview(energy: SetEnergy, languages: Set<String>, tempo: TempoRange = TempoRange.ANY): VibePreview = engine.vibePreview(energy, vibeKeep(languages, tempo))

    /** Re-picks the songs after the playing one. False, with nothing changed, when too few fit. */
    fun applyVibe(energy: SetEnergy, mode: MixMode, languages: Set<String>, preview: VibePreview, tempo: TempoRange = TempoRange.ANY): Boolean {
        if (!engine.changeVibe(energy, mode, vibeKeep(languages, tempo), preview)) return false
        _vibeTempo.value = tempo
        _vibeLanguages.value = languages
        val by = _library.value.associate { it.uri to it.language }
        _setLanguage.value = Languages.ofSet(preview.songs.map { by[it.uri] })
        SfxDressing.setLanguage = _setLanguage.value
        return true
    }

    private val _visualizerStyle = MutableStateFlow(
        prefs.getString(KEY_VISUALIZER, null).let { saved ->
            // Starlight took Beat Pop's place.
            if (saved == "BEAT_POP") VisualizerStyle.STARLIGHT else VisualizerStyle.entries.firstOrNull { it.name == saved }
        } ?: VisualizerStyle.CLUB,
    )
    /** The full-screen visualizer's look, remembered between sets. */
    val visualizerStyle: StateFlow<VisualizerStyle> = _visualizerStyle

    fun setVisualizerStyle(s: VisualizerStyle) {
        _visualizerStyle.value = s
        prefs.edit().putString(KEY_VISUALIZER, s.name).apply()
    }

    /** Shared with [MixService]; outlives this ViewModel so the set survives the activity. */
    val engine: MixEngine = EngineHolder.get(app)

    init {
        Taste.init(app)
        // The engine picks each song's party sounds (Latin, Arabic, Indian) by the language it's sung in.
        SfxDressing.languageOf = { t -> _library.value.firstOrNull { it.uri == t.uri }?.language }
        val saved = prefs.getString(KEY_URIS, "").orEmpty().lines().filter { it.isNotBlank() }
        _library.value = saved.map { LibraryItem(it, nameFor(Uri.parse(it)), AnalysisStatus.QUEUED) }
        _folders.value = remoteLibrary.playlists().map { it.toSource() }
        Log.i("AutoDJ", "remote playlists: ${remoteLibrary.playlists().size}" + (remoteLibrary.loadError?.let { " (couldn't read: $it)" } ?: ""))
        _artwork.value = saved.mapNotNull { uri -> artworkRepo.cached(uri)?.let { uri to it.path } }.toMap()
        // Analysis (and each song's lyrics) runs for the whole app, so it carries on with this screen
        // closed; the library mirrors where each song stands.
        AnalysisJobs.init(app)
        viewModelScope.launch { AnalysisJobs.results.collect(::mirror) }
        saved.forEach { AnalysisJobs.enqueue(it, remoteLibrary.track(it)) }
        viewModelScope.launch {
            for (track in artworkQueue) {
                if (track.uri in _artwork.value) continue
                val file = withContext(Dispatchers.IO) { artworkRepo.fetch(track, remoteLibrary.track(track.uri)?.artworkUrl) } ?: continue
                _artwork.update { it + (track.uri to file.path) }
            }
        }
        // Covers saved small by an earlier version: a full-size one as each song comes up, not the whole library at once.
        viewModelScope.launch {
            engine.state.map { listOfNotNull(it.next, it.set.firstOrNull { t -> t.uri == it.current?.uri }) }.distinctUntilChanged().collect { songs ->
                for (t in songs) {
                    val file = withContext(Dispatchers.IO) { runCatching { artworkRepo.enlarge(t, remoteLibrary.track(t.uri)?.artworkUrl) }.getOrNull() } ?: continue
                    _artwork.update { it + (t.uri to file.path) }
                }
            }
        }
        // Rescan saved folders so songs added to them since last time show up.
        prefs.getString(KEY_FOLDERS, "").orEmpty().lines().filter { it.isNotBlank() }.forEach { scanFolder(Uri.parse(it)) }
    }

    /** Adds every audio file in [tree] (and its subfolders), and keeps watching it on later launches. */
    fun addFolder(tree: Uri) {
        val app = getApplication<Application>()
        try {
            app.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
        }
        val saved = savedFolders()
        if (tree.toString() !in saved) prefs.edit().putString(KEY_FOLDERS, (saved + tree.toString()).joinToString("\n")).apply()
        scanFolder(tree)
    }

    /**
     * Adds tracks found in the device's media library (the TV app's storage and USB scan). They are
     * readable for as long as the app holds the audio permission; no grants to keep.
     * Returns how many were new.
     */
    fun addDeviceTracks(uris: List<Uri>): Int {
        val before = _library.value.size
        addToLibrary(uris)
        return _library.value.size - before
    }

    /** Pastes a playlist link: validates it, fetches the playlist and adds it as a source. */
    /** Where in YT Music the playlist being imported was picked, to keep with it. */
    private var importOrigin: String? = null

    fun importPlaylist(link: String, origin: String? = null) {
        if (_importState.value == ImportState.Working) return
        _importState.value = ImportState.Working
        importOrigin = origin
        viewModelScope.launch {
            _importState.value = when (val r = withContext(Dispatchers.IO) { importer.import(link) }) {
                is ImportResult.Imported -> ImportState.Done(r.playlist.name, r.playlist.tracks.size, r.playlist.missing, r.playlist.link)
                is ImportResult.Failed -> ImportState.Failed(r.reason)
            }
        }
    }

    // ---- the listener at the desk: tempo, the next song, the next mix ----

    private val _tempoPush = MutableStateFlow(prefs.getFloat(KEY_PUSH, -1f).takeIf { it >= 0 }?.toDouble())

    /** How far each song is pushed in tempo (0.04 = 4%); null leaves it to the DJ. */
    val tempoPush: StateFlow<Double?> = _tempoPush

    fun setTempoPush(by: Double?) {
        _tempoPush.value = by
        engine.tempoPush = by
        prefs.edit().putFloat(KEY_PUSH, by?.toFloat() ?: -1f).apply()
    }

    private val _fadeMismatch = MutableStateFlow(prefs.getBoolean(KEY_FADE, true))

    /** Songs whose beats can't be matched just fade into each other. */
    val fadeMismatch: StateFlow<Boolean> = _fadeMismatch

    fun setFadeMismatch(on: Boolean) {
        _fadeMismatch.value = on
        engine.fadeMismatch = on
        prefs.edit().putBoolean(KEY_FADE, on).apply()
    }

    init {
        engine.tempoPush = _tempoPush.value
        engine.fadeMismatch = _fadeMismatch.value
    }

    /** What is being got ready ("Getting “Levels” ready…"), or null. */
    private val _preparing = MutableStateFlow<String?>(null)
    val preparing: StateFlow<String?> = _preparing
    private var prepareJob: kotlinx.coroutines.Job? = null

    private fun tell(text: String) = Toast.makeText(getApplication(), text, Toast.LENGTH_LONG).show()

    /** Makes a song the next one in the playing set; a song from YouTube is heard through first, which takes a moment. */
    fun playNext(pick: SongPick) = prepare(pick) { info ->
        // Once a mix has begun, the choice is for the one after it.
        val under = engine.state.value.let { s -> s.next?.takeIf { !s.canChooseNext && it.uri != info.uri } }
        val title = displayTitle(info.title, info.artist)
        tell(if (!engine.playNext(info)) "That song is playing now" else if (under == null) "Next: $title" else "$title plays after ${displayTitle(under.title, under.artist)}")
    }

    private val _followAdds = MutableStateFlow(prefs.getBoolean(KEY_FOLLOW, true))

    /** A song added to the playing set turns the set towards songs like it; off, only the song joins. */
    val followAdds: StateFlow<Boolean> = _followAdds

    fun setFollowAdds(on: Boolean) {
        _followAdds.value = on
        prefs.edit().putBoolean(KEY_FOLLOW, on).apply()
    }

    /** The songs the playing set ([seedsFor]) was last turned towards. */
    private var seeds: List<TrackInfo> = emptyList()
    private var seedsFor: String? = null

    /** Adds a song to the playing set: for the DJ to place, or ([followAdds]) with the set turning towards songs like it. */
    fun addToSet(pick: SongPick) = prepare(pick, alone = false) { info ->
        val state = engine.state.value
        val title = displayTitle(info.title, info.artist)
        val coming = state.toCome().any { it.uri == info.uri }
        if (state.current?.uri == info.uri) return@prepare tell("$title is playing now")
        if (coming && !_followAdds.value) return@prepare tell("$title is in the set already")
        engine.addTracks(listOf(info), picked = true)
        if (_followAdds.value) viewModelScope.launch { turnTowards(info) } else tell("$title joins the set")
    }

    /** Turns the songs to come towards [seed]: it plays after the next song, then those like it, the library's and some of YouTube Music's. */
    private suspend fun turnTowards(seed: TrackInfo) {
        val state = engine.state.value
        val set = state.crate
        if (seedsFor != set) seeds = emptyList()
        seedsFor = set
        val toCome = state.toCome()
        seeds = seeds.filter { s -> s.uri != seed.uri && toCome.any { it.uri == s.uri } } + seed
        val towards = seeds
        val had = (state.set + toCome).mapTo(HashSet()) { it.uri }
        val names = (state.set + toCome).mapTo(HashSet()) { Taste.matchOf(it.title, it.artist) }
        fun new(uri: String, title: String, artist: String) =
            uri !in had && !engine.isRemoved(uri) && Taste.matchOf(title, artist).let { it.isEmpty() || it !in names }
        val mine = _library.value.mapNotNull { it.info }.filter { !Taste.isHidden(it) && _tempo.value.has(it.bpm) && new(it.uri, it.title, it.artist) }
        val order = withContext(Dispatchers.Default) {
            val like = mine.filter { Alike.belongs(seed, it) }.sortedBy { Alike.distance(seed, it) }.take(LIKE_ADDED)
            SetOrder.towards(toCome, towards, like) { from, songs -> SetPlanner.upcoming(from, songs, liking = LearnedTaste::of) }
        }
        // Another song added meanwhile has turned the set further.
        if (!engine.state.value.running || engine.state.value.crate != set || seeds !== towards) return
        engine.arrange(order)
        tell("${displayTitle(seed.title, seed.artist)} joins, with songs like it after it")
        if (!YouTubeStreams.supported() || set == OnTheGo.ownSet) return
        val found = runCatching { withContext(Dispatchers.IO) { OnTheGo.similar(SongPick(seed)) } }
            .onFailure { Log.w("AutoDJ", "songs like the added one: ${it.message}") }.getOrDefault(emptyList())
            .filter { new(it.streamUrl, it.title, it.artist) }.take(LIKE_ADDED)
        val same = { engine.state.value.let { it.running && it.crate == set } && _followAdds.value }
        if (found.isEmpty() || !same()) return
        OnTheGo.keep(getApplication(), "firethedj:found", "Found while mixing", found)
        for (t in found) {
            val info = OnTheGo.analysed(t.streamUrl) ?: continue
            if (!same()) return
            val now = engine.state.value
            if (engine.isRemoved(info.uri) || now.set.any { it.uri == info.uri } || !_tempo.value.has(info.bpm) || !Alike.belongs(seed, info)) continue
            engine.arrange(SetOrder.placed(now.toCome(), info, listOf(seed)))
        }
    }

    /** Puts the songs to come in this order. */
    fun arrange(order: List<TrackInfo>) = engine.arrange(order)

    /** Takes a song out of the songs to come. */
    fun removeFromSet(t: TrackInfo) = engine.remove(t)

    /** Gets a song analysed, then [use]s it. The latest one wins, unless it doesn't stand [alone]: then each is seen through. */
    private fun prepare(pick: SongPick, alone: Boolean = true, use: (TrackInfo) -> Unit) {
        val ready = pick.info ?: _library.value.firstOrNull { it.uri == pick.uri }?.info
        if (ready != null) return use(ready)
        val remote = pick.remote ?: return tell("That song is still being analysed")
        val set = engine.state.value.crate
        keepPicked(listOf(remote))
        if (alone) prepareJob?.cancel()
        prepareJob = viewModelScope.launch {
            _preparing.value = "Getting “${pick.title}” ready…"
            try {
                val info = OnTheGo.analysed(pick.uri)
                when {
                    info == null -> tell("“${pick.title}” couldn't be played")
                    // The set it was meant for has ended.
                    !engine.state.value.running || engine.state.value.crate != set -> Unit
                    else -> use(info)
                }
            } finally {
                if (prepareJob === coroutineContext[kotlinx.coroutines.Job]) _preparing.value = null
            }
        }
    }

    /** Keeps a song in the library, to be mixed later. */
    fun save(pick: SongPick) {
        pick.remote?.let { keepPicked(listOf(it)) }
        tell("“${pick.title}” is in your music, under Songs you picked")
    }

    /** Starts a set of the listener's favourites and songs like them. */
    fun mixMyTaste(onPlaying: () -> Unit) {
        prepareJob?.cancel()
        prepareJob = viewModelScope.launch {
            var link: String? = null
            try {
                _preparing.value = "Finding songs you'll like…"
                link = withContext(Dispatchers.IO) { OnTheGo.fromTaste(getApplication()) }
                if (link == null) return@launch tell("Couldn't reach YouTube Music for songs you'd like")
                OnTheGo.keepTaste(getApplication())
                _folders.first { l -> l.any { it.uri == link } }
            } finally {
                if (prepareJob === coroutineContext[kotlinx.coroutines.Job]) _preparing.value = null
            }
            link?.let { startPlaylist(it, onPlaying) }
        }
    }

    /** Songs the listener found one by one stay in the library, under one source. */
    private fun keepPicked(songs: List<RemoteTrack>) = OnTheGo.keep(getApplication(), "firethedj:picked", "Songs you picked", songs)

    /** What Discover shows, and the song it is for. */
    class Discovered(val seed: SongPick, val songs: Loadable<List<SongPick>>)

    private val _discovered = MutableStateFlow<Discovered?>(null)
    val discovered: StateFlow<Discovered?> = _discovered
    private var discoverJob: kotlinx.coroutines.Job? = null

    /** Looks for songs like the one playing (unless it already has), or like [seed]. */
    fun discover(seed: SongPick? = null) {
        val from = seed ?: engine.state.value.current?.let { SongPick(it.uri, it.title, it.artist) } ?: return
        val shown = _discovered.value
        if (shown != null && shown.seed.uri == from.uri && shown.songs !is Loadable.Failed) return
        discoverJob?.cancel()
        _discovered.value = Discovered(from, Loadable.Loading)
        discoverJob = viewModelScope.launch {
            val found = runCatching { withContext(Dispatchers.IO) { OnTheGo.similar(from) } }
            _discovered.value = Discovered(from, found.fold(
                { l -> if (l.isEmpty()) Loadable.Failed("YouTube Music has no suggestions for this song") else Loadable.Ready(l.map(::SongPick)) },
                { Loadable.Failed(it.message ?: "YouTube Music couldn't be reached") },
            ))
        }
    }

    /** Adds every suggestion to the playing set; each joins once it has been heard through. */
    fun addDiscovered(songs: List<SongPick>) {
        val fresh = songs.mapNotNull { it.remote }
        val set = engine.state.value.crate
        keepPicked(fresh)
        tell("${songs(fresh.size)} join the set as they're ready")
        viewModelScope.launch {
            for (t in fresh) {
                val info = OnTheGo.analysed(t.streamUrl) ?: continue
                if (!engine.state.value.running || engine.state.value.crate != set) return@launch
                engine.addTracks(listOf(info), picked = true)
            }
        }
    }

    /**
     * Starts a mix around one song: it opens, and songs like it follow, from YouTube Music's suggestions
     * or, without them, the library. Those that turn out to sound nothing like it are left out.
     */
    fun mixFrom(pick: SongPick, own: Boolean = false, onPlaying: () -> Unit) {
        prepareJob?.cancel()
        prepareJob = viewModelScope.launch {
            try {
                val around = OnTheGo.around(getApplication(), pick, { _library.value.mapNotNull { it.info } }, own) { _preparing.value = it }
                    ?: return@launch tell(if (own) "None of your other songs go with “${pick.title}”" else "No songs like “${pick.title}” could be played")
                startAround(around)
                onPlaying()
            } finally {
                if (prepareJob === coroutineContext[kotlinx.coroutines.Job]) _preparing.value = null
            }
        }
    }

    /** Starts a set from a playlist just added, as soon as a few of its songs have been heard; the others join while it plays. */
    fun startPlaylist(link: String, onPlaying: () -> Unit) {
        val folder = _folders.value.firstOrNull { it.uri == link } ?: return
        val uris = folder.tracks.toList()
        prepareJob?.cancel()
        prepareJob = viewModelScope.launch {
            try {
                _preparing.value = "Listening to “${folder.name}”…"
                // In random order, so the set doesn't always open with the playlist's first songs.
                val ready = OnTheGo.enough(uris.shuffled(), { _tempo.value.has(it.bpm) && !Taste.isHidden(it) }) {
                    _preparing.value = "Listening to “${folder.name}” · $it of ${OnTheGo.ENOUGH} songs ready"
                }
                if (ready.isEmpty()) return@launch tell("No song of “${folder.name}” could be played with this tempo")
                // The library takes the results over a moment after they come in.
                _library.first { l -> l.any { it.uri in folder.tracks && it.info != null } }
                startSet(ALL, link)
                onPlaying()
            } finally {
                if (prepareJob === coroutineContext[kotlinx.coroutines.Job]) _preparing.value = null
            }
        }
    }

    private val _keepGoing = MutableStateFlow(prefs.getBoolean(KEY_GOING, true))

    /** Sets don't end: when few songs are left, more like the one playing are found on YouTube Music. */
    val keepGoing: StateFlow<Boolean> = _keepGoing

    fun setKeepGoing(on: Boolean) {
        _keepGoing.value = on
        prefs.edit().putBoolean(KEY_GOING, on).apply()
    }

    init {
        // Songs found by a set by itself show up here at once.
        OnTheGo.sink = ::ingest
    }

    /** What a sync reads of the library, and how it takes in what other devices did. */
    private val syncHost = object : SyncHost {
        override fun playlists() = remoteLibrary.playlists()
        override fun streamed() = _library.value.map { it.uri }.filter { it.startsWith("http") }

        override fun takeIn(playlists: List<RemotePlaylist>, streamed: List<String>) {
            val stay = streamed.toSet()
            val gone = streamed().filter { it !in stay }.toSet()
            remoteLibrary.replaceAll(playlists)
            _folders.update { list -> list.filterNot { it.remote } + playlists.map { it.toSource() } }
            gone.forEach(AnalysisJobs::forget)
            _library.update { list -> list.filterNot { it.uri in gone } }
            if (gone.isNotEmpty()) viewModelScope.launch(Dispatchers.IO) { streamStore.delete(gone) }
            addToLibrary(streamed.map(Uri::parse))
        }

        override fun settingsChanged() {
            _mode.value = MixMode.entries.firstOrNull { it.name == prefs.getString(KEY_MODE, null) } ?: MixMode.SMOOTH
            _onlyBangers.value = prefs.getBoolean(KEY_BANGERS, false)
            _mood.value = SetEnergy.MOODS.firstOrNull { it.name == prefs.getString(KEY_MOOD, null) } ?: SetEnergy.PLANNED
            _tempo.value = TempoRange(prefs.getInt(KEY_TEMPO_MIN, TempoRange.LOWEST), prefs.getInt(KEY_TEMPO_MAX, TempoRange.HIGHEST))
            VisualizerStyle.entries.firstOrNull { it.name == prefs.getString(KEY_VISUALIZER, null) }?.let { _visualizerStyle.value = it }
            _tempoPush.value = prefs.getFloat(KEY_PUSH, -1f).takeIf { it >= 0 }?.toDouble()
            engine.tempoPush = _tempoPush.value
            _fadeMismatch.value = prefs.getBoolean(KEY_FADE, true)
            engine.fadeMismatch = _fadeMismatch.value
            engine.mixLength = com.autodj.dj.MixLength.saved(getApplication())
            _followAdds.value = prefs.getBoolean(KEY_FOLLOW, true)
            _keepGoing.value = prefs.getBoolean(KEY_GOING, true)
            Appearance.load(getApplication())
            AnalysisJobs.loadSettings()
        }
    }

    init {
        DriveSync.init(app)
        DriveSync.host = syncHost
        // A long set, left alone: what it plays is shared along the way.
        viewModelScope.launch {
            while (true) {
                delay(SYNC_EVERY_MS)
                DriveSync.sync(unlessWithinMs = SYNC_EVERY_MS / 2)
            }
        }
    }

    override fun onCleared() {
        if (DriveSync.host === syncHost) DriveSync.host = null
        OnTheGo.sink = null
    }

    private fun startAround(around: OnTheGo.Around) {
        val app = getApplication<Application>()
        app.startService(Intent(app, MixService::class.java))
        val songs = listOf(around.seed) + around.songs
        val languages = _library.value.associate { it.uri to it.language }
        _setLanguage.value = Languages.ofSet(songs.map { languages[it.uri] })
        SfxDressing.setLanguage = _setLanguage.value
        _vibeLanguages.value = emptySet()
        _vibeTempo.value = TempoRange.ANY
        engine.start(songs, around.label, modeFor(_mood.value), _mood.value, keep = around::near, first = around.seed)
        playingSet = around.source?.let { PlayingSet(ALL, it, around.label) }
        OnTheGo.coming = around.uris.toSet()
    }

    fun resetImport() {
        _importState.value = ImportState.Idle
    }

    /** [TrackSink]: the playlist becomes a source; its tracks are analysed and mixed like local files. */
    override fun ingest(playlist: RemotePlaylist) {
        // Re-adding a playlist without a chip keeps the one it was first picked from.
        val origin = importOrigin ?: remoteLibrary.playlists().firstOrNull { it.link == playlist.link }?.origin
        remoteLibrary.put(playlist.copy(origin = origin))
        val source = playlist.toSource()
        _folders.update { list -> list.filterNot { it.uri == source.uri } + source }
        addToLibrary(playlist.tracks.map { Uri.parse(it.streamUrl) })
    }

    private fun RemotePlaylist.toSource() = MusicFolder(link, name, tracks.map { it.streamUrl }.toSet(), remote = true)

    /** Library name before analysis: the provider's title for streams, else the file name. */
    private fun nameFor(uri: Uri): String =
        remoteLibrary.track(uri.toString())?.let { t -> if (t.artist.isBlank()) t.title else "${t.artist} - ${t.title}" }
            ?: TrackAnalyzer.displayName(getApplication(), uri)

    /** Forgets a folder and drops its songs from the library. */
    fun removeFolder(uri: String) {
        val folder = _folders.value.firstOrNull { it.uri == uri } ?: return
        _folders.update { list -> list.filterNot { it.uri == uri } }
        if (folder.remote) {
            remoteLibrary.remove(uri)
            // Free the downloads, unless another imported playlist still has the track.
            val stillUsed = _folders.value.filter { it.remote }.flatMap { it.tracks }.toSet()
            viewModelScope.launch(Dispatchers.IO) { streamStore.delete(folder.tracks - stillUsed) }
        }
        prefs.edit().putString(KEY_FOLDERS, (savedFolders() - uri).joinToString("\n")).apply()
        folder.tracks.forEach(AnalysisJobs::forget)
        _library.update { list -> list.filterNot { it.uri in folder.tracks } }
        save()
        releasePermission(Uri.parse(uri))
    }

    /** Stops any set and empties the library: tracks, folders, analysis and artwork. Music files are untouched. */
    fun clearLibrary() {
        engine.stop()
        setMaker.cancel()
        _library.value.forEach { releasePermission(Uri.parse(it.uri)) }
        savedFolders().forEach { releasePermission(Uri.parse(it)) }
        _library.value = emptyList()
        _folders.value = emptyList()
        _artwork.value = emptyMap()
        prefs.edit().remove(KEY_URIS).remove(KEY_FOLDERS).apply()
        AnalysisJobs.forgetAll()
        viewModelScope.launch(Dispatchers.IO) {
            AnalysisJobs.clearCaches()
            artworkRepo.clear()
            remoteLibrary.clear()
            streamStore.clear()
        }
    }

    private fun scanFolder(tree: Uri) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val (name, files) = withContext(Dispatchers.IO) { FolderScanner.name(app, tree) to FolderScanner.audioFiles(app, tree) }
            val folder = MusicFolder(tree.toString(), name, files.map { it.toString() }.toSet())
            _folders.update { list -> list.filterNot { it.uri == folder.uri } + folder }
            addToLibrary(files)
        }
    }

    private fun savedFolders() = prefs.getString(KEY_FOLDERS, "").orEmpty().lines().filter { it.isNotBlank() }

    private fun releasePermission(uri: Uri) {
        if (uri.scheme != "content") return // streams carry no storage permission
        try {
            getApplication<Application>().contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
        }
    }

    private fun addToLibrary(uris: List<Uri>) {
        val known = _library.value.map { it.uri }.toSet()
        val fresh = uris.filter { it.toString() !in known }.distinct()
        _library.update { list ->
            list + fresh.map { LibraryItem(it.toString(), nameFor(it), AnalysisStatus.QUEUED) }
        }
        save()
        fresh.forEach { AnalysisJobs.enqueue(it.toString(), remoteLibrary.track(it.toString())) }
    }

    fun remove(uri: String) {
        AnalysisJobs.forget(uri)
        _library.update { list -> list.filterNot { it.uri == uri } }
        save()
    }

    /**
     * Mixes one genre crate, or every genre for [ALL], from [source]: the whole library
     * ([ALL_SOURCES]) or one folder. Unclassified tracks are never mixed in. The engine decides
     * the order as it plays.
     */
    fun startSet(crate: String, source: String = ALL_SOURCES) {
        if (crate == Genres.UNCLASSIFIED) return
        val folder = _folders.value.firstOrNull { it.uri == source }
        val tracks = _library.value.mapNotNull { it.info }.filter { belongs(it, crate, folder) }
        if (tracks.isEmpty()) return
        val tempo = _tempo.value
        if (tracks.none { tempo.has(it.bpm) }) {
            Toast.makeText(getApplication(), "No songs here at ${tempo.label}. Widen the tempo range.", Toast.LENGTH_LONG).show()
            return
        }
        // Media3 promotes the service to the foreground once the session reports playing.
        val app = getApplication<Application>()
        app.startService(Intent(app, MixService::class.java))
        val name = crateLabel(crate)
        val label = if (folder != null) "${folder.name} · $name" else name
        // Android Auto offers the crates last mixed together as one row.
        if (com.autodj.dj.CRATE_SEP in crate) prefs.edit().putString(KEY_PICKS, crate).apply()
        // The language first: the engine's first plans pick their party sounds by it.
        val languages = _library.value.associate { it.uri to it.language }
        _setLanguage.value = Languages.ofSet(tracks.map { languages[it.uri] })
        SfxDressing.setLanguage = _setLanguage.value
        Log.i("AutoDJ", "set language: ${_setLanguage.value ?: "mixed"} (" + tracks.mapNotNull { languages[it.uri] }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.joinToString { "${it.key} ${it.value}" } + ")")
        _vibeLanguages.value = emptySet()
        _vibeTempo.value = tempo
        val mood = if (_onlyBangers.value) SetEnergy.BANGERS else _mood.value
        engine.start(tracks, label, modeFor(mood), mood, keep = { tempo.has(it.bpm) })
        playingSet = PlayingSet(crate, folder?.uri, label)
        OnTheGo.coming = folder?.tracks.orEmpty()
    }

    /** A calm mood is always mixed smoothly, whatever the style picked. */
    private fun modeFor(mood: SetEnergy) = if (mood.calm) MixMode.SMOOTH else _mode.value

    /** "Build me a set": finds, analyses and orders songs for some genres, a length and some languages. */
    val setMaker = SetMaker(app, viewModelScope) { _library.value }

    /** The label of a built set that was started before all its songs were heard; the rest join it. */
    private val _startedEarly = MutableStateFlow<String?>(null)
    val startedEarly: StateFlow<String?> = _startedEarly

    fun buildSet(ask: SetAsk) {
        _startedEarly.value = null
        setMaker.build(ask) { joinStartedSet(ask, it) }
    }

    /** Plays the finished set, or begins one that is still being built with the best of what has been heard. */
    fun startBuilt(onPlaying: () -> Unit) {
        when (val s = setMaker.state.value) {
            is BuildState.Ready -> {
                playBuilt(s.ask, s.picks.map { it.track })
                setMaker.cancel()
                onPlaying()
            }
            is BuildState.Building -> if (_startedEarly.value == null) viewModelScope.launch {
                val songs = setMaker.songsSoFar(s.ask)
                val order = withContext(Dispatchers.Default) {
                    val b = SetBuilder(songs, s.ask.mood)
                    // Half of them, so the songs that join later still have some choice.
                    b.build(s.ask.length.songs, count = (b.pool.size / 2).coerceIn(SetBuilder.MIN_SONGS, s.ask.length.songs))
                }
                when {
                    setMaker.state.value is BuildState.Ready -> startBuilt(onPlaying)
                    setMaker.state.value is BuildState.Building && order.size >= 2 -> {
                        _startedEarly.value = playBuilt(s.ask, order)
                        onPlaying()
                    }
                }
            }
            else -> Unit
        }
    }

    /** Starts [order] as it is and keeps its new songs; returns the set's label. */
    private fun playBuilt(ask: SetAsk, order: List<TrackInfo>): String {
        keepBuilt(ask, order)
        val app = getApplication<Application>()
        app.startService(Intent(app, MixService::class.java))
        val label = "${ask.length.phrase} · ${ask.style}"
        val languages = _library.value.associate { it.uri to it.language }
        _setLanguage.value = ask.languages.singleOrNull() ?: Languages.ofSet(order.map { languages[it.uri] })
        SfxDressing.setLanguage = _setLanguage.value
        _vibeLanguages.value = emptySet()
        playingSet = null
        _vibeTempo.value = ask.tempo
        engine.start(order, label, modeFor(ask.mood), ask.mood, inOrder = true, keep = { ask.tempo.has(it.bpm) })
        return label
    }

    /** The songs of [order] found online join the library, under one source for this genre and language. */
    private fun keepBuilt(ask: SetAsk, order: List<TrackInfo>, maker: SetMaker = setMaker) {
        val fresh = order.mapNotNull { maker.remoteOf(it.uri) }
        if (fresh.isEmpty()) return
        val what = listOfNotNull(ask.tongue, ask.style).joinToString(" ")
        val link = "firethedj:set:$what"
        val before = remoteLibrary.playlists().firstOrNull { it.link == link }?.tracks.orEmpty()
        ingest(RemotePlaylist(link, "youtube", "built-set", "$what set", (before + fresh).distinctBy { it.streamUrl }))
        mirror(AnalysisJobs.results.value)
    }

    /** Finds the songs for [changeSongs]; apart from [setMaker], whose page can be building a set meanwhile. */
    private val songChanger = SetMaker(app, viewModelScope) { _library.value }
    private var changeJob: kotlinx.coroutines.Job? = null

    /** What other songs are being looked for ("Finding Bollywood songs · 3 ready"), or null. */
    private val _changing = MutableStateFlow<String?>(null)
    val changing: StateFlow<String?> = _changing

    /** The genres and languages the songs to come were last changed to. */
    private val _changedTo = MutableStateFlow<Pair<Set<String>, Set<String>>>(emptySet<String>() to emptySet())
    val changedTo: StateFlow<Pair<Set<String>, Set<String>>> = _changedTo

    private fun askFor(genres: Set<String>, languages: Set<String>) = SetAsk(
        SetMaker.GENRES.filter { it in genres }.ifEmpty { SetMaker.ANY_GENRE }, SetLength.ONE_HOUR, SetMaker.CHANGE_LANGUAGES.keys.filter { it in languages },
        bangers = engine.state.value.energy == SetEnergy.BANGERS, mood = engine.state.value.energy, tempo = _vibeTempo.value,
        size = SongsToCheck.now(getApplication()),
    )

    /** About how many megabytes finding those songs takes. */
    fun changeMegabytes(genres: Set<String>, languages: Set<String>) = songChanger.megabytes(askFor(genres, languages))

    /**
     * Changes the songs to come to these [genres] and [languages] (none = any), from the library at once and from
     * YouTube Music as they are heard. The old ones stay until there are a few new ones.
     */
    fun changeSongs(genres: Set<String>, languages: Set<String>) {
        val start = engine.state.value
        if (!start.running) return
        val ask = askFor(genres, languages)
        val what = listOfNotNull(
            ask.languages.joinToString(", ") { SetMaker.CHANGE_LANGUAGES.getValue(it).substringBefore(" · ") }.ifEmpty { null },
            ask.genres.joinToString(", ").takeIf { genres.isNotEmpty() },
        ).joinToString(" ")
        // The one genre, or the most danceable, at the end of the label is what the mixes are styled by.
        val label = listOfNotNull(what.takeIf { ask.languages.isNotEmpty() || ask.genres.size > 1 }, ask.genres.first()).joinToString(" · ")
        val languageOf = { t: TrackInfo -> _library.value.firstOrNull { it.uri == t.uri }?.language ?: Languages.named(t.title) }
        var taken: Set<String> = emptySet()
        val keep = { t: TrackInfo ->
            t.uri in taken || (genres.isEmpty() || t.genreFamily in genres) && ask.tempo.has(t.bpm) && (ask.languages.isEmpty() || languageOf(t).let { it == null || it in ask.languages })
        }
        var crate = start.crate
        var changed = false
        /** How many of the songs found have come in. */
        var used = 0
        val same = { engine.state.value.let { it.running && it.crate == crate } }

        // One batch at a time: the first can still be on its way when the last is ready.
        val turns = kotlinx.coroutines.sync.Mutex()

        // The library's own songs as the app files them, liked ones first.
        val own = _library.value.filter { item ->
            val t = item.info
            t != null && !Taste.isHidden(t) && ask.tempo.has(t.bpm) && (genres.isEmpty() || t.genreFamily in genres) &&
                (ask.languages.isEmpty() || (item.language ?: Languages.named(t.title)) in ask.languages)
        }.mapNotNull { it.info }.shuffled().sortedByDescending { Taste.isLiked(it) }

        /**
         * Puts the fits so far in the set: [mine] of the library's own and then [songs], [most] at most. They take the place
         * of the old songs the first time, if there are [least] of them, and join the others then. Returns how many came in.
         */
        suspend fun take(mine: Int, songs: List<SetBuilder.Song>, least: Int, most: () -> Int): Int = turns.withLock {
            val state = engine.state.value
            val current = state.set.getOrNull(state.index) ?: return@withLock 0
            // What has played, and once changed what is to come, doesn't come in twice.
            val had = if (changed) state.set else state.set.take(state.index + 1)
            val keys = had.mapTo(HashSet()) { SetBuilder.songKey(it.title, it.artist) }
            val order = withContext(Dispatchers.Default) {
                val fresh = songs.filter { SetBuilder.songKey(it.track.title, it.track.artist) !in keys && !engine.isRemoved(it.track.uri) }
                val room = most()
                val part = minOf(room, ask.songs - used)
                val found = if (fresh.isEmpty() || part <= 0) emptyList() else SetBuilder(fresh, ask.mood).build(part)
                val names = found.mapTo(HashSet()) { SetBuilder.songKey(it.title, it.artist) } + keys
                val ours = own.filter { SetBuilder.songKey(it.title, it.artist) !in names && !engine.isRemoved(it.uri) }
                    .distinctBy { SetBuilder.songKey(it.title, it.artist) }.take(minOf(mine, room - found.size))
                val best = found + ours
                SetPlanner.upcoming(if (changed) had.last() else current, best, energy = ask.mood, liking = LearnedTaste::of)
            }
            if (order.isEmpty() || !same()) return@withLock 0
            if (!changed && order.size < least) return@withLock 0
            keepBuilt(ask, order, songChanger)
            taken = taken + order.map { it.uri }
            used += order.count { t -> songs.any { it.track.uri == t.uri } }
            // Too few to make a set of: they play next, and the old ones after them.
            val few = !changed && order.size < FIRST_CHANGED
            if (changed || few) {
                val toCome = engine.state.value.toCome().filter { t -> order.none { it.uri == t.uri } }
                engine.arrange(if (few) order + toCome else toCome + order)
                return@withLock order.size
            }
            changed = true
            playingSet = null
            OnTheGo.coming = emptySet()
            OnTheGo.ownSet = null
            _vibeLanguages.value = emptySet()
            _setLanguage.value = ask.languages.singleOrNull()
            SfxDressing.setLanguage = _setLanguage.value
            crate = label
            seeds = emptyList()
            engine.changeSongs(order, label, keep)
            order.size
        }
        changeJob?.cancel()
        _changedTo.value = genres to languages
        _changing.value = "Finding $what songs…"
        OnTheGo.changing = true
        songChanger.build(ask) { songs ->
            if (same()) {
                val before = changed
                val some = take(ask.length.songs, songs, 1) { (if (changed) ask.length.songs - engine.state.value.toCome().size else ask.length.songs).coerceAtLeast(0) }
                Log.i("AutoDJ", "changed the songs to $what: ${songs.size} fit, ${engine.state.value.toCome().size} to come")
                if (!changed && some > 0) tell("Only $some $what ${if (some == 1) "song" else "songs"} found: ${if (some == 1) "it plays" else "they play"} next, then the set goes on")
                else if (!before && some == 0) tell(
                    if (!YouTubeStreams.supported()) "No $what songs in your music. Finding more needs Android 13 or newer."
                    else "No $what songs could be found, so the set stays as it is. Check your connection, or try another choice.",
                )
            }
            // Taken care of: there is no finished set to show.
            true
        }
        changeJob = viewModelScope.launch {
            val me = coroutineContext[kotlinx.coroutines.Job]
            try {
                // Leaves room for new ones, when they can be found.
                take(if (YouTubeStreams.supported()) ask.length.songs / 2 else ask.length.songs, emptyList(), FIRST_CHANGED) { ask.length.songs }
                var began = false
                songChanger.state.first { s ->
                    if (s is BuildState.Building) {
                        began = true
                        _changing.value = if (changed) "Finding more $what songs…" else "Finding $what songs · ${s.good.size} ready"
                        if (!changed && s.good.isNotEmpty()) take(ask.length.songs / 2, songChanger.songsSoFar(ask), FIRST_CHANGED) { ask.length.songs }
                    }
                    if (!same()) songChanger.cancel()
                    began && s !is BuildState.Building
                }
            } finally {
                if (changeJob === me) {
                    _changing.value = null
                    OnTheGo.changing = false
                }
            }
        }
    }

    /** Puts back what [resetToPlaying] changed. */
    private var undoReset: (() -> Unit)? = null

    /**
     * Starts the songs to come over from the song playing: those like it, the library's at once and YouTube Music's
     * as they are heard. Genres, languages and an order picked before no longer count; songs taken out stay out.
     */
    fun resetToPlaying() {
        val start = engine.state.value
        val seed = start.set.getOrNull(start.index) ?: return
        if (!start.running) return
        val title = displayTitle(seed.title, seed.artist)
        val label = "$title mix · ${seed.genreFamily}"
        val ownOnly = start.crate != null && start.crate == OnTheGo.ownSet
        val tempo = _vibeTempo.value
        val keep = { t: TrackInfo -> tempo.has(t.bpm) }
        val old = start.toCome()
        val (oldSet, oldComing, oldOwn) = Triple(playingSet, OnTheGo.coming, OnTheGo.ownSet)
        val oldPick = _changedTo.value
        val oldKeep = engine.joining()
        songChanger.cancel()
        changeJob?.cancel()
        _changedTo.value = emptySet<String>() to emptySet()
        _changing.value = "Finding songs like $title…"
        OnTheGo.changing = true
        undoReset = {
            changeJob?.cancel()
            _changing.value = null
            OnTheGo.changing = false
            val now = engine.state.value
            if (now.running && start.crate != null) {
                val heard = now.set.take(now.index + 1).mapTo(HashSet()) { it.uri }
                playingSet = oldSet
                OnTheGo.coming = oldComing
                OnTheGo.ownSet = oldOwn
                _changedTo.value = oldPick
                engine.changeSongs(old.filter { it.uri !in heard }, start.crate, oldKeep)
            }
        }
        val same = { engine.state.value.let { it.running && it.crate == label } }
        changeJob = viewModelScope.launch {
            val me = coroutineContext[kotlinx.coroutines.Job]
            try {
                val heard = start.set.take(start.index + 1)
                val names = heard.mapTo(HashSet()) { Taste.matchOf(it.title, it.artist) }
                val mine = (old + _library.value.mapNotNull { it.info }.filter { !Taste.isHidden(it) && keep(it) }).distinctBy { it.uri }
                    .filter { t -> heard.none { it.uri == t.uri } && !engine.isRemoved(t.uri) && Taste.matchOf(t.title, t.artist).let { it.isEmpty() || it !in names } }
                val order = withContext(Dispatchers.Default) {
                    SetOrder.around(seed, mine, RESET_SONGS, FIRST_CHANGED) { from, songs -> SetPlanner.upcoming(from, songs, energy = start.energy, liking = LearnedTaste::of) }
                }
                if (engine.state.value.let { !it.running || it.crate != start.crate }) return@launch
                playingSet = null
                OnTheGo.coming = emptySet()
                if (ownOnly) OnTheGo.ownSet = label
                _vibeLanguages.value = emptySet()
                seeds = emptyList()
                engine.changeSongs(order, label, keep)
                Log.i("AutoDJ", "reset to \"$title\": ${order.size} to come")
                if (!YouTubeStreams.supported() || ownOnly) return@launch
                val had = (heard + order.filter { Alike.belongs(seed, it) }).mapTo(HashSet()) { Taste.matchOf(it.title, it.artist) }
                val found = runCatching { withContext(Dispatchers.IO) { OnTheGo.similar(SongPick(seed)) } }
                    .onFailure { Log.w("AutoDJ", "songs like the one playing: ${it.message}") }.getOrDefault(emptyList())
                    .filter { t -> (heard + order).none { it.uri == t.streamUrl } && !engine.isRemoved(t.streamUrl) && Taste.matchOf(t.title, t.artist).let { it.isEmpty() || it !in had } }
                    .take(SongsToCheck.now(getApplication()).similar)
                if (found.isEmpty() || !same()) return@launch
                OnTheGo.keep(getApplication(), "firethedj:found", "Found while mixing", found)
                for (t in found) {
                    val info = OnTheGo.analysed(t.streamUrl) ?: continue
                    if (!same()) return@launch
                    val now = engine.state.value
                    if (engine.isRemoved(info.uri) || now.set.any { it.uri == info.uri } || !keep(info) || !Alike.belongs(seed, info)) continue
                    val placed = SetOrder.placed(now.toCome(), info, listOf(seed))
                    val like = placed.filter { Alike.belongs(seed, it) }
                    // Enough of them now: the old songs that only filled the set up go.
                    if (like.size >= FIRST_CHANGED && like.size < placed.size) engine.changeSongs(like, label, keep) else engine.arrange(placed)
                }
            } finally {
                if (changeJob === me) {
                    _changing.value = null
                    OnTheGo.changing = false
                }
            }
        }
    }

    fun undoReset() {
        undoReset?.invoke()
        undoReset = null
    }

    /** All the songs are heard: a set started early gets the rest of its running order. False when none is playing. */
    private suspend fun joinStartedSet(ask: SetAsk, songs: List<SetBuilder.Song>): Boolean {
        val label = _startedEarly.value ?: return false
        _startedEarly.value = null
        while (true) {
            val state = engine.state.value
            if (!state.running || state.crate != label) return false
            val heard = engine.settled()
            val order = withContext(Dispatchers.Default) {
                // What has played stays in as it is, and no other version of it comes later.
                val keys = heard.map { SetBuilder.songKey(it.title, it.artist) }.toSet()
                val rest = songs.filter { SetBuilder.songKey(it.track.title, it.track.artist) !in keys }
                SetBuilder(heard.map { h -> songs.firstOrNull { it.track.uri == h.uri } ?: SetBuilder.Song(h) } + rest, ask.mood).build(ask.length.songs, prefix = heard)
            }
            // A new song started meanwhile: choose again from there.
            if (engine.settled() != heard) continue
            if (order.size > state.set.size && engine.followOrder(order)) {
                keepBuilt(ask, order)
                Log.i("AutoDJ", "built set: ${order.size} songs now, ${heard.size} settled")
            }
            return true
        }
    }

    /** What the set playing now was started from, so songs analysed during it can join it. */
    private class PlayingSet(val crate: String, val folderUri: String?, val label: String)
    private var playingSet: PlayingSet? = null

    /** Hidden songs belong to no crate: they never play, from any source. */
    private fun belongs(t: TrackInfo, crate: String, folder: MusicFolder?) =
        !Taste.isHidden(t) && inCrate(t, crate) &&
            (folder == null || t.uri in folder.tracks)

    /** Likes the playing song, or takes the like back. */
    fun toggleLike(uri: String, title: String, artist: String) {
        Taste.toggleLike(uri, title, artist)
    }

    /**
     * Hides a song from every set: it leaves the set's songs to come and, when it's the one
     * playing, mixes out at its next phrase.
     */
    fun hide(uri: String, title: String, artist: String) {
        Taste.hide(uri, title, artist)
        engine.dropTracks { Taste.isHidden(it) }
        if (engine.state.value.current?.uri == uri) engine.skip()
    }

    /** Brings a hidden song back; it joins the playing set if it belongs there. */
    fun unhide(uri: String, title: String, artist: String) {
        Taste.unhide(uri, title, artist)
        val id = Taste.idOf(uri)
        val match = Taste.matchOf(title, artist)
        _library.value.mapNotNull { it.info }
            .filter { Taste.idOf(it.uri) == id || (match.isNotEmpty() && Taste.matchOf(it.title, it.artist) == match) }
            .forEach(::offerToPlayingSet)
    }

    fun unhide(song: Taste.Song) = unhide(song.id, song.title, song.artist)

    private val _madeForYou = MutableStateFlow<MadeForYou>(MadeForYou.Idle)
    /** The first set built from the survey, while it is looked up on YouTube Music. */
    val madeForYou: StateFlow<MadeForYou> = _madeForYou

    /**
     * Saves the survey and builds "Made for you" from it: top songs of each artist, then party
     * songs in each language and hits of each genre, about [MADE_FOR_YOU_MAX] in all. Songs join the
     * source as each search comes back, so analysis starts at once. Needs Android 13 (YouTube
     * streaming); on older phones only the answers are saved.
     */
    fun buildMadeForYou(survey: Taste.Survey) {
        Taste.saveSurvey(survey)
        if (_madeForYou.value is MadeForYou.Building || !YouTubeStreams.supported()) return
        val queries = survey.artists.map { it.name to 8 } +
            survey.languages.map { "$it party songs" to 10 } +
            survey.genres.map { "${genreQuery(it)} hits" to 6 }
        if (queries.isEmpty()) return
        _madeForYou.value = MadeForYou.Building(0)
        viewModelScope.launch {
            val found = linkedMapOf<String, RemoteTrack>()
            for ((q, n) in queries) {
                if (found.size >= MADE_FOR_YOU_MAX) break
                val songs = withContext(Dispatchers.IO) { runCatching { YtMusicSearch.songs(q, n) }.getOrDefault(emptyList()) }
                songs.filter { !Taste.isHidden(it.streamUrl, it.title, it.artist) }
                    .forEach { if (found.size < MADE_FOR_YOU_MAX) found.putIfAbsent(it.providerTrackId, it) }
                if (songs.isNotEmpty()) {
                    importOrigin = survey.languages.firstOrNull()
                    ingest(RemotePlaylist(MADE_FOR_YOU, "youtube", "made-for-you", "Made for you", found.values.toList()))
                    importOrigin = null
                }
                _madeForYou.value = MadeForYou.Building(found.size)
            }
            _madeForYou.value = if (found.isEmpty()) MadeForYou.Failed else MadeForYou.Done(found.size)
        }
    }

    private fun genreQuery(family: String) = when (family) {
        Genres.BASS -> "dubstep bass"
        "Pop & Dance" -> "dance pop"
        else -> family.lowercase()
    }

    /**
     * A song just finished analysing: if a set from its crate (and source) is playing, it joins
     * that set's pool, so the crate grows on the fly instead of only on the next set. A set
     * started elsewhere (Android Auto) carries a different label and is left alone.
     */
    private fun offerToPlayingSet(t: TrackInfo) {
        val set = playingSet ?: return
        val state = engine.state.value
        if (!state.running || state.crate != set.label) return
        val folder = set.folderUri?.let { uri -> _folders.value.firstOrNull { it.uri == uri } ?: return }
        if (!belongs(t, set.crate, folder)) return
        engine.addTracks(listOf(t))
        Log.i("AutoDJ", "added \"${t.title}\" to the playing set (${set.label})")
    }

    fun togglePause() = engine.togglePause()
    fun skip() = engine.skip()

    fun toggleFullSong() = engine.toggleFullSong()
    fun stop() = engine.stop()

    /**
     * Copies where each song stands from [AnalysisJobs] into the library. A song that has just
     * become ready joins the playing set (if it belongs) and gets its cover art looked up.
     */
    private fun mirror(results: Map<String, AnalysisJobs.Result>) {
        val readyNow = mutableListOf<TrackInfo>()
        val playlists = playlistsByTrack()
        _library.value = _library.value.map { item ->
            val r = results[item.uri] ?: return@map item
            val status = AnalysisStatus.valueOf(r.status.name)
            if (status == AnalysisStatus.READY && item.status != AnalysisStatus.READY && r.info != null) readyNow += r.info
            item.copy(
                status = status, info = r.info, error = r.error, name = r.info?.title ?: item.name,
                language = r.info?.let { languageOf(it, playlists[it.uri]) },
            )
        }
        readyNow.forEach {
            offerToPlayingSet(it)
            artworkQueue.trySend(it)
        }
    }

    /** The playlist each streamed track came in. */
    private fun playlistsByTrack(): Map<String, RemotePlaylist> =
        remoteLibrary.playlists().flatMap { p -> p.tracks.map { it.streamUrl to p } }.toMap()

    /**
     * The language a song is sung in, from the most to the least trusted say: the YT Music chip
     * or shelf its playlist was picked from, the playlist's name ("Tollywood…"), its lyrics (their
     * script, or their everyday words), then its genre tag and title. Null when nothing says.
     */
    private fun languageOf(t: TrackInfo, playlist: RemotePlaylist?): String? =
        Languages.named(playlist?.origin) ?: Languages.named(playlist?.name)
            ?: LyricsStore.get(t)?.language
            ?: Languages.named(t.genre) ?: Languages.named(t.title)

    private val _setLanguage = MutableStateFlow<String?>(null)

    /** The language most songs of the playing set are sung in, or null for a mixed set. */
    val setLanguage: StateFlow<String?> = _setLanguage

    private fun save() {
        prefs.edit().putString(KEY_URIS, _library.value.joinToString("\n") { it.uri }).apply()
    }

    private companion object {
        const val KEY_URIS = "uris"
        const val KEY_MODE = "mode"
        const val KEY_BANGERS = "only_bangers"
        const val KEY_PICKS = "picks"
        const val KEY_MOOD = "mood"
        const val KEY_PUSH = "tempo_push"
        const val KEY_FADE = "fade_mismatch"
        const val KEY_FOLLOW = "follow_adds"

        /** Songs like an added one that join with it: at most this many of the library's, and as many found online. */
        const val LIKE_ADDED = 6

        /** The songs to come are changed once this many new ones are ready. */
        const val FIRST_CHANGED = 4

        /** A reset takes this many songs of the library. */
        const val RESET_SONGS = 20
        const val SYNC_EVERY_MS = 15 * 60_000L
        const val KEY_GOING = SetKeeper.KEY_GOING
        const val KEY_TEMPO_MIN = "tempo_min"
        const val KEY_TEMPO_MAX = "tempo_max"
        const val KEY_VISUALIZER = "visualizer"
        const val KEY_FOLDERS = "folders"
    }
}

/** The link "Made for you" is kept under as a source. */
const val MADE_FOR_YOU = "firethedj:made-for-you"
private const val MADE_FOR_YOU_MAX = 60

sealed interface MadeForYou {
    data object Idle : MadeForYou
    data class Building(val found: Int) : MadeForYou
    data class Done(val songs: Int) : MadeForYou
    data object Failed : MadeForYou
}
