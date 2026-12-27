package com.autodj.dj

import com.autodj.analysis.AudioFeatures
import com.autodj.analysis.Genres
import com.autodj.model.TrackInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class PickReasonTest {
    private fun track(bpm: Double, key: Int = 0, sure: Float = 0.9f, family: String = Genres.POP) = TrackInfo(
        uri = "$bpm$key$family", title = "", artist = "", genre = family, genreFamily = family, genreConfidence = 0.9f, genreSource = "tag",
        durationSec = 200.0, bpm = bpm, downbeatSec = 0.2, phraseOffsetBars = 0, barEnergy = FloatArray(80) { 1f }, introEndBar = 8, outroStartBar = 70,
        dropBars = intArrayOf(), loudnessDb = -10.0, features = AudioFeatures(0.35, 2000.0, 0.95, 0.2, 1.6, 4.0, 0.2), vocalness = FloatArray(80),
        keyPc = key, keyMinor = false, keyConfidence = sure, hookBar = -1, tempoMap = FloatArray(0),
    )
    private val a = track(100.0)

    @Test
    fun saysWhatFits() {
        assertEquals("same tempo, same key, Hindi", PickReason.of(a, track(100.5), "Hindi", "Hindi"))
        assertEquals("close tempo, key lifts, Pop & Dance", PickReason.of(a, track(103.0, key = 7)))
        assertEquals("close tempo, keys fit, Pop & Dance", PickReason.of(a, track(97.0, key = 5)))
        assertEquals("tempo in step, Hindi", PickReason.of(a, track(200.0, sure = 0f), null, "Hindi"))
        assertEquals("your pick, shares a lyric, same tempo, same key, Hindi, you like it", PickReason.of(a, track(100.0), "Hindi", "Hindi", chosen = true, sharesLyric = true, liking = 0.5))
    }

    @Test
    fun saysWhatDoesNot() {
        assertEquals("10% faster, keys clash, Hindi to English, Pop & Dance to House", PickReason.of(a, track(110.0, key = 6, family = Genres.HOUSE), "Hindi", "English"))
        assertEquals("10% slower, same key, Pop & Dance", PickReason.of(a, track(90.0)))
    }
}
