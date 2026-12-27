package com.autodj.ui

import com.autodj.analysis.Genres
import com.autodj.dj.SetLength
import com.autodj.dj.TempoRange
import org.junit.Assert.assertEquals
import org.junit.Test

class SongsToCheckTest {
    private fun ask(size: SongsToCheck?, tempo: TempoRange = TempoRange.ANY) = SetAsk(listOf(Genres.POP), SetLength.ONE_HOUR, tempo = tempo, size = size)
    private val narrow = TempoRange(120, 130)

    @Test
    fun lowNeverGoesOver() {
        assertEquals(20, ask(SongsToCheck.LOW).checks)
        assertEquals(20, ask(SongsToCheck.LOW).mostChecks)
        assertEquals(20, ask(SongsToCheck.LOW, narrow).mostChecks)
    }

    @Test
    fun normalIsWhatAnHourTakesWithoutASize() {
        for (tempo in listOf(TempoRange.ANY, narrow)) {
            assertEquals(ask(null, tempo).checks, ask(SongsToCheck.NORMAL, tempo).checks)
            assertEquals(ask(null, tempo).mostChecks, ask(SongsToCheck.NORMAL, tempo).mostChecks)
        }
        assertEquals(90, ask(SongsToCheck.NORMAL).mostChecks)
        assertEquals(135, ask(SongsToCheck.HIGH).mostChecks)
    }

    @Test
    fun mobileDataMeansLowUnlessSwitchedOff() {
        assertEquals(SongsToCheck.LOW, SongsToCheck.choose(SongsToCheck.HIGH, lowOnMobile = true, mobile = true))
        assertEquals(SongsToCheck.HIGH, SongsToCheck.choose(SongsToCheck.HIGH, lowOnMobile = false, mobile = true))
        assertEquals(SongsToCheck.NORMAL, SongsToCheck.choose(SongsToCheck.NORMAL, lowOnMobile = true, mobile = false))
    }
}
