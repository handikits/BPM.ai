package com.autodj.dj

import android.content.Context
import com.autodj.analysis.AnalysisCache
import com.autodj.analysis.Genres
import com.autodj.model.TrackInfo
import com.autodj.remote.RemoteLibrary
import com.autodj.remote.RemotePlaylist
import com.autodj.remote.SponsorBlock
import com.autodj.remote.YouTubeLinks

/** Between the genre names when a set is picked from several crates. */
const val CRATE_SEP = "\n"

/** Several crates' name: "House + Pop & Dance", or "House + 2 more" past two. */
fun cratesLabel(names: List<String>): String =
    if (names.size < 3) names.joinToString(" + ") else "${names.first()} + ${names.size - 1} more"

/**
 * The library as saved by the app (its track list and their analysis), for starting a set
 * from outside the app's screens, such as Android Auto. Only analysed, classified tracks count,
 * the same rule the Library screen follows.
 */
@androidx.media3.common.util.UnstableApi
class CrateLibrary(context: Context) {
    private val prefs = context.getSharedPreferences("library", 0)
    private val cache = AnalysisCache(context)
    private val dir = context.filesDir

    init {
        SponsorBlock.init(context)
        Taste.init(context)
    }

    /** One crate on offer: a genre family, every genre ([family] null), or [YOUR_SET]. */
    data class Crate(val family: String?, val label: String, val tracks: List<TrackInfo>, val mood: SetEnergy? = null) {
        val mediaId get() = PREFIX + (mood?.let { MOOD + it.name } ?: family ?: ALL)
    }

    /** Every analysed song that isn't hidden. Blocking. */
    fun songs(): List<TrackInfo> = prefs.getString("uris", "").orEmpty().lines().filter { it.isNotBlank() }
        .mapNotNull { cache.get(it) }.map(::withNonMusic).filter { !Taste.isHidden(it) }

    /** Every genre, in each mood. Blocking. */
    fun moods(): List<Crate> {
        val all = songs().filter { it.genreFamily != Genres.UNCLASSIFIED }
        return if (all.isEmpty()) emptyList() else SetEnergy.MOODS.map { Crate(null, "${it.moodName} mix", all, it) }
    }

    /** Playlists added in the app that have songs, newest first. Blocking. */
    fun playlists(): List<RemotePlaylist> = RemoteLibrary(dir).playlists().filter { it.tracks.isNotEmpty() }.reversed()

    /** The media id of the crate, mood or playlist called [name], or null. Blocking. */
    fun named(name: String): String? {
        fun String.plain() = lowercase().removeSuffix(" mix").removeSuffix(" music").removeSuffix(" playlist").removePrefix("my ").trim()
        val n = name.plain()
        return (crates() + moods()).firstOrNull { it.label.plain() == n }?.mediaId
            ?: playlists().firstOrNull { it.name.plain() == n }?.let { SetKeeper.LIST + it.link }
    }

    /** Blocking (reads the analysis files); run off the main thread. The crates last mixed together on the phone, "All genres", then the biggest crates first. */
    fun crates(): List<Crate> {
        // Hidden songs never play, from any crate.
        val all = songs()
        val liked = all.filter { Taste.isLiked(it) }
        val likedCrate = if (liked.size < 2) emptyList() else listOf(Crate(LIKED, "Liked songs", liked))
        val tracks = all.filter { it.genreFamily != Genres.UNCLASSIFIED }
        if (tracks.isEmpty()) return likedCrate
        val families = tracks.groupBy { it.genreFamily }
            .map { (family, list) -> Crate(family, family, list) }
            .sortedByDescending { it.tracks.size }
        val picks = prefs.getString("picks", null).orEmpty().split(CRATE_SEP)
        val picked = families.filter { it.family in picks }
        val yourSet = if (picked.size < 2) emptyList()
            else listOf(Crate(YOUR_SET, cratesLabel(picked.map { it.label }), picked.flatMap { it.tracks }))
        return yourSet + likedCrate + Crate(null, "All genres", tracks) + families
    }

    /** A YouTube upload's non-music parts, as last looked up (no lookup here: the app's analysis does that). */
    private fun withNonMusic(t: TrackInfo): TrackInfo {
        val id = YouTubeLinks.videoId(t.uri) ?: return t
        val parts = SponsorBlock.stored(id, t.durationSec)
        return if (parts.isNullOrEmpty()) t else t.withNonMusic(parts.map { it.startSec..it.endSec })
    }

    /** The crate a media id names, read fresh. */
    fun crate(mediaId: String): Crate? = (if (mediaId.startsWith(PREFIX + MOOD)) moods() else crates()).firstOrNull { it.mediaId == mediaId }

    /** The mixing mode last picked in the app. */
    fun mode(): MixMode = MixMode.entries.firstOrNull { it.name == prefs.getString("mode", null) } ?: MixMode.SMOOTH

    companion object {
        const val ROOT = "root"
        const val PREFIX = "crate:"
        const val YOUR_SET = "your set"
        const val LIKED = "liked"
        private const val ALL = "all"
        private const val MOOD = "mood:"
    }
}
