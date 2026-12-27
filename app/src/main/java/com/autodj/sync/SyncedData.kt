package com.autodj.sync

import android.content.Context
import com.autodj.dj.PlayHistory
import com.autodj.dj.Taste
import com.autodj.remote.RemoteLibrary
import com.autodj.remote.RemotePlaylist
import org.json.JSONArray
import org.json.JSONObject

/** The screens' side of a sync: what is in the library, and taking in what other devices did. Main thread. */
interface SyncHost {
    fun playlists(): List<RemotePlaylist>

    /** Every song of the library that is streamed. */
    fun streamed(): List<String>
    fun takeIn(playlists: List<RemotePlaylist>, streamed: List<String>)
    fun settingsChanged()
}

/**
 * Which of the app's data is synced, and how it is told apart in [SyncDoc.entries]. Sign-ins are not among it,
 * and neither are songs and folders on the device itself: another device can't open those.
 */
internal object SyncedData {
    private const val SETTING = "set/"
    private const val LIKED = "like/"
    private const val HIDDEN = "hide/"
    private const val LIST = "list/"
    private const val TRACK = "track/"
    private const val SONG = "song/"

    /** The settings, by the file they are in. */
    private val SETTINGS = mapOf(
        "library" to listOf(
            "mode", "only_bangers", "mood", "tempo_min", "tempo_max", "tempo_push", "fade_mismatch", "mix_length", "follow_adds", "keep_going",
            "visualizer", "picks", "songs_to_check", "check_low_on_mobile",
        ),
        "appearance" to listOf("light", "match_phone"),
        "taste" to listOf("survey", "survey_done"),
        "learned_taste" to listOf("learn", "learn_since"),
        "spotify_taste" to listOf("top"),
        "stems" to listOf("on", "tricks"),
        "analysis_settings" to listOf("background", "songs_at_once"),
        "updates" to listOf("auto"),
        PlayHistory.PREFS to listOf(PlayHistory.CLEARED_AT),
    )

    private val CLEARED = "$SETTING${PlayHistory.PREFS}/${PlayHistory.CLEARED_AT}"

    fun clearedAt(entries: Map<String, SyncDoc.Entry>) = entries[CLEARED]?.value?.let { SyncMerge.decode(it) as? Long } ?: 0L

    fun isStream(uri: String) = uri.startsWith("https://") || uri.startsWith("http://")

    fun songsIn(entries: Map<String, SyncDoc.Entry>): List<String> = entries.filter { it.key.startsWith(SONG) && it.value.value != null }.keys.map { it.removePrefix(SONG) }

    /** How things are on this device. Main thread. */
    fun read(context: Context, host: SyncHost): Map<String, String> = LinkedHashMap<String, String>().apply {
        for ((file, keys) in SETTINGS) {
            val all = context.getSharedPreferences(file, 0).all
            for (k in keys) SyncMerge.encode(all[k])?.let { put("$SETTING$file/$k", it) }
        }
        // Oldest first, the order they are kept in.
        Taste.likedSongs().asReversed().forEach { put(LIKED + it.id, song(it)) }
        Taste.hiddenSongs().asReversed().forEach { put(HIDDEN + it.id, song(it)) }
        for (p in host.playlists()) {
            put(LIST + p.link, JSONObject().put("provider", p.providerId).put("id", p.playlistId).put("name", p.name).put("origin", p.origin ?: "").toString())
            val tracks = RemoteLibrary.toJson(listOf(p)).getJSONObject(0).getJSONArray("tracks")
            for (i in 0 until tracks.length()) tracks.getJSONObject(i).let { put("$TRACK${p.link}\n${it.getString("streamUrl")}", it.toString()) }
        }
        host.streamed().forEach { put(SONG + it, "") }
    }

    /** Makes this device as [entries] say, where it isn't. Main thread. */
    fun write(context: Context, host: SyncHost, entries: Map<String, SyncDoc.Entry>, here: Map<String, String>) {
        val news = entries.filter { (k, e) -> here[k] != e.value }
        fun has(vararg kinds: String) = news.keys.any { k -> kinds.any(k::startsWith) }

        if (has(SETTING)) {
            for ((file, keys) in SETTINGS) {
                val edit = context.getSharedPreferences(file, 0).edit()
                for (k in keys) {
                    val e = news["$SETTING$file/$k"] ?: continue
                    when (val v = e.value?.let(SyncMerge::decode)) {
                        null -> edit.remove(k)
                        is Boolean -> edit.putBoolean(k, v)
                        is Int -> edit.putInt(k, v)
                        is Long -> edit.putLong(k, v)
                        is Float -> edit.putFloat(k, v)
                        is String -> edit.putString(k, v)
                    }
                }
                edit.apply()
            }
        }
        if (has(LIKED, HIDDEN)) {
            fun of(kind: String) = entries.filter { it.key.startsWith(kind) && it.value.value != null }
            val (liked, hidden) = of(LIKED) to of(HIDDEN)
            // Liked on one device and hidden on another: the later one counts.
            fun hiddenLater(id: String): Boolean {
                val like = liked[LIKED + id] ?: return true
                return (hidden[HIDDEN + id] ?: return false).at >= like.at
            }
            Taste.replace(
                liked.filterKeys { !hiddenLater(it.removePrefix(LIKED)) }.values.mapNotNull { song(it.value) },
                hidden.filterKeys { hiddenLater(it.removePrefix(HIDDEN)) }.values.mapNotNull { song(it.value) },
            )
        }
        if (has(LIST, TRACK, SONG)) host.takeIn(playlists(entries), songsIn(entries).filter(::isStream))
        if (has(SETTING)) host.settingsChanged()
    }

    internal fun playlists(entries: Map<String, SyncDoc.Entry>): List<RemotePlaylist> {
        val tracks = entries.filter { it.key.startsWith(TRACK) && it.value.value != null }.entries.groupBy({ it.key.removePrefix(TRACK).substringBefore('\n') }) { it.value.value!! }
        val lists = entries.filter { it.key.startsWith(LIST) }.mapNotNull { (k, e) ->
            val o = e.value?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return@mapNotNull null
            val link = k.removePrefix(LIST)
            val songs = JSONArray(tracks[link].orEmpty().mapNotNull { t -> runCatching { JSONObject(t) }.getOrNull()?.takeIf { isStream(it.optString("streamUrl")) } })
            JSONObject().put("link", link).put("providerId", o.optString("provider")).put("playlistId", o.optString("id"))
                .put("name", o.optString("name")).put("origin", o.optString("origin")).put("tracks", songs)
        }
        return lists.mapNotNull { runCatching { RemoteLibrary.fromJson(JSONArray(listOf(it))).single() }.getOrNull() }
    }

    private fun song(s: Taste.Song) = JSONObject().put("id", s.id).put("match", s.match).put("title", s.title).put("artist", s.artist).toString()

    private fun song(v: String?): Taste.Song? = v?.let { runCatching { JSONObject(it) }.getOrNull() }
        ?.let { Taste.Song(it.optString("id"), it.optString("match"), it.optString("title"), it.optString("artist")) }?.takeIf { it.id.isNotBlank() }
}
