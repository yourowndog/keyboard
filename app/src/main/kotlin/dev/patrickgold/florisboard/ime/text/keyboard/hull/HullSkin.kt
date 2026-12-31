package dev.patrickgold.florisboard.ime.text.keyboard.hull

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.theme.keyskin.KeySkin
import dev.patrickgold.florisboard.ime.theme.keyskin.KeySkinSlot
import dev.patrickgold.florisboard.ime.theme.keyskin.KeySkinTexture

/**
 * A key skin on the hull. The skin has the keys that stand on the field: letters, digits and signs, and with a
 * whole pack Delete, space and Enter too. The frame is one silhouette and keeps the look's paint, so
 * Shift, Tab, 123 and the dock are never skinned.
 */
internal class HullSkin(private val skin: KeySkin) {
    class Worn(val slot: KeySkinSlot, val texture: KeySkinTexture) {
        /** Reads on the texture, whatever the look's own ink is. */
        val ink: Color get() = texture.labelColor
        val hint: Color get() = ink.copy(alpha = 0.88f)
        val dim: Color get() = ink.copy(alpha = 0.35f)
    }

    fun wornBy(cap: HullCap, isPressed: Boolean): Worn? =
        skin.resolve(slotsFor(cap.id, cap.isOnField, isPressed, skin.id.coversSpecialKeys))
            ?.let { (slot, texture) -> Worn(slot, texture) }

    companion object {
        /** The slots to try for a key, best first; empty where the look keeps the key. */
        fun slotsFor(id: Int, isOnField: Boolean, isPressed: Boolean, coversSpecialKeys: Boolean): List<KeySkinSlot> = when {
            isOnField -> if (isPressed) listOf(KeySkinSlot.KEY_PRESSED, KeySkinSlot.KEY) else listOf(KeySkinSlot.KEY)
            !coversSpecialKeys -> emptyList()
            id == KeyCode.DELETE -> listOf(KeySkinSlot.DELETE)
            id == KeyCode.SPACE -> listOf(KeySkinSlot.SPACE)
            id == KeyCode.ENTER -> listOf(KeySkinSlot.ENTER)
            else -> emptyList()
        }

        /** Units that the space bar, a thin line in the looks, grows by at the top and the bottom. */
        const val SPACE_GROWS = 8f

        /** Units that a mark beside it is cut by, to be as high as it and clear of the frame's corner. */
        const val MARK_SHRINKS = 3f
    }
}

/** Draws what [cap] wears, and says what that is; null if the look has to draw the key. */
internal fun HullPen.wear(skin: HullSkin?, cap: HullCap, isPressed: Boolean, isMark: Boolean = false): HullSkin.Worn? {
    val worn = skin?.wornBy(cap, isPressed) ?: return null
    val shape = if (cap.isOnField) cap.pressed else cap.rest ?: return null
    val grow = when {
        cap.id == KeyCode.SPACE -> HullSkin.SPACE_GROWS
        isMark -> -HullSkin.MARK_SHRINKS
        else -> 0f
    } * scale.sy
    // The space bar runs on to where the looks have its stops.
    val right = if (cap.id == KeyCode.SPACE) scale.x(cap.spot.visible.right) else shape.getBounds().right
    // A low row leaves the space bar less to grow into.
    val row = scale.y(cap.spot.visible.top)..scale.y(cap.spot.visible.bottom)
    val box = shape.getBounds().let { Rect(it.left, (it.top - grow).coerceIn(row), right, (it.bottom + grow).coerceIn(row)) }
    // Only the ordinary key has a pressed texture of its own.
    val darken = isPressed && worn.slot != KeySkinSlot.KEY_PRESSED
    // Q's place is cut round the frame's corner.
    if (cap.isOnField) clipped(shape) { texture(worn.texture, box, darken, trimBorder = true) }
    else texture(worn.texture, box, darken, trimBorder = false)
    return worn
}
