package com.autodj.sync

import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * What devices share, as it is kept in the sync file.
 *
 * [entries] are the settings, likes, playlists and songs: each with when it last changed, and no value once
 * it was taken away, so that a device which hasn't heard of that yet doesn't bring it back. [plays] are the
 * lines of the listening history, and [analysis] each song's (made by version [analysisVersion]).
 */
class SyncDoc(
    val entries: Map<String, Entry> = emptyMap(),
    val plays: Map<String, String> = emptyMap(),
    val analysis: Map<String, String> = emptyMap(),
    val analysisVersion: Int = 0,
) {
    data class Entry(val at: Long, val value: String?)

    fun toBytes(): ByteArray {
        val o = JSONObject().put("app", APP).put("version", VERSION).put("entries", entriesJson(entries))
            .put("plays", strings(plays)).put("analysisVersion", analysisVersion).put("analysis", strings(analysis))
        return ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(o.toString().toByteArray()) } }.toByteArray()
    }

    /** A sync file that can't be used, and why, in words for the listener. */
    class Unreadable(message: String, val damaged: Boolean = false) : IOException(message)

    companion object {
        private const val APP = "BPM.ai"
        private const val VERSION = 1
        /** More than any library comes to: a file that unpacks to more isn't one of ours. */
        private const val MOST_BYTES = 100 * 1024 * 1024

        /** Null for an empty file: one just made. */
        fun fromBytes(bytes: ByteArray): SyncDoc? {
            if (bytes.isEmpty()) return null
            if (bytes.size < 2 || bytes[0] != 0x1f.toByte() || bytes[1] != 0x8b.toByte()) throw Unreadable("That isn't a BPM.ai sync file.")
            val o = try {
                val out = ByteArrayOutputStream()
                GZIPInputStream(ByteArrayInputStream(bytes)).use { zip ->
                    val part = ByteArray(64 * 1024)
                    while (true) {
                        val n = zip.read(part)
                        if (n < 0) break
                        out.write(part, 0, n)
                        if (out.size() > MOST_BYTES) throw Unreadable("That isn't a BPM.ai sync file.")
                    }
                }
                JSONObject(out.toString("UTF-8"))
            } catch (e: Unreadable) {
                throw e
            } catch (e: Exception) {
                throw Unreadable("The sync file is damaged.", damaged = true)
            }
            if (o.optString("app") != APP) throw Unreadable("That isn't a BPM.ai sync file.")
            if (o.optInt("version") > VERSION) throw Unreadable("The sync file was made by a newer BPM.ai. Update the app on this device first.")
            return SyncDoc(entriesOf(o.optJSONObject("entries")), stringsOf(o.optJSONObject("plays")), stringsOf(o.optJSONObject("analysis")), o.optInt("analysisVersion"))
        }

        fun entriesJson(entries: Map<String, Entry>) = JSONObject().apply {
            entries.forEach { (k, e) -> put(k, JSONObject().put("t", e.at).putOpt("v", e.value)) }
        }

        fun entriesOf(o: JSONObject?): Map<String, Entry> = LinkedHashMap<String, Entry>().apply {
            o?.keys()?.forEach { k -> o.optJSONObject(k)?.let { e -> put(k, Entry(e.optLong("t"), if (e.has("v")) e.getString("v") else null)) } }
        }

        private fun strings(m: Map<String, String>) = JSONObject().apply { m.forEach { (k, v) -> put(k, v) } }
        private fun stringsOf(o: JSONObject?): Map<String, String> = LinkedHashMap<String, String>().apply { o?.keys()?.forEach { put(it, o.getString(it)) } }
    }
}

/** The rules by which devices come to agree. */
object SyncMerge {
    /**
     * This device's side: [last] is how things were after the last sync, [here] how they are. What changed since,
     * or went away, did so [now]; the rest keeps its time.
     */
    fun changed(last: Map<String, SyncDoc.Entry>, here: Map<String, String>, now: Long): Map<String, SyncDoc.Entry> {
        val out = LinkedHashMap<String, SyncDoc.Entry>()
        for ((k, was) in last) {
            val v = here[k]
            // Later than what it replaces, even with this device's clock behind.
            out[k] = if (v == was.value) was else SyncDoc.Entry(maxOf(now, was.at + 1), v)
        }
        for ((k, v) in here) if (k !in last) out[k] = SyncDoc.Entry(now, v)
        return out
    }

    /** Both sides' entries, the later of each. In [file]'s order, then [mine]'s. */
    fun merged(file: Map<String, SyncDoc.Entry>, mine: Map<String, SyncDoc.Entry>): Map<String, SyncDoc.Entry> {
        val out = LinkedHashMap(file)
        for ((k, e) in mine) {
            val other = file[k]
            out[k] = if (other == null || e.at > other.at) e else if (e.at < other.at) other
            // At the very same moment: any rule will do, as long as every device goes by it.
            else if ((e.value ?: "") > (other.value ?: "")) e else other
        }
        return out
    }

    /** The plays of both, without those from before the history was cleared, the latest [most]. */
    fun plays(file: Map<String, String>, mine: Map<String, String>, clearedAt: Long, most: Int = 30_000): Map<String, String> {
        val all = (file + mine).filterKeys { playedAt(it) > clearedAt }
        if (all.size <= most) return all
        val from = all.keys.map(::playedAt).sortedDescending()[most - 1]
        return all.filterKeys { playedAt(it) >= from }
    }

    fun playKey(at: Long, uri: String) = "$at|$uri"
    private fun playedAt(key: String) = key.substringBefore('|').toLongOrNull() ?: 0L

    /** A setting's value with its kind, so it comes back as what it was. */
    fun encode(v: Any?): String? = when (v) {
        is Boolean -> "b$v"
        is Int -> "i$v"
        is Long -> "l$v"
        is Float -> "f$v"
        is String -> "s$v"
        else -> null
    }

    fun decode(v: String): Any? = v.drop(1).let {
        when (v.firstOrNull()) {
            'b' -> it.toBooleanStrictOrNull()
            'i' -> it.toIntOrNull()
            'l' -> it.toLongOrNull()
            'f' -> it.toFloatOrNull()
            's' -> it
            else -> null
        }
    }
}
