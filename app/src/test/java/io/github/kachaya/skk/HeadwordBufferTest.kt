package io.github.kachaya.skk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadwordBufferTest {

    @Test
    fun testInsertAndCursor() {
        val buffer = HeadwordBuffer()
        buffer.insert("kana")
        assertEquals("kana", buffer.text.toString())
        assertEquals(4, buffer.cursor)

        // Move cursor back 2 positions (between 'a' and 'n')
        buffer.cursor = 2
        buffer.insert("X")
        assertEquals("kaXna", buffer.text.toString())
        assertEquals(3, buffer.cursor)
    }

    @Test
    fun testDeleteChar() {
        val buffer = HeadwordBuffer()
        buffer.insert("nihongo")
        buffer.cursor = 2 // after "ni"

        assertTrue(buffer.deleteCharBeforeCursor())
        assertEquals("nhongo", buffer.text.toString())
        assertEquals(1, buffer.cursor)

        assertTrue(buffer.deleteCharAfterCursor())
        assertEquals("nongo", buffer.text.toString())
        assertEquals(1, buffer.cursor)
    }

    @Test
    fun testKillToLineEndAndStart() {
        val buffer = HeadwordBuffer()
        buffer.insert("abcdef")
        buffer.cursor = 3 // after "abc"

        assertTrue(buffer.killToLineEnd())
        assertEquals("abc", buffer.text.toString())

        assertTrue(buffer.killToLineStart())
        assertEquals("", buffer.text.toString())
        assertEquals(0, buffer.cursor)
    }

    @Test
    fun testKillWordBackward() {
        val buffer = HeadwordBuffer()
        buffer.insert("foo bar baz")
        buffer.cursor = buffer.length

        assertTrue(buffer.killWordBackward())
        assertEquals("foo bar ", buffer.text.toString())

        assertTrue(buffer.killWordBackward())
        assertEquals("foo ", buffer.text.toString())
    }
}
