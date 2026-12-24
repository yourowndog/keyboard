package dev.patrickgold.florisboard.ime.text.keyboard.hull

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import dev.patrickgold.florisboard.ime.input.InputShiftState
import dev.patrickgold.florisboard.ime.keyboard.ComputingEvaluator
import dev.patrickgold.florisboard.ime.keyboard.KeyboardMode
import dev.patrickgold.florisboard.ime.keyboard.KeyboardState
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.keyboard.CtrlReveal
import dev.patrickgold.florisboard.ime.text.keyboard.DeleteSwipeReadout
import dev.patrickgold.florisboard.ime.text.keyboard.SPACE_DOT_COUNT
import dev.patrickgold.florisboard.ime.text.keyboard.TextKey
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyboard
import dev.patrickgold.florisboard.ime.text.keyboard.cursorTravelDot
import dev.patrickgold.florisboard.ime.text.keyboard.deleteSwipeLitDots
import dev.patrickgold.florisboard.ime.theme.lcars.BoardLight
import dev.patrickgold.florisboard.ime.theme.lcars.BoardMotion
import dev.patrickgold.florisboard.ime.theme.lcars.boardLight
import kotlinx.coroutines.delay
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullColors as C

/** Everything the drawing needs to know about the moment, besides each key's own pressed state. */
internal data class HullMoment(
    val shift: InputShiftState,
    val isCtrl: Boolean,
    val isAlt: Boolean,
    val isMod: Boolean,
    val canPaste: Boolean,
    /** What the frame is lit in while voice runs, see [voiceLight]. */
    val live: Color?,
)

/** The frame lights up while voice runs: cyan while it listens, peach while it works. */
internal fun voiceLight(state: KeyboardState): Color? = when {
    state.isTranscribing -> C.Peach
    state.isRecording -> C.Cyan
    else -> null
}

/**
 * Draws the hull board for [keyboard], whose bounds [HullGeometry.applyTo] has already placed.
 *
 * Letters are type on black without caps. Everything else is one frame, a single silhouette that
 * starts in the smart bar ([HullSmartbar]) and changes thickness on its way round the board.
 *
 * Layers, so that a frame only redraws what moved: the parts of the frame that are not keys; the
 * keys at rest; and on top of them the pressed keys and the live readouts. The first two are kept
 * as textures, because the backdrop, the board light and a held Delete ask for a frame many times a
 * second. Touch, popups and glide stay with `TextKeyboardLayout`.
 */
@Composable
internal fun BoxWithConstraintsScope.HullBoard(keyboard: TextKeyboard, evaluator: ComputingEvaluator, isPreview: Boolean) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val width = constraints.maxWidth.toFloat()
    val height = constraints.maxHeight.toFloat()
    val font = remember { hullFont(context.assets) }
    val measurer = rememberTextMeasurer(cacheSize = 256)
    val scale = remember(width, height) { HullScale(width, height) }
    val art = remember(keyboard, scale) { HullBoardArt(keyboard, scale) }

    val state = evaluator.state
    val moment = HullMoment(
        shift = state.inputShiftState,
        isCtrl = state.isCtrlPressed || state.isCtrlLocked,
        isAlt = state.isAltPressed,
        isMod = state.isTmuxPrefixActive,
        canPaste = art.caps.any { it.id == KeyCode.CLIPBOARD_PASTE && it.key.isEnabled },
        live = voiceLight(state),
    )

    if (!isPreview) {
        SideEffect {
            for (cap in art.caps) {
                val accent = cap.accent
                if (accent != null) BoardLight.keyAccents[cap.key] = accent else BoardLight.keyAccents.remove(cap.key)
            }
        }
    }
    DrainDelete()

    // The opening sweep runs over the keys only: they light up in a frame that is already there.
    val sweep = BoardMotion.sweep?.takeIf { it.kind == BoardMotion.Sweep.OPEN }
    var sweepClock by remember(sweep?.id) { mutableLongStateOf(SystemClock.uptimeMillis()) }
    LaunchedEffect(sweep?.id) {
        val start = sweep?.startedAt ?: return@LaunchedEffect
        while (sweepClock - start <= BoardMotion.SWEEP_MAX_MS) {
            withFrameMillis { sweepClock = SystemClock.uptimeMillis() }
        }
    }
    fun phaseOf(cap: HullCap): BoardMotion.Phase {
        val elapsed = sweepClock - (sweep ?: return BoardMotion.Phase.SETTLED).startedAt
        if (elapsed > BoardMotion.SWEEP_MAX_MS) return BoardMotion.Phase.SETTLED
        val bounds = cap.key.visibleBounds
        val reach = BoardMotion.reachMs(BoardMotion.Sweep.OPEN, bounds.left / density.density, bounds.top / density.density)
        return BoardMotion.phaseAt(reach, elapsed)
    }

    val texture = Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    val live = moment.live
    Canvas(texture) {
        with(art) { HullPen(this@Canvas, scale, measurer, font).frame(live) }
    }
    Box(Modifier.fillMaxSize().then(if (isPreview) Modifier else Modifier.boardLight { Offset.Zero })) {
        Canvas(texture) {
            val pen = HullPen(this, scale, measurer, font)
            for (cap in art.caps) {
                if (!cap.key.isVisible) continue
                val phase = phaseOf(cap)
                if (phase == BoardMotion.Phase.DARK) continue
                with(art) { pen.key(cap, moment, isPressed = phase == BoardMotion.Phase.LIT) }
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val pen = HullPen(this, scale, measurer, font)
            for (cap in art.caps) {
                if (cap.key.isPressed && cap.key.isVisible) with(art) { pen.key(cap, moment, isPressed = true) }
            }
            with(art) {
                pen.litBars()
                pen.spaceReadout()
            }
        }
    }
}

/** Empties Delete's bars once it stops. */
@Composable
private fun DrainDelete() {
    val grille = BoardMotion.grilleBump
    LaunchedEffect(grille) {
        delay(BoardMotion.GRILLE_HOLD_MS)
        while (BoardMotion.grilleLit > 0) {
            BoardMotion.drainGrilleStep()
            delay(BoardMotion.GRILLE_DRAIN_STEP_MS)
        }
    }
}

/** One key, and the shape it fills while pressed. */
internal class HullCap(
    val id: Int,
    val key: TextKey,
    val spot: HullSpot,
    val kind: Kind,
    /** Row and position on the page. */
    val row: Int,
    val index: Int,
    val pressed: Path,
    /** What the key looks like at rest, when it is part of the frame or a solid shape. */
    val rest: Path? = null,
    val color: Color = C.Black,
    /** The colour this key ripples in when tapped, or null for the plain ones. */
    val accent: Color? = null,
) {
    enum class Kind { CHARACTER, PAGE, SPECIAL }
}

/** The frame, in design units. The smart bar draws the part above [HullGeometry.KEYS_TOP]. */
internal object HullFrame {
    /**
     * One silhouette: thick under the app name, thin past Q, swelling where the letters step in,
     * round the corner under Tab, and thinning again under the arrows. Its outer edge is square to
     * the screen, because what is behind the keyboard's own corner can't be made transparent in
     * every app: all its curves are on the inside, against the board's own black.
     */
    const val FRAME = "M0 0H400V7H91A17.5 17.5 0 0 0 91 42H112V48H20A14 14 0 0 0 6 62V107A17 17 0 0 0 11 119" +
        "A17 17 0 0 1 16 131V188A17 17 0 0 0 33 205H45A21 21 0 0 1 66 226V324A40 40 0 0 0 106 364H187.65" +
        "A21.5 21.5 0 0 0 209 383H475V390H0Z"

    /** The voice cap closes the window on the right and runs on down the edge as a rule. */
    const val VOICE = "M374 0H475V278H472V58A10 10 0 0 0 462 48H374V42H384A17.5 17.5 0 0 0 384 7H374Z"

    /** Tab nests inside Mod: two bands turning the same corner, with a black seam between them. */
    const val TAB = "M16.5 280.5H66V324A40 40 0 0 0 68.5 338H46.5A30 30 0 0 1 16.5 308Z"
    const val TAB_SEAM = "M14 280H68V324A40 40 0 0 0 69.5 340.5H46.5A32.5 32.5 0 0 1 14 308Z"

    /** Where the frame's parts end: the app name's block, the bar over the suggestions, the spine. */
    const val APP_RIGHT = 112f
    const val APP_BOTTOM = 68f
    const val BAR_LEFT = 114.5f
    const val BAR_RIGHT = 371.5f
}

/** The shapes of one board at one size, and how to draw them. Coordinates are design units. */
internal class HullBoardArt(keyboard: TextKeyboard, scale: HullScale) {
    private val paths = HullPaths(scale)
    private val frame = paths.svg(HullFrame.FRAME)
    private val voice = paths.svg(HullFrame.VOICE)
    private val app = paths.cut(frame, 0f, 0f, HullFrame.APP_RIGHT, HullFrame.APP_BOTTOM)
    private val spine = paths.cut(frame, 0f, 70.5f, 20f, 179.5f)
    private val tabSeam = paths.svg(HullFrame.TAB_SEAM)
    private val isLetters = keyboard.mode == KeyboardMode.CHARACTERS
    private val rows = HullGeometry.idsOf(keyboard)
    private val shiftRow = rows.size - 3

    val caps: List<HullCap> = buildList {
        val spots = HullGeometry.place(rows) ?: return@buildList
        rows.forEachIndexed { r, row ->
            row.forEachIndexed { k, id ->
                add(cap(id, keyboard.arrangement[r][k], spots[r][k], r, k, row.size))
            }
        }
    }

    private fun box(b: HullBox) = "M${b.left} ${b.top}H${b.right}V${b.bottom}H${b.left}Z"

    private fun cap(id: Int, key: TextKey, spot: HullSpot, row: Int, index: Int, count: Int): HullCap {
        val b = spot.visible
        fun make(
            kind: HullCap.Kind, pressed: Path, rest: Path? = null, color: Color = C.Black, accent: Color? = null,
        ) = HullCap(id, key, spot, kind, row, index, pressed, rest, color, accent)

        fun framed(l: Float, t: Float, r: Float, color: Color, accent: Color? = null, isWhole: Boolean = true): HullCap {
            val rest = paths.cut(frame, l, t, r, if (row == shiftRow) 278f else HullGeometry.BOTTOM)
            // A key whose rail is thin lights up its whole tile instead.
            val pressed = if (isWhole) rest else paths.svg("M$l 343H${r}V390H${l}Z")
            return make(HullCap.Kind.SPECIAL, pressed, rest, color, accent)
        }

        if (row < shiftRow || row == shiftRow && index in 1 until count - 1) {
            val block = when {
                // The two ends of the top row follow the frame beside them.
                row == 0 && index == 0 -> "M8.5 54H46V${b.bottom}H17.5A19.5 19.5 0 0 0 12.8 ${b.bottom - 7.8f}" +
                    "A14.5 14.5 0 0 1 8.5 ${b.bottom - 18}Z"
                row == 0 && index == count - 1 -> box(b.copy(right = 469.5f))
                else -> box(b)
            }
            return make(HullCap.Kind.CHARACTER, paths.svg(block))
        }
        if (row == shiftRow && index == 0) {
            val isShift = id == KeyCode.SHIFT
            return framed(0f, 182f, 68f, C.Slate2, if (isShift) C.Cyan else null)
                .let { if (isShift) it else make(HullCap.Kind.PAGE, it.pressed, it.rest, it.color) }
        }
        return when (id) {
            KeyCode.TAB -> paths.svg(HullFrame.TAB).let { make(HullCap.Kind.SPECIAL, it, it, C.Slate3) }
            KeyCode.TMUX_PREFIX -> framed(0f, 280.5f, 107f, C.Slate4, C.Coral)
            KeyCode.ESCAPE -> framed(109.5f, 340f, 148f, C.Slate4, C.Peach)
            KeyCode.VIEW_SYMBOLS, KeyCode.VIEW_CHARACTERS -> framed(150.5f, 340f, 287f, if (isLetters) C.Slate4 else C.Cyan)
            KeyCode.IME_UI_MODE_MEDIA -> framed(289.5f, 380f, 345.75f, C.Slate4, isWhole = false)
            KeyCode.CLIPBOARD_PASTE -> framed(348.25f, 380f, 409.75f, C.Peach, C.Peach, isWhole = false)
            KeyCode.CTRL -> framed(412.25f, 380f, HullGeometry.WIDTH, C.Deep, C.Cyan, isWhole = false)
            KeyCode.DELETE -> bars.fold(Path()) { all, bar -> all.apply { addPath(bar) } }
                .let { make(HullCap.Kind.SPECIAL, it, it, C.Slate2, C.Coral) }
            KeyCode.SPACE -> paths.svg("M120.25 283H354.75V333H120.25Z").let { make(HullCap.Kind.SPECIAL, it, it, C.Slate1) }
            KeyCode.ENTER -> paths.svg("M407 283H450A25 25 0 0 1 450 333H407Z")
                .let { make(HullCap.Kind.SPECIAL, it, it, C.Coral, C.Coral) }
            KeyCode.ARROW_LEFT -> paths.svg("M236.25 342.5V380.5H209A19 19 0 0 1 209 342.5Z")
                .let { make(HullCap.Kind.SPECIAL, it, it, C.Slate2) }
            KeyCode.ARROW_RIGHT -> paths.svg("M238.75 342.5V380.5H266A19 19 0 0 0 266 342.5Z")
                .let { make(HullCap.Kind.SPECIAL, it, it, C.Slate2) }
            // Comma and period are type on black, like the letters.
            else -> make(HullCap.Kind.CHARACTER, paths.svg(box(b)))
        }
    }

    private val bars get() = BARS.map { (top, bottom) -> paths.svg("M407 ${top}H465V${bottom}H407Z") }
    private val litBars = bars
    private val leftArrow = paths.pinned("M222 361.5h-15m7 -7l-7 7 7 7", 214f, 361.5f)
    private val rightArrow = paths.pinned("M253 361.5h15m-7 -7l7 7 -7 7", 261f, 361.5f)
    private val enterArrow = paths.pinned("M451 299v11h-26m6 -6l-6 6 6 6", 438f, 308f)

    /** The black sheet, and the parts of the frame that are not keys: under the app name, the spine, the right-hand rule. */
    fun HullPen.frame(live: Color?) {
        box(0f, HullGeometry.KEYS_TOP, HullGeometry.WIDTH, HullGeometry.BOTTOM, C.Black)
        fill(app, live ?: C.Slate1)
        fill(spine, C.Slate4)
        fill(voice, live ?: C.Deep)
    }

    fun HullPen.key(cap: HullCap, now: HullMoment, isPressed: Boolean) {
        when (cap.kind) {
            HullCap.Kind.CHARACTER -> character(cap, now, isPressed)
            HullCap.Kind.PAGE -> {
                fill(cap.pressed, if (isPressed) C.Bright else cap.color)
                text(10f, 270f, LABEL, if (cap.id == KeyCode.VIEW_SYMBOLS2) "#+=" else "!@#", C.Black)
            }
            HullCap.Kind.SPECIAL -> special(cap, now, isPressed)
        }
    }

    /** A letter, digit or sign on black, with what holding it types beside it. */
    private fun HullPen.character(cap: HullCap, now: HullMoment, isPressed: Boolean) {
        val touch = cap.spot.touch
        val x = cap.spot.visible.centerX
        val bottom = touch.bottom
        val label = cap.key.label.orEmpty()
        if (isPressed) fill(cap.pressed, C.Bright)
        val color = if (isPressed) C.Black else C.Bright
        val isShort = !isLetters && cap.row < 3 && shiftRow == 3
        val isRaised = label in RAISED
        when {
            label == "<" || label == ">" -> angle(label, x, bottom - 37f, 2.2f, 4.5f, color)
            cap.row > shiftRow -> text(x, bottom - 15f, 38f, label, color, Anchor.MIDDLE, maxWidth = 42f)
            isShort -> text(
                x, bottom - (if (isRaised) 4f else 12f), if (isRaised) 44f else 34f, label, color, Anchor.MIDDLE,
                maxWidth = 42f,
            )
            else -> text(
                x, bottom - (if (cap.row == shiftRow) 23f else 21f) + (if (isRaised) 12f else 0f),
                if (isRaised) 58f else 42f, label, color, Anchor.MIDDLE, maxWidth = 44f,
            )
        }
        if (!isLetters || cap.row > shiftRow) return
        if (label.lowercase() in HOME_KEYS) box(x - 7f, bottom - 7f, x + 7f, bottom - 4.5f, C.Cyan)
        val top = cap.spot.visible.top - 2f
        if (now.isCtrl) {
            // Ctrl is latched: the hint says what the chord does, and the rest go blank.
            CtrlReveal.plateLabel(cap.key.computedData.code)
                ?.let { text(x, top + 18f, 15f, it, if (isPressed) C.Black else C.Cyan, Anchor.MIDDLE) }
            return
        }
        cap.key.hintedLabel?.let { hint(it, x + 15f, top + 19f, if (isPressed) C.Black else C.Slate1) }
    }

    /** Marks that are tiny in the face are set larger, and dropped back onto the hints' line. */
    private fun HullPen.hint(label: String, x: Float, y: Float, color: Color) {
        // The face underlines its angle brackets and hangs its underscore too low, so these are drawn.
        if (label == "<" || label == ">") return angle(label, x, y - 6f, 1f, 2f, color)
        if (label == "_") return box(x - 6f, y - 3f, x + 6f, y - 1f, color)
        val (size, drop) = HINT_FIT[label] ?: (16f to 0f)
        text(x, y + drop, size, label, color, Anchor.MIDDLE)
    }

    private fun HullPen.angle(label: String, x: Float, y: Float, size: Float, width: Float, color: Color) {
        val w = if (label == "<") -size else size
        val data = "M${x - w * 4.5f} ${y - size * 5}L${x + w * 4.5f} ${y}L${x - w * 4.5f} ${y + size * 5}"
        stroke(paths.pinned(data, x, y), color, width)
    }

    private fun HullPen.special(cap: HullCap, now: HullMoment, isPressed: Boolean) {
        val isOn = when (cap.id) {
            KeyCode.SHIFT -> now.shift != InputShiftState.UNSHIFTED || now.isCtrl || now.isAlt
            KeyCode.TMUX_PREFIX -> now.isMod
            KeyCode.CTRL -> now.isCtrl
            else -> false
        }
        val isLit = isPressed || isOn
        val shape = if (isLit) cap.pressed else cap.rest ?: cap.pressed
        val color = when {
            isPressed -> C.Bright
            isOn -> C.Cyan
            cap.id == KeyCode.CLIPBOARD_PASTE && !now.canPaste -> C.Slate4
            else -> cap.color
        }
        fill(shape, color)
        fun ink(rest: Color) = if (isLit) C.Black else rest
        when (cap.id) {
            KeyCode.SHIFT -> text(
                10f, 270f, LABEL,
                when {
                    now.isCtrl -> "CTRL"
                    now.isAlt -> "ALT"
                    now.shift == InputShiftState.CAPS_LOCK -> "CAPS"
                    else -> "SHIFT"
                },
                C.Black, maxWidth = 52f,
            )
            KeyCode.TAB -> text(27f, 327f, LABEL, "TAB", ink(C.Bright))
            KeyCode.TMUX_PREFIX -> {
                // Mod's band runs under Tab, so Tab goes back on top of it.
                fill(tabSeam, C.Black)
                caps.firstOrNull { it.id == KeyCode.TAB }?.let { special(it, now, isPressed = it.key.isPressed) }
                text(27f, 370f, LABEL, "MOD", ink(C.Ink))
            }
            KeyCode.ESCAPE -> text(143f, 384f, LABEL, "ESC", ink(C.Peach), Anchor.END)
            KeyCode.VIEW_SYMBOLS -> text(184f, 384f, LABEL, "123", ink(C.Ink), Anchor.END)
            KeyCode.VIEW_CHARACTERS -> text(184f, 384f, LABEL, "ABC", C.Black, Anchor.END)
            KeyCode.IME_UI_MODE_MEDIA -> text(317.5f, 373f, LABEL, "EMOJI", ink(C.Ink), Anchor.MIDDLE)
            KeyCode.CLIPBOARD_PASTE ->
                text(379f, 373f, LABEL, "PASTE", if (now.canPaste) ink(C.Peach) else C.Slate3, Anchor.MIDDLE)
            KeyCode.CTRL -> text(465f, 373f, LABEL, "CTRL", ink(C.Cyan), Anchor.END)
            KeyCode.DELETE -> text(465f, 270f, LABEL, "DEL", if (isPressed) C.Bright else C.Ink, Anchor.END)
            KeyCode.ENTER -> {
                // GO, SEARCH, SEND: when the app names what Enter does, the key says so.
                val word = cap.key.label?.uppercase()?.takeIf { it.length in 2..6 && it != "ENTER" }
                if (word != null) text(436f, 315f, 22f, word, C.Black, Anchor.MIDDLE, maxWidth = 50f)
                else stroke(enterArrow, C.Black, 3f)
            }
            KeyCode.ARROW_LEFT -> stroke(leftArrow, C.Black, 2.8f)
            KeyCode.ARROW_RIGHT -> stroke(rightArrow, C.Black, 2.8f)
        }
    }

    /** Delete's meter: its bars fill while it repeats or a delete swipe grows. */
    fun HullPen.litBars() {
        val isPressed = caps.any { it.id == KeyCode.DELETE && it.key.isPressed }
        val filled = barsLit(BoardMotion.grilleLit, isPressed, DeleteSwipeReadout.level)
        for (i in 0 until filled) fill(litBars[i], C.Coral)
    }

    /** While a delete swipe or a cursor slide runs, the space bar shows how far it has gone. */
    fun HullPen.spaceReadout() {
        val delete = DeleteSwipeReadout.level
        val travel = DeleteSwipeReadout.cursorTravel
        if (delete == 0 && travel == 0) return
        for (i in 0 until SPACE_DOT_COUNT) {
            val isLit = if (delete > 0) {
                (if (DeleteSwipeReadout.isForward) i else SPACE_DOT_COUNT - 1 - i) < deleteSwipeLitDots(delete)
            } else {
                i == cursorTravelDot(travel)
            }
            dot(HullGeometry.WIDTH / 2 + (i - (SPACE_DOT_COUNT - 1) / 2f) * 22f, 308f, if (isLit) 6f else 3f, C.Black)
        }
    }

    companion object {
        /** Size of the words on the frame. */
        const val LABEL = 19f

        private val HOME_KEYS = setOf("f", "j")
        private val BARS = listOf(213f to 233f, 235.5f to 243.5f, 246f to 250f)

        /** Signs that sit high in the face and look like dust at letter size. */
        private val RAISED = setOf("*", "\"", "'", "`", "^", "~")

        /** Hint size, and how far below the hints' line its baseline goes. */
        private val HINT_FIT = mapOf(
            "*" to (26f to 9f), "^" to (31f to 13f), "`" to (34f to 15f), "'" to (21f to 4f), "\"" to (21f to 4f),
            "~" to (21f to 3f), "+" to (19f to 2f), "=" to (19f to 2f),
            "-" to (21f to 3f), ":" to (18f to 1f), ";" to (18f to 1f),
        )

        /** Delete bars lit: one when pressed, then more as the repeat runs or a delete swipe grows. */
        internal fun barsLit(repeats: Int, isPressed: Boolean, swipe: Int): Int = when {
            swipe > 0 && !DeleteSwipeReadout.isForward -> swipe.coerceIn(1, BARS.size)
            repeats > 0 -> (1 + repeats / 3).coerceAtMost(BARS.size)
            isPressed -> 1
            else -> 0
        }
    }
}
