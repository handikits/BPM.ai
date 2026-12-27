package com.autodj.dj

import com.autodj.dj.SetOrder.moved
import com.autodj.analysis.AudioFeatures
import com.autodj.model.TrackInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class SetOrderTest {
    private fun song(name: String, bpm: Double = 124.0) = TrackInfo(
        uri = name, title = name, artist = "", genre = "House", genreFamily = "House", genreConfidence = 0.9f, genreSource = "tag",
        durationSec = 200.0, bpm = bpm, downbeatSec = 0.0, phraseOffsetBars = 0, barEnergy = FloatArray(8), introEndBar = 1, outroStartBar = 7,
        dropBars = intArrayOf(), loudnessDb = -10.0, features = AudioFeatures(0.35, 2000.0, 0.95, 0.2, 1.6, 4.0, 0.2), vocalness = FloatArray(8),
        keyPc = 0, keyMinor = false, keyConfidence = 0f, hookBar = -1, tempoMap = FloatArray(0),
    )

    private val a = song("a")
    private val b = song("b")
    private val c = song("c")
    private val d = song("d")
    private fun List<TrackInfo>.names() = joinToString("") { it.uri }

    @Test
    fun movesASong() {
        assertEquals("cabd", listOf(a, b, c, d).moved("c", 0).names())
        assertEquals("bcda", listOf(a, b, c, d).moved("a", 9).names())
        assertEquals("abcd", listOf(a, b, c, d).moved("x", 1).names())
    }

    @Test
    fun theSongBeingMixedInStaysFirst() {
        assertEquals("bca", SetOrder.arranged(listOf(c, a, b), listOf(a, b, c), emptySet(), b).names())
        assertEquals("cab", SetOrder.arranged(listOf(c, a, b), listOf(a, b, c), emptySet(), null).names())
    }

    @Test
    fun songsPlayedSinceTheOrderWasMadeStayOut() {
        assertEquals("cb", SetOrder.arranged(listOf(a, c, b, c), listOf(b, c), setOf("a"), null).names())
        // One heard already but asked for again is waiting to play.
        assertEquals("ab", SetOrder.arranged(listOf(a, b), listOf(a, b), setOf("a"), null).names())
        // A song brought back by Undo, and the set's own copy of one it has.
        val copy = song("b")
        val order = SetOrder.arranged(listOf(d, copy), listOf(b), emptySet(), null)
        assertEquals("db", order.names())
        assertSame(b, order[1])
    }

    @Test
    fun aResetFollowsTheSongPlaying() {
        val x = song("x", 170.0).copyAs("DnB")
        val y = song("y", 171.0).copyAs("DnB")
        val z = song("z", 173.0).copyAs("DnB")
        val asGiven = { _: TrackInfo, songs: List<TrackInfo> -> songs }
        // The seed itself stays out, and so do the others once enough are like it.
        assertEquals("yz", SetOrder.around(x, listOf(a, z, x, b, y), 5, 2, asGiven).names())
        assertEquals("y", SetOrder.around(x, listOf(a, z, x, b, y), 1, 1, asGiven).names())
        // Too few: the others follow, so there is still a set.
        assertEquals("yzab", SetOrder.around(x, listOf(a, z, x, b, y), 5, 4, asGiven).names())
        assertEquals("ab", SetOrder.around(x, listOf(a, b), 5, 4, asGiven).names())
    }

    @Test
    fun anAddedSongTurnsTheSetTowardsItsKind() {
        // At 170 or so, x, y and z go together; a to d, at 124, don't go with them.
        val x = song("x", 170.0).copyAs("DnB")
        val y = song("y", 171.0).copyAs("DnB")
        val z = song("z", 172.0).copyAs("DnB")
        val asGiven = { _: TrackInfo, songs: List<TrackInfo> -> songs }
        assertEquals("axyzbc", SetOrder.towards(listOf(a, b, y, c, x), listOf(x), listOf(z), asGiven).names())
        // The first is the added one itself; one added before keeps its place ahead of it.
        assertEquals("xyb", SetOrder.towards(listOf(x, b), listOf(x), listOf(y), asGiven).names())
        assertEquals("abxy", SetOrder.towards(listOf(a, b, x), listOf(b, x), listOf(y), asGiven).names())
        // One found later goes with the others of its kind.
        assertEquals("axyzb", SetOrder.placed(listOf(a, x, y, b), z, listOf(x)).names())
        assertEquals("azb", SetOrder.placed(listOf(a, b), z, listOf(x)).names())
    }

    /** This song in a genre and with a sound of its own. */
    private fun TrackInfo.copyAs(family: String) = TrackInfo(
        uri, title, artist, family, family, genreConfidence, genreSource, durationSec, bpm, downbeatSec, phraseOffsetBars, barEnergy, introEndBar, outroStartBar,
        dropBars, loudnessDb, AudioFeatures(0.9, 6000.0, 0.2, 0.9, 6.0, 12.0, 0.9), vocalness, keyPc, keyMinor, keyConfidence, hookBar, tempoMap,
    )

    @Test
    fun songsThatJoinFollowTheListenersOrder() {
        assertEquals("cbd", SetOrder.joined(listOf(c, b), listOf(a, b, c, d), setOf("a"), emptySet()).names())
        assertEquals("cb", SetOrder.joined(listOf(c, b), listOf(a, b, c, d), setOf("a"), setOf("d")).names())
    }
}
