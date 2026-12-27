package com.autodj.dj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnedTasteTest {
    private val day = 24 * 3600_000L
    private val now = 1000 * day
    private var set = 0L

    private fun play(artist: String, title: String, sec: Int = 180, ago: Int = 1, skipped: Boolean = false, picked: Boolean = false, genre: String = "House") =
        Play(now - ago * day, ++set, "u$title", title, artist, genre, null, "x", sec, 240, skipped, picked)

    private fun learn(plays: List<Play> = emptyList(), liked: List<Taste.Song> = emptyList(), hidden: List<Taste.Song> = emptyList(), top: TopMusic? = null) =
        TasteLearner.learn(plays, liked, hidden, null, top, now)

    private fun song(title: String, artist: String) = Taste.Song("yt:12345678901", Taste.matchOf(title, artist), title, artist)

    @Test
    fun skipsCountAgainstAndRequestsFor() {
        val p = learn((1..4).map { play("Dull", "D$it", sec = 20, skipped = true, genre = "Techno") } + (1..4).map { play("Dear", "L$it", picked = true) })
        assertTrue(p.of("New", "Dear", "House") > 0.4)
        assertTrue(p.of("New", "Dull", "Techno") < -0.4)
        assertEquals(0.0, p.of("New", "Nobody"), 1e-9)
        assertTrue("Dear" in p.moreOf && "Dull" in p.lessOf)
    }

    @Test
    fun whatTheDjPickedSaysLessThanALike() {
        val heard = learn(listOf(play("A", "One"))).of("Two", "A")
        val liked = learn(liked = listOf(song("One", "A"))).of("Two", "A")
        assertTrue(heard in 0.0..0.06)
        assertTrue(liked > heard * 4)
    }

    @Test
    fun oldPlaysFade() {
        val lately = learn(listOf(play("A", "One", picked = true))).of("Two", "A")
        val longAgo = learn(listOf(play("A", "One", picked = true, ago = 180))).of("Two", "A")
        assertTrue(longAgo < lately / 4)
    }

    @Test
    fun hidingOneSongIsNoVerdictOnItsArtist() {
        val p = learn(hidden = listOf(song("One", "A")))
        assertTrue(p.of("One", "A") < -0.4)
        assertTrue(p.of("Two", "A") > -0.2)
    }

    @Test
    fun aSetStoppedEarlySaysNothing() = assertEquals(0.0, TasteLearner.weight(play("A", "One", sec = 10)), 0.0)

    @Test
    fun spotifyFillsInFromTheStart() {
        val p = learn(top = TopMusic(songs = listOf("Hit" to "Star, Guest"), artists = listOf("Star", "Second")))
        assertTrue(p.of("Other", "Star") > p.of("Other", "Second"))
        assertEquals(Favourite("Hit", "Star, Guest", null), p.favourites.single())
    }

    @Test
    fun rankingMovesLikedUpAndLeavesHatedOut() {
        val order = TasteLearner.rank((0..9).toList()) { if (it == 7) 0.6 else if (it == 2) -0.8 else 0.0 }
        assertEquals(7, order.first())
        assertFalse(2 in order)
        assertEquals(9, order.size)
    }

    @Test
    fun aDropInTheConnectionNeverUsesUpSongs() {
        assertFalse(Patience.giveUp(streamed = true, online = false, tries = 100, failedInARow = 0))
        assertFalse(Patience.giveUp(streamed = true, online = true, tries = 2, failedInARow = 0))
        assertTrue(Patience.giveUp(streamed = true, online = true, tries = Patience.TRIES, failedInARow = 0))
        assertFalse(Patience.giveUp(streamed = true, online = true, tries = Patience.TRIES, failedInARow = 3))
        assertTrue(Patience.giveUp(streamed = false, online = false, tries = 1, failedInARow = 0))
        assertEquals(listOf(1000L, 2000L, 4000L, 8000L, 16000L, 30000L, 30000L), (0..6).map(Patience::waitMs))
    }
}
