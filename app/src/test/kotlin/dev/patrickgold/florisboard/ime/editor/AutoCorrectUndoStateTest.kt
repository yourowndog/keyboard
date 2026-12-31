package dev.patrickgold.florisboard.ime.editor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AutoCorrectUndoStateTest {
    private fun undo(corrected: String, original: String, end: Int) =
        AbstractEditorInstance.AutoCorrectUndoState(corrected, original, end)

    /** What a backspace at the end of [text] undoes; the text starts at editor position 0. */
    private fun AbstractEditorInstance.AutoCorrectUndoState.at(text: String) = undoLength(text, text.length)

    @Test
    fun `backspace right after a correction undoes it, with or without the space`() {
        val state = undo("the", "teh", end = 3)
        assertEquals(3, state.at("the"))
        assertEquals(4, state.at("the "))
    }

    @Test
    fun `the same word typed correctly later is left alone`() {
        // "teh" became "the" at the start; the second "the" was typed as is.
        val state = undo("the", "teh", end = 3)
        assertNull(state.at("the cat and the"))
        assertNull(state.at("the cat and the "))
    }

    @Test
    fun `a later word that ends in the corrected letters is left alone`() {
        val state = undo("in", "un", end = 2)
        assertNull(state.at("in begin"))
        assertNull(state.at("in begin "))
    }

    @Test
    fun `backspacing through the next word still reaches the correction`() {
        val state = undo("the", "teh", end = 9)
        assertNull(state.at("I saw the c"))
        assertEquals(4, state.at("I saw the "))
    }

    @Test
    fun `positions are absolute, not indexes into the visible text`() {
        val state = undo("the", "teh", end = 5_009)
        assertEquals(4, state.undoLength("saw the ", cursor = 5_010))
        assertNull(state.undoLength("saw the ", cursor = 6_010))
    }

    @Test
    fun `text that changed at the same place is left alone`() {
        assertNull(undo("the", "teh", end = 3).at("dog "))
        assertNull(undo("the", "teh", end = 3).undoLength("he", cursor = 3))
    }

    @Test
    fun `typing in place of the corrected word ends the undo`() {
        val state = undo("the", "teh", end = 3)
        assertFalse(state.survivesTypingAt(0))
        assertFalse(state.survivesTypingAt(2))
        assertTrue(state.survivesTypingAt(3))
        assertTrue(state.survivesTypingAt(4))
    }

    @Test
    fun `one backspace undoes a correction made by a dash, and the word stays as typed`() {
        // "in the sams-" was corrected to "in the same-".
        val state = undo("same", "sams", end = 11)
        assertEquals(5, state.at("in the same-"))
        // Backspacing over the dash makes "sams" the composing word again, starting at 7.
        assertTrue(state.restoredWord().isAt("sams", composingStart = 7))
    }

    @Test
    fun `only the restored word itself is left alone`() {
        val restored = undo("same", "sams", end = 11).restoredWord()
        assertFalse(restored.isAt("sams", composingStart = 20))
        assertFalse(restored.isAt("samr", composingStart = 7))
    }

    @Test
    fun `a raw editor correction never matches the rich editor undo`() {
        assertNull(AbstractEditorInstance.AutoCorrectUndoState("the", "teh").at("the "))
    }
}
