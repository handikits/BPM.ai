package com.autodj.dj

import android.content.Context
import android.util.Log
import com.autodj.model.TrackInfo
import com.autodj.remote.SpotifyTaste
import com.autodj.remote.YouTubeLinks
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.pow

/** What Spotify says the listener plays most, best first, and what they heard lately. */
data class TopMusic(
    val songs: List<Pair<String, String>> = emptyList(),
    val artists: List<String> = emptyList(),
    val recent: List<Pair<String, String>> = emptyList(),
) {
    val isEmpty get() = songs.isEmpty() && artists.isEmpty() && recent.isEmpty()
}

/** A song the listener likes: title, artist, and its uri when it is known. */
data class Favourite(val title: String, val artist: String, val uri: String?)

/** How much the listener likes artists, genres and songs, each -1 (never again) to 1 (a favourite); 0 is not known. */
class TasteProfile(
    private val artists: Map<String, Double> = emptyMap(),
    private val genres: Map<String, Double> = emptyMap(),
    private val songs: Map<String, Double> = emptyMap(),
    /** Artists and genres by name, most liked first, and those liked least. */
    val moreOf: List<String> = emptyList(),
    val lessOf: List<String> = emptyList(),
    /** Songs to start a mix from, most liked first. */
    val favourites: List<Favourite> = emptyList(),
    /** Songs heard that this is based on. */
    val heard: Int = 0,
) {
    private val known = ConcurrentHashMap<String, Double>()

    fun of(t: TrackInfo): Double = known.getOrPut(t.uri) { of(t.title, t.artist, t.genreFamily) }

    fun of(title: String, artist: String, genre: String? = null): Double {
        val a = TasteLearner.artists(artist).mapNotNull { artists[TasteLearner.key(it)] }
        return ((songs[Taste.matchOf(title, artist)] ?: 0.0) * 0.6 + (if (a.isEmpty()) 0.0 else a.average()) * 0.6 +
            (genre?.let { genres[it] } ?: 0.0) * 0.25).coerceIn(-1.0, 1.0)
    }
}

/**
 * Works out a [TasteProfile] from what the listener did: songs liked, hidden, asked for by name, heard
 * out and skipped, the survey's answers, and Spotify's list of what they play. What they did lately
 * counts most. A song the DJ picked and nobody skipped says little, or the app would only learn from itself.
 */
object TasteLearner {
    private const val DAY_MS = 24 * 3600_000.0
    private const val HALF_LIFE_DAYS = 45.0

    /** How much has to be known before something counts as liked: a single song is no proof. */
    private const val DOUBT = 3.0
    private const val LIKED = 3.0
    private const val PICKED = 1.5
    private const val HEARD = 0.25
    private const val SKIPPED = -1.0
    private const val SKIPPED_EARLY = -1.6
    private const val HIDDEN = -4.0

    private val AND = Regex("""\s*(?:,|&|/|;|\bfeat\.?|\bft\.?|\bwith\b)\s*""", RegexOption.IGNORE_CASE)

    fun artists(names: String) = names.split(AND).map { it.trim() }.filter { it.isNotEmpty() && !it.equals("Unknown", true) }
    fun key(name: String) = name.lowercase().filter { it.isLetterOrDigit() }

    /** What one play says, before its age. */
    fun weight(p: Play): Double = when {
        p.skipped -> if (p.heardSec < 45 || p.lengthSec > 0 && p.heardSec < p.lengthSec * 0.25) SKIPPED_EARLY else SKIPPED
        p.heardSec < 45 -> 0.0
        p.picked -> PICKED
        else -> HEARD
    }

    private class Tally {
        var good = 0.0
        var bad = 0.0
        fun add(w: Double) { if (w > 0) good += w else bad -= w }
        val score get() = (good - bad) / (good + bad + DOUBT)
    }

    fun learn(plays: List<Play>, liked: List<Taste.Song>, hidden: List<Taste.Song>, survey: Taste.Survey?, spotify: TopMusic?, now: Long): TasteProfile {
        val artists = HashMap<String, Tally>()
        val genres = HashMap<String, Tally>()
        val songs = HashMap<String, Tally>()
        val names = HashMap<String, String>()
        val where = HashMap<String, Favourite>()

        fun artist(name: String, w: Double) {
            val k = key(name).ifEmpty { return }
            names.putIfAbsent(k, name)
            artists.getOrPut(k, ::Tally).add(w)
        }
        fun song(title: String, artist: String, uri: String?, w: Double, forArtist: Double = w) {
            val m = Taste.matchOf(title, artist)
            if (m.isNotEmpty()) {
                songs.getOrPut(m, ::Tally).add(w)
                val had = where[m]
                if (had == null || had.uri == null && uri != null) where[m] = Favourite(title, artist, uri)
            }
            artists(artist).forEach { artist(it, forArtist) }
        }

        // Several plays in one set of the same song are one opinion.
        for (p in plays.distinctBy { Triple(it.setId, it.uri, it.skipped) }) {
            val w = weight(p) * 0.5.pow((now - p.at).coerceAtLeast(0) / DAY_MS / HALF_LIFE_DAYS)
            if (w == 0.0) continue
            song(p.title, p.artist, p.uri, w)
            if (p.genre.isNotBlank() && p.genre != "Unclassified") genres.getOrPut(p.genre, ::Tally).add(w)
        }
        liked.forEach { s -> song(s.title, s.artist, if (s.id.startsWith("yt:")) YouTubeLinks.watchUrl(s.id.removePrefix("yt:")) else s.id, LIKED) }
        // One hidden song isn't a verdict on its artist.
        hidden.forEach { s -> song(s.title, s.artist, null, HIDDEN, forArtist = SKIPPED) }
        survey?.artists?.forEach { artist(it.name, LIKED) }
        survey?.genres?.forEach { genres.getOrPut(it, ::Tally).add(LIKED) }
        if (spotify != null) {
            spotify.songs.forEachIndexed { i, (title, by) -> song(title, by, null, LIKED * (1 - i / (2.0 * spotify.songs.size)), forArtist = 0.8) }
            spotify.artists.forEachIndexed { i, name -> artist(name, 2 * LIKED * (1 - i / (1.5 * spotify.artists.size))) }
            spotify.recent.forEach { (title, by) -> song(title, by, null, 0.5) }
        }

        val a = artists.mapValues { it.value.score }
        val g = genres.mapValues { it.value.score }
        val s = songs.mapValues { it.value.score }
        val said = a.map { names.getValue(it.key) to it.value } + g.map { it.key to it.value }
        return TasteProfile(
            a, g, s,
            moreOf = said.filter { it.second > 0.2 }.sortedByDescending { it.second }.take(8).map { it.first },
            lessOf = said.filter { it.second < -0.2 }.sortedBy { it.second }.take(5).map { it.first },
            favourites = s.entries.filter { it.value > 0.3 }.sortedByDescending { it.value }.mapNotNull { where[it.key] }.take(60),
            heard = plays.size,
        )
    }

    /** [songs] as suggested, with those the listener would like moved up and those they surely wouldn't left out. */
    fun <T> rank(songs: List<T>, liking: (T) -> Double): List<T> = songs.withIndex().map { Triple(it.index, it.value, liking(it.value)) }
        .filter { it.third > -0.5 }.sortedBy { it.first - it.third * PLACES }.map { it.second }

    private const val PLACES = 15
}

/** The profile in force. It is worked out again after each song. */
object LearnedTaste {
    private const val KEY_ON = "learn"
    private const val KEY_SINCE = "learn_since"
    private val none = TasteProfile()

    private val _profile = MutableStateFlow(none)
    val profile: StateFlow<TasteProfile> = _profile

    private fun prefs(context: Context) = context.getSharedPreferences("learned_taste", 0)

    fun isOn(context: Context) = prefs(context).getBoolean(KEY_ON, true)

    fun setOn(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_ON, on).apply()

    /** Starts learning afresh from now. Likes, hidden songs and the survey are the listener's own, and stay. */
    fun forget(context: Context) = prefs(context).edit().putLong(KEY_SINCE, System.currentTimeMillis()).apply()

    /** Blocking; off the main thread. */
    @Synchronized
    fun refresh(context: Context) {
        val app = context.applicationContext
        Taste.init(app)
        _profile.value = if (!isOn(app)) none else {
            val since = prefs(app).getLong(KEY_SINCE, 0)
            runCatching {
                TasteLearner.learn(PlayHistory(app).all().filter { it.at >= since }, Taste.likedSongs(), Taste.hiddenSongs(), Taste.survey(), SpotifyTaste.saved(app), System.currentTimeMillis())
            }.onFailure { Log.w("AutoDJ", "taste: $it") }.getOrDefault(none)
        }
    }

    fun of(t: TrackInfo): Double = _profile.value.of(t)
    fun of(title: String, artist: String): Double = _profile.value.of(title, artist)
}
