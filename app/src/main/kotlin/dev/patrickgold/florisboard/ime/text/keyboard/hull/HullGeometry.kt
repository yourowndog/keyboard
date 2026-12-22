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
 * bar owns 0 to [KEYS_TOP], the keys the rest. The row solver cannot express it (Ctrl is two rows
 * tall, the arrows share a ring, Enter bends into the dock), so the solver still decides the
 * window's height and this table then places the keys inside it.
 *
 * Touch boxes leave no gap between neighbours, and reach the edges of the board.
 */
internal object HullGeometry {
    const val WIDTH = 475f
    const val KEYS_TOP = 50f
    const val BOTTOM = 390f

    /** Left edge of the letters, and the distance from one letter to the next. */
    const val LETTERS_LEFT = 18f
    const val PITCH = 44.7f

    /** Centre of the arrow ring. */
    const val RING_X = 237.5f
    const val RING_Y = 339f

    /** Presses that land under the last row, on the navigation area, still count. */
    private const val BELOW = BOTTOM + 46f

    /** Identifies an app key by slot, next to the ordinary key codes. */
    fun appSlot(slot: Int): Int = APP_SLOT_BASE - slot
    fun isAppSlot(id: Int): Boolean = id in APP_SLOT_BASE - AppKeys.SLOTS + 1..APP_SLOT_BASE
    fun slotOf(id: Int): Int = APP_SLOT_BASE - id
    private const val APP_SLOT_BASE = -100_000

    private fun spot(l: Float, t: Float, r: Float, b: Float, tl: Float, tt: Float, tr: Float, tb: Float) =
        HullSpot(HullBox(l, t, r, b), HullBox(tl, tt, tr, tb))

    private const val SPACE_TOP = 245.5f
    private const val DOCK_TOP = 299f
    private const val DOCK_MID = 339f

    private val VIEW = spot(62f, 341f, 122f, 376f, 61f, DOCK_MID, 124f, BELOW)

    /** Every key outside the letters, by id. */
    private val FIXED: Map<Int, HullSpot> = mapOf(
        KeyCode.SHIFT to spot(0f, 190f, 82f, 241f, 0f, 186f, 84f, SPACE_TOP),
        KeyCode.DELETE to spot(398f, 190f, 473f, 241f, 396f, 186f, WIDTH, SPACE_TOP),
        KeyCode.TAB to spot(0f, 244f, 82f, 297f, 0f, SPACE_TOP, 84f, DOCK_TOP),
        ','.code to spot(86f, 250f, 123f, 294f, 84f, SPACE_TOP, 125f, DOCK_TOP),
        KeyCode.SPACE to spot(126f, 250f, 349f, 295f, 125f, SPACE_TOP, 350.5f, DOCK_TOP),
        '.'.code to spot(352f, 250f, 392f, 294f, 350.5f, SPACE_TOP, 394f, DOCK_TOP),
        KeyCode.ENTER to spot(396f, 246f, 473f, 295f, 394f, SPACE_TOP, WIDTH, DOCK_TOP),
        KeyCode.ESCAPE to spot(0f, 300f, 59f, 338f, 0f, DOCK_TOP, 61f, DOCK_MID),
        KeyCode.TOGGLE_HOTSPOT to spot(62f, 304f, 135f, 337f, 61f, DOCK_TOP, 137f, DOCK_MID),
        KeyCode.DEV_SETTINGS to spot(139.5f, 303.5f, 181.5f, 336.5f, 137f, DOCK_TOP, 185f, DOCK_MID),
        KeyCode.TMUX_PREFIX to spot(0f, 341f, 59f, 389f, 0f, DOCK_MID, 61f, BELOW),
        KeyCode.VIEW_SYMBOLS to VIEW,
        KeyCode.VIEW_CHARACTERS to VIEW,
        KeyCode.IME_UI_MODE_MEDIA to spot(125f, 341f, 182f, 376f, 124f, DOCK_MID, 185f, BELOW),
        // Left and right meet in the middle of the ring; up and down take the space above and below.
        KeyCode.ARROW_UP to spot(210f, 301f, 265f, 324f, 211.5f, DOCK_TOP, 263.5f, 325f),
        KeyCode.ARROW_DOWN to spot(210f, 354f, 265f, 377f, 211.5f, 353f, 263.5f, BELOW),
        KeyCode.ARROW_LEFT to spot(187f, 316f, 221f, 362f, 185f, DOCK_TOP, RING_X, BELOW),
        KeyCode.ARROW_RIGHT to spot(254f, 316f, 288f, 362f, RING_X, DOCK_TOP, 290f, BELOW),
        appSlot(0) to spot(291f, 304f, 358f, 337f, 290f, DOCK_TOP, 360f, DOCK_MID),
        appSlot(1) to spot(355f, 304f, 412f, 337f, 360f, DOCK_TOP, 414f, DOCK_MID),
        appSlot(2) to spot(291f, 341f, 336f, 376f, 290f, DOCK_MID, 337.5f, BELOW),
        KeyCode.VOICE_INPUT to spot(339f, 341f, 412f, 376f, 337.5f, DOCK_MID, 414f, BELOW),
        KeyCode.CTRL to spot(416f, 304f, 454f, 376f, 414f, DOCK_TOP, WIDTH, BELOW),
    )

    /** The keys below the letters, row by row; the ring's up and down come before left and right. */
    private val SPACE_ROW = listOf(KeyCode.TAB, ','.code, KeyCode.SPACE, '.'.code, KeyCode.ENTER)
    private val DOCK = listOf(
        listOf(
            KeyCode.ESCAPE, KeyCode.TOGGLE_HOTSPOT, KeyCode.DEV_SETTINGS, KeyCode.ARROW_UP,
            appSlot(0), appSlot(1), KeyCode.CTRL,
        ),
        listOf(
            KeyCode.TMUX_PREFIX, 0, KeyCode.IME_UI_MODE_MEDIA, KeyCode.ARROW_DOWN, KeyCode.ARROW_LEFT,
            KeyCode.ARROW_RIGHT, appSlot(2), KeyCode.VOICE_INPUT,
        ),
    )

    /** A row of cells above the Shift row: how many, how far in it starts, and its top and bottom. */
    private class Row(val count: Int, val left: Float, val pitch: Float, val top: Float, val bottom: Float)

    private val LETTER_ROWS = listOf(
        Row(10, LETTERS_LEFT, PITCH, 70f, 121f),
        Row(9, LETTERS_LEFT + PITCH / 2, PITCH, 131f, 182f),
    )

    /** The first symbol page has a row of digits as well, so three rows share the same room. */
    private val DIGIT_ROWS = listOf(
        Row(10, LETTERS_LEFT, PITCH, 70f, 103.5f),
        Row(10, LETTERS_LEFT, PITCH, 109.5f, 143f),
        Row(9, LETTERS_LEFT + PITCH / 2, PITCH, 149f, 182f),
    )

    /** Letters between Shift and Delete, or symbols between the page key and Delete. */
    private const val LAST_ROW_COUNT = 7
    const val LAST_ROW_LEFT = LETTERS_LEFT + PITCH * 1.5f

    /** Where every key of [rows] (ids, see [idsOf]) sits, or null if this is not a hull board. */
    fun place(rows: List<List<Int>>): List<List<HullSpot>>? {
        if (rows.size < 6) return null
        val upper = when (rows.map { it.size }) {
            listOf(10, 9, 9, 5, 7, 8) -> LETTER_ROWS
            listOf(10, 10, 9, 9, 5, 7, 8) -> DIGIT_ROWS
            else -> return null
        }
        val below = rows.subList(upper.size + 1, rows.size)
        if (below[0] != SPACE_ROW || below[1] != DOCK[0]) return null
        if (below[2].withIndex().any { (i, id) -> if (i == 1) FIXED[id] !== VIEW else id != DOCK[1][i] }) return null

        val last = rows[upper.size]
        if (last.last() != KeyCode.DELETE) return null

        return buildList {
            for ((r, row) in upper.withIndex()) {
                val top = if (r == 0) KEYS_TOP + 6f else (upper[r - 1].bottom + row.top) / 2f
                val bottom = upper.getOrNull(r + 1)?.let { (row.bottom + it.top) / 2f } ?: 186f
                add(cells(row, top, bottom, toEdges = true))
            }
            add(
                buildList {
                    // Whatever leads the row (Shift, or the symbol pages' page key) sits in the dial.
                    add(FIXED.getValue(KeyCode.SHIFT))
                    addAll(cells(Row(LAST_ROW_COUNT, LAST_ROW_LEFT, PITCH, 190f, 241f), 186f, SPACE_TOP, toEdges = false))
                    add(FIXED.getValue(KeyCode.DELETE))
                },
            )
            for (row in below) add(row.map { FIXED.getValue(it) })
        }
    }

    private fun cells(row: Row, touchTop: Float, touchBottom: Float, toEdges: Boolean): List<HullSpot> =
        List(row.count) { i ->
            val left = row.left + i * row.pitch
            val right = left + row.pitch
            HullSpot(
                visible = HullBox(left + 1.5f, row.top, right - 1.5f, row.bottom),
                touch = HullBox(
                    if (toEdges && i == 0) 0f else left,
                    touchTop,
                    if (toEdges && i == row.count - 1) WIDTH else right,
                    touchBottom,
                ),
            )
        }

    /** The ids [place] works with: key codes, or [appSlot] for app keys. */
    fun idsOf(keyboard: TextKeyboard): List<List<Int>> = keyboard.arrangement.map { row ->
        row.map { key ->
            when (val data = key.data) {
                is AppKeyData -> appSlot(data.slot)
                is KeyData -> data.code
                else -> 0
            }
        }
    }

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
