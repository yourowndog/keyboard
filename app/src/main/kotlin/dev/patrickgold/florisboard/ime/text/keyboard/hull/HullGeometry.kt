package dev.patrickgold.florisboard.ime.text.keyboard.hull

import dev.patrickgold.florisboard.ime.keyboard.DefaultComputingEvaluator
import dev.patrickgold.florisboard.ime.keyboard.KeyData
import dev.patrickgold.florisboard.ime.keyboard.geometry.GeometryPreferences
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
 * How large the parts of the board are, in design units. Without arguments it is the sheet the board was designed on;
 * [of] makes it from the size settings.
 */
internal data class HullSizes(
    /** Heights: of one row of letters, the space row, one row of the dock, and the number row of the five-row board. */
    val letter: Float = LETTER,
    val space: Float = SPACE,
    val dock: Float = DOCK,
    val number: Float = DOCK,
    val gapOverSpace: Float = 0f,
    val gapUnderSpace: Float = 0f,
    val gapInDock: Float = 0f,
    val gapUnderDock: Float = 0f,
    /** Between two caps, half of it on each. Letters have no caps: there it only narrows what lights up under a finger. */
    val seamAcross: Float = 2.5f,
    val seamDown: Float = 2.5f,
    /** How far the keys of the space row stand in from both sides. */
    val inset: Float = 0f,
    /** Widths, as a share of the full one. */
    val letterWidth: Float = 1f,
    val dockWidth: Float = 1f,
) {
    companion object {
        /** A row of letters at 100%, and so any row at 100% that has its own height. */
        const val LETTER = 75f

        /** The space row while it follows the letters, and a row of the dock at the 75% it is delivered with. */
        const val SPACE = 58f
        const val DOCK = 53f
        private const val DOCK_PERCENT = 75f

        /**
         * The size settings as sizes on the sheet, for a board [width] wide, in the unit of [prefs]. 100% of a row is
         * [LETTER]; the overall height is not in here, because it is the size of a unit ([HullGeometry.BAR_PER_ROW]).
         */
        fun of(prefs: GeometryPreferences, width: Double, isDeck: Boolean = false): HullSizes {
            val p = prefs.sanitized()
            val down = HullGeometry.KEYS_TOP / (p.rowBaseHeightPx * HullGeometry.barPerRow(isDeck))
            val (leastLetter, leastRow) = if (isDeck) DECK_LEAST_LETTER to DECK_LEAST_ROW else LEAST_LETTER to LEAST_ROW
            val across = if (width > 0) HullGeometry.WIDTH / width else 0.0
            fun row(percent: Int, full: Float = LETTER) = (percent / 100f * full).coerceIn(leastRow, MOST_ROW)
            fun gap(length: Double) = (length * down).toFloat().coerceAtMost(MOST_GAP)
            val letter = row(p.alphaRowHeightPercent).coerceAtLeast(leastLetter)
            val dock = row(p.utilityRowHeightPercent, DOCK / DOCK_PERCENT * 100)
            return HullSizes(
                letter = letter,
                space = p.primaryActionRowHeightPercent?.let { row(it) } ?: (SPACE * letter / LETTER).coerceAtLeast(leastRow),
                dock = dock,
                number = p.numberRowHeightPercent?.let { row(it, DOCK / DOCK_PERCENT * 100) } ?: dock,
                gapOverSpace = gap(p.primaryActionGapAbovePx),
                gapUnderSpace = gap(p.primaryActionGapBelowPx + p.utilityGapAbovePx),
                gapInDock = gap(p.utilityGapWithinPx),
                gapUnderDock = gap(p.utilityGapBelowPx),
                // With the 2 dp they are delivered with, these come out as the seams of the design.
                seamAcross = (0.5f + (p.keySpacingHorizontalPx * across).toFloat()).coerceAtMost(MOST_SEAM),
                seamDown = (0.5f + (p.keySpacingVerticalPx * down).toFloat()).coerceAtMost(MOST_SEAM),
                inset = (p.primaryActionInsetHorizontalPx * across).toFloat().coerceAtMost(MOST_INSET),
                letterWidth = (p.alphaKeyWidthPercent / 100f).coerceIn(LEAST_WIDTH, 1f),
                dockWidth = (p.utilityKeyWidthPercent / 100f).coerceIn(LEAST_DOCK_WIDTH, 1f),
            )
        }

        /** Below these a key can't hold its sign: 60% for the letters and 40% for the other rows. */
        private const val LEAST_LETTER = 45f
        private const val LEAST_ROW = 28f

        /** The deck's signs shrink with their keys, so it goes down to 40% and 20%. */
        private const val DECK_LEAST_LETTER = 30f
        private const val DECK_LEAST_ROW = 14f
        private const val MOST_ROW = 160f
        private const val MOST_GAP = 60f
        private const val MOST_SEAM = 12f
        private const val MOST_INSET = 60f
        private const val LEAST_WIDTH = 0.6f

        /** Narrower, and Paste would come under the space bar. */
        private const val LEAST_DOCK_WIDTH = 0.85f
    }
}

/** Where the rows of one board begin and end on its sheet, in design units. */
internal class HullSheet(val sizes: HullSizes, docks: Int, hasNumbers: Boolean, isDeck: Boolean = false) {
    val numberTop = HullGeometry.KEYS_TOP + if (isDeck) 0 else 2
    val letter = sizes.letter * if (isDeck) DeckGeometry.LETTER else 1f

    /** The tops of the three letter rows. */
    val row1 = numberTop + if (hasNumbers) sizes.number else 0f
    val row2 = row1 + letter
    val row3 = row2 + letter
    val lettersEnd = row3 + letter + if (isDeck) 1.7f else 2f

    /** The keys of the space row, without the gaps around them. */
    val spaceTop = lettersEnd + sizes.gapOverSpace + if (isDeck) 4.2f else 0f
    val spaceBottom = spaceTop + sizes.space * if (isDeck) DeckGeometry.SPACE else 1f

    /** Where the frame's lower part begins: the dock, or the foot that closes a board without one. */
    val dockTop = spaceBottom + sizes.gapUnderSpace + if (isDeck) 4.4f else 0f

    val isDouble = docks > 1

    /** Top and bottom of each row of the dock. */
    val docks: List<ClosedFloatingPointRange<Float>> = List(docks) {
        if (isDeck) {
            val height = sizes.dock * DeckGeometry.DOCK
            val top = dockTop + 4.4f + it * (height + DeckGeometry.HAIR * sizes.seamDown + sizes.gapInDock)
            top..top + height
        } else {
            val top = dockTop + it * (sizes.dock + sizes.gapInDock)
            top..top + sizes.dock
        }
    }
    val bottom = (this.docks.lastOrNull()?.endInclusive ?: (dockTop + FOOT)) + sizes.gapUnderDock + if (isDeck) 1.9f else 0f

    /** The upper edge of the frame's lower part. The cells of a single row leave more room under the space bar. */
    val dockEdge = dockTop + if (docks == 1 && sizes.dock > 40f) 8f else 3f

    /** The key area's height in units, and how many times as tall as the smart bar that is. */
    val keysPerBar = (bottom - HullGeometry.KEYS_TOP) / HullGeometry.KEYS_TOP

    /** Top of letter row [r], 0 to 2. */
    fun letterRow(r: Int) = row1 + r * letter

    /** Bands without letters, digits or signs, where the picture may tear all the way. */
    val loose = listOf(row2 - 7..row2 + 4, row3 - 7..row3 + 4, lettersEnd - 12..lettersEnd + 2, dockTop - 1..bottom)

    private companion object {
        /** Height of the closing band under a board without a dock. */
        const val FOOT = 12f
    }
}

/** One board: its keys' ids row by row (see [HullGeometry.idsOf]), its sheet, and where each key is. */
internal class HullPlan(
    val rows: List<List<Int>>,
    val sheet: HullSheet,
    val spots: List<List<HullSpot>>,
    /** Drawn by [DeckArt] instead of [HullBoardArt]. */
    val isDeck: Boolean = false,
) {
    private val spaceRow = HullGeometry.spaceRowOf(rows)

    /** The rows of [rows]: the first with letters, the one with Shift and Delete, and the first of the dock. */
    val firstRow = spaceRow - 3
    val shiftRow = spaceRow - 1
    val dockRow = spaceRow + 1
    val hasNumbers get() = firstRow > 0
}

/**
 * Where every key of the hull board sits.
 *
 * The board is drawn on a sheet 475 units wide, one unit being about one dp on Sam's phone: the smart
 * bar owns 0 to [KEYS_TOP], the keys the rest. The row solver cannot express it (Tab nests inside
 * the dock's corner, and the letters keep whole rows while the frame around them thins and swells), so this
 * places the keys inside the window. How tall the rows are and what lies between them comes from the size
 * settings ([HullSizes]).
 *
 * Every [dev.patrickgold.florisboard.ime.keyboard.BoardShape] is a set of rows: three of letters, the space row, and
 * none, one or two rows in the dock. [place] knows them by their keys.
 *
 * Letters have no caps, so their whole tile is the key. Touch boxes leave no gap between
 * neighbours and reach the edges of the board.
 */
internal object HullGeometry {
    const val WIDTH = 475f
    const val KEYS_TOP = 50f

    /** The bottom of the sheet that the scenes are drawn on. A board's own is [HullSheet.bottom]. */
    const val SCENE_BOTTOM = 390f

    /**
     * The smart bar's height for a base row of 1. It puts the letters as high as
     * they were on the boards before, at the row heights Sam had set.
     */
    const val BAR_PER_ROW = 0.985f

    /** Distance from one letter to the next. */
    const val PITCH = 47.5f

    /** Presses that land under the last row, on the navigation area, still count. */
    const val BELOW = 46f

    private const val SIDE = PITCH * 1.5f

    /** Where a key that this app doesn't have goes: nowhere. */
    val HIDDEN = HullBox(0f, 0f, 0f, 0f).let { HullSpot(it, it) }

    /** As far as Sam's recorded commas reach, and left of every recorded press of space. */
    private const val COMMA = 56.75f

    /** The number pad: signs on the left at letter pitch, then three columns of digits half as wide again. */
    private const val PAD_LEFT = PITCH * 4
    private const val PAD_PITCH = PITCH * 1.5f

    /** The page key, 123 or ABC. */
    val PAGE_KEYS = setOf(KeyCode.VIEW_SYMBOLS, KeyCode.VIEW_CHARACTERS)

    /**
     * Left and right edge of each key in a dock of one row. The classic board had two rows here, and this is both in
     * one: every sign stands in the column its key had there, by the places of Sam's recorded taps. The quote is
     * under the full stop, the slash left of it, and @ left of the arrows. The dash was above the slash; it can't
     * be here, so it stands beside it.
     */
    private val ONE_ROW = mapOf(
        KeyCode.IME_UI_MODE_MEDIA to 74f..116f, KeyCode.ESCAPE to 74f..116f,
        '@'.code to 116f..153f, ':'.code to 153f..190f,
        KeyCode.ARROW_LEFT to 190f..237.5f, KeyCode.ARROW_RIGHT to 237.5f..285f,
        '-'.code to 285f..325f, '/'.code to 325f..362f, '\''.code to 362f..407f,
        KeyCode.CLIPBOARD_PASTE to 407f..443f, KeyCode.CTRL to 443f..WIDTH,
    )

    /**
     * The two rows, on the nine columns they had on the classic board. The arrows take the middle three in both rows:
     * Up, Down, Home and End stood around them, and Sam never used those.
     */
    private const val COLUMN = WIDTH / 9
    private val UPPER_ROW = mapOf(
        KeyCode.ESCAPE to 0..1, KeyCode.IME_UI_MODE_MEDIA to 1..2, ':'.code to 2..3,
        '-'.code to 6..7, '\''.code to 7..8, '?'.code to 8..9, '|'.code to 8..9,
    ).mapValues { (_, at) -> at.first * COLUMN..at.last * COLUMN } +
        mapOf(KeyCode.ARROW_LEFT to 3 * COLUMN..WIDTH / 2, KeyCode.ARROW_RIGHT to WIDTH / 2..6 * COLUMN)
    private val LOWER_ROW = mapOf(
        KeyCode.VIEW_SYMBOLS to 0..2, KeyCode.VIEW_CHARACTERS to 0..2, '@'.code to 2..3,
        '/'.code to 6..7, KeyCode.CLIPBOARD_PASTE to 7..8, KeyCode.CTRL to 8..9,
    ).mapValues { (_, at) -> at.first * COLUMN..at.last * COLUMN }

    /** The arrow cluster of the board whose arrows are the middle of one row. */
    private val CLUSTER = listOf(
        KeyCode.MOVE_START_OF_LINE, KeyCode.ARROW_LEFT, KeyCode.ARROW_UP,
        KeyCode.ARROW_DOWN, KeyCode.ARROW_RIGHT, KeyCode.MOVE_END_OF_LINE,
    )

    /** Keys of a dock row that no other row says where they are: as wide as each other. */
    private fun evenly(row: List<Int>) = row.withIndex().associate { (i, id) -> id to WIDTH * i / row.size..WIDTH * (i + 1) / row.size }

    /** Left and right edge of every key in the dock's row [d], or null if this is no dock of the hull's. */
    private fun dockEdges(docks: List<List<Int>>, d: Int): Map<Int, ClosedFloatingPointRange<Float>>? {
        val row = docks[d]
        val hasMod = KeyCode.TMUX_PREFIX in row
        val edges = when {
            docks.size == 1 && row.filter { it in CLUSTER } == CLUSTER -> evenly(row)
            docks.size == 1 -> ONE_ROW + if (hasMod) {
                mapOf(KeyCode.TMUX_PREFIX to 0f..40f, KeyCode.VIEW_SYMBOLS to 40f..74f, KeyCode.VIEW_CHARACTERS to 40f..74f)
            } else {
                mapOf(KeyCode.VIEW_SYMBOLS to 0f..74f, KeyCode.VIEW_CHARACTERS to 0f..74f)
            }
            d == 0 -> UPPER_ROW
            else -> LOWER_ROW + if (hasMod) {
                mapOf(KeyCode.TMUX_PREFIX to 0f..COLUMN, KeyCode.VIEW_SYMBOLS to COLUMN..2 * COLUMN, KeyCode.VIEW_CHARACTERS to COLUMN..2 * COLUMN)
            } else {
                emptyMap()
            }
        }
        val ids = row.filter { it != 0 }
        return edges.takeIf { ids.all(it::containsKey) && ids.toSet().size == ids.size }
    }

    /** The row with Tab, space and Enter, or -1. */
    fun spaceRowOf(rows: List<List<Int>>): Int =
        rows.indexOfFirst { it.firstOrNull() == KeyCode.TAB && it.lastOrNull() == KeyCode.ENTER && KeyCode.SPACE in it }

    /** What may stand in the space row besides Tab, space and Enter. */
    private val SPACE_ROW = setOf(
        KeyCode.TAB, KeyCode.SPACE, KeyCode.ENTER, ','.code, '.'.code, '0'.code, KeyCode.TMUX_PREFIX, KeyCode.CURSOR_JOYSTICK,
    ) + PAGE_KEYS

    /** Keys in the number row of the five-row board. */
    private const val NUMBER_COUNT = 13

    /**
     * Where every key of [rows] (ids, see [idsOf]) sits, or null if this is not a hull board. [widthOf] is how much
     * wider than usual the key at a row and place is to be; its neighbours make room.
     */
    fun place(
        rows: List<List<Int>>,
        sizes: HullSizes = HullSizes(),
        widthOf: (row: Int, index: Int) -> Float = { _, _ -> 1f },
    ): HullPlan? {
        if (DeckGeometry.isDeck(rows)) return DeckGeometry.place(rows, sizes, widthOf)
        val s = spaceRowOf(rows)
        val docks = rows.drop(s + 1)
        if (s !in 3..4 || docks.size > 2) return null
        val isPad = isPad(rows)
        if (rows.subList(s - 3, s).map { it.size } != if (isPad) listOf(8, 8, 7) else listOf(10, 9, 9)) return null
        if (s == 4 && rows[0].size != NUMBER_COUNT) return null
        if (rows[s - 1].last() != KeyCode.DELETE || !SPACE_ROW.containsAll(rows[s])) return null
        val edges = docks.indices.map { dockEdges(docks, it) ?: return null }

        val sheet = HullSheet(sizes, docks.size, hasNumbers = s == 4)
        val spots = buildList {
            if (s == 4) add(run(0f, WIDTH, List(NUMBER_COUNT) { widthOf(0, it) }).map { (l, r) -> box(sheet, l, r, sheet.numberTop, sheet.row1, KEYS_TOP) })
            for (r in 0..2) add(letterRow(sheet, r, isPad, hasRoof = r == 0 && s == 3) { widthOf(s - 3 + r, it) })
            add(spaceRow(sheet, rows[s], isPad, isLast = docks.isEmpty()) { widthOf(s, it) })
            docks.forEachIndexed { d, row -> add(dockRow(sheet, d, row, edges[d]) { widthOf(s + 1 + d, it) }) }
        }
        return HullPlan(rows, sheet, spots)
    }

    /** Neighbours from [left] to [right], as wide as [widths] in proportion. */
    fun run(left: Float, right: Float, widths: List<Float>): List<Pair<Float, Float>> {
        val unit = (right - left) / widths.sum()
        var x = left
        return widths.map { width -> (x to x + width * unit).also { x = it.second } }
    }

    private fun box(sheet: HullSheet, l: Float, r: Float, top: Float, bottom: Float, touchTop: Float = top): HullSpot {
        val (dx, dy) = sheet.sizes.seamAcross / 2 to sheet.sizes.seamDown / 2
        return HullSpot(HullBox(l + dx, top + dy, r - dx, bottom - dy), HullBox(l, touchTop, r, bottom))
    }

    private fun letterRow(sheet: HullSheet, r: Int, isPad: Boolean, hasRoof: Boolean, widthOf: (Int) -> Float): List<HullSpot> {
        val top = sheet.letterRow(r)
        val bottom = if (r == 2) sheet.lettersEnd else top + sheet.letter
        // The top row starts at the smart bar.
        val touchTop = if (hasRoof) KEYS_TOP else top
        // Shift and Delete, in the frame, take the room that the last row leaves; the other rows' ends just reach out for it.
        val count = if (isPad) 0 else intArrayOf(10, 9, 7)[r]
        val ends = r == 2
        val base = if (isPad) {
            if (ends) listOf(SIDE, SIDE, PITCH) + List(3) { PAD_PITCH } + SIDE
            else List(4) { PITCH } + List(3) { PAD_PITCH } + SIDE
        } else {
            List(count) { PITCH }
        }
        val first = if (ends && !isPad) 1 else 0
        val widths = base.mapIndexed { i, w -> w * widthOf(i + first) }
        val room = when {
            isPad -> WIDTH
            ends -> 7 * PITCH
            else -> WIDTH
        }
        val total = if (isPad) WIDTH else (widths.sum() * sheet.sizes.letterWidth).coerceAtMost(room)
        val keys = run((WIDTH - total) / 2, (WIDTH + total) / 2, widths).map { (l, r) -> box(sheet, l, r, top, bottom, touchTop) }
        if (isPad) return keys
        if (!ends) {
            // What is left beside A and L belongs to them.
            return keys.mapIndexed { i, key ->
                when (i) {
                    0 -> key.copy(touch = key.touch.copy(left = 0f))
                    count - 1 -> key.copy(touch = key.touch.copy(right = WIDTH))
                    else -> key
                }
            }
        }
        // Not wider than this, or it would stand under the letters: Shift's shape is the frame's.
        val (l, r2) = maxOf(keys.first().touch.left, SIDE) to minOf(keys.last().touch.right, WIDTH - SIDE)
        return listOf(box(sheet, 0f, l, top, bottom)) + keys + box(sheet, r2, WIDTH, top, bottom)
    }

    private fun spaceRow(sheet: HullSheet, ids: List<Int>, isPad: Boolean, isLast: Boolean, widthOf: (Int) -> Float): List<HullSpot> {
        val isCrowded = ids.size > 5 && !isPad
        val widths = ids.mapIndexed { i, id ->
            widthOf(i) * when (id) {
                KeyCode.TAB, KeyCode.ENTER -> SIDE
                ','.code -> if (isCrowded) PITCH else COMMA
                KeyCode.SPACE -> 0f
                '0'.code -> PAD_PITCH
                '.'.code -> if (isPad) PAD_PITCH else PITCH
                else -> PITCH
            }
        }
        val inset = sheet.sizes.inset
        val band = WIDTH - 2 * inset
        // Space takes what the others leave, and never less than a quarter.
        val fixed = widths.sum()
        val k = minOf(1f, band * 3 / 4 / fixed)
        val cells = run(inset, WIDTH - inset, widths.mapIndexed { i, w -> if (ids[i] == KeyCode.SPACE) band - fixed * k else w * k })
        return cells.mapIndexed { i, (l, r) ->
            val spot = box(sheet, l, r, sheet.spaceTop, sheet.spaceBottom)
            // The gaps above and below are the keys' own, and so are the ends of the row.
            spot.copy(
                touch = HullBox(
                    if (i == 0) 0f else l, sheet.lettersEnd, if (i == cells.lastIndex) WIDTH else r,
                    if (isLast) sheet.bottom + BELOW else sheet.dockTop,
                ),
            )
        }
    }

    private fun dockRow(
        sheet: HullSheet, d: Int, row: List<Int>, edges: Map<Int, ClosedFloatingPointRange<Float>>, widthOf: (Int) -> Float,
    ): List<HullSpot> {
        // Left to right, whatever stands where. Two rows of arrows have a gap under them that belongs to none of the lower row.
        val order = row.indices.filter { row[it] != 0 }.sortedBy { edges.getValue(row[it]).start }
        val widths = order.map { edges.getValue(row[it]).let { at -> at.endInclusive - at.start } * widthOf(it) }
        val gap = (1 until order.size).firstOrNull { edges.getValue(row[order[it]]).start > edges.getValue(row[order[it - 1]]).endInclusive + 1 }
        val left = if (gap == null) null else run(0f, 3 * COLUMN, widths.take(gap))
        val cells = left?.plus(run(6 * COLUMN, WIDTH, widths.drop(gap!!))) ?: run(0f, WIDTH, widths)
        val top = sheet.docks[d].start
        val isLast = d == sheet.docks.lastIndex
        val bottom = sheet.docks[d].endInclusive
        val k = sheet.sizes.dockWidth
        fun narrowed(x: Float) = if (x <= 0f || x >= WIDTH) x else WIDTH / 2 + (x - WIDTH / 2) * k
        val places = arrayOfNulls<HullSpot>(row.size)
        order.forEachIndexed { i, key ->
            val (l, r) = cells[i].let { (l, r) -> narrowed(l) to narrowed(r) }
            val isTall = sheet.isDouble && d == 0 && (row[key] == KeyCode.ARROW_LEFT || row[key] == KeyCode.ARROW_RIGHT)
            val end = if (isTall) sheet.docks.last().endInclusive else bottom
            val spot = box(sheet, l, r, if (d == 0) sheet.dockEdge else top, end)
            places[key] = HullSpot(
                spot.visible.copy(top = if (d == 0) sheet.dockEdge else spot.visible.top, bottom = if (end >= sheet.docks.last().endInclusive) sheet.bottom else spot.visible.bottom),
                HullBox(l, top, r, if (isLast || isTall) sheet.bottom + BELOW else sheet.docks[d + 1].start),
            )
        }
        return places.map { it ?: HIDDEN }
    }

    /** Whether these are the ids of the page with the number pad. */
    fun isPad(rows: List<List<Int>>): Boolean = rows.firstOrNull()?.let { it.size == 8 && it[4] == '1'.code } == true

    /**
     * The ids [place] works with: key codes, or 0 for a key this app doesn't have. The dock differs
     * between a terminal and everything else ([TerminalSelector]).
     */
    fun idsOf(keyboard: TextKeyboard, isTerminal: Boolean): List<List<Int>> = keyboard.arrangement.map { row ->
        row.map { key ->
            val data = (key.data as? TerminalSelector)?.let { it.pick(isTerminal) } ?: key.data
            // The digits of the number row are selectors too: another sign with Shift.
            (data as? KeyData ?: data.takeIf { it !is TerminalSelector }?.compute(DefaultComputingEvaluator))?.code ?: 0
        }
    }

    fun planOf(keyboard: TextKeyboard, isTerminal: Boolean, sizes: HullSizes = HullSizes(), widthOf: (Int, Int) -> Float = { _, _ -> 1f }) =
        place(idsOf(keyboard, isTerminal), sizes, widthOf)

    fun isHull(keyboard: TextKeyboard): Boolean = planOf(keyboard, isTerminal = false) != null

    fun isDeck(keyboard: TextKeyboard): Boolean = DeckGeometry.isDeck(idsOf(keyboard, isTerminal = false))

    /** The smart bar's height over [keyboard] for a base row of 1. */
    fun barPerRow(keyboard: TextKeyboard): Float = barPerRow(isDeck(keyboard))

    fun barPerRow(isDeck: Boolean): Float = if (isDeck) DeckGeometry.BAR_PER_ROW else BAR_PER_ROW

    /** Writes the bounds of [plan] onto the keys of [keyboard], in px. */
    fun applyTo(keyboard: TextKeyboard, plan: HullPlan, width: Float, height: Float) {
        val scale = HullScale(width, height, bottom = plan.sheet.bottom)
        for ((r, row) in plan.spots.withIndex()) {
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
    bottom: Float = HullGeometry.SCENE_BOTTOM,
    /** How far down the surface the sheet begins, in px. */
    val offset: Float = 0f,
) {
    // Android may lay the keyboard out without any height for a moment. Counted as one px, so that what is
    // drawn in proportion to these never comes out as infinite.
    val sx = width.coerceAtLeast(1f) / HullGeometry.WIDTH
    val sy = height.coerceAtLeast(1f) / (bottom - top)
    val u = min(sx, sy)

    fun x(x: Float) = x * sx
    fun y(y: Float) = (y - top) * sy + offset
}
