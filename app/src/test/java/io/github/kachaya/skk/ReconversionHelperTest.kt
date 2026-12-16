package io.github.kachaya.skk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconversionHelperTest {

    @Test
    fun testExtractHiraganaBeforeCursor() {
        assertEquals("あいうえお", ReconversionHelper.extractHiraganaBeforeCursor("あいうえお"))
        assertEquals("あいう", ReconversionHelper.extractHiraganaBeforeCursor("abcあいう"))
        assertEquals("かきく", ReconversionHelper.extractHiraganaBeforeCursor("漢字かきく"))
        assertEquals("", ReconversionHelper.extractHiraganaBeforeCursor("abc123"))
        assertEquals("", ReconversionHelper.extractHiraganaBeforeCursor(null))
        assertEquals("", ReconversionHelper.extractHiraganaBeforeCursor(""))
    }

    @Test
    fun testExtractHiraganaAfterCursor() {
        assertEquals("あいう", ReconversionHelper.extractHiraganaAfterCursor("あいうabc"))
        assertEquals("あいうえお", ReconversionHelper.extractHiraganaAfterCursor("あいうえお"))
        assertEquals("さしす", ReconversionHelper.extractHiraganaAfterCursor("さしす漢字"))
        assertEquals("", ReconversionHelper.extractHiraganaAfterCursor("xyz"))
        assertEquals("", ReconversionHelper.extractHiraganaAfterCursor(null))
        assertEquals("", ReconversionHelper.extractHiraganaAfterCursor(""))
    }

    @Test
    fun testRecordAndClearPostConversion() {
        val helper = ReconversionHelper()
        assertNull(helper.postConversionOriginalText)
        assertFalse(helper.postConversionIsAfterCursor)

        helper.recordPostConversion("テスト", true)
        assertEquals("テスト", helper.postConversionOriginalText)
        assertTrue(helper.postConversionIsAfterCursor)

        helper.clearPostConversion()
        assertNull(helper.postConversionOriginalText)
        assertFalse(helper.postConversionIsAfterCursor)
    }
}
