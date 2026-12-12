package dev.patrickgold.florisboard.ime.editor

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RawEditorCorrectionTest {
    @Test
    fun `a terminal never gets capitals the user did not type`() {
        // Seen in Termux on 2026-12-12: the engine offered these while Sam typed a Codex prompt.
        assertFalse(RawEditorCorrection.acceptsCorrection("adb", "ADB"))
        assertFalse(RawEditorCorrection.acceptsCorrection("cli", "CLI"))
        assertFalse(RawEditorCorrection.acceptsCorrection("artemis", "Artemis"))
        assertFalse(RawEditorCorrection.acceptsCorrection("chan", "Chan"))
        assertFalse(RawEditorCorrection.acceptsCorrection("pwoer", "Power"))
    }

    @Test
    fun `a change of case alone is refused`() {
        assertFalse(RawEditorCorrection.acceptsCorrection("Adb", "adb"))
        assertFalse(RawEditorCorrection.acceptsCorrection("adb", "adb"))
        assertFalse(RawEditorCorrection.acceptsCorrection("adb", ""))
    }

    @Test
    fun `ordinary lowercase typo fixes still apply`() {
        assertTrue(RawEditorCorrection.acceptsCorrection("teh", "the"))
        assertTrue(RawEditorCorrection.acceptsCorrection("powe", "power"))
        assertTrue(RawEditorCorrection.acceptsCorrection("Teh", "The"))
    }

    @Test
    fun `line shape keeps shell commands untouched`() {
        assertFalse(RawEditorCorrection.lineIsCorrectable("codex"))
        assertFalse(RawEditorCorrection.lineIsCorrectable("git commit -m teh"))
        assertFalse(RawEditorCorrection.lineIsCorrectable("cat ./teh"))
        assertFalse(RawEditorCorrection.lineIsCorrectable("echo teh | grep"))
        assertFalse(RawEditorCorrection.lineIsCorrectable("ssh host2 teh"))
        assertTrue(RawEditorCorrection.lineIsCorrectable("it doesn't work when i go to teh"))
    }

    @Test
    fun `only alphabetic words of two letters or more are corrected`() {
        assertFalse(RawEditorCorrection.wordIsCorrectable("i"))
        assertFalse(RawEditorCorrection.wordIsCorrectable("v2"))
        assertTrue(RawEditorCorrection.wordIsCorrectable("teh"))
    }
}
