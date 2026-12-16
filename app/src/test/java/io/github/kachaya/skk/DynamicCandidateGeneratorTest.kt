package io.github.kachaya.skk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicCandidateGeneratorTest {

    private val generator = DynamicCandidateGenerator()

    @Test
    fun testCapitalizationDetection() {
        assertEquals(
            DynamicCandidateGenerator.Capitalization.LOWER,
            DynamicCandidateGenerator.getCapitalization("hello")
        )
        assertEquals(
            DynamicCandidateGenerator.Capitalization.TITLE,
            DynamicCandidateGenerator.getCapitalization("Hello")
        )
        assertEquals(
            DynamicCandidateGenerator.Capitalization.UPPER,
            DynamicCandidateGenerator.getCapitalization("HELLO")
        )
    }

    @Test
    fun testApplyCapitalization() {
        assertEquals(
            "world",
            DynamicCandidateGenerator.applyCapitalization("world", DynamicCandidateGenerator.Capitalization.LOWER)
        )
        assertEquals(
            "World",
            DynamicCandidateGenerator.applyCapitalization("world", DynamicCandidateGenerator.Capitalization.TITLE)
        )
        assertEquals(
            "WORLD",
            DynamicCandidateGenerator.applyCapitalization("world", DynamicCandidateGenerator.Capitalization.UPPER)
        )
    }

    @Test
    fun testDateAndNowCandidates() {
        val todayCandidates = generator.getDynamicCandidates("today")
        assertFalse("today candidates should not be empty", todayCandidates.isEmpty())
        assertTrue("candidate should be dynamic", todayCandidates.all { it.isDynamic })

        val nowCandidates = generator.getDynamicCandidates("now")
        assertFalse("now candidates should not be empty", nowCandidates.isEmpty())
        assertTrue("candidate should be dynamic", nowCandidates.all { it.isDynamic })
    }
}
