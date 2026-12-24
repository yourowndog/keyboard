package dev.patrickgold.florisboard.ime.text.keyboard.hull

import dev.patrickgold.florisboard.ime.keyboard.KeyData
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyboard
import kotlin.math.min

/** A rectangle in the hull's design units (see [HullGeometry]). */
internal data class HullBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2f

    fun contains(x: Float, y: Float) = x >= left && x < right && y >= top && y < bottom
}

/** Where one key is drawn and where it can be hit. */
internal data class HullSpot(val visible: HullBox, val touch: HullBox)

/**
 * Where every key of the hull board sits.
 *
 * The board is drawn on a 475 by 390 sheet, one unit being about one dp on Sam's phone: the smart
 * bar owns 0 to [KEYS_TOP], the keys the rest. The row solver cannot express it (Tab nests inside
 * Mod, and the letters keep whole rows while the frame around them thins and swells), so this table
 * places the keys inside the window.
 *
 * Letters have no caps, so their whole tile is the key. Touch boxes leave no gap between
 * neighbours, reach the edges of the board, and mostly meet on multiples of half a [PITCH].
 */
internal object HullGeometry {
    const val WIDTH = 475f
    const val KEYS_TOP = 50f
    const val BOTTOM = 390f

    /** The key area is this many times as tall as the smart bar, however many rows a page has. */
    const val KEYS_PER_BAR = (BOTTOM - KEYS_TOP) / KEYS_TOP

    /**
     * The smart bar's height for a base row of 1. With [KEYS_PER_BAR] it puts the letters as high as
     * they were on the boards before, at the row heights Sam has set.
     */
    const val BAR_PER_ROW = 0.985f

    /** Distance from one letter to the next. */
    const val PITCH = 47.5f

    /** Tops of the three letter rows, the space row and the dock. */
    const val ROW_1 = 52f
    const val ROW_2 = 127f
    const val ROW_3 = 202f
    const val SPACE_TOP = 279f
    const val DOCK_TOP = 337f

    /** Presses that land under the last row, on the navigation area, still count. */
    private const val BELOW = BOTTOM + 46f

    private const val SIDE = PITCH * 1.5f
    private const val RIGHT = WIDTH - SIDE

    private fun spot(l: Float, t: Float, r: Float, b: Float, bottom: Float = b) =
        HullSpot(HullBox(l + 1.5f, t + 2f, r - 1.5f, b - 2f), HullBox(l, t, r, bottom))

    private fun dock(l: Float, r: Float) = spot(l, DOCK_TOP, r, BOTTOM, BELOW)

    /** The keys below the letters, row by row. 0 stands for the page key, 123 or ABC. */
    private val SPACE_ROW = listOf(
        KeyCode.TAB to spot(0f, SPACE_TOP, SIDE, DOCK_TOP),
        ','.code to spot(SIDE, SPACE_TOP, SIDE + PITCH, DOCK_TOP),
        KeyCode.SPACE to spot(SIDE + PITCH, SPACE_TOP, RIGHT - PITCH, DOCK_TOP),
        '.'.code to spot(RIGHT - PITCH, SPACE_TOP, RIGHT, DOCK_TOP),
        KeyCode.ENTER to spot(RIGHT, SPACE_TOP, WIDTH, DOCK_TOP),
    )
    private val DOCK = listOf(
        KeyCode.TMUX_PREFIX to dock(0f, 106f),
        KeyCode.ESCAPE to dock(106f, 148f),
        0 to dock(148f, PITCH * 4),
        KeyCode.ARROW_LEFT to dock(PITCH * 4, PITCH * 5),
        KeyCode.ARROW_RIGHT to dock(PITCH * 5, PITCH * 6),
        KeyCode.IME_UI_MODE_MEDIA to dock(PITCH * 6, 347f),
        KeyCode.CLIPBOARD_PASTE to dock(347f, 411f),
        KeyCode.CTRL to dock(411f, WIDTH),
    )
    private val SHIFT = spot(0f, ROW_3, SIDE, SPACE_TOP)
    private val DELETE = spot(RIGHT, ROW_3, WIDTH, SPACE_TOP)

    /** A row of cells above the Shift row: how many, how far in it starts, and its top. */
    private class Row(val count: Int, val left: Float, val top: Float)

    private val LETTER_ROWS = listOf(Row(10, 0f, ROW_1), Row(9, PITCH / 2, ROW_2))

    /** The first symbol page has a row of digits as well, so three rows share the room of two. */
    private val DIGIT_ROWS = listOf(Row(10, 0f, ROW_1), Row(10, 0f, 102f), Row(9, PITCH / 2, 152f))

    /** Letters between Shift and Delete, or symbols between the page key and Delete. */
    private const val LAST_ROW_COUNT = 7

    /** Where every key of [rows] (ids, see [idsOf]) sits, or null if this is not a hull board. */
    fun place(rows: List<List<Int>>): List<List<HullSpot>>? {
        val upper = when (rows.map { it.size }) {
            listOf(10, 9, 9, 5, 8) -> LETTER_ROWS
            listOf(10, 10, 9, 9, 5, 8) -> DIGIT_ROWS
            else -> return null
        }
        val (last, space, dock) = rows.takeLast(3)
        if (last.last() != KeyCode.DELETE || space != SPACE_ROW.map { it.first }) return null
        if (dock[2] != KeyCode.VIEW_SYMBOLS && dock[2] != KeyCode.VIEW_CHARACTERS) return null
        if (dock.withIndex().any { (i, id) -> i != 2 && id != DOCK[i].first }) return null

        return buildList {
            upper.forEachIndexed { r, row -> add(cells(row, upper.getOrNull(r + 1)?.top ?: ROW_3)) }
            // Whatever leads the row (Shift, or the symbol pages' page key) sits in the frame.
            add(listOf(SHIFT) + cells(Row(LAST_ROW_COUNT, SIDE, ROW_3), SPACE_TOP) + DELETE)
            add(SPACE_ROW.map { it.second })
            add(DOCK.map { it.second })
        }
    }

    private fun cells(row: Row, bottom: Float): List<HullSpot> = List(row.count) { i ->
        val left = row.left + i * PITCH
        val tile = spot(left, row.top, left + PITCH, bottom)
        // The half tiles beside A and L belong to them, and the top row starts at the smart bar.
        tile.copy(
            touch = HullBox(
                if (i == 0 && left < PITCH) 0f else left,
                if (row.top == ROW_1) KEYS_TOP else row.top,
                if (i == row.count - 1 && left + PITCH * 1.5f >= WIDTH) WIDTH else left + PITCH,
                bottom,
            ),
        )
    }

    /** The ids [place] works with: key codes. */
    fun idsOf(keyboard: TextKeyboard): List<List<Int>> =
        keyboard.arrangement.map { row -> row.map { key -> (key.data as? KeyData)?.code ?: 0 } }

    fun isHull(keyboard: TextKeyboard): Boolean = place(idsOf(keyboard)) != null

    /** Writes the hull's bounds onto the keys of [keyboard], in px. False if it is not a hull board. */
    fun applyTo(keyboard: TextKeyboard, width: Float, height: Float): Boolean {
        val spots = place(idsOf(keyboard)) ?: return false
        val scale = HullScale(width, height)
        for ((r, row) in spots.withIndex()) {
            for ((k, spot) in row.withIndex()) {
                val key = keyboard.arrangement[r][k]
                for ((bounds, box) in listOf(key.visibleBounds to spot.visible, key.touchBounds to spot.touch)) {
                    bounds.left = scale.x(box.left)
                    bounds.top = scale.y(box.top)
                    bounds.right = scale.x(box.right)
                    bounds.bottom = scale.y(box.bottom)
                }
            }
        }
        return true
    }
}

/**
 * Turns design units into px for a surface [width] by [height] px showing the sheet from [top] to
 * [bottom]. Positions stretch to fill it; [u] is the size of one unit for type, strokes, corners and
 * round parts, so they keep their proportions on a board that is wider or flatter than the sheet.
 */
internal class HullScale(
    val width: Float,
    val height: Float,
    val top: Float = HullGeometry.KEYS_TOP,
    bottom: Float = HullGeometry.BOTTOM,
) {
    val sx = width / HullGeometry.WIDTH
    val sy = height / (bottom - top)
    val u = min(sx, sy)

    fun x(x: Float) = x * sx
    fun y(y: Float) = (y - top) * sy
}
