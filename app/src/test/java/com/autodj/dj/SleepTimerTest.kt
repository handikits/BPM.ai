package com.autodj.dj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerTest {
    private val timer = SleepTimer()

    @Test
    fun fadesThenPausesOnce() {
        timer.inMinutes(15, 1000)
        val end = 1000 + 15 * 60_000L
        assertEquals(1f, timer.step(end - 31_000, 5.0, mixing = true))
        val levels = (300 downTo 2).map { timer.step(end - it * 100L, null, false)!! }
        assertEquals(levels.sortedDescending(), levels.toList())
        assertTrue(levels.last() < 0.01f)
        assertNull(timer.step(end, null, false))
        // Over: the music comes back at full volume.
        assertNull(timer.state.value)
        assertEquals(1f, timer.step(end + 15, null, false))
    }

    @Test
    fun moreTimeOrOffBringsTheVolumeBack() {
        timer.inMinutes(1, 0)
        timer.step(45_000, null, false)
        assertTrue(timer.step(50_000, null, false)!! < 0.5f)
        timer.set(SleepTimer.Sleep(360_000))
        assertEquals(1f, timer.step(50_015, null, false))
        timer.set(null)
        assertEquals(1f, timer.step(400_000, null, false))
    }

    @Test
    fun afterThisSongStopsBeforeTheMix() {
        timer.set(SleepTimer.Sleep(null))
        assertEquals(1f, timer.step(0, 60.0, false))
        assertTrue(timer.step(0, 6.0, false)!! == 1f) // picked late: a shorter fade, from full
        assertTrue(timer.step(0, 3.0, false)!! < 0.3f)
        assertNull(timer.step(0, 0.05, false))
    }

    @Test
    fun afterThisSongWhileMixingIsTheNextOne() {
        timer.set(SleepTimer.Sleep(null))
        assertEquals(1f, timer.step(0, -2.0, mixing = true))
        assertNotNull(timer.state.value)
        timer.step(0, 11.0, false)
        // The fade had begun and the mix came sooner than thought (a skip): paused all the same.
        assertNull(timer.step(0, -0.2, mixing = true))
    }

    @Test
    fun ranOutWhilePausedDoesNothing() {
        timer.inMinutes(1, 0)
        timer.expire(59_000)
        assertNotNull(timer.state.value)
        timer.expire(60_000)
        assertNull(timer.state.value)
    }

    @Test
    fun minutesCountDown() {
        assertEquals(30, SleepTimer.minutesLeft(30 * 60_000L, 0))
        assertEquals(1, SleepTimer.minutesLeft(60_000, 59_000))
        assertEquals(0, SleepTimer.minutesLeft(60_000, 61_000))
    }
}
