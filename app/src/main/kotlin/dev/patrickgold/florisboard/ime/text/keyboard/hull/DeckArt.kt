package dev.patrickgold.florisboard.ime.text.keyboard.hull

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.lerp
import dev.patrickgold.florisboard.ime.input.InputShiftState
import dev.patrickgold.florisboard.ime.keyboard.KeyboardMode
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.keyboard.CtrlReveal
import dev.patrickgold.florisboard.ime.text.keyboard.DeleteSwipeReadout
import dev.patrickgold.florisboard.ime.text.keyboard.SPACE_DOT_COUNT
import dev.patrickgold.florisboard.ime.text.keyboard.SpaceStatus
import dev.patrickgold.florisboard.ime.text.keyboard.TextKey
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyboard
import dev.patrickgold.florisboard.ime.text.keyboard.deleteSwipeLitDots
import dev.patrickgold.florisboard.ime.theme.lcars.BoardMotion
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** The colours of the command deck, taken from Sam's picture of it. */
internal object DeckPaint {
    /** What was drawn there in Oxanium; the word on the space bar is in the phone's own sans. */
    val TYPE = HullType(words = "Oxanium-SemiBold", wordScale = 1f, letters = "Oxanium-Regular", letterScale = 1f, digits = "", digitScale = 1f)

    val FIELD = Color.Black

    /** Light caps, and the light along their upper edge. */
    val KEY = Color(0xFF6D7583)
    val EDGE = Color(0xFF818997)
    val FACE = Color(0xFF606773)
    val BAR = Color(0xFF69717E)
    val INK = Color(0xFF030407)

    /** The plates over the letters, the dark caps, and what stands on both. */
    val PLATE = Color(0xFF161920)
    val CELL = Color(0xFF1D2128)
    val SIGN = Color(0xFFA2A6B2)
    val WORD = Color(0xFFA8AEB8)

    /** Shift and Delete. */
    val SLATE = Color(0xFF262A35)
    val SLATE_EDGE = Color(0xFF3D414D)
    val SLOT = Color(0xFF151922)
    val RING = Color(0xFF386579)
    val RULE = Color(0xFF9C453D)

    /** What is cut into the space bar. */
    val CUT = Color(0xFF262B36)
    val STATUS = Color(0xFF272D39)
    val GRILLE = Color(0xFF222833)
    val HOLE = Color(0xFF2A414D)
    val HOLE_LIT = Color(0xFF2B6F8D)

    /** The arrows' panel. */
    val PANEL = Color(0xFF1C1F27)
    val WELL = Color(0xFF12151A)
    val RIM = Color(0xFF2A2D39)
    val PIT = Color(0xFF15161B)
    val LAMP = Color(0xFF2F3340)

    val CYAN = Color(0xFF45C4FC)
    val CORAL = Color(0xFFFF5836)
    val CORAL_EDGE = Color(0xFFFF7656)
    val CORAL_LINE = Color(0xFF4C1F28)
    val GLYPH = Color(0xFFFB6243)

    // The smart bar.
    val TICK = Color(0xFFFE593A)
    val BUTTON = Color(0xFF20242B)
    val BUTTON_RIM = Color(0xFF373B46)
    val FRAME = Color(0xFF191C23)
    val WINDOW = Color(0xFF0E0F13)
    val SIDE = Color(0xFF6C6F79)
    val FIX = Color(0xFFE05F42)
    val LINE = Color(0xFF24272F)

    /** Under a finger, on a light cap and on a dark one. */
    fun pressed(rest: Color): Color = lerp(rest, Color.White, if (rest == CORAL) 0.35f else if (rest in DARK) 0.22f else 0.5f)
    private val DARK = setOf(PLATE, CELL, SLATE, PIT, BUTTON)
}

/** SVG path data of a box with a corner radius for each corner, from the top left one clockwise. */
internal fun roundBox(l: Float, t: Float, r: Float, b: Float, tl: Float = 0f, tr: Float = 0f, br: Float = 0f, bl: Float = 0f): String {
    fun turn(radius: Float, x: Float, y: Float) = if (radius > 0f) "A$radius $radius 0 0 1 $x $y" else ""
    return "M${l + tl} ${t}H${r - tr}${turn(tr, r, t + tr)}V${b - br}${turn(br, r - br, b)}H${l + bl}${turn(bl, l, b - bl)}V${t + tl}${turn(tl, l + tl, t)}Z"
}

internal fun roundBox(l: Float, t: Float, r: Float, b: Float, all: Float) = roundBox(l, t, r, b, all, all, all, all)

/** A cap in [color] with a lit upper edge. */
internal fun HullPen.lit(cap: Path, color: Color, edge: Color, depth: Float = 1.9f) {
    fill(cap, edge)
    val lower = Path().apply { addPath(cap, Offset(0f, depth * scale.sy)) }
    fill(Path().apply { op(cap, lower, PathOperation.Intersect) }, color)
}

/** A light with a glow around it. */
internal fun HullPen.lamp(x: Float, y: Float, r: Float, color: Color) {
    dot(x, y, r * 2f, color.copy(alpha = 0.12f))
    dot(x, y, r * 1.5f, color.copy(alpha = 0.22f))
    dot(x, y, r, color)
}

/** The shapes of the command deck at one size, and how to draw them. Coordinates are design units. */
internal class DeckArt(
    keyboard: TextKeyboard,
    private val scale: HullScale,
    private val plan: HullPlan,
    private val skin: HullSkin? = null,
) {
    private val sheet = plan.sheet
    private val rows = plan.rows
    private val paths = HullPaths(scale)
    private val isLetters = keyboard.mode == KeyboardMode.CHARACTERS

    private companion object {
        const val WIDTH = HullGeometry.WIDTH
        const val LETTER_FACE = 44.1f
        const val STROKE = 1.8f

        /** The size of a sign on a cap of [height]. It shrinks with the cap, but from two thirds on only once it would touch the edges. */
        fun fitOf(height: Float, full: Float = LETTER_FACE, tight: Float = 22f) =
            min(1f, maxOf(height / full, min(TWO_THIRDS, height / tight * TWO_THIRDS)))
        const val TWO_THIRDS = 0.66f

        /** The space bar's grille: how many columns it has at full width, and how many are lit at rest. */
        const val COLUMNS = 29
        const val AT_REST = 18
        const val HOLES = 7
        val BRIGHTNESS = floatArrayOf(0.1f, 0.38f, 0.82f, 1f, 0.82f, 0.38f, 0.1f)

        const val DELETE_DOTS = 19
        const val DELETE_TOP_DOTS = 10
        const val GRILLE_CELLS = 16f
    }

    val caps: List<HullCap> = buildList {
        rows.forEachIndexed { r, row ->
            row.forEachIndexed { k, id -> if (id != 0) add(cap(id, keyboard.arrangement[r][k], plan.spots[r][k], r, k, row.size)) }
        }
    }

    private fun cap(id: Int, key: TextKey, spot: HullSpot, row: Int, index: Int, count: Int): HullCap {
        val b = spot.visible
        val round = min(22f, b.height / 2)
        fun solid(shape: String, color: Color, kind: HullCap.Kind = HullCap.Kind.SPECIAL) =
            paths.svg(shape).let { HullCap(id, key, spot, kind, row, index, it, it, color) }

        if (row <= 2) {
            val isSide = row == 2 && (index == 0 || index == count - 1)
            if (isSide) {
                val k = min(1f, b.height / 74f)
                val shape = if (index == 0) roundBox(b.left, b.top, b.right, b.bottom, tl = 26 * k, bl = 33 * k)
                else roundBox(b.left, b.top, b.right, b.bottom, tr = 25 * k, br = 32 * k)
                return solid(shape, DeckPaint.SLATE, if (index == 0 && id != KeyCode.SHIFT) HullCap.Kind.PAGE else HullCap.Kind.SPECIAL)
            }
            val left = if (row < 2 && index == 0) round else 0f
            val right = if (row < 2 && index == count - 1) round else 0f
            val shape = roundBox(b.left, b.top, b.right, b.bottom, left, right, right, left)
            // On the letters only what has no cap of its own counts as standing on the field, and wears a key skin.
            if (isLetters || id in '0'.code..'9'.code) return HullCap(id, key, spot, HullCap.Kind.CHARACTER, row, index, paths.svg(shape), color = DeckPaint.FACE)
            return HullCap(id, key, spot, HullCap.Kind.CHARACTER, row, index, paths.svg(shape), color = DeckPaint.CELL)
        }
        if (row == 3) return when (id) {
            KeyCode.TAB -> solid(horn(b, isRight = false), DeckPaint.KEY)
            KeyCode.ENTER -> solid(horn(b, isRight = true), DeckPaint.CORAL)
            KeyCode.SPACE -> solid(roundBox(b.left, b.top, b.right, b.bottom), DeckPaint.BAR)
            else -> solid(roundBox(b.left, b.top, b.right, b.bottom), DeckPaint.BAR, HullCap.Kind.CHARACTER)
        }
        val isLower = row == 5
        fun corner(isOuter: Boolean, isLowerCorner: Boolean) = if (isOuter && isLowerCorner == isLower) 5.5f else 0f
        return when (id) {
            in HullGeometry.PAGE_KEYS -> solid(roundBox(b.left, b.top, b.right, b.bottom, tl = 5.5f), DeckPaint.KEY)
            KeyCode.TMUX_PREFIX -> solid(roundBox(b.left, b.top, b.right, b.bottom, bl = min(21.7f, b.height / 2)), DeckPaint.KEY)
            KeyCode.CTRL -> solid(roundBox(b.left, b.top, b.right, b.bottom, 1f, 5f, min(22f, b.height / 3), 1f), DeckPaint.KEY)
            in DeckGeometry.CLUSTER.flatten() -> {
                val column = DeckGeometry.CLUSTER[if (isLower) 1 else 0].indexOf(id)
                fun at(c: Int, lower: Boolean) = if (column == c && isLower == lower) 6.4f else 0f
                val (t, e) = pit(isLower)
                solid(
                    roundBox(b.left + 1.6f, t + 1.6f, b.right - 1.6f, e - 1.6f, at(0, false), at(2, false), at(2, true), at(0, true)), DeckPaint.PIT,
                )
            }
            else -> {
                // The two signs on the left are one block, and so are the four on the right.
                val isLeftEnd = id == '-'.code || id == '/'.code
                val isRightEnd = id == ':'.code || id == '@'.code || id == '\''.code || id == KeyCode.CLIPBOARD_PASTE
                solid(
                    roundBox(
                        b.left, b.top, b.right, b.bottom, corner(isLeftEnd, false), corner(isRightEnd, false), corner(isRightEnd, true), corner(isLeftEnd, true),
                    ),
                    DeckPaint.CELL, if (id > 0) HullCap.Kind.CHARACTER else HullCap.Kind.SPECIAL,
                )
            }
        }
    }

    /** Tab and Enter run up beside Shift and Delete in a horn. */
    private fun horn(b: HullBox, isRight: Boolean): String {
        val top = b.top - 7.8f
        val r = min(25f, b.height / 2)
        // As for the left side; the right one is its mirror image.
        fun x(x: Float) = if (isRight) b.right - x else b.left + x
        val sweep = if (isRight) 0 else 1
        val inner = if (isRight) b.left else b.right
        return "M${x(0f)} ${top}A3.4 3.4 0 0 $sweep ${x(6.2f)} ${top - 2.1f}C${x(12.5f)} ${top + 3.6f} ${x(21f)} ${b.top} ${x(31.4f)} ${b.top}" +
            "H${inner}V${b.bottom}H${x(r)}A$r $r 0 0 $sweep ${x(0f)} ${b.bottom - r}Z"
    }

    /** Top and bottom of a row of the arrows' cells, with the panel around them. */
    private val panelTop get() = sheet.docks[0].start
    private val panelBottom get() = sheet.docks[1].endInclusive
    private val pitsTop get() = panelTop + 7.7f * panelFit
    private val pitsBottom get() = panelBottom - 8f * panelFit
    private val panelFit get() = ((panelBottom - panelTop) / 90f).coerceIn(0.5f, 1f)
    private fun pit(isLower: Boolean): Pair<Float, Float> {
        val height = (pitsBottom - pitsTop - 1.9f) / 2
        return if (isLower) pitsBottom - height to pitsBottom else pitsTop to pitsTop + height
    }

    fun hasHint(cap: HullCap): Boolean = isLetters && cap.kind == HullCap.Kind.CHARACTER && cap.key.hintedLabel != null

    private fun plateOf(cap: HullCap): HullBox? =
        if (!isLetters || cap.row > 2 || cap.kind != HullCap.Kind.CHARACTER) null
        else cap.spot.visible.copy(top = DeckGeometry.tileTop(sheet, cap.row), bottom = DeckGeometry.plateBottom(sheet, cap.row))

    /** What is under the keys: the plates, and the panel of the arrows. */
    fun HullPen.base() {
        for (cap in caps) {
            val b = plateOf(cap) ?: continue
            if (!cap.key.isVisible) continue
            val isFirst = cap.row < 2 && cap.index == 0
            val isLast = cap.row < 2 && cap.index == rows[cap.row].lastIndex
            val round = min(5.5f, b.height / 4)
            val (l, r) = (if (isFirst) round else 0f) to (if (isLast) round else 0f)
            fill(paths.svg(roundBox(b.left, b.top, b.right, b.bottom, l, r, r, l)), DeckPaint.PLATE)
        }
        val cells = caps.filter { it.id in DeckGeometry.CLUSTER.flatten() }
        val left = cells.minOf { it.spot.visible.left }
        val right = cells.maxOf { it.spot.visible.right }
        fill(paths.svg(roundBox(left - 8, panelTop, right + 8, panelBottom, 8f)), DeckPaint.PANEL)
        fill(paths.svg(roundBox(left - 2.6f, pitsTop - 2.5f, right + 2.6f, pitsBottom + 2.4f, 10.5f)), DeckPaint.WELL)
        for (cap in cells) {
            val b = cap.spot.visible
            val (t, e) = pit(isLower = cap.row == 5)
            val column = DeckGeometry.CLUSTER[cap.row - 4].indexOf(cap.id)
            fun at(c: Int, row: Int) = if (column == c && cap.row == row) 8f else 0f
            fill(paths.svg(roundBox(b.left, t, b.right, e, at(0, 4), at(2, 4), at(2, 5), at(0, 5))), DeckPaint.RIM)
        }
        val y = panelBottom - 3.1f * panelFit
        for (i in 0 until 6) {
            for ((x, on) in listOf(left + 7.8f to 3..4, right - 36.8f to 1..2)) {
                if (i in on) lamp(x + 5.71f * i, y, 1.05f, DeckPaint.CYAN) else dot(x + 5.71f * i, y, 1.15f, DeckPaint.LAMP)
            }
        }
    }

    fun HullPen.key(cap: HullCap, now: HullMoment, isPressed: Boolean) {
        val worn = wear(skin, cap, isPressed)
        if (cap.kind == HullCap.Kind.CHARACTER) return character(cap, now, isPressed, worn)
        // A skin's texture has its own sign.
        if (worn != null) return
        val isOn = cap.id == KeyCode.CTRL && now.isCtrl || cap.id == KeyCode.TMUX_PREFIX && now.isMod
        val color = if (isPressed) DeckPaint.pressed(cap.color) else if (isOn) DeckPaint.CYAN else cap.color
        val edge = when (cap.color) {
            DeckPaint.SLATE -> DeckPaint.SLATE_EDGE
            DeckPaint.CORAL -> DeckPaint.CORAL_EDGE
            DeckPaint.KEY, DeckPaint.BAR -> DeckPaint.EDGE.takeIf { cap.id != KeyCode.TMUX_PREFIX }
            else -> null
        }
        val shape = cap.rest ?: return
        if (edge != null && !isPressed && !isOn) lit(shape, color, edge) else fill(shape, color)
        val b = cap.spot.visible
        val x = b.centerX
        val y = (b.top + b.bottom) / 2
        val fit = fitOf(b.height)
        fun word(word: String, at: Float = x, size: Float = 15.2f) = text(at, y + 5.2f * fit, size * fit, word, DeckPaint.INK, Anchor.MIDDLE)
        fun around(data: String) = paths.around(data, x, y, fit)
        when (cap.id) {
            KeyCode.SHIFT -> shift(now, isPressed, x, y, min(1f, b.height / 50f))
            KeyCode.VIEW_SYMBOLS2, KeyCode.VIEW_SYMBOLS -> if (cap.row == 2) {
                text(x, y + 5.2f, 15.2f, if (cap.id == KeyCode.VIEW_SYMBOLS2) "MORE" else "123", DeckPaint.CYAN, Anchor.MIDDLE, maxWidth = 54f)
            } else {
                word("123")
                sideLight(b)
            }
            KeyCode.VIEW_CHARACTERS -> {
                word("ABC")
                sideLight(b)
            }
            KeyCode.DELETE -> delete(b, isPressed)
            KeyCode.TAB -> stroke(around("M-8.85 .4H6.4M1.7 -4.6L6.7 .4L1.7 5.4M9.5 -5.3V6.1"), DeckPaint.INK, 1.5f)
            KeyCode.ENTER -> enter(cap, fit)
            KeyCode.SPACE -> space(b, now, isPressed)
            KeyCode.TMUX_PREFIX -> word("MOD")
            KeyCode.CTRL -> {
                text(x, y + 5.3f, 15.2f, "CTRL", DeckPaint.INK, Anchor.MIDDLE, maxWidth = b.width - 12)
                topLight(b)
            }
            KeyCode.CLIPBOARD_PASTE -> {
                stroke(around("M-6.35 -7.35H6.15A1.2 1.2 0 0 1 7.35 -6.15V7.15A1.2 1.2 0 0 1 6.15 8.35H-6.35A1.2 1.2 0 0 1 -7.55 7.15V-6.15A1.2 1.2 0 0 1 -6.35 -7.35Z"), DeckPaint.SIGN, 1.6f)
                fill(around("M-4.55 -8H-2.6A2.6 2.6 0 0 1 2.4 -8H4.35V-3.7H-4.55Z"), DeckPaint.SIGN)
                fill(around("M-1.05 -7.45A.95 .95 0 1 0 .85 -7.45A.95 .95 0 1 0 -1.05 -7.45Z"), if (isPressed) DeckPaint.pressed(cap.color) else cap.color)
            }
            else -> arrow(cap, isPressed)
        }
    }

    private fun HullPen.arrow(cap: HullCap, isPressed: Boolean) {
        val (t, e) = pit(isLower = cap.row == 5)
        val k = fitOf(e - t, full = 36.2f, tight = 16f)
        fun at(data: String) = paths.around(data, cap.spot.visible.centerX, (t + e) / 2, k)
        val color = if (isPressed) Color.White else DeckPaint.SIGN
        when (cap.id) {
            KeyCode.MOVE_START_OF_LINE -> stroke(at("M-1 -5.3L-6.3 0L-1 5.3M6 -5.3L.7 0L6 5.3"), color, STROKE)
            KeyCode.MOVE_END_OF_LINE -> stroke(at("M1 -5.3L6.3 0L1 5.3M-6 -5.3L-.7 0L-6 5.3"), color, STROKE)
            KeyCode.ARROW_UP -> fill(at("M0 -5.1L6.6 4.5H-6.6Z"), color)
            KeyCode.ARROW_DOWN -> fill(at("M0 5.9L-6.6 -4H6.6Z"), color)
            KeyCode.ARROW_LEFT -> fill(at("M-5.4 .2L4.5 -5.9V6.4Z"), color)
            KeyCode.ARROW_RIGHT -> fill(at("M5.6 .2L-4.3 -5.9V6.4Z"), color)
        }
    }

    /** The light in the side of 123, and the one in the top of CTRL. */
    private fun HullPen.sideLight(b: HullBox) {
        val middle = (b.top + b.bottom) / 2 - 0.2f
        val half = min(17f, b.height / 2 - 4)
        for ((grow, right, color) in listOf(Triple(0f, 7.5f, Color(0xFF7F8B99)), Triple(-1.6f, 6.1f, Color(0xFF1C2F3D)), Triple(-3.4f, 4.4f, DeckPaint.CYAN))) {
            val h = half + grow
            val r = min(right - 1f, 5.2f)
            fill(paths.svg(roundBox(b.left, middle - h, b.left + right, middle + h, tr = r, br = r)), color)
        }
        // The light spills over the edge of the board.
        for (i in 1..3) box(b.left - i, middle - half + 4, b.left - i + 1f, middle + half - 4, DeckPaint.CYAN.copy(alpha = 0.22f - 0.06f * i))
    }

    private fun HullPen.topLight(b: HullBox) {
        val x = b.centerX
        for ((half, depth, color) in listOf(Triple(21.7f, 7.7f, Color(0xFF8391A0)), Triple(20.2f, 6f, Color(0xFF17303F)), Triple(18.6f, 4.2f, DeckPaint.CYAN))) {
            val r = min(depth - 0.8f, 5.5f)
            fill(paths.svg(roundBox(x - half, b.top, x + half, b.top + depth, br = r, bl = r)), color)
        }
        for (i in 1..3) box(x - 17.5f, b.top - i, x + 17.5f, b.top - i + 1f, DeckPaint.CYAN.copy(alpha = 0.26f - 0.07f * i))
    }

    /** An arrow in two rings. It fills for one capital, and the whole dial does for caps lock. */
    private fun HullPen.shift(now: HullMoment, isPressed: Boolean, x: Float, y: Float, k: Float) {
        fun ring(r: Float) = paths.around("M${-r} 0A$r $r 0 1 0 $r 0A$r $r 0 1 0 ${-r} 0Z", x, y, k)
        val isLocked = now.shift == InputShiftState.CAPS_LOCK
        val isOn = now.shift != InputShiftState.UNSHIFTED || now.isCtrl || now.isAlt
        stroke(ring(20.2f), if (isOn || isPressed) DeckPaint.CYAN else DeckPaint.RING, 1.95f)
        stroke(ring(14.6f), DeckPaint.CYAN, STROKE)
        if (isLocked) fill(ring(14.6f), DeckPaint.CYAN)
        val word = if (now.isCtrl) "CTRL" else if (now.isAlt) "ALT" else null
        if (word != null) {
            text(x, y + 3.6f * k, 10f * k, word, if (isLocked) DeckPaint.INK else DeckPaint.CYAN, Anchor.MIDDLE, maxWidth = 25f * k)
            return
        }
        val arrow = paths.around("M0 -6.9L7.6 1.1H3.9V6.9H-3.9V1.1H-7.6Z", x, y, k)
        val color = if (isLocked) DeckPaint.INK else DeckPaint.CYAN
        if (isOn) fill(arrow, color)
        stroke(arrow, color, 1.4f)
    }

    /** Two rows of lights with the sign between them. While Delete repeats they fill one by one. */
    private fun HullPen.delete(b: HullBox, isPressed: Boolean) {
        val (l, r) = b.left + 5.1f to b.right
        val y = (b.top + b.bottom) / 2 + 0.35f
        val swipe = DeleteSwipeReadout.level.takeIf { !DeleteSwipeReadout.isForward } ?: 0
        val lit = when {
            swipe > 0 -> (swipe / 8f * DELETE_DOTS).roundToInt().coerceIn(1, DELETE_DOTS)
            BoardMotion.grilleLit > 0 -> (BoardMotion.grilleLit / GRILLE_CELLS * DELETE_DOTS).roundToInt().coerceIn(1, DELETE_DOTS)
            isPressed -> 1
            else -> DELETE_DOTS
        }
        fun lights(first: Int, count: Int, at: Float) = repeat(count) { i ->
            val x = l + 3.3f + 5.02f * i
            if (x < r - 5) if (first + i < lit) lamp(x, at, 1.2f, DeckPaint.GLYPH) else dot(x, at, 1.2f, DeckPaint.RULE.copy(alpha = 0.45f))
        }
        if (b.height > 58) {
            val t = b.top
            fill(paths.svg(roundBox(l, t + 5.2f, l + 40.7f, t + 7.3f, 1f)), DeckPaint.RULE)
            fill(
                paths.svg("M${l + 1} ${t + 10.2f}H${r - 14.5f}A3 3 0 0 1 ${r - 12} ${t + 11.4f}L${r - 7.3f} ${t + 18.7f}A1 1 0 0 1 ${r - 8.1f} ${t + 20.2f}H${l + 1}A1 1 0 0 1 $l ${t + 19.2f}V${t + 11.2f}A1 1 0 0 1 ${l + 1} ${t + 10.2f}Z"),
                DeckPaint.SLOT,
            )
            lights(0, DELETE_TOP_DOTS, t + 15.25f)
            val e = b.bottom
            fill(paths.svg(roundBox(l, e - 6.3f, l + 33.9f, e - 4.1f, 1f)), DeckPaint.RULE)
            fill(
                paths.svg("M${l + 1} ${e - 18.9f}H${r - 11.6f}A1 1 0 0 1 ${r - 10.9f} ${e - 17.1f}C${r - 14} ${e - 12.7f} ${r - 17} ${e - 10.2f} ${r - 20.5f} ${e - 8.8f}H${l + 1}A1 1 0 0 1 $l ${e - 9.8f}V${e - 17.9f}A1 1 0 0 1 ${l + 1} ${e - 18.9f}Z"),
                DeckPaint.SLOT,
            )
            lights(DELETE_TOP_DOTS, DELETE_DOTS - DELETE_TOP_DOTS, e - 13.8f)
        }
        val x = b.centerX
        val color = if (isPressed) Color.White else DeckPaint.GLYPH
        stroke(paths.around("M-9.9 0L-3.9 -7.1H7.7A2 2 0 0 1 9.7 -5.1V5.1A2 2 0 0 1 7.7 7.1H-3.9Z", x, y, 1f), color, 1.85f)
        stroke(paths.around("M-1.3 -3.1L5 3.2M5 -3.1L-1.3 3.2", x, y, 1f), color, 1.9f)
    }

    /** A line that turns twice on its way through the key, with the arrow in its upper corner. */
    private fun HullPen.enter(cap: HullCap, fit: Float) {
        val b = cap.spot.visible
        // GO, SEARCH, SEND: when the app names what Enter does, the key says so.
        val word = cap.key.label?.uppercase()?.takeIf { it.length in 2..6 && it != "ENTER" }
        val f = b.height / 52.2f
        fun y(y: Float) = b.top + y * f
        val (l, r) = b.left + 10.7f to b.right - 8.1f
        stroke(
            paths.svg("M$l ${y(48f)}V${y(24.55f) + 9.3f * f}A9.3 ${9.3f * f} 0 0 1 ${l + 9.3f} ${y(24.55f)}H${r - 2.3f}A2.3 ${2.3f * f} 0 0 0 $r ${y(22.25f)}V${y(5.2f)}"),
            DeckPaint.CORAL_LINE, 1.5f,
        )
        if (word == null) stroke(paths.around("M3.7 -5.8V0H-3.5M0 -3.7L-3.7 0L0 3.7", r - 10, y(20.2f), fit), DeckPaint.CORAL_LINE, 1.5f)
        else text(l + 6f, y(43f), 14f * fit, word, DeckPaint.CORAL_LINE, maxWidth = r - l - 4)
    }

    private fun HullPen.space(b: HullBox, now: HullMoment, isPressed: Boolean) {
        val f = b.height / 52.2f
        fun y(y: Float) = b.top + y * f
        val cut = DeckPaint.CUT
        if (b.width > 180) box(b.left + 8.7f, y(11f), b.left + 73.8f, y(18.2f), cut)
        // Space is about to change the word: the stops say so.
        val stop = if (now.willFix) DeckPaint.CORAL else cut
        box(b.right - 30.8f, y(8.8f), b.right - 23.4f, y(44f), stop)
        box(b.right - 18.7f, y(8.8f), b.right - 11.2f, y(44f), stop)
        val right = grilleRight(b)
        fun grille(down: Float) = paths.svg(roundBox(b.left + 8.7f, y(26.3f) + down, right, y(44.9f) + down, tr = 5.5f, br = 5.5f))
        if (!isPressed) fill(grille(1.6f), DeckPaint.EDGE)
        fill(grille(0f), DeckPaint.GRILLE)
    }

    private fun grilleRight(b: HullBox) = b.left + if (b.width > 180) 143.4f else b.width - 40f

    /**
     * The live part of the space bar. The word names a latched modifier, the kind of field or the app; the lights rest
     * where the picture has them, run up with the typing rhythm, and count a delete swipe or a cursor slide.
     */
    fun HullPen.readout(status: SpaceStatus?) {
        val cap = caps.first { it.id == KeyCode.SPACE }
        if (skin?.wornBy(cap, cap.key.isPressed) != null) return
        val b = cap.spot.visible
        val f = b.height / 52.2f
        if (b.width > 180) word(status ?: AT_EASE, b.right - 40.2f, b.top + 19.2f * f, min(1f, f))
        val delete = DeleteSwipeReadout.level
        val travel = DeleteSwipeReadout.cursorTravel
        val columns = ((grilleRight(b) - b.left - 11.3f) / 4.58f).toInt().coerceAtMost(COLUMNS)
        val share = columns / COLUMNS.toFloat()
        val rest = (AT_REST + BoardMotion.rhythm / SPACE_DOT_COUNT * (COLUMNS - AT_REST)) * share
        val filled = deleteSwipeLitDots(delete) / SPACE_DOT_COUNT.toFloat() * columns
        val at = Math.floorMod(columns / 2 + travel, columns)
        // What the lit ones shed around them.
        if (delete == 0 && travel == 0) for (half in listOf(5.2f, 3.6f)) {
            val middle = b.top + 35.6f * f
            box(b.left + 16f, middle - half * f, b.left + 11.3f + 4.58f * rest, middle + half * f, DeckPaint.CYAN.copy(alpha = 0.07f))
        }
        for (r in 0 until HOLES) {
            val y = b.top + (26.3f + 9.3f + (r - HOLES / 2) * 1.69f) * f
            for (i in 0 until columns) {
                val x = b.left + 11.3f + 4.58f * i + if (r % 2 == 1) 2.29f else 0f
                val isLit = when {
                    delete > 0 -> if (DeleteSwipeReadout.isForward) i < filled else columns - 1 - i < filled
                    travel != 0 -> abs(i - at) <= 2
                    else -> i < rest
                }
                // At rest the light grows from the left.
                val swell = if (delete > 0 || travel != 0) 1f else min(1f, 0.35f + i / 11f * 0.65f)
                val color = if (isLit) lerp(DeckPaint.HOLE_LIT, if (delete > 0) DeckPaint.CORAL else Color(0xFF4CCBFA), BRIGHTNESS[r] * swell)
                else lerp(DeckPaint.GRILLE, DeckPaint.HOLE, (1.15f - i / columns.toFloat()).coerceAtMost(1f))
                dot(x, y, 0.92f * min(1f, f), if (isLit && BRIGHTNESS[r] < 0.2f) color.copy(alpha = 0.55f) else color)
            }
        }
    }

    /** [status] as a spaced-out word that ends at [right]. A latched modifier stands in a lit block. */
    private fun HullPen.word(status: SpaceStatus, right: Float, baseline: Float, k: Float) {
        val size = STATUS_SIZE * k
        val widths = status.label.map { widthOf(it.toString(), size, Face.DIGIT) }
        val gap = 2.1f * k
        val left = right - widths.sum() - gap * (widths.size - 1)
        val block = when (status.tone) {
            SpaceStatus.Tone.MODIFIER -> DeckPaint.CYAN
            SpaceStatus.Tone.CAPS -> DeckPaint.CORAL
            SpaceStatus.Tone.CONTEXT -> null
        }
        if (block != null) box(left - 5, baseline - 12.6f * k, right + 4, baseline + 2.8f * k, block)
        var x = left
        status.label.forEachIndexed { i, c ->
            text(x, baseline, size, c.toString(), if (block == null) DeckPaint.STATUS else DeckPaint.INK, face = Face.DIGIT)
            x += widths[i] + gap
        }
    }

    private fun HullPen.character(cap: HullCap, now: HullMoment, isPressed: Boolean, worn: HullSkin.Worn?) {
        val b = cap.spot.visible
        val color = if (isPressed) DeckPaint.pressed(cap.color) else cap.color
        if (worn == null) if (cap.row == 3 && !isPressed) lit(cap.pressed, color, DeckPaint.EDGE) else fill(cap.pressed, color)
        val isDark = cap.color == DeckPaint.CELL
        val ink = worn?.ink ?: if (!isDark) DeckPaint.INK else if (isPressed) Color.White else DeckPaint.SIGN
        val label = cap.key.label.orEmpty()
        val x = b.centerX
        val y = (b.top + b.bottom) / 2
        val fit = fitOf(b.height)
        when {
            cap.row >= 4 -> dockSign(label, x, y, fit, ink)
            cap.row == 3 -> mark(label, x, y, fit, ink)
            isLetters -> {
                // On a taller cap the letter grows along, as far as the width allows.
                val k = if (fit < 1f) fit else (b.height / LETTER_FACE).coerceIn(1f, 1.3f)
                text(x, y + 7.2f * k, 22.5f * k, label, ink, Anchor.MIDDLE, maxWidth = b.width - 4)
            }
            else -> text(x, y + (if (isDark) 7.2f else 9f) * fit, (if (isDark) 22.5f else 28f) * fit, label, ink, Anchor.MIDDLE)
        }
        val plate = plateOf(cap) ?: return
        // Ctrl is latched: the plate says what the chord does, and the rest go blank.
        val hint = if (now.isCtrl) CtrlReveal.plateLabel(cap.key.computedData.code) ?: return else cap.key.hintedLabel ?: return
        // The plate is as high as the sign needs, so the sign fills it.
        val k = min(1f, plate.height / 17.4f)
        val base = (plate.top + plate.bottom) / 2 + 5.4f * k
        if (now.isCtrl) text(plate.centerX, base - 0.8f, 12f * k, hint, DeckPaint.CYAN, Anchor.MIDDLE, maxWidth = plate.width - 6)
        else text(plate.right - 4.6f, base, 14.6f * k, hint, DeckPaint.SIGN, Anchor.END)
    }

    /** The dock's signs, drawn as in the picture; anything else is set. */
    private fun HullPen.dockSign(label: String, x: Float, y: Float, k: Float, color: Color) {
        fun at(data: String) = paths.around(data, x, y, k)
        when (label) {
            ":" -> fill(at("M-1.4 -3.6H1.4V-.8H-1.4ZM-1.4 4.8H1.4V7.6H-1.4Z"), color)
            "-" -> fill(at("M-3 -.1H3.1V2.1H-3Z"), color)
            "'" -> fill(at("M-1.3 -8H1.2V-2.3H-1.3Z"), color)
            "/" -> fill(at("M1.8 -8.2H4.3L-1.5 8.8H-4Z"), color)
            "@" -> text(x, y + 7.4f * k, 21.6f * k, label, color, Anchor.MIDDLE)
            else -> text(x, y + 7f * k, 21.6f * k, label, color, Anchor.MIDDLE)
        }
    }

    private fun HullPen.mark(label: String, x: Float, y: Float, k: Float, color: Color) {
        fun at(data: String) = paths.around(data, x, y, k)
        when (label) {
            "," -> fill(at("M-1.8 3.5H1.8L.2 9.7H-2.9Z"), color)
            "." -> fill(at("M-1.7 3.5H1.6V6.8H-1.7Z"), color)
            else -> text(x, y + 9f * k, 28f * k, label, color, Anchor.MIDDLE, maxWidth = 40f)
        }
    }

    /**
     * What a held key would type: a plate that rises over it, with a gauge that fills until the hold counts, and then
     * floods. With a second sign it has two halves, and the one that the finger is on floods.
     */
    fun HullPen.heldKey(cap: HullCap, charge: Int, taken: Int?) {
        key(cap, REST, isPressed = true)
        val label = cap.key.hintedLabel ?: return
        val b = cap.spot.visible
        val bottom = plateOf(cap)?.bottom ?: (b.top - 3)
        val top = bottom - 50
        val second = cap.secondHint
        val step = if (b.left < WIDTH / 2) b.width else -b.width
        val l = min(b.left, b.left + if (second == null) 0f else step)
        val r = maxOf(b.right, b.right + if (second == null) 0f else step)
        val shape = paths.svg(roundBox(l, top, r, bottom, 5.5f))
        stroke(shape, DeckPaint.FIELD, 6f)
        fill(shape, DeckPaint.PLATE)
        fun half(x: Float, sign: String, isOn: Boolean) {
            if (isOn) clipped(shape) { box(x - b.width / 2 - 1, top, x + b.width / 2 + 1, bottom, DeckPaint.CYAN) }
            text(x, top + 31, 27f, sign, if (isOn) DeckPaint.INK else DeckPaint.WORD, Anchor.MIDDLE)
        }
        val isSecond = second != null && taken == second[0].code
        half(b.centerX, label, isOn = taken != null && !isSecond)
        if (second != null) half(b.centerX + step, second, isOn = isSecond)
        stroke(shape, DeckPaint.CYAN, 1.6f)
        if (taken != null) return
        val width = (b.width - 12 - 2 * (HullHold.STEPS - 1)) / HullHold.STEPS
        for (i in 0 until HullHold.STEPS) {
            val x = b.left + 6 + i * (width + 2)
            box(x, bottom - 8.5f, x + width, bottom - 5f, if (i < charge) DeckPaint.CYAN else DeckPaint.RIM)
        }
    }

    private val REST = HullMoment(InputShiftState.UNSHIFTED, isCtrl = false, isAlt = false, isMod = false, canPaste = true, willFix = false, live = null)
}

/** What the space bar says while there is nothing else to say, as in the picture. */
private val AT_EASE = SpaceStatus("SECURE", SpaceStatus.Tone.CONTEXT)
private const val STATUS_SIZE = 13.9f
