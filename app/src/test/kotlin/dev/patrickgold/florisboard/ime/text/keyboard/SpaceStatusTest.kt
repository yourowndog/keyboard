package dev.patrickgold.florisboard.ime.text.keyboard

import dev.patrickgold.florisboard.ime.editor.InputAttributes
import dev.patrickgold.florisboard.ime.input.InputShiftState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SpaceStatusTest {
    private fun status(
        isCtrl: Boolean = false,
        isAlt: Boolean = false,
        shift: InputShiftState = InputShiftState.UNSHIFTED,
        pkg: String? = "com.termux",
        type: InputAttributes.Type = InputAttributes.Type.TEXT,
        variation: InputAttributes.Variation = InputAttributes.Variation.NORMAL,
    ) = spaceStatus(isCtrl, isAlt, shift, pkg, type, variation)

    @Test
    fun `a latched modifier outranks everything`() {
        assertEquals(SpaceStatus("CTRL", SpaceStatus.Tone.MODIFIER), status(isCtrl = true, shift = InputShiftState.CAPS_LOCK))
        assertEquals(SpaceStatus("ALT", SpaceStatus.Tone.MODIFIER), status(isAlt = true))
        assertEquals(SpaceStatus("CTRL ALT", SpaceStatus.Tone.MODIFIER), status(isCtrl = true, isAlt = true))
        assertEquals(SpaceStatus("CAPS", SpaceStatus.Tone.CAPS), status(shift = InputShiftState.CAPS_LOCK))
    }

    @Test
    fun `one shifted letter is not a status`() {
        assertEquals("TERMUX", status(shift = InputShiftState.SHIFTED_MANUAL)?.label)
    }

    @Test
    fun `field kind outranks the app`() {
        assertEquals("EMAIL", status(pkg = "com.google.android.gm", variation = InputAttributes.Variation.EMAIL_ADDRESS)?.label)
        assertEquals("URL", status(pkg = "com.android.chrome", variation = InputAttributes.Variation.URI)?.label)
        assertEquals("SECURE", status(variation = InputAttributes.Variation.WEB_PASSWORD)?.label)
        assertEquals("NUMBER", status(type = InputAttributes.Type.NUMBER)?.label)
    }

    @Test
    fun `known apps are named and others are left blank`() {
        assertEquals("SLACK", status(pkg = "com.Slack")?.label)
        assertEquals("SAMSARA", status(pkg = "com.samsara.driverapp")?.label)
        assertEquals("MESSENGER", status(pkg = "com.facebook.orca")?.label)
        assertNull(status(pkg = "com.example.notes"))
        assertNull(status(pkg = null))
    }
}
