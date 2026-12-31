package dev.patrickgold.florisboard.ime.text.keyboard.hull

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import dev.patrickgold.florisboard.ime.smartbar.BarCell
import dev.patrickgold.florisboard.ime.smartbar.QuickKey

/** A cell of the shut bar, from [left] to [right] in design units, and what it holds. */
internal class DockCell(val left: Float, val right: Float, val cell: BarCell) {
    /** Where the finger may land: the cell and its half of the seams. */
    val touchLeft get() = left - HullDock.SEAM / 2
    val touchWidth get() = right - left + HullDock.SEAM
}

/**
 * The smart bar while it has no words to show: the window is shut, and the frame's top is one solid
 * arm cut into cells, like the dock of Sam's launcher (ALL APPS, UTILITIES, REC). The app's name and
 * VOICE are its two ends. When there are words, the arm opens into the window of [HullFrame].
 */
internal object HullDock {
    const val SEAM = 2.5f
    const val CUT = 1.3f

    /** Where the app's name ends and VOICE begins. */
    const val APP_RIGHT = 86f
    const val VOICE_LEFT = 411f
    const val BOTTOM = 48f

    private const val CELLS_LEFT = APP_RIGHT + SEAM
    private const val CELLS_RIGHT = VOICE_LEFT - SEAM

    /** The hotspot's cell: a light at its left end, what it says in an opening, then the name. */
    const val LAMP = 5f
    const val WELL = 35f

    /** Each at least a thumb wide (51 units are 44 dp on Sam's phone). */
    private val KEYS = mapOf(
        QuickKey.CLIP to 88.5f..139.5f,
        QuickKey.LAYOUT to 142f..200f,
        QuickKey.HOTSPOT to 202.5f..300.5f,
        QuickKey.DEV to 303f..354f,
        QuickKey.PROVIDER to 356.5f..408.5f,
    )

    /** The quick menu's keys in their own places; any other row in equal parts. */
    fun place(cells: List<BarCell>): List<DockCell> {
        val pitch = (CELLS_RIGHT - CELLS_LEFT + SEAM) / cells.size.coerceAtLeast(1)
        return cells.mapIndexed { i, cell ->
            val place = KEYS[cell.key] ?: (CELLS_LEFT + i * pitch).let { it..it + pitch - SEAM }
            DockCell(place.start, place.endInclusive, cell)
        }
    }

    /** The arm's left end. [isClosed]: no frame goes on below it, so it ends round. */
    fun app(isClosed: Boolean) =
        if (isClosed) "M24 0H${APP_RIGHT}V${BOTTOM}H24A24 24 0 0 1 24 0Z" else "M0 0H${APP_RIGHT}V${BOTTOM}H22A14 14 0 0 0 8 62H0Z"

    fun voice(isClosed: Boolean) =
        if (isClosed) "M${VOICE_LEFT} 0H451A24 24 0 0 1 451 48H${VOICE_LEFT}Z"
        else "M${VOICE_LEFT} 0H475V62H471V58A10 10 0 0 0 461 48H${VOICE_LEFT}Z"

    /** Where the window's upper edge is while it is open, cut through the whole arm; on the hull it turns down the spine. */
    fun cutLine(isClosed: Boolean) =
        if (isClosed) "M${VOICE_LEFT} 7H7" else "M${VOICE_LEFT} 7H20A15.5 15.5 0 0 0 4.5 22.5V${HullFrame.APP_BOTTOM}"

    /** The open bar without a frame below: both its ends are round. */
    const val CLOSED_APP = "M24 0H112V7H91A17.5 17.5 0 0 0 91 42H112V48H24A24 24 0 0 1 24 0Z"
    const val CLOSED_VOICE = "M374 0H451A24 24 0 0 1 451 48H374V42H384A17.5 17.5 0 0 0 384 7H374Z"

    /** What a cell is painted in, and its word. Neighbours differ, so that the arm reads as cut, not as a row of buttons. */
    private fun HullPaint.tone(i: Int, cell: BarCell): Pair<Color, Color> = when {
        cell.key == QuickKey.HOTSPOT -> app to appInk
        cell.key == QuickKey.DEV -> this.cell to word
        cell.isOn -> current to currentInk
        i % 2 == 0 -> shift to shiftInk
        else -> stop to inkOn(stop)
    }

    private const val BASELINE = 40.5f
    private const val INSET = 5.5f

    /** The cells. A word whose place [isFree] denies is left out: something stands before it. */
    fun HullPen.cells(places: List<DockCell>, pressed: String?, isFree: (Float, Float) -> Boolean) = places.forEachIndexed { i, place ->
        val cell = place.cell
        val isPressed = pressed == cell.word && cell.isEnabled
        val (tone, toneInk) = paint.tone(i, cell)
        val color = if (isPressed) paint.on else tone
        val ink = when {
            isPressed -> paint.onInk
            cell.isEnabled -> toneInk
            else -> paint.dim
        }
        var left = place.left
        val hasRoom = isFree(place.left, place.right)
        if (cell.key == QuickKey.HOTSPOT) {
            solid(rect(left, left + LAMP), if (cell.isOn) paint.num else paint.shift, HullPart.FRAME)
            if (hasRoom) {
                val (state, stateInk) = if (cell.isOn) "ON" to paint.num else "OFF" to paint.side
                squeezed(left + (LAMP + WELL) / 2, 40f, 24f, state, stateInk, maxWidth = 22f, Anchor.MIDDLE)
            }
            left += WELL
        }
        solid(rect(left, place.right), if (cell.isEnabled) color else paint.cell, HullPart.FRAME)
        if (hasRoom) {
            // A long name is set a little smaller first: squeezed alone, it would look like another face.
            val size = if (cell.word.length > 7) 17f else 21f
            squeezed(place.right - INSET, BASELINE, size, cell.word, ink, maxWidth = place.right - left - 2 * INSET, Anchor.END)
        }
    }

    private fun HullPen.rect(l: Float, r: Float): Path = paths.svg("M$l 0H${r}V${BOTTOM}H${l}Z")
}
