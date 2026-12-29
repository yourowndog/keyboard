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

    /** Where a key that this app doesn't have goes: nowhere. */
    private val HIDDEN = HullBox(0f, 0f, 0f, 0f).let { HullSpot(it, it) }

    private val TAB = spot(0f, SPACE_TOP, SIDE, DOCK_TOP)

    /** As far as Sam's recorded commas reach, and left of every recorded press of space. */
    private const val COMMA_RIGHT = 128f
    private val COMMA = spot(SIDE, SPACE_TOP, COMMA_RIGHT, DOCK_TOP)
    private val PERIOD = spot(RIGHT - PITCH, SPACE_TOP, RIGHT, DOCK_TOP)
    private val ENTER = spot(RIGHT, SPACE_TOP, WIDTH, DOCK_TOP)
    private fun space(left: Float, right: Float) = spot(left, SPACE_TOP, right, DOCK_TOP)

    /** The page key, 123 or ABC, wherever the keys below say it is. */
    private val PAGE_KEYS = setOf(KeyCode.VIEW_SYMBOLS, KeyCode.VIEW_CHARACTERS)

    /** Where the page key ends and Emoji, or Escape, begins. */
    private const val PAGE_RIGHT = 74f
    private val CORNER = dock(PAGE_RIGHT, 116f)

    /**
     * The dock's keys that are the same in every app. The classic board had two rows here, and this is both in
     * one: every sign stands in the column its key had there, by the places of Sam's recorded taps. The quote is
     * under the full stop, the slash left of it, and @ left of the arrows. The dash was above the slash; it can't
     * be here, so it stands beside it.
     */
    private val DOCK = mapOf(
        '@'.code to dock(116f, 153f),
        ':'.code to dock(153f, PITCH * 4),
        KeyCode.ARROW_LEFT to dock(PITCH * 4, PITCH * 5),
        KeyCode.ARROW_RIGHT to dock(PITCH * 5, PITCH * 6),
        '-'.code to dock(PITCH * 6, 325f),
        '/'.code to dock(325f, 362f),
        '\''.code to dock(362f, 407f),
        KeyCode.CLIPBOARD_PASTE to dock(407f, 443f),
        KeyCode.CTRL to dock(443f, WIDTH),
    )
    private val TEXT_DOCK = mapOf(KeyCode.IME_UI_MODE_MEDIA to CORNER)
    private val TERMINAL_DOCK = mapOf(KeyCode.TMUX_PREFIX to dock(0f, 40f), KeyCode.ESCAPE to CORNER)
    private val SHIFT = spot(0f, ROW_3, SIDE, SPACE_TOP)
    private val DELETE = spot(RIGHT, ROW_3, WIDTH, SPACE_TOP)

    /** A row of equal cells: how many, how far in it starts, and its top. */
    private class Row(val count: Int, val left: Float, val top: Float)

    private val UPPER = listOf(Row(10, 0f, ROW_1), Row(9, PITCH / 2, ROW_2))

    /** Letters between Shift and Delete, or signs between the page key and Delete. */
    private const val LAST_ROW_COUNT = 7

    /** The number pad: signs on the left at letter pitch, then three columns of digits half as wide again. */
    private const val PAD_LEFT = PITCH * 4
    private const val PAD_PITCH = PITCH * 1.5f
    private const val PAD_ZERO = PAD_LEFT + PAD_PITCH

    /** Where every key of [rows] (ids, see [idsOf]) sits, or null if this is not a hull board. */
    fun place(rows: List<List<Int>>): List<List<HullSpot>>? {
        val isPad = isPad(rows)
        if (rows.size != 5) return null
        val (last, space, dock) = rows.takeLast(3)
        val sizes = if (isPad) listOf(8, 8, 7, 6, DOCK_COUNT) else listOf(10, 9, 9, 5, DOCK_COUNT)
        if (rows.map { it.size } != sizes) return null
        val lower = if (isPad) {
            listOf(KeyCode.TAB, ','.code, KeyCode.SPACE, '0'.code, '.'.code, KeyCode.ENTER)
        } else {
            listOf(KeyCode.TAB, ','.code, KeyCode.SPACE, '.'.code, KeyCode.ENTER)
        }
        if (last.last() != KeyCode.DELETE || space != lower) return null

        val isTerminal = KeyCode.TMUX_PREFIX in dock
        val dockSpots = DOCK + if (isTerminal) TERMINAL_DOCK else TEXT_DOCK
        if ((dockSpots.keys - dock.toSet()).isNotEmpty()) return null
        return buildList {
            if (isPad) {
                for (top in listOf(ROW_1, ROW_2)) {
                    val touchTop = if (top == ROW_1) KEYS_TOP else top
                    val bottom = top + ROW_2 - ROW_1
                    add(
                        List(4) { cell(it * PITCH, (it + 1) * PITCH, top, bottom, touchTop) } +
                            padRow(top, bottom, touchTop) + cell(RIGHT, WIDTH, top, bottom, touchTop),
                    )
                }
                add(
                    listOf(SHIFT, cell(SIDE, PITCH * 3, ROW_3, SPACE_TOP), cell(PITCH * 3, PAD_LEFT, ROW_3, SPACE_TOP)) +
                        padRow(ROW_3, SPACE_TOP) + DELETE,
                )
                add(
                    listOf(
                        TAB, COMMA, space(COMMA_RIGHT, PAD_ZERO), spot(PAD_ZERO, SPACE_TOP, PAD_ZERO + PAD_PITCH, DOCK_TOP),
                        spot(PAD_ZERO + PAD_PITCH, SPACE_TOP, RIGHT, DOCK_TOP), ENTER,
                    ),
                )
            } else {
                UPPER.forEachIndexed { r, row -> add(cells(row, UPPER.getOrNull(r + 1)?.top ?: ROW_3)) }
                // Whatever leads the row (Shift, or the symbol pages' page key) sits in the frame.
                add(listOf(SHIFT) + cells(Row(LAST_ROW_COUNT, SIDE, ROW_3), SPACE_TOP) + DELETE)
                add(listOf(TAB, COMMA, space(COMMA.touch.right, PERIOD.touch.left), PERIOD, ENTER))
            }
            add(
                dock.map { id ->
                    when (id) {
                        0 -> HIDDEN
                        in PAGE_KEYS -> dock(if (isTerminal) 40f else 0f, PAGE_RIGHT)
                        else -> dockSpots[id] ?: return null
                    }
                },
            )
        }
    }

    /** Dock keys in the layout file. MOD is only there in a terminal. */
    private const val DOCK_COUNT = 12

    /** Whether these are the ids of the page with the number pad. */
    fun isPad(rows: List<List<Int>>): Boolean = rows.firstOrNull()?.getOrNull(4) == '1'.code

    private fun cell(l: Float, r: Float, top: Float, bottom: Float, touchTop: Float = top) =
        spot(l, top, r, bottom).copy(touch = HullBox(l, touchTop, r, bottom))

    private fun padRow(top: Float, bottom: Float, touchTop: Float = top) = List(3) {
        cell(PAD_LEFT + it * PAD_PITCH, PAD_LEFT + (it + 1) * PAD_PITCH, top, bottom, touchTop)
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

    /**
     * The ids [place] works with: key codes, or 0 for a key this app doesn't have. The dock differs
     * between a terminal and everything else ([TerminalSelector]).
     */
    fun idsOf(keyboard: TextKeyboard, isTerminal: Boolean): List<List<Int>> = keyboard.arrangement.map { row ->
        row.map { key ->
            val data = (key.data as? TerminalSelector)?.let { it.pick(isTerminal) } ?: key.data
            (data as? KeyData)?.code ?: 0
        }
    }

    fun isHull(keyboard: TextKeyboard): Boolean = place(idsOf(keyboard, isTerminal = false)) != null

    /** Writes the hull's bounds onto the keys of [keyboard], in px. False if it is not a hull board. */
    fun applyTo(keyboard: TextKeyboard, width: Float, height: Float, isTerminal: Boolean): Boolean {
        val spots = place(idsOf(keyboard, isTerminal)) ?: return false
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
    // Android may lay the keyboard out without any height for a moment. Counted as one px, so that what is
    // drawn in proportion to these never comes out as infinite.
    val sx = width.coerceAtLeast(1f) / HullGeometry.WIDTH
    val sy = height.coerceAtLeast(1f) / (bottom - top)
    val u = min(sx, sy)

    fun x(x: Float) = x * sx
    fun y(y: Float) = (y - top) * sy
}
