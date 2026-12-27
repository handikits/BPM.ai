package com.autodj.dj

import com.autodj.analysis.AudioFeatures
import com.autodj.analysis.Genres
import com.autodj.model.TrackInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MoodTest {
    private fun track(
        name: String, bpm: Double, db: Double, minor: Boolean = false, singing: Float = 0.5f, onsets: Double = 4.0, bright: Double = 2000.0, bars: Int = 112, family: String = Genres.POP,
    ) = TrackInfo(
        uri = "uri:$name", title = name, artist = "artist $name", genre = family, genreFamily = family,
        genreConfidence = 0.9f, genreSource = "tag",
        durationSec = 0.2 + bars * 240.0 / bpm, bpm = bpm, downbeatSec = 0.2, phraseOffsetBars = 0,
        barEnergy = FloatArray(bars) { 1f }, introEndBar = 16, outroStartBar = bars - 16, dropBars = intArrayOf(),
        loudnessDb = db, features = AudioFeatures(0.35, bright, 0.9, 0.2, 1.0, onsets, 0.2), vocalness = FloatArray(bars) { singing },
        keyPc = 0, keyMinor = minor, keyConfidence = 0.6f, hookBar = -1, tempoMap = FloatArray(0),
    )

    /** Every kind of song at tempos close enough to mix. */
    private val mixed = Random(4).let { r ->
        List(80) { i -> track("song $i", r.nextDouble(98.0, 122.0), r.nextDouble(-20.0, -6.0), r.nextBoolean(), r.nextFloat(), r.nextDouble(1.0, 7.0), r.nextDouble(900.0, 3500.0)) }
    }

    @Test
    fun aTempoRangeIsStrictExceptAtItsOpenEnds() {
        val slow = TempoRange(max = 95)
        assertTrue(slow.has(48.0) && slow.has(95.4))
        assertFalse(slow.has(96.0))
        val middle = TempoRange(100, 120)
        assertTrue(middle.has(99.6) && middle.has(120.0))
        assertFalse(middle.has(99.0) || middle.has(125.0))
        assertTrue(TempoRange.ANY.isAny && TempoRange.ANY.has(20.0) && TempoRange.ANY.has(250.0))
        assertEquals("100–120 BPM", middle.label)
        assertEquals("Up to 95 BPM", slow.label)
    }

    @Test
    fun eachMoodPrefersTheSongsThatSoundLikeIt() {
        val ballad = track("ballad", 78.0, -16.0, singing = 0.8f, onsets = 1.5, bright = 1300.0)
        val anthem = track("anthem", 130.0, -7.0, singing = 0.3f, onsets = 6.5, bright = 3000.0)
        val beat = track("beat", 90.0, -14.0, singing = 0.02f, onsets = 2.5, bright = 1500.0)
        val gloomy = track("gloomy", 100.0, -12.0, minor = true, bright = 1200.0)
        for (m in listOf(SetEnergy.CHILL, SetEnergy.ROMANTIC)) assertTrue(m.name, m.mismatch(ballad) < m.mismatch(anthem))
        assertTrue(SetEnergy.WORKOUT.mismatch(anthem) < SetEnergy.WORKOUT.mismatch(ballad))
        assertTrue(SetEnergy.FOCUS.mismatch(beat) < SetEnergy.FOCUS.mismatch(ballad))
        assertTrue(SetEnergy.MOODY.mismatch(gloomy) < SetEnergy.MOODY.mismatch(anthem))
        assertTrue(SetEnergy.HAPPY.mismatch(anthem) < SetEnergy.HAPPY.mismatch(gloomy))
        assertTrue(SetEnergy.entries.all { m -> mixed.all { m.mismatch(it) in 0.0..1.0 } })
        assertEquals(0.0, SetEnergy.PLANNED.mismatch(anthem), 0.0)
    }

    @Test
    fun aBuiltSetKeepsToItsMood() {
        val songs = mixed.map { SetBuilder.Song(it) }
        val shape = SetShape(mixed)
        fun energy(set: List<TrackInfo>) = set.map { shape.energyOf(it) }.average()
        val party = SetBuilder(songs).build(12, random = Random(1))
        for (m in listOf(SetEnergy.CHILL, SetEnergy.FOCUS, SetEnergy.ROMANTIC, SetEnergy.WORKOUT, SetEnergy.MOODY)) {
            val set = SetBuilder(songs, m).build(12, random = Random(1))
            assertEquals(12, set.size)
            assertTrue("${m.label}: ${set.map(m::mismatch).average()} against ${party.map(m::mismatch).average()}", set.map(m::mismatch).average() < party.map(m::mismatch).average())
        }
        val chill = SetBuilder(songs, SetEnergy.CHILL).build(12, random = Random(1))
        val workout = SetBuilder(songs, SetEnergy.WORKOUT).build(12, random = Random(1))
        assertTrue("chill ${energy(chill)}, workout ${energy(workout)}", energy(chill) < 0.4 && energy(workout) > 0.6)
        // And it never peaks: the calm set's loudest song is no party song.
        assertTrue(chill.maxOf { shape.energyOf(it) } < 0.75)
    }

    @Test
    fun aLiveSetPicksForItsMood() {
        val shape = SetShape(mixed)
        fun set(m: SetEnergy): List<TrackInfo> {
            val left = mixed.toMutableList()
            val out = mutableListOf(SetPlanner.opener(left, Random(2), shape, m).also { left -= it })
            while (out.size < 12) {
                val next = SetPlanner.pickNext(out.last(), left, shape = shape, progress = out.size / 12.0, energy = m)
                assertNotNull(next)
                left -= next!!
                out += next
            }
            return out
        }
        val chill = set(SetEnergy.CHILL)
        val workout = set(SetEnergy.WORKOUT)
        assertTrue(chill.map { shape.energyOf(it) }.average() < workout.map { shape.energyOf(it) }.average() - 0.3)
    }

    @Test
    fun songsWhoseBeatsCantMatchJustFade() {
        val a = track("a", 124.0, -10.0)
        val far = track("far", 98.0, -10.0)
        val near = track("near", 126.0, -10.0)
        assertFalse(TransitionPlanner.beatsMatch(a, far))
        val t = TransitionPlanner.plan(a, 0, 10.0, far, fadeMismatch = true)
        assertEquals(Recipe.FADE, t.recipe)
        assertTrue(t.aPlan.events.isEmpty() && t.bPlan.events.isEmpty())
        assertFalse("the DJ never fades plainly by itself", TransitionPlanner.plan(a, 0, 10.0, far).recipe == Recipe.FADE)
        assertFalse("matching beats are still mixed", TransitionPlanner.plan(a, 0, 10.0, near, fadeMismatch = true).recipe == Recipe.FADE)
        // Skipped, or played to its end, it still fades.
        assertEquals(Recipe.FADE, TransitionPlanner.planFullSong(a, 0, 10.0, far, fadeMismatch = true).recipe)
        assertEquals(Recipe.FADE, TransitionPlanner.plan(a, 0, 10.0, far, exitAt = 24, fadeMismatch = true).recipe)
    }

    @Test
    fun onlyMixesTheSongsHaveRoomForAreOffered() {
        val a = track("a", 124.0, -10.0)
        fun offered(b: TrackInfo) = Recipe.entries.filter { r -> TransitionPlanner.asAsked(r, a, 0, b) { TransitionPlanner.plan(a, 0, 10.0, b, forced = it) } != null }
        val same = offered(track("b", 124.0, -10.0))
        assertTrue("$same", Recipe.BASS_SWAP_BLEND in same && Recipe.FADE in same && Recipe.HARD_CUT in same)
        val far = offered(track("c", 98.0, -10.0))
        assertTrue("$far", Recipe.BASS_SWAP_BLEND !in far && Recipe.LOOP_RAMP in far && Recipe.FADE in far)
        assertTrue(Recipe.DOUBLE_START !in same && Recipe.WORD_PLAY !in same && Recipe.VOCAL_TEASE !in same)
    }

    @Test
    fun theTempoPushGoesAsFarAsAsked() {
        val t = track("a", 124.0, -10.0)
        fun top(p: Performance) = (0..t.durationSec.toInt()).maxOf { p.speed.at(it.toDouble()) }.toDouble()
        assertEquals(1.0, top(Performer.plan(t, 0, 1.0, 124.0, pushBy = 0.0)), 1e-3)
        assertEquals(1.07, top(Performer.plan(t, 0, 1.0, 124.0, pushBy = 0.07)), 1e-3)
        // Changed while it plays, from the DJ's own 4%.
        val p = Performer.plan(t, 0, 1.0, 124.0).push!!
        assertEquals(1.0, p.scale(p.startSec, 0.08), 1e-9)
        assertEquals(1.08, 1.04 * p.scale(p.endSec + 5, 0.08), 1e-3)
        assertEquals(1.0, 1.04 * p.scale(p.endSec, 0.0), 1e-3)
    }

    @Test
    fun aMixAroundASongKeepsToItsKind() {
        val seed = track("seed", 90.0, -14.0, onsets = 2.0, bright = 1300.0)
        assertTrue(Alike.belongs(seed, track("close", 94.0, -13.0, onsets = 2.4, bright = 1400.0)))
        assertFalse(Alike.belongs(seed, track("other", 128.0, -6.0, onsets = 7.0, bright = 3400.0, family = Genres.TECHNO)))
        assertTrue(Alike.distance(seed, seed) == 0.0)
    }

    @Test
    fun spokenWordsFindTheSong() {
        assertTrue(SetKeeper.matches("levels by avicii", "Levels (Radio Edit)", "Avicii"))
        assertFalse(SetKeeper.matches("levels by tiesto", "Levels", "Avicii"))
        assertFalse(SetKeeper.matches(" ", "Levels", "Avicii"))
    }
}
