package dev.patrickgold.florisboard.ime.text.keyboard.hull

import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullGeometry.WIDTH

/**
 * Where the keys of the command deck ([dev.patrickgold.florisboard.ime.keyboard.BoardShape.DECK]) sit. All numbers were
 * measured in the picture Sam sent on 2026-12-31, on the sheet of [HullGeometry]. Only the rows of letters are not as in
 * the picture: since 2027-01-02 the plates are half as high, which made the letters larger and the board shorter.
 *
 * A letter is a face with a plate over it. The plate shows what holding the letter types; both together are one key.
 */
internal object DeckGeometry {
    /** A row of letters, 77.1 in the picture, for a row of [HullSizes] of 1. */
    const val LETTER = 68f / HullSizes.LETTER

    /** A row of the picture, for a row of [HullSizes] of 1. */
    const val SPACE = 52.2f / HullSizes.SPACE
    const val DOCK = 44.1f / HullSizes.DOCK

    /** The line between the dock's rows, for a seam of 1. */
    const val HAIR = 0.68f

    /** Makes a unit as high as it is wide on Sam's phone at a keyboard height of 100%. */
    const val BAR_PER_ROW = 1.118f

    /** The seams of the picture are a little wider than those of the hull: in the letters, and in the space row. */
    private const val LETTER_SEAM = 0.4f
    private const val SPACE_SEAM = 1.7f

    /** Share of a letter's tile that its plate takes, without the seam between them. In the picture it was 0.382. */
    private const val PLATE = 0.228f

    /** The seam between a plate and its letter, as a share of the one between two rows: the two are one key. */
    private const val PLATE_SEAM = 0.6f

    /** How far, as a share of the plate, a tap may come down on the plate below a letter and still mean that letter. */
    const val REACH = 0.5f

    private const val SIDE = 71.25f

    /** Left and right edge of what is drawn, in the dock: the upper row, and the lower one. */
    private val UPPER = mapOf(
        KeyCode.VIEW_SYMBOLS to (3f to 103.8f), KeyCode.VIEW_CHARACTERS to (3f to 103.8f), ':'.code to (109f to 153.3f),
        KeyCode.MOVE_START_OF_LINE to (166.4f to 212.5f), KeyCode.ARROW_UP to (214.5f to 260.5f), KeyCode.MOVE_END_OF_LINE to (262.5f to 308.6f),
        '-'.code to (321.7f to 366f), '\''.code to (368.3f to 412.6f), KeyCode.CTRL to (417.4f to 472f),
    )
    private val LOWER = mapOf(
        KeyCode.TMUX_PREFIX to (3f to 103.8f), '@'.code to (109f to 153.3f),
        KeyCode.ARROW_LEFT to (166.4f to 212.5f), KeyCode.ARROW_DOWN to (214.5f to 260.5f), KeyCode.ARROW_RIGHT to (262.5f to 308.6f),
        '/'.code to (321.7f to 366f), KeyCode.CLIPBOARD_PASTE to (368.3f to 412.6f),
    )

    /** The keys of the arrow cluster, by row. */
    val CLUSTER = listOf(
        listOf(KeyCode.MOVE_START_OF_LINE, KeyCode.ARROW_UP, KeyCode.MOVE_END_OF_LINE),
        listOf(KeyCode.ARROW_LEFT, KeyCode.ARROW_DOWN, KeyCode.ARROW_RIGHT),
    )

    /** Whether [rows] are those of a deck: only it has Home in one row and MOD in the next. */
    fun isDeck(rows: List<List<Int>>): Boolean = rows.size == 6 &&
        rows[4].size == 8 && UPPER.keys.containsAll(rows[4]) && rows[5].size == LOWER.size && LOWER.keys.containsAll(rows[5])

    fun place(rows: List<List<Int>>, sizes: HullSizes, widthOf: (row: Int, index: Int) -> Float): HullPlan? {
        val isPad = HullGeometry.isPad(rows)
        if (rows.subList(0, 3).map { it.size } != if (isPad) listOf(8, 8, 7) else listOf(10, 9, 9)) return null
        if (rows[2].last() != KeyCode.DELETE || HullGeometry.spaceRowOf(rows) != 3) return null
        val sheet = HullSheet(sizes, docks = 2, hasNumbers = false, isDeck = true)
        val spots = List(3) { r -> letterRow(sheet, r, isPad, hasPlates = rows[2].first() == KeyCode.SHIFT) { widthOf(r, it) } } +
            listOf(spaceRow(sheet, rows[3], isPad) { widthOf(3, it) }) +
            listOf(UPPER, LOWER).mapIndexed { d, edges -> dockRow(sheet, d, rows[4 + d], edges) }
        return HullPlan(rows, sheet, spots, isDeck = true)
    }

    /** Top and bottom of the caps in letter row [r], and how high the plate over a letter is. */
    fun tileTop(sheet: HullSheet, r: Int) = sheet.letterRow(r) + (sheet.sizes.seamDown - 2.5f) / 2 + 0.4f
    fun tileBottom(sheet: HullSheet, r: Int) = sheet.letterRow(r) + sheet.letter - (sheet.sizes.seamDown - 2.5f) / 2 - 2.5f
    fun plateBottom(sheet: HullSheet, r: Int) = tileTop(sheet, r).let { it + (tileBottom(sheet, r) - it - seam(sheet)) * PLATE }
    fun faceTop(sheet: HullSheet, r: Int) = plateBottom(sheet, r) + seam(sheet)
    private fun seam(sheet: HullSheet) = sheet.sizes.seamDown * PLATE_SEAM + 0.3f

    private fun letterRow(sheet: HullSheet, r: Int, isPad: Boolean, hasPlates: Boolean, widthOf: (Int) -> Float): List<HullSpot> {
        val ends = r == 2
        val pitch = HullGeometry.PITCH
        val base = when {
            isPad && ends -> listOf(SIDE, SIDE, pitch) + List(3) { pitch * 1.5f } + SIDE
            isPad -> List(4) { pitch } + List(3) { pitch * 1.5f } + SIDE
            else -> List(intArrayOf(10, 9, 7)[r]) { pitch }
        }
        val first = if (ends && !isPad) 1 else 0
        val widths = base.mapIndexed { i, w -> w * widthOf(i + first) }
        val total = if (isPad) WIDTH else (widths.sum() * sheet.sizes.letterWidth).coerceAtMost(if (ends) 7 * pitch else WIDTH)
        val half = (sheet.sizes.seamAcross + LETTER_SEAM) / 2
        val (top, bottom) = tileTop(sheet, r) to tileBottom(sheet, r)
        // A thumb that comes down low lands on the plate under the letter it meant.
        val reach = if (!hasPlates) 0f else (plateBottom(sheet, r) - top) * REACH
        val touchTop = if (r == 0) HullGeometry.KEYS_TOP else sheet.letterRow(r) + reach
        val touchBottom = if (r == 2) sheet.lettersEnd else sheet.letterRow(r + 1) + reach
        fun key(l: Float, right: Float, visibleTop: Float) = HullSpot(
            HullBox(maxOf(l + half, MARGIN), visibleTop, minOf(right - half, WIDTH - MARGIN), bottom), HullBox(l, touchTop, right, touchBottom),
        )
        // Only the letters have plates.
        val faceTop = if (hasPlates) faceTop(sheet, r) else top
        val keys = HullGeometry.run((WIDTH - total) / 2, (WIDTH + total) / 2, widths).map { (l, right) -> key(l, right, faceTop) }
        if (isPad) return if (ends) listOf(side(keys.first())) + keys.subList(1, 6) + side(keys.last()) else keys
        // What is left beside the ends of a row belongs to them, or to Shift and Delete.
        if (ends) {
            val (l, right) = maxOf(keys.first().touch.left, SIDE) to minOf(keys.last().touch.right, WIDTH - SIDE)
            return listOf(side(key(0f, l, top))) + keys + side(key(right, WIDTH, top))
        }
        return keys.mapIndexed { i, key ->
            when (i) {
                0 -> key.copy(touch = key.touch.copy(left = 0f))
                keys.lastIndex -> key.copy(touch = key.touch.copy(right = WIDTH))
                else -> key
            }
        }
    }

    /** Shift and Delete stand in from the edge of the board as far as the keys under them. */
    private fun side(spot: HullSpot) = spot.copy(
        visible = spot.visible.copy(left = maxOf(spot.visible.left, EDGE), right = minOf(spot.visible.right, WIDTH - EDGE)),
    )

    private fun spaceRow(sheet: HullSheet, ids: List<Int>, isPad: Boolean, widthOf: (Int) -> Float): List<HullSpot> {
        val widths = ids.mapIndexed { i, id ->
            widthOf(i) * when (id) {
                KeyCode.TAB, KeyCode.ENTER -> 79f
                KeyCode.SPACE -> 0f
                else -> if (isPad) 62f else 47.9f
            }
        }
        val inset = sheet.sizes.inset
        val band = WIDTH - 2 * inset
        val fixed = widths.sum()
        val k = minOf(1f, band * 3 / 4 / fixed)
        val cells = HullGeometry.run(inset, WIDTH - inset, widths.mapIndexed { i, w -> if (ids[i] == KeyCode.SPACE) band - fixed * k else w * k })
        val half = (sheet.sizes.seamAcross + SPACE_SEAM) / 2
        return cells.mapIndexed { i, (l, r) ->
            HullSpot(
                HullBox(if (i == 0) l + EDGE else l + half, sheet.spaceTop, if (i == cells.lastIndex) r - EDGE else r - half, sheet.spaceBottom),
                // The gaps above and below are the keys' own, and so are the ends of the row.
                HullBox(if (i == 0) 0f else l, sheet.lettersEnd, if (i == cells.lastIndex) WIDTH else r, sheet.dockTop),
            )
        }
    }

    private fun dockRow(sheet: HullSheet, d: Int, row: List<Int>, edges: Map<Int, Pair<Float, Float>>): List<HullSpot> {
        val k = sheet.sizes.dockWidth
        val shrink = (sheet.sizes.seamAcross - 2.5f) / 2
        fun narrowed(x: Float) = WIDTH / 2 + (x - WIDTH / 2) * k
        // CTRL is as high as both rows, and the neighbour of the lower one too.
        val drawn = row.map { edges.getValue(it) }
        val right = drawn + listOfNotNull(UPPER.getValue(KeyCode.CTRL).takeIf { d == 1 })
        val middle = (sheet.docks[0].endInclusive + sheet.docks[1].start) / 2
        return row.mapIndexed { i, id ->
            val (l, r) = drawn[i]
            val isTall = id == KeyCode.CTRL
            HullSpot(
                HullBox(narrowed(l) + shrink, sheet.docks[d].start, narrowed(r) - shrink, sheet.docks[if (isTall) 1 else d].endInclusive),
                HullBox(
                    if (i == 0) 0f else narrowed((drawn[i - 1].second + l) / 2), if (d == 0) sheet.dockTop else middle,
                    if (i == right.lastIndex) WIDTH else narrowed((r + right[i + 1].first) / 2),
                    if (d == 0 && !isTall) middle else sheet.bottom + HullGeometry.BELOW,
                ),
            )
        }
    }

    /** The outer keys stand in from the edge of the board: the letters a little, everything else some more. */
    private const val MARGIN = 2.1f
    private const val EDGE = 3f
}
