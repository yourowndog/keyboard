package dev.patrickgold.florisboard.ime.text.keyboard.hull

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import kotlinx.coroutines.flow.collectLatest
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullColors as C

/** Everything the drawing needs to know about the moment, besides each key's own pressed state. */
internal data class HullMoment(
    val shift: InputShiftState,
    val isCtrl: Boolean,
    val isAlt: Boolean,
    val isMod: Boolean,
    val canPaste: Boolean,
    /** Space will change the word: the line over the suggestions and the stops of the space bar say so. */
    val willFix: Boolean,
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
 * second. Touch and glide stay with `TextKeyboardLayout`.
 *
 * Holding a letter puts up a tab with its other character ([HullHold]) while the other letters step
 * back.
 */
@Composable
internal fun BoxWithConstraintsScope.HullBoard(
    keyboard: TextKeyboard,
    evaluator: ComputingEvaluator,
    isPreview: Boolean,
    /** Whether the held key has gone over to its other character. */
    isHoldTaken: () -> Boolean,
    longPressDelay: Int,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val width = constraints.maxWidth.toFloat()
    val height = constraints.maxHeight.toFloat()
    val font = remember { hullFont(context.assets) }
    val measurer = rememberTextMeasurer(cacheSize = 256)
    val scale = remember(width, height) { HullScale(width, height) }
    val isTerminal = evaluator.editorInfo.isTerminal
    val art = remember(keyboard, scale, isTerminal) { HullBoardArt(keyboard, scale, isTerminal) }

    val state = evaluator.state
    val moment = HullMoment(
        shift = state.inputShiftState,
        isCtrl = state.isCtrlPressed || state.isCtrlLocked,
        isAlt = state.isAltPressed,
        isMod = state.isTmuxPrefixActive,
        canPaste = art.caps.any { it.id == KeyCode.CLIPBOARD_PASTE && it.key.isEnabled },
        willFix = HullLink.willFix,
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
    val held = heldKey(art, moment, longPressDelay)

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
    val corner = HullLink.appColor
    Canvas(texture) {
        with(art) { HullPen(this@Canvas, scale, measurer, font).frame(live, corner, moment.willFix) }
    }
    Box(Modifier.fillMaxSize().then(if (isPreview) Modifier else Modifier.boardLight { Offset.Zero })) {
        Canvas(texture) {
            val pen = HullPen(this, scale, measurer, font)
            for (cap in art.caps) {
                if (!cap.key.isVisible) continue
                val phase = phaseOf(cap)
                if (phase == BoardMotion.Phase.DARK) continue
                with(art) { pen.key(cap, moment, isPressed = phase == BoardMotion.Phase.LIT, held) }
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val pen = HullPen(this, scale, measurer, font)
            for (cap in art.caps) {
                if (cap === held || !cap.key.isPressed || !cap.key.isVisible) continue
                with(art) { pen.key(cap, moment, isPressed = true) }
            }
            with(art) {
                pen.litBars()
                pen.spaceReadout()
            }
        }
    }
    if (held != null) {
        // Not clipped: over the top row the tab stands in the smart bar's window.
        Canvas(Modifier.fillMaxSize()) {
            with(art) { HullPen(this@Canvas, scale, measurer, font).heldKey(held, HullHold.charge, isHoldTaken()) }
        }
    }
}

/**
 * The letter that has been held long enough to show its other character, or null. Also winds
 * [HullHold] for it.
 */
@Composable
private fun heldKey(art: HullBoardArt, now: HullMoment, longPressDelay: Int): HullCap? {
    // Followed outside the composition, so that a plain tap does not recompose the board.
    LaunchedEffect(art, now.isCtrl, longPressDelay) {
        val lead = minOf(HullHold.LEAD_MS, longPressDelay / 2L)
        snapshotFlow {
            HullHold.downAt to if (now.isCtrl) null else art.caps.firstOrNull { it.key.isPressed && art.hasHint(it) }
        }.collectLatest { (_, pressed) ->
            HullHold.tab = null
            HullHold.charge = 0
            if (pressed == null) return@collectLatest
            delay(lead)
            HullHold.tab = HullTab.over(pressed)
            repeat(HullHold.STEPS) {
                delay((longPressDelay - lead) / (HullHold.STEPS + 1))
                HullHold.charge++
            }
        }
    }
    DisposableEffect(art) { onDispose { HullHold.tab = null } }
    return HullHold.tab?.cap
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
    const val FRAME = "M0 0H400V7H91A17.5 17.5 0 0 0 91 42H112V48H22A14 14 0 0 0 8 62V107A17 17 0 0 0 13 119" +
        "A17 17 0 0 1 18 131V188A17 17 0 0 0 35 205H45A21 21 0 0 1 66 226V343A40 40 0 0 0 106 383H394" +
        "A18 18 0 0 0 412 365V361A18 18 0 0 1 430 343H475V390H0Z"

    /** The voice cap closes the window on the right and runs on down the edge as a rule. */
    const val VOICE = "M374 0H475V278H471V58A10 10 0 0 0 461 48H374V42H384A17.5 17.5 0 0 0 384 7H374Z"

    /** Tab nests inside 123: two bands turning the same corner, with a black seam between them. */
    const val TAB = "M18.5 280.5H66V338H48.5A30 30 0 0 1 18.5 308Z"
    const val TAB_SEAM = "M15.5 280H68V340.5H48.5A33 33 0 0 1 15.5 308Z"

    /** A line scored into Shift, along its contour. */
    const val SHIFT_SCORE = "M10 182V196A17 17 0 0 0 27 213H38A20 20 0 0 1 58 233V278"

    /** Where the frame's parts end: the app name's block, the bar over the suggestions, the spine. */
    const val APP_RIGHT = 112f
    const val APP_BOTTOM = 62f
    const val BAR_LEFT = 114.5f
    const val BAR_RIGHT = 371.5f

    /** The strip at the screen's edge beside the app name. */
    const val EDGE = 14f
    const val EDGE_SEAM = 16.5f
}

/** The shapes of one board at one size, and how to draw them. Coordinates are design units. */
internal class HullBoardArt(keyboard: TextKeyboard, scale: HullScale, isTerminal: Boolean) {
    private val paths = HullPaths(scale)
    private val frame = paths.svg(HullFrame.FRAME)
    private val voice = paths.svg(HullFrame.VOICE)
    private val app = paths.cut(frame, 0f, 0f, HullFrame.APP_RIGHT, HullFrame.APP_BOTTOM)
    private val edge = paths.cut(frame, 0f, 0f, HullFrame.EDGE, HullFrame.APP_BOTTOM)
    private val spine = paths.cut(frame, 0f, 64.5f, 22f, 179.5f)
    private val foot = paths.cut(frame, 114.5f, 380f, 363f, HullGeometry.BOTTOM)
    private val shiftScore = paths.svg(HullFrame.SHIFT_SCORE)
    private val tabSeam = paths.svg(HullFrame.TAB_SEAM)
    private val isLetters = keyboard.mode == KeyboardMode.CHARACTERS
    private val rows = HullGeometry.idsOf(keyboard, isTerminal)
    private val isPad = HullGeometry.isPad(rows)
    private val isMod = KeyCode.TMUX_PREFIX in rows.last()
    private val shiftRow = rows.size - 3

    val caps: List<HullCap> = buildList {
        val spots = HullGeometry.place(rows) ?: return@buildList
        rows.forEachIndexed { r, row ->
            row.forEachIndexed { k, id ->
                if (id != 0) add(cap(id, keyboard.arrangement[r][k], spots[r][k], r, k, row.size))
            }
        }
    }

    private fun box(b: HullBox) = "M${b.left} ${b.top}H${b.right}V${b.bottom}H${b.left}Z"

    private fun cap(id: Int, key: TextKey, spot: HullSpot, row: Int, index: Int, count: Int): HullCap {
        val b = spot.visible
        fun make(
            kind: HullCap.Kind, pressed: Path, rest: Path? = null, color: Color = C.Black, accent: Color? = null,
        ) = HullCap(id, key, spot, kind, row, index, pressed, rest, color, accent)

        fun framed(
            l: Float, t: Float, r: Float, color: Color, accent: Color? = null,
            kind: HullCap.Kind = HullCap.Kind.SPECIAL,
        ): HullCap {
            val rest = paths.cut(frame, l, t, r, if (row == shiftRow) 278f else HullGeometry.BOTTOM)
            return make(kind, rest, rest, color, accent)
        }

        if (row < shiftRow || row == shiftRow && index in 1 until count - 1) {
            val block = when {
                // The two ends of the top row follow the frame beside them.
                row == 0 && index == 0 -> "M10.5 54H46V${b.bottom}H19.5A19.5 19.5 0 0 0 14.8 ${b.bottom - 7.8f}" +
                    "A14.5 14.5 0 0 1 10.5 ${b.bottom - 18}Z"
                row == 0 && index == count - 1 -> box(b.copy(right = 468.5f))
                else -> box(b)
            }
            return make(HullCap.Kind.CHARACTER, paths.svg(block))
        }
        if (row == shiftRow && index == 0) {
            val isShift = id == KeyCode.SHIFT
            return framed(
                0f, 182f, 68f, C.Slate1, if (isShift) C.Cyan else null,
                if (isShift) HullCap.Kind.SPECIAL else HullCap.Kind.PAGE,
            )
        }
        val mark = "M${b.centerX - 22} 341H${b.centerX + 22}V380H${b.centerX - 22}Z"
        return when (id) {
            KeyCode.TAB -> paths.svg(HullFrame.TAB).let { make(HullCap.Kind.SPECIAL, it, it, C.Slate3) }
            KeyCode.TMUX_PREFIX -> framed(0f, 280.5f, 39f, C.Slate2, C.Coral)
            KeyCode.VIEW_SYMBOLS, KeyCode.VIEW_CHARACTERS ->
                if (isMod) framed(41.5f, 337f, 112f, C.Cyan) else framed(0f, 280.5f, 112f, C.Cyan)
            KeyCode.CLIPBOARD_PASTE -> framed(365.5f, 340f, HullGeometry.WIDTH, C.Slate1, C.Coral)
            KeyCode.DELETE -> bars.fold(Path()) { all, bar -> all.apply { addPath(bar) } }
                .let { make(HullCap.Kind.SPECIAL, it, it, C.Slate2, C.Coral) }
            KeyCode.SPACE -> make(HullCap.Kind.SPECIAL, spaceRun(spot, true), spaceRun(spot, false), C.Slate1)
            KeyCode.ENTER -> paths.svg("M407 283H450A25 25 0 0 1 450 333H407Z")
                .let { make(HullCap.Kind.SPECIAL, it, it, C.Coral, C.Coral) }
            KeyCode.ARROW_LEFT -> paths.svg("M193 361L213 349V373ZM216 357.5H226V364.5H216Z")
                .let { make(HullCap.Kind.SPECIAL, it, it, C.Slate1) }
            KeyCode.ARROW_RIGHT -> paths.svg("M282 361L262 349V373ZM249 357.5H259V364.5H249Z")
                .let { make(HullCap.Kind.SPECIAL, it, it, C.Slate1) }
            // Words and signs on black: the sign lights a block of its own.
            KeyCode.ESCAPE, KeyCode.CTRL, KeyCode.IME_UI_MODE_MEDIA ->
                make(HullCap.Kind.SPECIAL, paths.svg("M${b.left} 353H${b.right}V381H${b.left}Z"))
            '/'.code, '@'.code, ':'.code -> make(HullCap.Kind.CHARACTER, paths.svg(mark))
            else -> make(HullCap.Kind.CHARACTER, paths.svg(box(b)))
        }
    }

    /** The space bar up to its stops: a round end, a cut, and the run. */
    private fun spaceRun(spot: HullSpot, isPressed: Boolean): Path {
        val (t, b) = spaceEdges(isPressed)
        val left = spot.touch.left + 6
        val r = (b - t) / 2
        val run = spot.touch.right - 28
        return paths.svg(
            "M${left + r} ${t}H${left + 21}V${b}H${left + r}A$r $r 0 0 1 ${left + r} ${t}Z" +
                "M${left + 24} ${t}H${run}V${b}H${left + 24}Z",
        )
    }

    private fun spaceEdges(isPressed: Boolean) = if (isPressed) 290f to 326f else 295f to 321f

    fun hasHint(cap: HullCap): Boolean =
        isLetters && cap.kind == HullCap.Kind.CHARACTER && cap.row <= shiftRow && cap.key.hintedLabel != null

    private val bars get() = BARS.map { (top, bottom) -> paths.svg("M407 ${top}H465V${bottom}H407Z") }
    private val litBars = bars
    private val enterArrow = paths.pinned("M451 299v11h-26m6 -6l-6 6 6 6", 438f, 308f)

    /** The black sheet, and the parts of the frame that are not keys: under the app name, the spine, the right-hand rule. */
    fun HullPen.frame(live: Color?, corner: Color, willFix: Boolean) {
        box(0f, HullGeometry.KEYS_TOP, HullGeometry.WIDTH, HullGeometry.BOTTOM, C.Black)
        appCorner(app, edge, live, corner, willFix)
        fill(spine, C.Deep)
        fill(foot, C.Slate4)
        fill(voice, live ?: C.Deep)
    }

    fun HullPen.key(cap: HullCap, now: HullMoment, isPressed: Boolean, held: HullCap? = null) {
        when (cap.kind) {
            HullCap.Kind.CHARACTER -> character(cap, now, isPressed, held)
            HullCap.Kind.PAGE -> {
                fill(cap.pressed, if (isPressed) C.Bright else cap.color)
                stroke(shiftScore, C.Black, SCORE)
                text(10f, 270f, LABEL, if (cap.id == KeyCode.VIEW_SYMBOLS2) "MORE" else "123", C.Black)
            }
            HullCap.Kind.SPECIAL -> special(cap, now, isPressed)
        }
    }

    /**
     * A letter, digit or sign on black, with what holding it types beside it. While another letter is
     * [held], the letters step back, and those its tab covers are left out.
     */
    private fun HullPen.character(cap: HullCap, now: HullMoment, isPressed: Boolean, held: HullCap?) {
        if (cap === held) return
        val touch = cap.spot.touch
        val x = cap.spot.visible.centerX
        val bottom = touch.bottom
        val label = cap.key.label.orEmpty()
        if (isPressed) fill(cap.pressed, C.Bright)
        fun ink(rest: Color) = if (isPressed) C.Black else rest
        val code = cap.id
        when {
            cap.row > shiftRow + 1 -> dockSign(label, x, ink(C.Peach))
            isPad && code in '0'.code..'9'.code ->
                sign(label, x, PAD_MIDDLES[cap.row], 60f, ink(C.Cyan))
            isPad && code == '.'.code -> box(x - 5f, 315f, x + 5f, 325f, ink(C.Peach))
            cap.row > shiftRow -> text(x, 322f, 38f, label, ink(C.Peach), Anchor.MIDDLE)
            !isLetters -> sign(
                label, x + padShift(cap), PAD_MIDDLES[cap.row], if (isPad) 32f else 36f, ink(C.Peach),
            )
        }
        if (!isLetters || cap.row > shiftRow) return

        val isCovered = held != null && HullTab.over(held).covers(cap)
        if (!isCovered) {
            val color = if (held == null) ink(C.Bright) else C.Slate3
            text(x, bottom - if (cap.row == shiftRow) 23f else 21f, 42f, label, color, Anchor.MIDDLE, maxWidth = 44f)
        }
        if (isPressed) return
        if (label.lowercase() in HOME_KEYS) box(x - 7f, bottom - 7f, x + 7f, bottom - 4.5f, if (held == null) C.Slate2 else C.Slate4)
        val top = cap.spot.visible.top - 2f
        if (now.isCtrl) {
            // Ctrl is latched: the hint says what the chord does, and the rest go blank.
            CtrlReveal.plateLabel(cap.key.computedData.code)
                ?.let { text(x, top + 18f, 15f, it, C.Ink, Anchor.MIDDLE) }
            return
        }
        cap.key.hintedLabel?.let {
            val isEnd = cap.row == 0 && cap.index == 9
            val y = top + if (cap.row == 0) 10f else 12f
            sign(it, x + if (isEnd) 10f else 16f, y, HullSigns.BASE, if (held == null) hintColor(it) else C.Slate4)
        }
    }

    /** On the pad, ! and ( keep clear of the frame, and ? stands under the signs above it. */
    private fun padShift(cap: HullCap) = when {
        !isPad || cap.index > 1 -> 0f
        cap.row == shiftRow -> 11.5f
        cap.index == 0 -> 8f
        else -> 0f
    }

    private fun hintColor(label: String) = if (label[0].isDigit()) C.Cyan else C.Peach

    private fun HullPen.dockSign(label: String, x: Float, color: Color) = when (label) {
        "/" -> text(x + 2f, 372f, 28f, label, color, Anchor.MIDDLE)
        "@" -> text(x - 3f, 373f, 29f, label, color, Anchor.MIDDLE)
        else -> text(x + if (isMod) 0f else 4f, 374f, 32f, label, color, Anchor.MIDDLE)
    }

    /**
     * The held letter with its tab: an outline, the character, and a gauge that fills until the hold
     * counts. Then the tab floods with the character's colour and letting go types it.
     */
    fun HullPen.heldKey(cap: HullCap, charge: Int, isTaken: Boolean) {
        val label = cap.key.hintedLabel ?: return
        val tab = HullTab.over(cap)
        val color = hintColor(label)
        val (l, t, r, b) = tab.box
        val top = cap.spot.visible.top
        val foot = top + 70f // Clear of the descenders of g, j, p, q and y.
        fill(paths.svg("M$l ${top}H${r}V${foot}H${l + 12}A12 12 0 0 1 $l ${foot - 12}Z"), C.Slate2)
        text(
            cap.spot.visible.centerX, cap.spot.touch.bottom - if (cap.row == shiftRow) 23f else 21f, 42f,
            cap.key.label.orEmpty(), C.Bright, Anchor.MIDDLE, maxWidth = 44f,
        )
        // P stands beside the right-hand rule: no sliver of it between the two.
        if (cap.row == 0 && cap.index == 9) box(r, HullGeometry.KEYS_TOP, 471f, 67f, C.Black)
        fun shape(d: Float) = paths.svg(
            "M${l + d} ${b - d}V${t + 18}A${18 - d} ${18 - d} 0 0 1 ${l + 18} ${t + d}H${r - d}V${b - d}Z",
        )
        stroke(shape(0f), C.Black, 5f)
        fill(shape(0f), if (isTaken) color else C.Black)
        val size = if (cap.row == 0) 33f else 39f
        sign(label, (l + r) / 2 + 1, (t + b - 8.5f) / 2, size, if (isTaken) C.Black else color)
        if (isTaken) return
        stroke(shape(1f), color, 2f)
        val step = (r - l - 8 - 2 * (HullHold.STEPS - 1)) / HullHold.STEPS
        for (i in 0 until HullHold.STEPS) {
            val x = l + 4 + i * (step + 2)
            box(x, b - 9.5f, x + step, b - 4f, if (i < charge) color else C.Slate4)
        }
    }

    private fun HullPen.special(cap: HullCap, now: HullMoment, isPressed: Boolean) {
        val isOn = when (cap.id) {
            KeyCode.SHIFT -> now.shift != InputShiftState.UNSHIFTED || now.isCtrl || now.isAlt
            KeyCode.TMUX_PREFIX -> now.isMod
            KeyCode.CTRL -> now.isCtrl
            else -> false
        }
        val isLit = isPressed || isOn
        val shape = if (isLit) cap.pressed else cap.rest
        val color = when {
            isLit -> C.Bright
            cap.id == KeyCode.CLIPBOARD_PASTE && !now.canPaste -> C.Slate4
            else -> cap.color
        }
        if (shape != null) fill(shape, color)
        fun ink(rest: Color) = if (isLit) C.Black else rest
        fun word(word: String, shift: Float) =
            text(cap.spot.touch.centerX + shift, 376f, LABEL, word, ink(C.Ink), Anchor.MIDDLE)
        when (cap.id) {
            KeyCode.SHIFT -> {
                stroke(shiftScore, C.Black, SCORE)
                text(
                    10f, 270f, LABEL,
                    when {
                        now.isCtrl -> "CTRL"
                        now.isAlt -> "ALT"
                        now.shift == InputShiftState.CAPS_LOCK -> "CAPS"
                        else -> "SHIFT"
                    },
                    C.Black, maxWidth = 46f,
                )
            }
            KeyCode.TAB -> text(27f, 327f, LABEL, "TAB", ink(C.Bright))
            KeyCode.TMUX_PREFIX -> {
                tabOnTop(now)
                text(8f, 376f, 18f, "MOD", C.Black)
            }
            KeyCode.VIEW_SYMBOLS, KeyCode.VIEW_CHARACTERS -> {
                tabOnTop(now)
                val word = if (cap.id == KeyCode.VIEW_SYMBOLS) "123" else "ABC"
                if (isMod) text(43f, 376f, 18f, word, C.Black) else text(16f, 376f, 30f, word, C.Black)
            }
            KeyCode.ESCAPE -> word("ESC", -5f)
            KeyCode.CTRL -> word("CTRL", 2f)
            KeyCode.IME_UI_MODE_MEDIA -> word("EMOJI", -5f)
            KeyCode.CLIPBOARD_PASTE ->
                text(465f, 376f, LABEL, "PASTE", if (now.canPaste || isLit) C.Black else C.Slate1, Anchor.END)
            KeyCode.DELETE -> text(465f, 270f, LABEL, "DEL", if (isPressed) C.Bright else C.Ink, Anchor.END)
            KeyCode.SPACE -> {
                // The stops light up while space is about to change the word.
                val (t, b) = spaceEdges(isPressed)
                val right = cap.spot.touch.right
                val stop = if (now.willFix) C.Coral else if (isPressed) C.Bright else C.Slate2
                box(right - 25, t, right - 15, b, stop)
                box(right - 12, t, right - 8, b, stop)
            }
            KeyCode.ENTER -> {
                // GO, SEARCH, SEND: when the app names what Enter does, the key says so.
                val word = cap.key.label?.uppercase()?.takeIf { it.length in 2..6 && it != "ENTER" }
                if (word != null) text(436f, 315f, 22f, word, C.Black, Anchor.MIDDLE, maxWidth = 50f)
                else stroke(enterArrow, C.Black, 3f)
            }
            // The two arrows pull at one cursor.
            KeyCode.ARROW_LEFT -> if (!isPressed && !isPulled()) cursor(0f) else if (isPressed) cursor(-7f)
            KeyCode.ARROW_RIGHT -> if (isPressed) cursor(7f)
        }
    }

    private fun isPulled() = caps.any { it.key.isPressed && (it.id == KeyCode.ARROW_LEFT || it.id == KeyCode.ARROW_RIGHT) }

    private fun HullPen.cursor(pull: Float) = box(236f + pull, 343f, 239f + pull, 379f, C.Bright)

    /** The band under Tab belongs to the key below it, so Tab goes back on top. */
    private fun HullPen.tabOnTop(now: HullMoment) {
        fill(tabSeam, C.Black)
        caps.firstOrNull { it.id == KeyCode.TAB }?.let { special(it, now, isPressed = it.key.isPressed) }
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
        val run = caps.first { it.id == KeyCode.SPACE }.spot.touch
        val middle = run.centerX
        val pitch = (run.width - 60f) / SPACE_DOT_COUNT
        for (i in 0 until SPACE_DOT_COUNT) {
            val isLit = if (delete > 0) {
                (if (DeleteSwipeReadout.isForward) i else SPACE_DOT_COUNT - 1 - i) < deleteSwipeLitDots(delete)
            } else {
                i == cursorTravelDot(travel)
            }
            dot(middle + (i - (SPACE_DOT_COUNT - 1) / 2f) * pitch, 308f, if (isLit) 6f else 3f, C.Black)
        }
    }

    companion object {
        /** Size of the words on the frame. */
        const val LABEL = 19f

        private val HOME_KEYS = setOf("f", "j")
        private val BARS = listOf(213f to 233f, 235.5f to 243.5f, 246f to 250f)

        /** Width of the line scored into Shift. */
        private const val SCORE = 1.4f

        /** The middles of the digits' four rows, a little closer together than the letters'. */
        private val PAD_MIDDLES = listOf(87f, 160f, 233f, 306f)

        /** The corner under the app's name: a block, and a strip at the screen's edge that lights with the line. */
        fun HullPen.appCorner(block: Path, edge: Path, live: Color?, color: Color, willFix: Boolean) {
            fill(block, live ?: color)
            if (live != null) return
            box(HullFrame.EDGE, 0f, HullFrame.EDGE_SEAM, HullFrame.APP_BOTTOM, C.Black)
            fill(edge, if (willFix) C.Coral else C.Slate1)
        }

        /** Delete bars lit: one when pressed, then more as the repeat runs or a delete swipe grows. */
        internal fun barsLit(repeats: Int, isPressed: Boolean, swipe: Int): Int = when {
            swipe > 0 && !DeleteSwipeReadout.isForward -> swipe.coerceIn(1, BARS.size)
            repeats > 0 -> (1 + repeats / 3).coerceAtMost(BARS.size)
            isPressed -> 1
            else -> 0
        }
    }
}
