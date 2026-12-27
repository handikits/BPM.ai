package com.autodj.remote

import com.autodj.dj.TopMusic
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SpotifyTasteTest {
    @Test
    fun challengeIsTheOneFromTheStandard() =
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", SpotifyApi.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))

    @Test
    fun signInAsksOnlyToRead() {
        val url = SpotifyApi.signInUrl("abc", "verifier", "st")
        assertTrue("redirect_uri=http%3A%2F%2F127.0.0.1%3A8888%2Fcallback" in url)
        assertTrue("modify" !in url)
    }

    @Test
    fun onlyTheAnswerToThisSignInCounts() {
        assertEquals("c1", SpotifyApi.codeIn("/callback?code=c1&state=st", "st"))
        assertEquals("c1", SpotifyApi.codeIn("http://127.0.0.1:8888/callback?code=c1&state=st", "st"))
        assertThrows(IOException::class.java) { SpotifyApi.codeIn("/callback?code=c1&state=other", "st") }
        assertThrows(IOException::class.java) { SpotifyApi.codeIn("/callback?error=access_denied&state=st", "st") }
        assertThrows(IOException::class.java) { SpotifyApi.codeIn("not an address", "st") }
    }

    @Test
    fun readsBothKindsOfList() {
        val top = JSONObject("""{"items":[{"name":"One","artists":[{"name":"A"},{"name":"B"}]}]}""")
        val recent = JSONObject("""{"items":[{"track":{"name":"Two","artists":[{"name":"C"}]}},{"track":null}]}""")
        assertEquals(listOf("One" to "A, B"), SpotifyApi.songs(top))
        assertEquals("Two" to "C", SpotifyApi.songs(recent).first())
        assertEquals(emptyList<Any>(), SpotifyApi.songs(null))
    }

    @Test
    fun savedAsItWas() {
        val m = TopMusic(listOf("O\"ne" to "A"), listOf("A", "B"), listOf("Two" to "C"))
        assertEquals(m, SpotifyApi.fromJson(SpotifyApi.toJson(m)))
    }
}
