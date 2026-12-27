package com.autodj.sync

import com.autodj.sync.SyncDoc.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SyncTest {
    /** A device: what is on it, and what it knew after its last sync. */
    private class Device(var here: Map<String, String>) {
        var last: Map<String, Entry> = emptyMap()

        fun sync(file: SyncDoc?, now: Long): SyncDoc {
            val merged = SyncMerge.merged(file?.entries.orEmpty(), SyncMerge.changed(last, here, now))
            here = merged.filterValues { it.value != null }.mapValues { it.value.value!! }
            last = merged
            return SyncDoc.fromBytes(SyncDoc(merged).toBytes())!!
        }
    }

    @Test
    fun aNewDeviceGetsEverything() {
        val old = Device(mapOf("set/mood" to "sPARTY", "like/a" to "A"))
        val file = old.sync(null, 100)
        // It has a setting of its own by then; the file's counts, and what only it has joins.
        val new = Device(mapOf("set/mood" to "sCHILL", "like/b" to "B"))
        val after = new.sync(file, 0)
        assertEquals(mapOf("set/mood" to "sPARTY", "like/a" to "A", "like/b" to "B"), new.here)
        old.sync(after, 200)
        assertEquals(new.here, old.here)
    }

    @Test
    fun whatIsTakenAwayStaysAway() {
        val a = Device(mapOf("like/x" to "X", "like/y" to "Y"))
        val b = Device(emptyMap())
        var file = b.sync(a.sync(null, 100), 0)
        a.here = a.here - "like/x"
        file = a.sync(file, 200)
        file = b.sync(file, 300)
        assertEquals(mapOf("like/y" to "Y"), b.here)
        // And can come back.
        b.here = b.here + ("like/x" to "X")
        a.sync(b.sync(file, 400), 500)
        assertTrue("like/x" in a.here)
    }

    @Test
    fun theLaterChangeWins() {
        val a = Device(mapOf("set/push" to "f0.04"))
        val b = Device(emptyMap())
        var file = b.sync(a.sync(null, 100), 0)
        a.here = mapOf("set/push" to "f0.02")
        b.here = mapOf("set/push" to "f0.08")
        file = b.sync(file, 200)
        file = a.sync(file, 300)
        b.sync(file, 400)
        assertEquals("f0.02", a.here["set/push"])
        assertEquals(a.here, b.here)
    }

    @Test
    fun aChangeCountsEvenWithTheClockBehind() {
        val a = Device(mapOf("set/mood" to "sPARTY"))
        val file = a.sync(null, 1000)
        a.here = mapOf("set/mood" to "sCHILL")
        assertEquals("sCHILL", a.sync(file, 5).entries.getValue("set/mood").value)
    }

    @Test
    fun aFileWrittenOverByAnotherDeviceLosesNothing() {
        val a = Device(mapOf("like/x" to "X"))
        val b = Device(emptyMap())
        val shared = b.sync(a.sync(null, 100), 0)
        a.here = a.here + ("like/a" to "A")
        b.here = b.here + ("like/b" to "B")
        // Both read the same file, and b's write replaces a's.
        a.sync(shared, 200)
        val written = b.sync(shared, 201)
        val again = a.sync(written, 300)
        b.sync(again, 400)
        assertEquals(setOf("like/x", "like/a", "like/b"), a.here.keys)
        assertEquals(a.here, b.here)
    }

    @Test
    fun playsAddUpAndClearingClearsThem() {
        val mine = mapOf(SyncMerge.playKey(10, "u") to "1", SyncMerge.playKey(30, "u") to "3")
        val theirs = mapOf(SyncMerge.playKey(20, "https://x|y") to "2", SyncMerge.playKey(30, "u") to "3")
        assertEquals(setOf("1", "2", "3"), SyncMerge.plays(theirs, mine, 0).values.toSet())
        assertEquals(setOf("3"), SyncMerge.plays(theirs, mine, 20).values.toSet())
        assertEquals(setOf("2", "3"), SyncMerge.plays(theirs, mine, 0, most = 2).values.toSet())
    }

    @Test
    fun settingsComeBackAsTheyWere() {
        for (v in listOf(true, 7, 1766700000000L, 0.04f, "a\nb", "")) assertEquals(v, SyncMerge.decode(SyncMerge.encode(v)!!))
        assertNull(SyncMerge.encode(setOf("x")))
        assertNull(SyncMerge.decode("ix"))
    }

    @Test
    fun onlyASyncFileIsRead() {
        val doc = SyncDoc(mapOf("a" to Entry(5, "v"), "b" to Entry(6, null)), mapOf("1|u" to "{}"), mapOf("u" to "{}"), 9)
        val back = SyncDoc.fromBytes(doc.toBytes())!!
        assertEquals(doc.entries, back.entries)
        assertEquals(doc.plays, back.plays)
        assertEquals(doc.analysis, back.analysis)
        assertEquals(9, back.analysisVersion)
        assertNull(SyncDoc.fromBytes(ByteArray(0)))
        fun problem(bytes: ByteArray): SyncDoc.Unreadable {
            try {
                SyncDoc.fromBytes(bytes)
            } catch (e: SyncDoc.Unreadable) {
                return e
            }
            fail("was read")
            throw AssertionError()
        }
        assertFalse(problem("hello".toByteArray()).damaged)
        assertTrue(problem(doc.toBytes().let { it.copyOf(it.size / 2) }).damaged)
    }

    @Test
    fun playlistsAreMadeOfTheirSongs() {
        val track = """{"title":"T","artist":"A","streamUrl":"https://y/1","providerId":"youtube","providerTrackId":"1","storable":false}"""
        val entries = mapOf(
            "list/L" to Entry(1, """{"provider":"youtube","id":"p","name":"Mine","origin":""}"""),
            "track/L\nhttps://y/1" to Entry(1, track),
            "track/L\nfile:///secret" to Entry(1, track.replace("https://y/1", "file:///secret")),
            "track/L\nhttps://y/2" to Entry(1, null),
            "list/gone" to Entry(1, null),
            "track/gone\nhttps://y/1" to Entry(1, track),
        )
        val list = SyncedData.playlists(entries).single()
        assertEquals("Mine", list.name)
        assertNull(list.origin)
        assertEquals(listOf("https://y/1"), list.tracks.map { it.streamUrl })
    }
}
