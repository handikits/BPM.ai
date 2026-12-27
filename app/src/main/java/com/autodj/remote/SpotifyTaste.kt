package com.autodj.remote

import android.content.Context
import android.util.Base64
import android.util.Log
import com.autodj.dj.TopMusic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Reads what the listener plays most on Spotify, so the DJ knows their taste from the first set.
 *
 * Works the way github.com/pro-vi/spotify-cli does: the listener registers a free app of their own at
 * Spotify and signs in on Spotify's page (PKCE, so there is no secret), which hands the answer to an
 * address on this phone. The same client id works for both. Only reading what they listen to is asked for.
 */
object SpotifyTaste {
    sealed interface State {
        data class Out(val hasClient: Boolean, val note: String? = null) : State

        /** Waiting for the listener to agree at [url]. */
        data class Asking(val url: String) : State
        data object Reading : State
        data class In(val songs: Int, val artists: Int, val problem: String? = null) : State
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: Context
    private lateinit var store: SecretStore
    private var job: Job? = null
    @Volatile private var server: ServerSocket? = null

    /** What this sign-in was started with: the answer must carry the same [expect]. */
    private class Ask(val verifier: String, val expect: String)
    private var ask: Ask? = null

    private val _state = MutableStateFlow<State>(State.Out(false))
    val state: StateFlow<State> = _state

    /** Called with new music read or forgotten, off the main thread. */
    var onChange: () -> Unit = {}

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        store = SecretStore(app, "spotify_account")
        scope.launch {
            if (store.get(REFRESH) == null) return@launch out()
            shown(saved(app) ?: TopMusic())
            // What they play changes slowly: once a week is enough.
            if (System.currentTimeMillis() - prefs(app).getLong("at", 0) > WEEK_MS) refresh()
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences("spotify_taste", 0)

    /** What was last read, or null. */
    fun saved(context: Context): TopMusic? = prefs(context).getString("top", null)?.let { runCatching { SpotifyApi.fromJson(it) }.getOrNull() }

    fun useClient(id: String) = work {
        store.put(CLIENT, id.trim())
        startSignIn()
    }

    fun signIn() = work { startSignIn() }
    fun cancel() = work { out() }
    fun refresh() = work { read() }

    fun signOut() = work {
        store.put(REFRESH, null)
        prefs(app).edit().clear().apply()
        out()
        onChange()
    }

    /** The address Spotify's page ended on, pasted by hand when the browser couldn't reach this app. */
    fun pasted(address: String) {
        val a = ask ?: return
        work { finish(a, address.trim()) }
    }

    /** One thing at a time; a new one ends the last. */
    private fun work(block: suspend CoroutineScope.() -> Unit) {
        val last = job
        last?.cancel()
        runCatching { server?.close() }
        job = scope.launch {
            last?.join()
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                Log.w("AutoDJ", "Spotify: ${e.javaClass.simpleName}")
                val why = e.message ?: "Spotify couldn't be reached"
                if (store.get(REFRESH) != null) shown(saved(app) ?: TopMusic(), why) else out(why)
            }
        }
    }

    private fun out(note: String? = null) {
        _state.value = State.Out(!store.get(CLIENT).isNullOrBlank(), note)
    }

    private fun shown(m: TopMusic, problem: String? = null) {
        _state.value = State.In(m.songs.size, m.artists.size, problem)
    }

    private suspend fun CoroutineScope.startSignIn() {
        val client = store.get(CLIENT) ?: return out()
        val a = Ask(random(64), random(16)).also { ask = it }
        val answer = ServerSocket(PORT, 4, InetAddress.getByName("127.0.0.1")).use { s ->
            server = s
            s.soTimeout = 1000
            _state.value = State.Asking(SpotifyApi.signInUrl(client, a.verifier, a.expect))
            var got: String? = null
            val until = System.currentTimeMillis() + ASK_MS
            while (got == null) {
                ensureActive()
                if (System.currentTimeMillis() > until) throw IOException("Nothing came back from Spotify. Try again.")
                val conn = try {
                    s.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                }
                // A browser also opens connections it then doesn't use, and asks for the page's icon.
                runCatching {
                    conn.use { c ->
                        c.soTimeout = 3000
                        val path = c.getInputStream().bufferedReader().readLine().orEmpty().split(' ').getOrNull(1).orEmpty()
                        val ours = path.startsWith("/callback?")
                        val page = "<meta name=viewport content='width=device-width'><body style='font:20px sans-serif;padding:2em'>" +
                            if (ours) "Done. Go back to BPM.ai." else "Nothing here."
                        c.getOutputStream().write("HTTP/1.1 ${if (ours) "200 OK" else "404 Not Found"}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${page.toByteArray().size}\r\nConnection: close\r\n\r\n$page".toByteArray())
                        if (ours) got = path
                    }
                }
            }
            got!!
        }
        finish(a, answer)
    }

    private fun finish(a: Ask, address: String) {
        val code = SpotifyApi.codeIn(address, a.expect)
        _state.value = State.Reading
        val (status, text) = post(mapOf(
            "grant_type" to "authorization_code", "code" to code, "redirect_uri" to SpotifyApi.REDIRECT,
            "client_id" to store.get(CLIENT).orEmpty(), "code_verifier" to a.verifier,
        ))
        if (status != 200) throw IOException(SpotifyApi.problem(status, text))
        val tokens = JSONObject(text)
        store.put(REFRESH, tokens.getString("refresh_token"))
        ask = null
        read(tokens.getString("access_token"))
    }

    private fun token(): String {
        val (status, text) = post(mapOf("grant_type" to "refresh_token", "refresh_token" to (store.get(REFRESH) ?: throw IOException("Sign in to Spotify again")), "client_id" to store.get(CLIENT).orEmpty()))
        if (status == 400) {
            store.put(REFRESH, null)
            throw IOException("Spotify ended the sign-in. Sign in again.")
        }
        if (status != 200) throw IOException(SpotifyApi.problem(status, text))
        val o = JSONObject(text)
        // With PKCE each refresh token works once and brings the next.
        o.optString("refresh_token").ifBlank { null }?.let { store.put(REFRESH, it) }
        return o.getString("access_token")
    }

    /** Reads what Spotify will give; it opens and closes parts of this to small apps now and then, so one refusal doesn't spoil the rest. */
    private fun read(access: String = token()) {
        _state.value = State.Reading
        var refused: String? = null
        fun ask(what: String): JSONObject? {
            val (status, text) = call(SpotifyApi.BASE + what) { setRequestProperty("Authorization", "Bearer $access") }
            if (status == 200) return JSONObject(text)
            refused = SpotifyApi.problem(status, text)
            return null
        }
        // Lately first, then the last half year.
        val songs = listOf("short_term", "medium_term").flatMap { SpotifyApi.songs(ask("top/tracks?limit=50&time_range=$it")) }.distinct()
        val artists = listOf("short_term", "medium_term").flatMap { SpotifyApi.artists(ask("top/artists?limit=50&time_range=$it")) }.distinct()
        val recent = SpotifyApi.songs(ask("player/recently-played?limit=50")).distinct()
        val top = TopMusic(songs, artists, recent)
        if (top.isEmpty) throw IOException(refused ?: "Spotify has nothing on what you listen to yet")
        prefs(app).edit().putString("top", SpotifyApi.toJson(top)).putLong("at", System.currentTimeMillis()).apply()
        shown(top)
        onChange()
    }

    private fun random(bytes: Int) = Base64.encodeToString(ByteArray(bytes).also { SecureRandom().nextBytes(it) }, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    private fun post(fields: Map<String, String>) = call("https://accounts.spotify.com/api/token") {
        requestMethod = "POST"
        doOutput = true
        setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        outputStream.use { it.write(SpotifyApi.form(fields).toByteArray()) }
    }

    private fun call(url: String, prepare: HttpURLConnection.() -> Unit): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        try {
            conn.prepare()
            val code = conn.responseCode
            return code to (if (code < 400) conn.inputStream else conn.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
        } finally {
            conn.disconnect()
        }
    }

    private const val PORT = 8888
    private const val CLIENT = "client_id"
    private const val REFRESH = "refresh_token"
    private const val WEEK_MS = 7 * 24 * 3600_000L
    private const val ASK_MS = 15 * 60_000L
}

/** What is said to and by Spotify. No network. */
internal object SpotifyApi {
    const val BASE = "https://api.spotify.com/v1/me/"
    const val REDIRECT = "http://127.0.0.1:8888/callback"
    private const val SCOPES = "user-top-read user-read-recently-played"

    fun challenge(verifier: String): String =
        java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))

    fun signInUrl(client: String, verifier: String, state: String) = "https://accounts.spotify.com/authorize?" + form(mapOf(
        "client_id" to client, "response_type" to "code", "redirect_uri" to REDIRECT, "scope" to SCOPES, "state" to state,
        "code_challenge_method" to "S256", "code_challenge" to challenge(verifier),
    ))

    fun form(fields: Map<String, String>) = fields.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }

    /** The code in the address the sign-in ended on; throws when it's a refusal, or the answer to some other sign-in. */
    fun codeIn(address: String, expect: String): String {
        val q = runCatching { URI(address).rawQuery }.getOrNull()?.let(PlaylistUrlValidator::queryParams).orEmpty()
        if (q["state"] != expect) throw IOException("That isn't the answer to this sign-in. Try again.")
        return q["code"] ?: throw IOException(if (q["error"] == "access_denied") "Spotify access wasn't allowed" else "Spotify said: ${q["error"]}")
    }

    /** Titles and artists of an answer's songs, whether listed plainly or each inside a "track". */
    fun songs(answer: JSONObject?): List<Pair<String, String>> = items(answer).mapNotNull { o ->
        val t = o.optJSONObject("track") ?: o
        val by = t.optJSONArray("artists")
        val artists = if (by == null) "" else (0 until by.length()).mapNotNull { by.optJSONObject(it)?.optString("name") }.joinToString(", ")
        t.optString("name").ifBlank { null }?.let { it to artists }
    }

    fun artists(answer: JSONObject?): List<String> = items(answer).map { it.optString("name") }.filter { it.isNotBlank() }

    private fun items(answer: JSONObject?): List<JSONObject> {
        val a = answer?.optJSONArray("items") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }

    fun problem(status: Int, text: String): String {
        val o = runCatching { JSONObject(text) }.getOrNull()
        val said = o?.optJSONObject("error")?.optString("message")?.ifBlank { null } ?: o?.optString("error_description")?.ifBlank { null }
        return when (status) {
            401 -> "Spotify wants you to sign in again"
            403 -> "Spotify refused${said?.let { ": $it" } ?: ""}. Your app at Spotify needs a Premium account, with you added as a user."
            429 -> "Spotify is busy. Try again later."
            else -> "Spotify said: ${said ?: "error $status"}"
        }
    }

    fun toJson(m: TopMusic): String {
        fun pairs(l: List<Pair<String, String>>) = JSONArray(l.map { JSONArray(listOf(it.first, it.second)) })
        return JSONObject().put("songs", pairs(m.songs)).put("artists", JSONArray(m.artists)).put("recent", pairs(m.recent)).toString()
    }

    fun fromJson(s: String): TopMusic {
        val o = JSONObject(s)
        fun pairs(k: String) = o.getJSONArray(k).let { a -> (0 until a.length()).map { a.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } } }
        return TopMusic(pairs("songs"), o.getJSONArray("artists").let { a -> (0 until a.length()).map(a::getString) }, pairs("recent"))
    }
}
