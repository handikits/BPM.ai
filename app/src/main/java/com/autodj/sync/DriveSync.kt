package com.autodj.sync

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.autodj.analysis.AnalysisCache
import com.autodj.dj.LearnedTaste
import com.autodj.dj.PlayHistory
import com.autodj.dj.Taste
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Keeps settings, likes, playlists, listening history and song analyses the same on every device, through one file
 * the listener keeps in their own Google Drive. The file is picked once with Android's own file picker and reached
 * through the Drive app, so there is no account to set up here and nothing else in the Drive can be seen.
 */
object DriveSync {
    data class State(
        /** The file's name; null when not syncing. */
        val file: String? = null,
        val inDrive: Boolean = false,
        /** When it last went well; 0 never. */
        val syncedAt: Long = 0,
        val busy: Boolean = false,
        val problem: String? = null,
    )

    private const val PREFS = "drive_sync"
    private const val DRIVE = "com.google.android.apps.docs"
    const val FILE_NAME = "BPM.ai sync.gz"
    const val FILE_TYPE = "application/gzip"
    private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    private const val ANSWER_MS = 45_000L
    private const val MOST_ANALYSES = 2000

    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val turns = Mutex()

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private val _takenIn = MutableStateFlow(0)
    /** Goes up each time another device's changes came in, so screens read their settings again. */
    val takenIn: StateFlow<Int> = _takenIn

    /** The library's owner, while the app's screens are there; without it nothing is synced. */
    @Volatile var host: SyncHost? = null

    private fun prefs() = app.getSharedPreferences(PREFS, 0)
    private fun lastFile() = File(app.filesDir, "sync-last.json")
    private fun uri() = prefs().getString("uri", null)?.let(Uri::parse)

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        val p = prefs()
        uri()?.let { _state.value = State(p.getString("name", null) ?: FILE_NAME, isDrive(it), p.getLong("at", 0)) }
    }

    private fun isDrive(uri: Uri) = uri.authority.orEmpty().startsWith(DRIVE)

    /** Starts syncing with the file at [uri]: one just made ([new]), or the one another device made. [onDone] hears whether it went well. */
    fun link(uri: Uri, new: Boolean, onDone: (Boolean) -> Unit = {}) {
        scope.launch {
            turns.withLock {
                val was = uri()
                val name = withContext(Dispatchers.IO) {
                    runCatching { app.contentResolver.takePersistableUriPermission(uri, ACCESS) }.onFailure { Log.w("AutoDJ", "sync: ${it.message}") }
                    runCatching {
                        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                    }.getOrNull() ?: FILE_NAME
                }
                if (was != null && was != uri) release(was)
                // Nothing is known of what this file and the device agreed on.
                lastFile().delete()
                _state.value = State(name, isDrive(uri), busy = true)
                // A file just made is kept even if Drive won't take anything yet: it is tried again. "unwritten" until it did.
                if (new) prefs().edit().clear().putString("uri", uri.toString()).putString("name", name).putBoolean("unwritten", true).apply()
                val problem = attempt(uri, first = true, new = new)
                if (problem == null) prefs().edit().putString("uri", uri.toString()).putString("name", name).apply()
                else if (!new) {
                    release(uri)
                    prefs().edit().clear().apply()
                    lastFile().delete()
                    _state.value = State(problem = problem)
                }
                onDone(problem == null)
            }
        }
    }

    /** Stops. The file, and what is on this device, stay as they are. */
    fun unlink() {
        scope.launch {
            turns.withLock {
                uri()?.let(::release)
                prefs().edit().clear().apply()
                lastFile().delete()
                _state.value = State()
            }
        }
    }

    private fun release(uri: Uri) {
        runCatching { app.contentResolver.releasePersistableUriPermission(uri, ACCESS) }
    }

    /** Syncs, unless that was done less than [unlessWithinMs] ago or is going on. */
    fun sync(unlessWithinMs: Long = 0) {
        if (!::app.isInitialized) return
        val uri = uri() ?: return
        if (host == null || turns.isLocked || System.currentTimeMillis() - _state.value.syncedAt < unlessWithinMs) return
        scope.launch {
            turns.withLock {
                // Stopped, or another file, while it waited.
                if (uri() == uri) attempt(uri, new = prefs().getBoolean("unwritten", false))
            }
        }
    }

    /** One sync; returns what went wrong, or null. */
    private suspend fun attempt(uri: Uri, first: Boolean = false, new: Boolean = false): String? {
        _state.update { it.copy(busy = true) }
        val problem = try {
            exchange(uri, first, new)
            null
        } catch (e: SyncDoc.Unreadable) {
            e.message
        } catch (e: SecurityException) {
            if (first) "That file can't be changed by BPM.ai. Pick another place for it." else "BPM.ai may no longer open the sync file. Stop syncing, then pick it again."
        } catch (e: IOException) {
            Log.w("AutoDJ", "sync: $e")
            "The sync file couldn't be reached: ${e.message?.take(150) ?: e.javaClass.simpleName}. It is tried again the next time you open the app."
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // The Drive app reports its own troubles in many ways.
            Log.w("AutoDJ", "sync", e)
            "The sync file couldn't be used (${e.javaClass.simpleName}: ${e.message?.take(150)})."
        }
        val now = System.currentTimeMillis()
        if (problem == null) prefs().edit().putLong("at", now).apply()
        _state.update { it.copy(busy = false, problem = problem, syncedAt = if (problem == null) now else it.syncedAt) }
        return problem
    }

    /** Asks the file's app for something; Drive may take as long as it likes to answer, this doesn't. */
    private suspend fun <T : Any> ask(block: () -> T): T {
        val answer = scope.async(Dispatchers.IO) { runCatching(block) }
        return (withTimeoutOrNull(ANSWER_MS) { answer.await() } ?: throw IOException("Google Drive didn't answer")).getOrThrow()
    }

    private suspend fun read(uri: Uri): ByteArray = ask { (app.contentResolver.openInputStream(uri) ?: throw IOException("it can't be read")).use { it.readBytes() } }

    private suspend fun write(uri: Uri, bytes: ByteArray) = ask {
        var refused: Exception? = null
        // With "t" a shorter file doesn't keep the end of the longer one before it. Not every app knows each of these.
        for (mode in listOf("wt", "rwt", "w")) {
            val out = try {
                app.contentResolver.openOutputStream(uri, mode)
            } catch (e: SecurityException) {
                throw e
            } catch (e: Exception) {
                Log.w("AutoDJ", "sync: $mode: $e")
                refused = refused ?: e
                null
            } ?: continue
            out.use { it.write(bytes) }
            return@ask
        }
        throw IOException(refused?.message ?: "it can't be written")
    }

    /** Whether a file just made has something in it: the listener picked one that was there. */
    private suspend fun hasContent(uri: Uri): Boolean = runCatching {
        ask { app.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { it.moveToFirst() && !it.isNull(0) && it.getLong(0) > 0 } ?: false }
    }.getOrDefault(false)

    private suspend fun exchange(uri: Uri, first: Boolean, new: Boolean) {
        val host = host ?: throw IOException("the app is closed")
        val history = PlayHistory(app)
        val cache = AnalysisCache(app)
        val last = withContext(Dispatchers.IO) {
            lastFile().takeIf { it.exists() }?.let { f -> runCatching { SyncDoc.entriesOf(JSONObject(f.readText())) }.getOrNull() }.orEmpty()
        }
        val file = withContext(Dispatchers.IO) {
            // An empty new file isn't read: Drive has none to give until something was written to it.
            val bytes = if (new && !hasContent(uri)) ByteArray(0) else read(uri)
            try {
                SyncDoc.fromBytes(bytes)
            } catch (e: SyncDoc.Unreadable) {
                // Cut off while it was written. This device still has all it knew, and puts it back.
                if (e.damaged && last.isNotEmpty()) null else throw e
            }
        }
        // Joining a device's file: what that file says goes, and this device only adds what isn't in it.
        val now = if (first && !new && file != null) 0L else System.currentTimeMillis()
        suspend fun merge(here: Map<String, String>) = withContext(Dispatchers.Default) { SyncMerge.merged(file?.entries.orEmpty(), SyncMerge.changed(last, here, now)) }
        var here = SyncedData.read(app, host)
        var merged = merge(here)
        val cleared = SyncedData.clearedAt(merged)
        val (plays, analyses, version) = withContext(Dispatchers.IO) {
            val mine = history.lines()
            val plays = SyncMerge.plays(file?.plays.orEmpty(), mine, cleared)
            history.takeIn(plays.filterKeys { it !in mine }.values.toList(), cleared)

            // The songs' analyses, so another device needn't stream each song again only to know it.
            val theirs = file?.analysis.orEmpty()
            val theirVersion = file?.analysisVersion ?: 0
            if (theirVersion > AnalysisCache.VERSION) return@withContext Triple(plays, theirs, theirVersion)
            val known = if (theirVersion == AnalysisCache.VERSION) theirs else emptyMap()
            val all = LinkedHashMap<String, String>()
            for (song in SyncedData.songsIn(merged).take(MOST_ANALYSES)) {
                val shared = known[song]
                if (shared != null) cache.addSaved(song, shared)
                (shared ?: cache.saved(song))?.let { all[song] = it }
            }
            Triple(plays, all as Map<String, String>, AnalysisCache.VERSION)
        }
        while (true) {
            if (this.host !== host) throw IOException("the app was closed")
            // Something changed on this device meanwhile: again, with that.
            val seen = here
            here = SyncedData.read(app, host)
            if (here == seen) break
            merged = merge(here)
        }
        val news = merged.any { (k, e) -> here[k] != e.value }
        if (news) SyncedData.write(app, host, merged, here)
        withContext(Dispatchers.IO) {
            if (file == null || merged != file.entries || plays.keys != file.plays.keys || analyses.keys != file.analysis.keys || version != file.analysisVersion) {
                val bytes = SyncDoc(merged, plays, analyses, version).toBytes()
                write(uri, bytes)
                if (new) {
                    // Is it really there? Later ones needn't be checked.
                    val kept = runCatching { read(uri) }.getOrElse { throw IOException("it was handed to Google Drive, which hasn't confirmed it yet") }
                    if (!kept.contentEquals(bytes)) throw IOException("Google Drive didn't keep it")
                }
                Log.i("AutoDJ", "sync: wrote ${merged.size} entries, ${plays.size} plays, ${analyses.size} analyses, ${bytes.size / 1024} KB")
            }
            prefs().edit().remove("unwritten").apply()
            // Only now: had writing failed, this device's changes would still count as new.
            val part = File(app.filesDir, "sync-last.part")
            part.writeText(SyncDoc.entriesJson(merged).toString())
            if (!part.renameTo(lastFile())) throw IOException("no room on this device")
            LearnedTaste.refresh(app)
        }
        if (news) _takenIn.value++
        Log.i("AutoDJ", "sync: done" + if (news) ", took in other devices' changes" else "")
    }
}
