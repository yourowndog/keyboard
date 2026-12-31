package dev.patrickgold.florisboard.ime.text.keyboard.hull

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The tab a held letter puts up, in design units. */
internal data class HullTab(
    val cap: HullCap,
    /** Over the key: what holding it gives. */
    val box: HullBox,
    /** Beside [box]: what sliding there gives instead, for the keys that have a second character. */
    val second: HullBox?,
) {
    /** Both together. */
    val whole = second?.let { HullBox(min(it.left, box.left), box.top, max(it.right, box.right), box.bottom) } ?: box

    /** Whether the tab stands in front of [other], a letter in the row above. */
    fun covers(other: HullCap): Boolean = other.row == cap.row - 1 &&
        listOfNotNull(cap.spot.visible, second).any { abs(other.spot.visible.centerX - it.centerX) < HullGeometry.PITCH }

    /** Whether it reaches into a stretch of the smart bar. Only the top row's tabs do. */
    fun isOver(left: Float, right: Float): Boolean = cap.row == 0 && whole.left < right && whole.right > left

    companion object {
        /** Over the top row it stands in the suggestion window, elsewhere on the letters above. */
        fun over(cap: HullCap): HullTab {
            val visible = cap.spot.visible
            val isTop = cap.row == 0
            val (left, right) = when {
                isTop && cap.index == 0 -> 10.5f to 46f
                // O keeps clear of VOICE.
                isTop && cap.index == 8 -> visible.left - 3f to visible.right - 3f
                isTop && cap.index == 9 -> visible.left to 468.5f
                else -> visible.left to visible.right
            }
            val bottom = if (isTop) 48f else visible.top - 3f
            val box = HullBox(left, bottom - if (isTop) 45f else 53f, right, bottom)
            // Inwards, which is also where `PopupUiController` looks for the finger.
            val step = if (visible.left < HullGeometry.WIDTH / 2) box.width else -box.width
            return HullTab(cap, box, cap.secondHint?.let { box.copy(left = left + step, right = right + step) })
        }
    }
}

/** The hold in progress on the hull's letters. */
internal object HullHold {
    /** How long a letter is down before its tab shows. 99 of 100 of Sam's taps are over by then. */
    const val LEAD_MS = 130L

    /** Steps of the tab's gauge. */
    const val STEPS = 3

    /** When the last key went down, so that a second press of the same letter starts over. */
    var downAt by mutableLongStateOf(0L)

    var tab by mutableStateOf<HullTab?>(null)
    var charge by mutableIntStateOf(0)
}

/** What the smart bar tells the board below it, so that the two draw one frame. */
internal object HullLink {
    /** Space will change the typed word, and the bar shows that. */
    var willFix by mutableStateOf(false)

    /** The colour of the block under the app's name, or null for the look's own. */
    var appColor by mutableStateOf<Color?>(null)

    /** The bar is shut ([HullDock]): the line cut into it goes on down the frame. */
    var isDocked by mutableStateOf(false)

    /** The bar now on screen. While one bar replaces another, the old one must not clear what the new one set. */
    private var owner: Any? = null

    fun set(owner: Any, willFix: Boolean, appColor: Color?, isDocked: Boolean) {
        this.owner = owner
        this.willFix = willFix
        this.appColor = appColor
        this.isDocked = isDocked
    }

    fun clear(owner: Any) {
        if (this.owner === owner) set(owner, willFix = false, appColor = null, isDocked = false)
    }
}
