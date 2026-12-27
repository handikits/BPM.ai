package com.autodj.dj

import com.autodj.analysis.AudioFeatures
import com.autodj.analysis.Genres
import com.autodj.dj.fx.FxType
import com.autodj.model.TrackInfo
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MixLengthTest {
    private fun track(name: String, bpm: Double, family: String = Genres.POP, bars: Int = 112, intro: Int = 8, voice: IntRange = IntRange.EMPTY) = TrackInfo(
        uri = name, title = name, artist = "", genre = family, genreFamily = family, genreConfidence = 0.9f, genreSource = "tag",
        durationSec = 0.2 + bars * 240.0 / bpm + 1.0, bpm = bpm, downbeatSec = 0.2, phraseOffsetBars = 0,
        barEnergy = FloatArray(bars) { if (it < intro || it >= bars - 16 || it in 64 until 80) 0.4f else 1f },
        introEndBar = intro, outroStartBar = bars - 16, dropBars = intArrayOf(64), loudnessDb = -10.0,
        features = AudioFeatures(0.35, 2000.0, 0.95, 0.2, 1.6, 4.0, 0.2), vocalness = FloatArray(bars) { if (it in voice) 0.9f else 0.1f },
        keyPc = 0, keyMinor = false, keyConfidence = 0f, hookBar = -1, tempoMap = FloatArray(0),
    )

    private fun overlap(t: Transition) = t.handoverSec - t.exitSec
    private fun plan(a: TrackInfo, b: TrackInfo, l: MixLength, r: Recipe? = null, mode: MixMode = MixMode.SMOOTH, seed: Int? = null) =
        TransitionPlanner.plan(a, 0, 10.0, b, forced = r, mode = mode, length = l, random = seed?.let { Random(it) }, fadeMismatch = true)

    @Test
    fun longBlendsLast20To40SecondsAtAnyTempo() {
        for (bpm in listOf(72.0, 90.0, 100.0, 124.0, 140.0, 172.0)) for (mode in MixMode.entries) {
            for (r in listOf(Recipe.BASS_SWAP_BLEND, Recipe.FILTER_FADE, Recipe.PHASER_BLEND, Recipe.ECHO_OUT, Recipe.REVERB_WASH)) {
                val t = plan(track("a", bpm), track("b", bpm + 1), MixLength.LONG, r, mode)
                assertEquals(r, t.recipe)
                assertTrue("$r $bpm $mode: ${overlap(t)}", overlap(t) in 20.0..40.5)
                val s = plan(track("a", bpm), track("b", bpm + 1), MixLength.SHORT, r, mode)
                assertTrue("$r $bpm short: ${overlap(s)}", overlap(s) < overlap(t) * 0.7)
            }
        }
    }

    @Test
    fun effectsBuildLongerInLong() {
        val a = track("a", 124.0)
        fun build(l: MixLength, r: Recipe, fx: FxType, b: Double): Double {
            val t = plan(a, track("b", b), l, r)
            assertEquals(r, t.recipe)
            return t.aPlan.events.filter { it.type == fx }.let { e -> e.maxOf { it.end } - e.minOf { it.start } }
        }
        for ((r, fx) in listOf(Recipe.ECHO_OUT to FxType.ECHO, Recipe.REVERB_WASH to FxType.REVERB, Recipe.GATE_BUILD to FxType.HIGH_PASS)) {
            for (bpm in listOf(125.0, 95.0)) {
                assertTrue("$r $bpm", build(MixLength.LONG, r, fx, bpm) >= 3.9 * build(MixLength.NORMAL, r, fx, bpm))
            }
        }
    }

    @Test
    fun beatsThatDontMatchStayUnder22Seconds() {
        for (bpm in listOf(72.0, 90.0, 124.0, 150.0)) {
            val t = plan(track("a", bpm), track("b", bpm * 1.2), MixLength.LONG)
            assertEquals(Recipe.FADE, t.recipe)
            assertTrue("$bpm: ${overlap(t)}", overlap(t) in 12.0..22.0)
            assertTrue(overlap(t) > 1.4 * overlap(plan(track("a", bpm), track("b", bpm * 1.2), MixLength.NORMAL)))
        }
    }

    /** Every kind of mix, at every length: never two songs near full or two basslines, no jump, and all of it inside the songs. */
    @Test
    fun longMixesAreCleanMixes() {
        for (l in MixLength.entries) for (r in Recipe.entries) for (mode in MixMode.entries) {
            if (r == Recipe.WEAVE || r == Recipe.VOCAL_TEASE || r == Recipe.DOUBLE_START) continue
            val a = track("a", 124.0, voice = 60 until 112)
            val b = track("b", 125.0, voice = if (r == Recipe.VOCAL_SWAP || r == Recipe.ACAPELLA_MASHUP) 8 until 40 else IntRange.EMPTY, intro = 16)
            val t = plan(a, b, l, r, mode)
            val what = "$l ${t.recipe} $mode"
            assertTrue(what, t.startSec >= 10.0 && t.handoverSec <= a.durationSec)
            val ratio = b.beatSec / a.beatSec
            var x = t.exitSec
            while (x < t.handoverSec) {
                val bAt = t.entrySec + (x - t.exitSec) * ratio
                val ga = t.aPlan.gain.at(x)
                val gb = t.bPlan.gain.at(bAt)
                assertTrue("$what both full at ${x - t.exitSec}: $ga $gb", minOf(ga, gb) <= 0.76f)
                assertTrue("$what silent at ${x - t.exitSec}: $ga $gb", maxOf(ga, gb) >= 0.6f)
                if (overlap(t) > 6) assertTrue("$what two basslines at ${x - t.exitSec}", minOf(ga * t.aPlan.bass.at(x), gb * t.bPlan.bass.at(bAt)) < 0.55f)
                x += 0.05
            }
            assertEquals(what, 1f, t.bPlan.gain.at(t.entrySec + (t.handoverSec - t.exitSec) * ratio + 0.02), 0.01f)
        }
    }

    @Test
    fun aSetOnLongOverlapsForLongerAndCutsLess() {
        fun set(l: MixLength, mode: MixMode, family: String): Pair<Double, Double> {
            val history = mutableListOf<Recipe>()
            val all = (0 until 40).map { i ->
                TransitionPlanner.plan(track("a$i", 118.0 + i % 5, family), 0, 10.0, track("b$i", 120.0 + i % 4, family), history.toList(), mode = mode, random = Random(i), length = l, fadeMismatch = true)
                    .also { history += it.recipe }
            }
            return all.map(::overlap).average() to all.count { it.recipe in MixTiming.QUICK } / 40.0
        }
        for (family in listOf(Genres.POP, Genres.HOUSE, Genres.HIPHOP, Genres.LATIN)) for (mode in MixMode.entries) {
            val (s, n, l) = MixLength.entries.map { set(it, mode, family) }
            assertTrue("$family $mode", l.first >= 20 && l.first > 1.3 * n.first && l.second <= n.second)
        }
    }

    @Test
    fun aSkipIsStillQuickAndAFullSongBlendsLong() {
        val a = track("a", 124.0)
        val b = track("b", 124.0)
        val skip = TransitionPlanner.plan(a, 0, 30.0, b, exitAt = 24, length = MixLength.LONG)
        assertEquals(TransitionPlanner.plan(a, 0, 30.0, b, exitAt = 24).handoverSec, skip.handoverSec, 1e-6)
        val full = TransitionPlanner.planFullSong(a, 0, 10.0, b, length = MixLength.LONG)
        assertTrue("${overlap(full)}", overlap(full) > 20 && full.handoverSec > a.barTime(108))
    }
}
