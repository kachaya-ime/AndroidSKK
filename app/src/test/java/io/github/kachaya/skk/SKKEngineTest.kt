package io.github.kachaya.skk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SKKEngineTest {

    @Test
    fun testHandleBackspaceInUnenteredStateReturnsFalse() {
        val engine = SKKEngine(null, null)
        // In initial Direct state with no composing text, handleBackspace should return false
        assertEquals(SKKState.Direct, engine.state)
        assertFalse(engine.handleBackspace())
    }

    @Test
    fun testHandleBackspaceWithPendingRomajiReturnsTrue() {
        val engine = SKKEngine(null, null)
        // Type 'k' to place 'k' into the pending romaji converter buffer
        engine.processKey('k'.code)
        assertTrue(engine.converter.hasComposing())
        // handleBackspace should consume the pending romaji 'k' and return true
        assertTrue(engine.handleBackspace())
        assertFalse(engine.converter.hasComposing())
    }

    @Test
    fun testHandleBackspaceInHeadwordStateReturnsTrue() {
        val engine = SKKEngine(null, null)
        engine.changeState(SKKState.Headword)
        assertEquals(SKKState.Headword, engine.state)
        assertTrue(engine.handleBackspace())
    }
}
