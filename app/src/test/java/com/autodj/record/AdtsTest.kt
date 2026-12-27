package com.autodj.record

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream

class AdtsTest {
    private val frames = listOf(1, 7, 300, 2040, 8184).map { n -> ByteArray(n) { (it * 31 + n).toByte() } }

    private fun file() = ByteArrayOutputStream().apply { frames.forEach { write(Adts.header(it.size)); write(it) } }.toByteArray()

    private fun read(bytes: ByteArray): List<ByteArray> = mutableListOf<ByteArray>().also { out -> assertEquals(Adts.frames(bytes.inputStream()) { out += it }, out.size) }

    @Test
    fun readsBackEveryFrame() {
        val back = read(file())
        assertEquals(frames.size, back.size)
        frames.zip(back).forEach { (a, b) -> assertArrayEquals(a, b) }
    }

    @Test
    fun aRecordingCutShortLosesOnlyItsLastFrame() {
        for (cut in listOf(1, 100, 8184, 8188)) assertEquals("cut by $cut", frames.size - 1, read(file().let { it.copyOf(it.size - cut) }).size)
        assertEquals(0, read(ByteArray(0)).size)
        assertEquals(0, read(ByteArray(50)).size)
    }
}
