package dev.patrickgold.florisboard.ime.smartbar

import dev.patrickgold.florisboard.ime.keyboard.BoardShape
import dev.patrickgold.florisboard.ime.keyboard.KeyboardProfile
import dev.patrickgold.florisboard.ime.smartbar.quickaction.MenuConsoleBands
import dev.patrickgold.florisboard.ime.smartbar.quickaction.MenuConsoleEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuickMenuTest {
    @Test
    fun `the keys show by themselves only while the bar has nothing to say`() {
        assertEquals(QuickMenu.Page.KEYS, QuickMenu.page(null, isIdle = true))
        assertNull(QuickMenu.page(null, isIdle = false))
        assertTrue(QuickMenu.isIdle(isFieldEmpty = true, hasFill = false, isQuiet = false))
        assertTrue(QuickMenu.isIdle(isFieldEmpty = false, hasFill = false, isQuiet = true))
        assertFalse(QuickMenu.isIdle(isFieldEmpty = false, hasFill = false, isQuiet = false))
        // A plate or a password to fill in comes first, also in an empty field.
        assertFalse(QuickMenu.isIdle(isFieldEmpty = true, hasFill = true, isQuiet = true))
    }

    @Test
    fun `a request wins over what the bar would show`() {
        for (isIdle in listOf(true, false)) {
            assertEquals(QuickMenu.Page.KEYS, QuickMenu.page(QuickMenu.Request.KEYS, isIdle))
            assertEquals(QuickMenu.Page.LAYOUTS, QuickMenu.page(QuickMenu.Request.LAYOUTS, isIdle))
            assertNull(QuickMenu.page(QuickMenu.Request.SUGGESTIONS, isIdle))
        }
    }

    @Test
    fun `the overflow panel repeats nothing from the bar`() {
        val panel = MenuConsoleBands.edit + MenuConsoleBands.console +
            MenuConsoleBands.system.filterIsInstance<MenuConsoleEntry.Key>().map { it.data }
        assertEquals(emptySet(), panel.map { it.code }.toSet() intersect QuickKey.entries.mapNotNull { it.data?.code }.toSet())
    }

    @Test
    fun `every board can be chosen and exactly one is lit`() {
        assertEquals(BoardShape.entries.toList(), LayoutChoice.All.mapNotNull { it.shape })
        for (profile in KeyboardProfile.entries) for (shape in BoardShape.entries) {
            assertEquals(1, LayoutChoice.All.count { it.isOn(profile, shape) })
        }
    }
}
