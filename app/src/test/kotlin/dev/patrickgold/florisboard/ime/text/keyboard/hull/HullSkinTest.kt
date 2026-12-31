package dev.patrickgold.florisboard.ime.text.keyboard.hull

import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.theme.keyskin.KeySkinSlot
import kotlin.test.Test
import kotlin.test.assertEquals

class HullSkinTest {
    private fun slots(id: Int, isOnField: Boolean = false, isPressed: Boolean = false, isPack: Boolean = true) =
        HullSkin.slotsFor(id, isOnField, isPressed, coversSpecialKeys = isPack)

    @Test
    fun keysOnTheFieldWearTheOrdinaryTexture() {
        assertEquals(listOf(KeySkinSlot.KEY), slots('a'.code, isOnField = true))
        assertEquals(listOf(KeySkinSlot.KEY), slots('a'.code, isOnField = true, isPack = false))
        assertEquals(listOf(KeySkinSlot.KEY_PRESSED, KeySkinSlot.KEY), slots('a'.code, isOnField = true, isPressed = true))
    }

    @Test
    fun aPackBringsDeleteSpaceAndEnterAndASwatchLeavesThem() {
        val own = mapOf(
            KeyCode.DELETE to KeySkinSlot.DELETE, KeyCode.SPACE to KeySkinSlot.SPACE, KeyCode.ENTER to KeySkinSlot.ENTER,
        )
        for ((id, slot) in own) {
            assertEquals(listOf(slot), slots(id))
            assertEquals(emptyList(), slots(id, isPack = false))
        }
    }

    @Test
    fun theFrameKeepsTheLook() {
        val frame = listOf(KeyCode.SHIFT, KeyCode.TAB, KeyCode.VIEW_SYMBOLS, KeyCode.ARROW_LEFT, KeyCode.CTRL, '@'.code)
        for (id in frame) assertEquals(emptyList(), slots(id))
    }
}
