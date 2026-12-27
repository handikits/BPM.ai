package com.autodj.record

import java.io.EOFException
import java.io.InputStream

/**
 * AAC as it is recorded: each frame behind a 7-byte ADTS header. Unlike an .m4a, which is unreadable
 * until it is finished, such a file is whole up to its last frame whenever the app is stopped.
 */
internal object Adts {
    const val HEADER = 7
    const val RATE = 44_100
    const val SAMPLES_PER_FRAME = 1024

    /** What an .m4a needs to know of the sound: AAC-LC, 44.1 kHz, stereo. */
    val CONFIG = byteArrayOf(0x12, 0x10)

    /** The header of a frame of [payload] bytes. */
    fun header(payload: Int): ByteArray {
        val length = payload + HEADER
        return byteArrayOf(
            0xFF.toByte(), 0xF1.toByte(),
            ((1 shl 6) or (4 shl 2)).toByte(),
            ((2 shl 6) or (length shr 11)).toByte(),
            (length shr 3 and 0xFF).toByte(),
            ((length and 7 shl 5) or 0x1F).toByte(),
            0xFC.toByte(),
        )
    }

    /** Hands over each whole frame of [input] in turn; a last one cut short is left out. Returns how many there were. */
    fun frames(input: InputStream, onFrame: (ByteArray) -> Unit): Int {
        var count = 0
        val head = ByteArray(HEADER)
        while (true) {
            if (!fill(input, head)) return count
            if (head[0] != 0xFF.toByte() || head[1].toInt() and 0xF0 != 0xF0) return count
            val length = (head[3].toInt() and 3 shl 11) or (head[4].toInt() and 0xFF shl 3) or (head[5].toInt() and 0xFF shr 5)
            if (length <= HEADER) return count
            val frame = ByteArray(length - HEADER)
            if (!fill(input, frame)) return count
            onFrame(frame)
            count++
        }
    }

    private fun fill(input: InputStream, into: ByteArray): Boolean {
        var at = 0
        while (at < into.size) {
            val n = try { input.read(into, at, into.size - at) } catch (_: EOFException) { -1 }
            if (n < 0) return false
            at += n
        }
        return true
    }
}
