package com.autodj.dj

import android.content.Context
import android.util.Log
import androidx.media3.common.util.UnstableApi
import com.autodj.analysis.AnalysisCache
import com.autodj.analysis.AnalysisJobs
import com.autodj.model.TrackInfo
import com.autodj.remote.RemoteLibrary
import com.autodj.remote.RemotePlaylist
import com.autodj.remote.RemoteTrack
import com.autodj.remote.YouTubeLinks
import com.autodj.remote.YouTubeStreams
import com.autodj.remote.YtMusicBrowse
import com.autodj.remote.YtMusicSearch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A song to play next, add or mix from: one of the library ([info] once analysed) or found online ([remote]). */
data class SongPick(val uri: String, val title: String, val artist: String, val info: TrackInfo? = null, val remote: RemoteTrack? = null) {
    constructor(t: RemoteTrack) : this(t.streamUrl, t.title, t.artist, remote = t)
    constructor(t: TrackInfo) : this(t.uri, t.title, t.artist, info = t)
}

/** Sets made on the go around a song or a playlist, for the app's screens and Android Auto alike. */
@UnstableApi
object OnTheGo {
    /** Where new songs go while the app's screens are open: they show them at once. Null keeps them in the saved library only. */
    var sink: ((RemotePlaylist) -> Unit)? = null

    /** Songs of the playing set's own source, of which some may still be waiting to be analysed. */
    var coming: Set<String> = emptySet()

    /** The listener asked for other songs, which are being looked for: the set isn't kept going with more of the old ones. */
    @Volatile var changing = false

    /** The set made from the library alone, by its label: what keeps it going comes from there too. */
    @Volatile var ownSet: String? = null

    /** Songs YouTube Music would play after [pick], without it and hidden ones. Blocking. */
    fun similar(pick: SongPick): List<RemoteTrack> {
        YouTubeStreams.requireSupported()
        val id = YouTubeLinks.videoId(pick.uri)
            ?: YtMusicSearch.songs("${pick.artist} ${pick.title}", 1).firstOrNull()?.providerTrackId ?: return emptyList()
        return YtMusicBrowse().radio(id)
            .filter { it.videoId != id && (it.durationSec ?: 200.0) in 90.0..480.0 }
            .map {
                RemoteTrack(
                    title = YouTubeLinks.cleanTitle(it.title), artist = it.artist, streamUrl = YouTubeLinks.watchUrl(it.videoId),
                    providerId = "youtube", providerTrackId = it.videoId, artworkUrl = it.thumbnailUrl, durationSec = it.durationSec, storable = false,
                )
            }
            .filter { !Taste.isHidden(it.streamUrl, it.title, it.artist) }
            .let { found -> TasteLearner.rank(found) { LearnedTaste.of(it.title, it.artist) } }
    }

    /**
     * Makes a playlist of the listener's favourites and songs like them, a different one each time, and
     * returns its link; null while too little is known. Blocking.
     */
    fun fromTaste(context: Context): String? {
        val all = LearnedTaste.profile.value.favourites
        if (all.size < TASTE_SEEDS || !YouTubeStreams.supported()) return null
        // One song per artist, mostly from the top of the list.
        val seeds = all.withIndex().sortedBy { it.index * Math.random() }.map { it.value }.distinctBy { TasteLearner.key(it.artist) }.take(TASTE_SEEDS)
        val each = seeds.map { f ->
            runCatching {
                val own = f.uri?.let(YouTubeLinks::videoId)?.let { id ->
                    RemoteTrack(title = f.title, artist = f.artist, streamUrl = YouTubeLinks.watchUrl(id), providerId = "youtube", providerTrackId = id, artworkUrl = null, durationSec = null, storable = false)
                } ?: YtMusicSearch.songs("${f.artist} ${f.title}", 1).firstOrNull()
                if (own == null) emptyList() else listOf(own) + similar(SongPick(own)).take(TASTE_EACH)
            }.onFailure { Log.w("AutoDJ", "from your taste: ${it.message}") }.getOrDefault(emptyList())
        }
        val songs = (0..TASTE_EACH).flatMap { i -> each.mapNotNull { it.getOrNull(i) } }.distinctBy { Taste.matchOf(it.title, it.artist).ifEmpty { it.streamUrl } }
        if (songs.isEmpty()) return null
        return TASTE_LINK.also { keepLater = Triple(it, "Made from your taste", songs) }
    }

    /** What [fromTaste] made, to be kept on the main thread. */
    private var keepLater: Triple<String, String, List<RemoteTrack>>? = null

    fun keepTaste(context: Context) = keepLater?.let { (link, name, songs) -> keep(context, link, name, songs, replace = true) }

    /** Adds songs to the library under the source [link], after those it already has unless [replace], and has them analysed. */
    fun keep(context: Context, link: String, name: String, songs: List<RemoteTrack>, replace: Boolean = false) {
        val saved = RemoteLibrary(context.filesDir)
        val before = if (replace) emptyList() else saved.playlists().firstOrNull { it.link == link }?.tracks.orEmpty()
        val list = RemotePlaylist(link, "youtube", link.substringAfter(':'), name, (before + songs).distinctBy { it.streamUrl })
        sink?.let { return it(list) }
        saved.put(list)
        val prefs = context.getSharedPreferences("library", 0)
        val uris = prefs.getString("uris", "").orEmpty().lines().filter { it.isNotBlank() }
        prefs.edit().putString("uris", (uris + songs.map { it.streamUrl }).distinct().joinToString("\n")).apply()
        songs.forEach { AnalysisJobs.enqueue(it.streamUrl, it) }
    }

    /** Waits for a song asked for to be analysed, ahead of all others; null when it can't be. */
    suspend fun analysed(uri: String): TrackInfo? {
        AnalysisJobs.first(listOf(uri))
        return withTimeoutOrNull(WAIT_MS) {
            AnalysisJobs.results.first { all -> all[uri].let { it == null || it.info != null || it.status == AnalysisJobs.Status.FAILED } }[uri]
        }?.info
    }

    /** Waits until [ENOUGH] of [uris] that [fit] have been analysed, or none are left to; returns those there are. */
    suspend fun enough(uris: List<String>, fit: (TrackInfo) -> Boolean, progress: (Int) -> Unit): List<TrackInfo> {
        AnalysisJobs.first(uris.take(ENOUGH * 2))
        fun ready(all: Map<String, AnalysisJobs.Result>) = uris.mapNotNull { all[it]?.info }.filter(fit)
        withTimeoutOrNull(WAIT_MS) {
            AnalysisJobs.results.first { all ->
                val n = ready(all).size
                progress(n)
                n >= ENOUGH || uris.all { u -> all[u].let { it == null || it.info != null || it.status == AnalysisJobs.Status.FAILED } }
            }
        }
        return ready(AnalysisJobs.results.value)
    }

    /** A mix around [seed]: the songs ready to follow it, and the source the others of its kind come from (null when all are the library's). */
    class Around(val seed: TrackInfo, val songs: List<TrackInfo>, val label: String, val source: String?, val uris: List<String>) {
        fun near(t: TrackInfo) = t.uri == seed.uri || Alike.belongs(seed, t)
    }

    /**
     * Finds the songs for a mix around [pick]: YouTube Music's suggestions, or without them the
     * [library]'s, leaving out those that sound nothing like it. Null when there are none. [own] keeps
     * to the library throughout.
     */
    suspend fun around(context: Context, pick: SongPick, library: suspend () -> List<TrackInfo>, own: Boolean = false, progress: (String) -> Unit): Around? {
        progress("Finding songs like “${pick.title}”…")
        val similar = if (own) emptyList() else runCatching { withContext(Dispatchers.IO) { similar(pick) } }
            .onFailure { Log.w("AutoDJ", "similar songs: ${it.message}") }.getOrDefault(emptyList()).take(AROUND_MAX)
        val link = "firethedj:from:${pick.uri}"
        val name = if (own) "My songs like ${pick.title}" else "Like ${pick.title}"
        val online = (listOfNotNull(pick.remote) + similar).distinctBy { it.streamUrl }
        if (online.isNotEmpty()) keep(context, link, name, online, replace = true)
        progress("Listening to “${pick.title}”…")
        val seed = pick.info ?: library().firstOrNull { it.uri == pick.uri } ?: analysed(pick.uri) ?: return null
        val near = { t: TrackInfo -> t.uri != seed.uri && Alike.belongs(seed, t) }
        val uris = similar.map { it.streamUrl }
        val songs = if (uris.isNotEmpty()) enough(uris, near) { progress("Listening to songs like “${pick.title}” · $it of $ENOUGH") } else {
            library().filter { near(it) && !Taste.isHidden(it) }.sortedBy { Alike.distance(seed, it) }.take(AROUND_MAX)
        }
        if (songs.isEmpty()) return null
        // The seed's genre at the end of the label is what the mixes are styled by.
        val label = "$name · ${seed.genreFamily}"
        if (own) ownSet = label
        return Around(seed, songs, label, link.takeIf { uris.isNotEmpty() }, uris)
    }

    /** The longest wait for songs to be analysed, and how many must be before a set starts. */
    private const val WAIT_MS = 180_000L
    const val ENOUGH = 4
    private const val AROUND_MAX = 40
    const val TASTE_SEEDS = 4
    private const val TASTE_EACH = 9
    private const val TASTE_LINK = "firethedj:taste"
}

/**
 * Lives with the playing set, in [MixService], so it works with the app's screens closed: keeps the
 * set going when it runs low, and starts sets for Android Auto.
 */
@UnstableApi
class SetKeeper(private val context: Context, private val engine: MixEngine, private val scope: CoroutineScope, private val crates: CrateLibrary) {
    private val prefs = context.getSharedPreferences("library", 0)

    /** What is being got ready for the car, or null. */
    private val _preparing = MutableStateFlow<String?>(null)
    val preparing: StateFlow<String?> = _preparing
    private var job: Job? = null
    private var joining: Job? = null

    /** Songs are being looked for, so the set needn't end yet. */
    private var looking = false

    /** Songs looked at for the playing set already: not again. */
    private val seen = HashSet<String>()

    private fun low(s: EngineState) = s.running && !engine.isRehearsing && s.set.isNotEmpty() && s.set.size - s.index - 1 <= KEEP_AHEAD

    /** Whether songs of the set's own playlist are still to be analysed. */
    private fun ownComing(): Boolean {
        val results = AnalysisJobs.results.value
        return OnTheGo.coming.any { u -> results[u]?.status.let { it == AnalysisJobs.Status.QUEUED || it == AnalysisJobs.Status.ANALYZING } }
    }

    fun watch() {
        engine.moreComing = { looking || OnTheGo.changing || ownComing() }
        scope.launch {
            var crate: String? = null
            var tries = 0
            while (true) {
                val s = engine.state.first(::low)
                if (s.crate != crate) {
                    crate = s.crate
                    tries = 0
                    seen.clear()
                }
                // Songs of its own still to be heard join first, unless it is about to run dry.
                if (!prefs.getBoolean(KEY_GOING, true) || s.paused || OnTheGo.changing || ownComing() && s.set.size - s.index > 2) {
                    delay(5000)
                    continue
                }
                looking = true
                val added = try {
                    extend(tries)
                } finally {
                    looking = false
                }
                tries = if (added > 0) 0 else tries + 1
                delay(if (added > 0) 1000L else (10_000L * tries).coerceAtMost(60_000L))
            }
        }
    }

    /**
     * Finds a few songs like the one playing and adds them to the set; returns how many joined. When that
     * finds none ([tries] times now) it goes by an earlier song of the set, and by the songs already in the library.
     */
    private suspend fun extend(tries: Int): Int {
        val state = engine.state.value
        val now = state.set.getOrNull(state.index) ?: return 0
        val had = state.set.mapTo(HashSet()) { Taste.matchOf(it.title, it.artist) }
        // A set of one genre stays in it, unless nothing else is left.
        val family = state.set.map { it.genreFamily }.distinct().singleOrNull()?.takeIf { state.set.size > 1 && tries < 3 }
        val from = state.set.getOrNull(state.index - tries % (state.index + 1)) ?: now
        val found = (if (!YouTubeStreams.supported() || state.crate == OnTheGo.ownSet) emptyList() else runCatching { withContext(Dispatchers.IO) { OnTheGo.similar(SongPick(from)) } }
            .onFailure { Log.w("AutoDJ", "keep going: ${it.message}") }.getOrDefault(emptyList()))
            .filter { t -> t.streamUrl !in seen && Taste.matchOf(t.title, t.artist).let { it.isEmpty() || it !in had } && state.set.none { it.uri == t.streamUrl } }
            .take(FOUND_AT_ONCE)
        if (!playing(state.crate)) return 0
        var added = 0
        if (found.isNotEmpty()) {
            OnTheGo.keep(context, "firethedj:found", "Found while mixing", found)
            // The set's own mood and tempo still decide which of them play.
            for (t in found) {
                seen += t.streamUrl
                val info = OnTheGo.analysed(t.streamUrl) ?: continue
                if (!playing(state.crate)) return added
                if ((family == null || info.genreFamily == family) && Alike.belongs(now, info)) added += join(info)
            }
        }
        if (added > 0) return added
        // No connection, or nothing that fits: the songs at hand, closest first.
        val mine = withContext(Dispatchers.IO) { crates.songs() }
            .filter { t -> t.uri !in seen && !Taste.isHidden(t) && state.set.none { it.uri == t.uri } && Taste.matchOf(t.title, t.artist).let { it.isEmpty() || it !in had } }
            .sortedBy { Alike.distance(now, it) - 0.3 * LearnedTaste.of(it) }
        val online = online(context)
        for (t in mine.filter { (tries > 1 || Alike.belongs(now, it)) && (online || !it.uri.startsWith("http")) }.take(LIBRARY_AT_ONCE)) {
            if (!playing(state.crate)) return added
            seen += t.uri
            added += join(t)
        }
        return added
    }

    /** 1 when the song now waits to be played, 0 when the set's mood or tempo left it out. */
    private fun join(t: TrackInfo): Int {
        engine.addTracks(listOf(t))
        return if (engine.state.value.set.any { it.uri == t.uri }) 1 else 0
    }

    private fun playing(label: String?) = engine.state.value.let { it.running && it.crate == label }

    // ---- sets started from the car ----

    private fun tempo() = TempoRange(prefs.getInt("tempo_min", TempoRange.LOWEST), prefs.getInt("tempo_max", TempoRange.HIGHEST))

    private fun mood() = if (prefs.getBoolean("only_bangers", false)) SetEnergy.BANGERS else SetEnergy.MOODS.firstOrNull { it.name == prefs.getString("mood", null) } ?: SetEnergy.PLANNED

    /** Starts [tracks] in the mood and tempo picked on the phone (any tempo, when none of them has it). */
    private fun start(tracks: List<TrackInfo>, label: String, mood: SetEnergy, first: TrackInfo? = null, keep: (TrackInfo) -> Boolean = { true }) {
        joining?.cancel()
        OnTheGo.coming = emptySet()
        val tempo = tempo().takeIf { r -> first == null && tracks.any { r.has(it.bpm) } } ?: TempoRange.ANY
        engine.start(tracks, label, if (mood.calm) MixMode.SMOOTH else crates.mode(), mood, keep = { tempo.has(it.bpm) && keep(it) }, first = first)
    }

    private fun prepare(work: suspend () -> Unit) {
        job?.cancel()
        job = scope.launch {
            try {
                work()
            } finally {
                done(coroutineContext[Job])
            }
        }
    }

    /** Clears what was being got ready once the set shows, so the session is never idle in between; not when something else has taken over. */
    private fun done(by: Job?) {
        scope.launch {
            withTimeoutOrNull(1000) { engine.state.first { it.running } }
            if (job === by) _preparing.value = null
        }
    }

    /** Says for a moment, where the song's title would be, why nothing plays. */
    private suspend fun fail(why: String) {
        _preparing.value = why
        delay(5000)
    }

    /** Adds the rest of [uris] to the set as they are analysed. */
    private fun join(uris: List<String>, label: String) {
        OnTheGo.coming = uris.toSet()
        joining = scope.launch {
            for (uri in uris) {
                val info = OnTheGo.analysed(uri) ?: continue
                if (!playing(label)) return@launch
                if (!Taste.isHidden(info)) engine.addTracks(listOf(info))
            }
        }
    }

    fun playCrate(mediaId: String) = prepare {
        val crate = withContext(Dispatchers.IO) { crates.crate(mediaId) } ?: return@prepare
        Log.i("AutoDJ", "set started from a media browser: ${crate.label} (${crate.tracks.size})")
        start(crate.tracks, crate.label, crate.mood ?: mood())
    }

    /** Starts a playlist with the songs of it that are ready; the others join as they are. */
    fun playPlaylist(link: String) = prepare {
        val list = withContext(Dispatchers.IO) { RemoteLibrary(context.filesDir).playlists().firstOrNull { it.link == link } } ?: return@prepare
        _preparing.value = "Listening to “${list.name}”…"
        val songs = list.tracks.filter { !Taste.isHidden(it.streamUrl, it.title, it.artist) }
        songs.forEach { AnalysisJobs.enqueue(it.streamUrl, it) }
        val uris = songs.map { it.streamUrl }.shuffled()
        val ready = OnTheGo.enough(uris, { true }) { _preparing.value = "Listening to “${list.name}” · $it of ${OnTheGo.ENOUGH}" }
        if (ready.isEmpty()) return@prepare fail("No song of “${list.name}” could be played")
        val label = "${list.name} · All genres"
        start(ready, label, mood())
        join(uris, label)
    }

    /** Starts a set from what the listener likes. */
    private fun playTaste() = prepare {
        _preparing.value = "Finding songs you'll like…"
        val link = withContext(Dispatchers.IO) { OnTheGo.fromTaste(context) } ?: return@prepare fail("Couldn't find songs for your taste")
        OnTheGo.keepTaste(context)
        scope.launch { playPlaylist(link) }
    }

    /** Starts a mix around a song. */
    fun mixFrom(pick: SongPick) = prepare {
        val around = OnTheGo.around(context, pick, { withContext(Dispatchers.IO) { crates.songs() } }) { _preparing.value = it }
            ?: return@prepare fail("No songs like “${pick.title}” were found")
        start(listOf(around.seed) + around.songs, around.label, mood(), around.seed, around::near)
        if (around.source != null) join(around.uris, around.label)
    }

    /** "Play … on BPM.ai": a crate or playlist by that name, else a mix around the song it names. Nothing named plays all genres. */
    fun playFromWords(words: String) {
        val q = words.trim()
        if (q.isEmpty()) return playCrate(CrateLibrary.PREFIX + "all")
        prepare {
            _preparing.value = "Looking for “$q”…"
            val named = withContext(Dispatchers.IO) { crates.named(q) }
            if (named != null) return@prepare run { scope.launch { play(named) } }
            val song = withContext(Dispatchers.IO) { search(q).firstOrNull() } ?: return@prepare fail("Nothing found for “$q”")
            scope.launch { mixFrom(song) }
        }
    }

    /** What a media id from the browse tree or a search stands for. */
    fun play(mediaId: String) {
        when {
            mediaId.startsWith(CrateLibrary.PREFIX) -> playCrate(mediaId)
            mediaId == TASTE -> playTaste()
            mediaId.startsWith(LIST) -> playPlaylist(mediaId.removePrefix(LIST))
            mediaId.startsWith(WORDS) -> playFromWords(mediaId.removePrefix(WORDS))
            mediaId.startsWith(SONG) -> {
                val uri = mediaId.removePrefix(SONG)
                found[uri]?.let(::mixFrom) ?: prepare {
                    val t = withContext(Dispatchers.IO) { crates.songs().firstOrNull { it.uri == uri } } ?: return@prepare
                    scope.launch { mixFrom(SongPick(t)) }
                }
            }
        }
    }

    /** Songs the last searches found, by uri. */
    @Volatile private var found: Map<String, SongPick> = emptyMap()

    /** Songs matching [q]: the library's, then YouTube Music's. Blocking. */
    fun search(q: String): List<SongPick> {
        val mine = crates.songs().filter { matches(q, it.title, it.artist) }.take(10).map(::SongPick)
        val online = if (!YouTubeStreams.supported()) emptyList() else runCatching { YtMusicSearch.songs(q, 15) }.getOrDefault(emptyList())
            .filter { !Taste.isHidden(it.streamUrl, it.title, it.artist) }.map(::SongPick)
        return (mine + online).distinctBy { it.uri }.also { found = it.associateBy(SongPick::uri) }
    }

    companion object {
        const val LIST = "list:"
        const val SONG = "song:"
        const val TASTE = "taste:"
        const val WORDS = "words:"
        const val KEY_GOING = "keep_going"

        /** A set with this few songs to come looks for more: how many it looks at each time. */
        private const val KEEP_AHEAD = 3
        private const val FOUND_AT_ONCE = 8
        private const val LIBRARY_AT_ONCE = 4

        /** Whether every word of [q] is in a song's title or artist; "by" doesn't count ("Levels by Avicii"). */
        fun matches(q: String, title: String, artist: String): Boolean {
            val song = "$title $artist".lowercase()
            val words = q.lowercase().split(Regex("[\\s,]+")).filter { it.isNotBlank() && it != "by" }
            return words.isNotEmpty() && words.all { it in song }
        }
    }
}
