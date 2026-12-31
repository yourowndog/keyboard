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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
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
import dev.patrickgold.florisboard.ime.theme.keyskin.KeySkin
import dev.patrickgold.florisboard.ime.theme.lcars.BoardLight
import dev.patrickgold.florisboard.ime.theme.lcars.BoardMotion
import dev.patrickgold.florisboard.ime.theme.lcars.boardLight
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.sqrt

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

/** The frame lights up while voice runs, in one colour while it listens and another while it works. */
internal fun voiceLight(state: KeyboardState, paint: HullPaint): Color? = when {
    state.isTranscribing -> paint.work
    state.isRecording -> paint.listen
    else -> null
}

/**
 * Draws the hull board for [keyboard], whose bounds [HullGeometry.applyTo] has already placed after [plan].
 *
 * Letters are type on a plain field, without caps. Everything else is one frame, a single silhouette that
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
    plan: HullPlan,
    evaluator: ComputingEvaluator,
    isPreview: Boolean,
    /** The character that letting go of a held key types, once the hold counts, or null before that. */
    takenHold: (TextKey) -> Int?,
    longPressDelay: Int,
    keySkin: KeySkin? = null,
) {
    val density = LocalDensity.current
    val width = constraints.maxWidth.toFloat()
    val height = constraints.maxHeight.toFloat()
    val style = rememberHullStyle()
    val measurer = rememberTextMeasurer(cacheSize = 256)
    val sheet = plan.sheet
    val scale = remember(width, height, plan) { HullScale(width, height, bottom = sheet.bottom) }
    val art = remember(keyboard, scale, plan, style, keySkin) {
        HullBoardArt(keyboard, scale, plan, style.paint, keySkin?.let(::HullSkin))
    }

    val state = evaluator.state
    val moment = HullMoment(
        shift = state.inputShiftState,
        isCtrl = state.isCtrlPressed || state.isCtrlLocked,
        isAlt = state.isAltPressed,
        isMod = state.isTmuxPrefixActive,
        canPaste = art.caps.any { it.id == KeyCode.CLIPBOARD_PASTE && it.key.isEnabled },
        willFix = HullLink.willFix,
        live = voiceLight(state, style.paint),
    )

    if (!isPreview) {
        SideEffect {
            // The crosshair is the only answer to a tap here: no key asks for the older coloured ripple.
            for (cap in art.caps) BoardLight.keyAccents.remove(cap.key)
        }
    }
    DrainDelete()
    val held = heldKey(art, moment, longPressDelay)

    // The opening sweep runs over the keys only: they light up in a frame that is already there. Phosphor
    // has letters that decrypt instead, and would flash.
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

    // The scenes are drawn for the letters' place on the designed sheet, and go where the letters are.
    val sceneScale = art.sceneScale
    val scene = remember(sceneScale, style) { style.look.scene(sceneScale, style.pictures) }
    val clock = rememberSceneClock(style, isPreview)
    val texture = Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    val live = moment.live
    val corner = HullLink.appColor
    Box(
        Modifier.fillMaxSize()
            .hullGlitch(style.paint.live, style.paint.latch, top = HullGeometry.KEYS_TOP, bottom = sheet.bottom, loose = sheet.loose),
    ) {
        // Only this layer is drawn again for every frame of the scene.
        Canvas(Modifier.fillMaxSize().clipToBounds()) {
            HullPen(this, scale, measurer, style).box(0f, HullGeometry.KEYS_TOP, HullGeometry.WIDTH, sheet.bottom, style.paint.field)
            with(scene) { HullPen(this@Canvas, sceneScale, measurer, style).draw(clock.moment(art)) }
        }
        Canvas(texture) {
            with(art) { HullPen(this@Canvas, scale, measurer, style).frame(live, corner ?: style.paint.app, moment.willFix) }
        }
        Box(Modifier.fillMaxSize().then(if (isPreview) Modifier else Modifier.boardLight(tint = style.paint.num) { Offset.Zero })) {
            Canvas(texture) {
                val pen = HullPen(this, scale, measurer, style)
                for (cap in art.caps) {
                    if (!cap.key.isVisible) continue
                    val phase = phaseOf(cap)
                    if (phase == BoardMotion.Phase.DARK) continue
                    with(art) { pen.key(cap, moment, isPressed = phase == BoardMotion.Phase.LIT && style.dress != HullDress.PHOSPHOR, held) }
                }
                with(art) { pen.bandScore() }
            }
            // Letters that decrypt are type on the field, not on a skin.
            if (style.dress == HullDress.PHOSPHOR && !isPreview && !moment.isCtrl && keySkin == null) {
                Canvas(Modifier.fillMaxSize()) {
                    with(scene) { HullPen(this@Canvas, sceneScale, measurer, style).drawOver(clock.moment(art), art.letters) }
                }
            }
            Canvas(Modifier.fillMaxSize()) {
                val pen = HullPen(this, scale, measurer, style)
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
        if (!isPreview) {
            Canvas(Modifier.fillMaxSize()) { HullPen(this, scale, measurer, style).sheen(art.solids, art.sheenShade, sheet.bottom) }
        }
    }
    if (held != null) {
        // Not clipped: over the top row the tab stands in the smart bar's window.
        Canvas(Modifier.fillMaxSize()) {
            with(art) { HullPen(this@Canvas, scale, measurer, style).heldKey(held, HullHold.charge, takenHold(held.key)) }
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
    val color: Color = Color.Unspecified,
) {
    /** What sliding aside while holding types, see [HullHints]. */
    val secondHint: String? get() = key.computedPopups.relevant.firstOrNull()?.takeIf { it.code > KeyCode.SPACE }?.code?.toChar()?.toString()

    /** Whether it stands on the field by itself: not part of the frame, and not a cell of the dock. */
    val isOnField: Boolean get() = kind == Kind.CHARACTER && rest == null

    enum class Kind { CHARACTER, PAGE, SPECIAL }
}

/** The frame, in design units. The smart bar draws the part above [HullGeometry.KEYS_TOP]. */
internal object HullFrame {
    /**
     * One silhouette: thick under the app name, thin past Q, swelling where the letters step in,
     * round the corner under Tab, and on along the bottom as the dock. Its outer edge is square to
     * the screen, because what is behind the keyboard's own corner can't be made transparent in
     * every app: all its curves are on the inside, against the board's own field.
     */
    const val FRAME = "M0 0H400V7H91A17.5 17.5 0 0 0 91 42H112V48H22A14 14 0 0 0 8 62V107A17 17 0 0 0 13 119" +
        "A17 17 0 0 1 18 131V188A17 17 0 0 0 35 205H45A21 21 0 0 1 66 226V313A32 32 0 0 0 98 345H475V390H0Z"

    /** The voice cap closes the window on the right and runs on down the edge as a rule. */
    const val VOICE = "M374 0H475V200H471V58A10 10 0 0 0 461 48H374V42H384A17.5 17.5 0 0 0 384 7H374Z"

    /** [FRAME] with its lower part where the rows of [s] are: every curve keeps its size, only the straight runs change. */
    fun frame(s: HullSheet): String = with(s) {
        "M0 0H400V7H91A17.5 17.5 0 0 0 91 42H112V48H22A14 14 0 0 0 8 62V${row2 - 20}A17 17 0 0 0 13 ${row2 - 8}" +
            "A17 17 0 0 1 18 ${row2 + 4}V${row3 - 14}A17 17 0 0 0 35 ${row3 + 3}H45A21 21 0 0 1 66 ${row3 + 24}" +
            "V${dockEdge - turn}A$turn $turn 0 0 0 ${66 + turn} ${dockEdge}H475V${bottom}H0Z"
    }

    /** [VOICE], down to where Delete begins. */
    fun voice(s: HullSheet) = "M374 0H475V${s.row3 - 2}H471V58A10 10 0 0 0 461 48H374V42H384A17.5 17.5 0 0 0 384 7H374Z"

    /** Tab nests inside the dock's corner: bands turning the same corner. It ends in a cut, where the band goes on. */
    fun tab(s: HullSheet) = with(s) {
        val foot = dockEdge - if (isDouble) 3 else 7
        val right = if (isDouble) "${66 + turn - sqrt(turn * turn - (turn - 3) * (turn - 3))} $foot" else "72 ${dockEdge - 13.35f}V$foot"
        "M18.5 ${lettersEnd + 1.5f}H66V${dockEdge - turn}A$turn $turn 0 0 0 ${right}H48.5" +
            "A${TAB_TURN} ${TAB_TURN} 0 0 1 18.5 ${foot - TAB_TURN}Z"
    }

    /** The field's corner beside Tab. Over two rows it is small, so that the upper one is level from its second key on. */
    private val HullSheet.turn get() = if (isDouble) 14f else 32f
    private const val TAB_TURN = 30f

    /** A line scored into Shift, along its contour. */
    fun shiftScore(s: HullSheet) = with(s) {
        "M10 ${row3 - 20}V${row3 - 6}A17 17 0 0 0 27 ${row3 + 11}H38A20 20 0 0 1 58 ${row3 + 31}V${lettersEnd - 1}"
    }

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
internal class HullBoardArt(
    keyboard: TextKeyboard,
    private val scale: HullScale,
    private val plan: HullPlan,
    look: HullPaint,
    private val skin: HullSkin? = null,
) {
    val sheet = plan.sheet
    private val firstRow = plan.firstRow
    private val shiftRow = plan.shiftRow
    private val dockRow = plan.dockRow
    private val rows = plan.rows

    /** Where the scenes' sheet lies: its letters on the board's. */
    val sceneScale = ((sheet.lettersEnd - sheet.row1 + 2) / SCENE_LETTERS).let { k ->
        HullScale(
            scale.width, (HullGeometry.SCENE_BOTTOM - HullGeometry.KEYS_TOP) * k * scale.sy,
            offset = scale.y(sheet.row1 - 2),
        )
    }

    /** [box] on the scenes' sheet. */
    fun onScene(box: HullBox): HullBox {
        fun y(y: Float) = (scale.y(y) - sceneScale.offset) / sceneScale.sy + sceneScale.top
        return box.copy(top = y(box.top), bottom = y(box.bottom))
    }

    private val paths = HullPaths(scale)
    private val frame = paths.svg(HullFrame.frame(sheet))
    private val voice = paths.svg(HullFrame.voice(sheet))
    private val app = paths.cut(frame, 0f, 0f, HullFrame.APP_RIGHT, HullFrame.APP_BOTTOM)
    private val edge = paths.cut(frame, 0f, 0f, HullFrame.EDGE, HullFrame.APP_BOTTOM)
    private val spine = paths.cut(frame, 0f, 64.5f, 22f, sheet.row3 - 22.5f)
    private val comma = paths.pinned("M96 313H103V320.5L99 328H94.5L96 320.5Z", 99.5f, 317f, markX(','), markY)
    private val fineComma = paths.pinned("M96.4 317A3 3 0 0 1 102.6 316.4C102.6 321 100.2 325 96 327.4L95.2 326.2C97.6 324.4 99 322.4 99.2 320A3 3 0 0 1 96.4 317Z", 99.5f, 317f, markX(','), markY)
    private val shiftScore = paths.svg(HullFrame.shiftScore(sheet))
    private val tab = paths.svg(HullFrame.tab(sheet))

    /** Delete's top, middle and bottom. */
    private val deleteTop = sheet.row3 + 7
    private val deleteEnd = sheet.lettersEnd - 8
    private val deleteMiddle = (deleteTop + deleteEnd) / 2
    private val deleteBack = paths.svg("M404 ${deleteMiddle}L421 ${deleteTop}H475V${deleteEnd}H421Z")
    private val markY get() = sheet.spaceTop + 38f * sheet.sizes.space / HullSizes.SPACE
    private val spaceMiddle = (sheet.spaceTop + sheet.spaceBottom) / 2
    private val isLetters = keyboard.mode == KeyboardMode.CHARACTERS
    val isPad = HullGeometry.isPad(rows)

    /** The corner of the dock: the key whose band runs up beside Tab, and with two rows the one nested in it. */
    private val outer = rows.drop(dockRow).lastOrNull()?.firstOrNull { it != 0 } ?: 0
    private val inner = if (sheet.isDouble) rows[dockRow].firstOrNull { it != 0 } ?: 0 else 0

    /** The lower of two rows, a band in the paint of the corner. */
    private fun isLow(row: Int) = sheet.isDouble && row == dockRow + 1

    /** A line scored into the outer band where it turns, up to the end of its first key. */
    private val bandScore = if (!sheet.isDouble) null else {
        val y = sheet.bottom - 5.5f
        val first = plan.spots.last().filter { it.touch.width > 0 }.minBy { it.touch.left }
        paths.svg("M14 ${sheet.bottom}A4 4 0 0 1 18 ${y}H${first.touch.right}")
    }

    private fun markX(mark: Char): Float = rows[shiftRow + 1].indexOf(mark.code).let { if (it < 0) 0f else plan.spots[shiftRow + 1][it].touch.centerX }

    private val isCluster = KeyCode.ARROW_UP in rows.lastOrNull().orEmpty()
    private val hasArrows = !isCluster && rows.drop(dockRow).any { KeyCode.ARROW_LEFT in it }

    /** Paste and CTRL stand higher than a single row. Over two rows that would be the cells above them. */
    private val hasShoulders = !sheet.isDouble && !isCluster

    /** How round those are. Between two rows the arrows are a step in the bands, not buttons on them. */
    private val shoulder = if (sheet.isDouble) 4f else 10f

    /** Top of the cells that stand higher than the rest of the dock. */
    private val raisedTop = sheet.dockEdge - 6

    val caps: List<HullCap> = buildList {
        rows.forEachIndexed { r, row ->
            row.forEachIndexed { k, id ->
                if (id != 0) add(cap(id, keyboard.arrangement[r][k], plan.spots[r][k], r, k, row.size, look))
            }
        }
    }

    /** Everything solid: what light glides over ([sheen]). */
    val solids: List<SheenPiece> = listOf(
        SheenPiece(SheenPiece.APP, app, isTiled = true), SheenPiece(SheenPiece.SPINE, spine, isTiled = true),
        SheenPiece(SheenPiece.VOICE, voice, isTiled = true),
    ) + caps.filter { skin?.wornBy(it, isPressed = false) == null }.mapNotNull { cap ->
        val isCorner = cap.id == KeyCode.SHIFT || cap.id == outer || cap.id == inner
        // The corner runs on under Tab, which has a light of its own.
        val shape = cap.rest?.let { if (isCorner && cap.id != KeyCode.SHIFT) Path().apply { op(it, tab, PathOperation.Difference) } else it }
        shape?.let { SheenPiece(SheenPiece.KEYS + cap.row * 20 + cap.index, it, isTiled = isCorner, takesLine = isCorner || cap.id == KeyCode.SPACE) }
    }

    /** The keys that are letters, for a scene that passes in front of them. */
    val letters = if (isLetters) caps.filter { it.kind == HullCap.Kind.CHARACTER && it.row in firstRow..shiftRow } else emptyList()

    private fun box(b: HullBox) = "M${b.left} ${b.top}H${b.right}V${b.bottom}H${b.left}Z"

    private fun cap(id: Int, key: TextKey, spot: HullSpot, row: Int, index: Int, count: Int, look: HullPaint): HullCap {
        val b = spot.visible
        fun make(
            kind: HullCap.Kind, pressed: Path, rest: Path? = null, color: Color = Color.Unspecified,
        ) = HullCap(id, key, spot, kind, row, index, pressed, rest, color)

        fun framed(
            l: Float, t: Float, r: Float, end: Float, color: Color,
            kind: HullCap.Kind = HullCap.Kind.SPECIAL,
        ): HullCap {
            val rest = paths.cut(frame, l, t, r, end)
            return make(kind, rest, rest, color)
        }

        if (row < firstRow) {
            // The number row passes in front of the frame's thin side.
            val block = paths.svg(box(if (index == 0) b.copy(left = 10.5f) else if (index == count - 1) b.copy(right = 468.5f) else b))
            return if (id > KeyCode.SPACE) make(HullCap.Kind.CHARACTER, block) else make(HullCap.Kind.SPECIAL, block, block, look.cell)
        }
        val isTop = row == firstRow
        if (row < shiftRow || row == shiftRow && index in 1 until count - 1) {
            val block = when {
                // The two ends of the top row follow the frame beside them.
                isTop && index == 0 && b.left < 10f && sheet.letter > 60f -> "M10.5 ${b.top}H${b.right}V${b.bottom}H19.5A19.5 19.5 0 0 0 14.8 ${b.bottom - 7.8f}" +
                    "A14.5 14.5 0 0 1 10.5 ${b.bottom - 18}Z"
                isTop && index == count - 1 -> box(b.copy(right = minOf(b.right, 468.5f)))
                else -> box(b)
            }
            return make(HullCap.Kind.CHARACTER, paths.svg(block))
        }
        if (row == shiftRow && index == 0) {
            val isShift = id == KeyCode.SHIFT
            return framed(
                0f, sheet.row3 - 20, 68f, sheet.lettersEnd - 1, look.shift,
                if (isShift) HullCap.Kind.SPECIAL else HullCap.Kind.PAGE,
            )
        }
        val isDock = row >= dockRow
        // Beside the corner the frame is still turning, so the top of these keys is the end of the curve, or Tab's foot.
        val isTurning = isDock && row == dockRow && b.left < 98f

        /**
         * A key of the dock: a box, or what the frame leaves of it. Two rows are two bands with hairlines in them instead of
         * boxes side by side, the lower one in the corner's paint: the dock at the foot of Sam's launcher.
         */
        fun cell(kind: HullCap.Kind, color: Color): HullCap {
            val hair = if (sheet.isDouble) sheet.sizes.seamAcross * 0.36f else 0f
            val isEnd = b.right > WIDTH - 5
            val c = b.copy(
                left = b.left - hair, right = if (isEnd) WIDTH else b.right + hair,
                top = b.top + if (isLow(row)) BAND_GAP else 0f, bottom = b.bottom - if (sheet.isDouble && !isLow(row)) BAND_GAP else 0f,
            )
            val shape = when {
                sheet.isDouble && isEnd && !isLow(row) ->
                    paths.svg("M${c.left} ${c.top}H${WIDTH - 5}A5 5 0 0 1 $WIDTH ${c.top + 5}V${c.bottom - 5}A5 5 0 0 1 ${WIDTH - 5} ${c.bottom}H${c.left}Z")
                isTurning && !sheet.isDouble -> paths.cut(frame, c.left, sheet.dockEdge - if (b.left < 73f) 4 else 15, c.right, c.bottom)
                else -> paths.svg(box(c))
            }
            return shape
                .let { make(kind, it, it, if (isLow(row)) look.corner else color) }
        }

        /** The arrows' cell, and the one of Paste and CTRL, stand higher than the rest of the dock, with round shoulders. */
        fun raised(outer: Float, inner: Float, color: Color, top: Float = raisedTop): HullCap {
            val r = shoulder
            val sweep = if (outer < inner) 1 else 0
            return paths.svg("M$outer ${b.bottom}V${top + r}A$r $r 0 0 $sweep ${if (outer < inner) outer + r else outer - r} ${top}H${inner}V${b.bottom}Z")
                .let { make(HullCap.Kind.SPECIAL, it, it, color) }
        }
        if (isDock && id == outer) {
            // With a second band nested in it, this one is thin beside Tab, and turns under that band.
            val shape = if (inner == 0) paths.cut(frame, 0f, sheet.lettersEnd + 1.5f, b.right, sheet.bottom) else {
                val t = b.top + BAND_GAP
                paths.svg("M0 ${sheet.lettersEnd + 1.5f}H8V${t - NEST}A$NEST $NEST 0 0 0 ${8 + NEST} ${t}H${b.right + sheet.sizes.seamAcross * 0.36f}V${sheet.bottom}H0Z")
            }
            return make(HullCap.Kind.SPECIAL, shape, shape, look.corner)
        }
        if (isDock && id == inner) {
            val end = b.bottom - BAND_GAP
            val r = NEST - 1.5f
            val band = paths.svg("M9.5 ${sheet.lettersEnd + 1.5f}H${b.right + sheet.sizes.seamAcross * 0.36f}V${end}H${9.5f + r}A$r $r 0 0 1 9.5 ${end - r}Z")
            val shape = Path().apply { op(frame, band, PathOperation.Intersect) }
            return make(HullCap.Kind.SPECIAL, shape, shape, look.cell)
        }
        return when (id) {
            KeyCode.TAB -> tab.let { make(HullCap.Kind.SPECIAL, it, it, look.tab) }
            KeyCode.CLIPBOARD_PASTE -> if (hasShoulders) raised(b.left, b.right, look.paste) else cell(HullCap.Kind.SPECIAL, look.paste)
            KeyCode.DELETE -> bars.fold(Path()) { all, bar -> all.apply { addPath(bar) } }
                .let { make(HullCap.Kind.SPECIAL, it, it, look.delete) }
            KeyCode.SPACE -> make(HullCap.Kind.SPECIAL, spaceRun(spot, true), spaceRun(spot, false), look.space)
            KeyCode.ENTER -> {
                val (t, e) = sheet.spaceTop + 4 to sheet.spaceBottom - 4
                val r = (e - t) / 2
                paths.svg("M${b.left + 1.75f} ${t}H${enterEnd(b) - r}A$r $r 0 0 1 ${enterEnd(b) - r} ${e}H${b.left + 1.75f}Z")
                    .let { make(HullCap.Kind.SPECIAL, it, it, look.live) }
            }
            // Between the two halves of the arrows' cell runs a slot, with the cursor in it.
            KeyCode.ARROW_LEFT -> if (isCluster) cell(HullCap.Kind.SPECIAL, look.nav) else raised(b.left, CURSOR - 4, look.nav)
            KeyCode.ARROW_RIGHT -> if (isCluster) cell(HullCap.Kind.SPECIAL, look.nav) else raised(b.right, CURSOR + 4, look.nav)
            KeyCode.ARROW_UP, KeyCode.ARROW_DOWN -> cell(HullCap.Kind.SPECIAL, look.nav)
            // The ends of the cluster are its shoulders.
            KeyCode.MOVE_START_OF_LINE -> raised(b.left, b.right, look.nav, sheet.dockEdge - 5)
            KeyCode.MOVE_END_OF_LINE -> raised(b.right, b.left, look.nav, sheet.dockEdge - 5)
            KeyCode.CURSOR_JOYSTICK -> paths.svg(box(b.copy(top = sheet.spaceTop + 4, bottom = sheet.spaceBottom - 4)))
                .let { make(HullCap.Kind.SPECIAL, it, it, look.nav) }
            KeyCode.CTRL, KeyCode.ESCAPE, KeyCode.IME_UI_MODE_MEDIA -> cell(HullCap.Kind.SPECIAL, look.cell)
            in HullGeometry.PAGE_KEYS, KeyCode.TMUX_PREFIX ->
                if (isDock) cell(HullCap.Kind.SPECIAL, look.corner)
                else paths.svg(box(b.copy(top = sheet.spaceTop + 4, bottom = sheet.spaceBottom - 4)))
                    .let { make(HullCap.Kind.SPECIAL, it, it, look.cell) }
            else -> if (isDock) cell(HullCap.Kind.CHARACTER, look.cell) else make(HullCap.Kind.CHARACTER, paths.svg(box(b)))
        }
    }

    private fun enterEnd(b: HullBox) = b.right + sheet.sizes.seamAcross / 2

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

    private fun spaceEdges(isPressed: Boolean): Pair<Float, Float> {
        val half = if (isPressed) minOf(18f, sheet.sizes.space / 2 - 2) else minOf(13f, sheet.sizes.space / 2 - 6)
        return spaceMiddle - half to spaceMiddle + half
    }

    fun hasHint(cap: HullCap): Boolean =
        isLetters && cap.kind == HullCap.Kind.CHARACTER && cap.key.hintedLabel != null

    /** Delete: a head that points back at the word, then two bars, the last in two parts. */
    private val bars get() = listOf(
        "M404 ${deleteMiddle}L421 ${deleteTop}H443V${deleteEnd}H421Z",
        "M445.5 ${deleteTop}H457V${deleteEnd}H445.5Z",
        "M459.5 ${deleteTop}H467.5V${deleteEnd}H459.5ZM470 ${deleteTop}H475V${deleteEnd}H470Z",
    ).map { paths.svg(it) }
    private val litBars = bars
    private val deleteCross = paths.pinned("M422 233.5L435 246.5M435 233.5L422 246.5", 428.5f, 240f, 428.5f, deleteMiddle)
    private val enterArrow = paths.pinned("M451 299v11h-26m6 -6l-6 6 6 6", 438f, 308f, 438f - sheet.sizes.inset, spaceMiddle)

    /** The board's own arrows: a nose and a bar, cut like Delete's head, one on each side of the cursor. */
    private val arrowsMiddle = (raisedTop + (sheet.docks.lastOrNull()?.endInclusive ?: sheet.bottom)) / 2
    private val cursorBar = if (!hasArrows) null else
        paths.svg("M${CURSOR - 1.5f} ${raisedTop + 5}H${CURSOR + 1.5f}V${sheet.bottom}H${CURSOR - 1.5f}Z")
    private val arrowSize = if (sheet.isDouble) 1f else minOf(1f, sheet.sizes.dock / 44f)
    private val arrowLeft = paths.pinned("M197.5 365L214.5 351H220.5V379H214.5ZM224 351H228V379H224Z", 212.75f, 365f, arrowX(KeyCode.ARROW_LEFT), arrowsMiddle, arrowSize)
    private val arrowRight = paths.pinned("M277.5 365L260.5 351H254.5V379H260.5ZM247 351H251V379H247Z", 262.25f, 365f, arrowX(KeyCode.ARROW_RIGHT), arrowsMiddle, arrowSize)

    /** The middle of an arrow's half: what the slot between them takes off belongs to both. */
    private fun arrowX(id: Int): Float {
        val row = rows.withIndex().firstOrNull { id in it.value } ?: return 0f
        val middle = plan.spots[row.index][row.value.indexOf(id)].touch.centerX
        return if (isCluster) middle else middle + if (id == KeyCode.ARROW_LEFT) -1f else 1f
    }

    /** What light goes over in the frame's edge ([edgeLight]): the round shoulders of the parts that stand higher. */
    private val shoulders = buildString {
        if (hasArrows) {
            val left = plan.spots.flatten()[rows.flatten().indexOf(KeyCode.ARROW_LEFT)].visible.left - 0.25f
            val r = shoulder
            append("M$left ${sheet.bottom}V${raisedTop + r}A$r $r 0 0 1 ${left + r} ${raisedTop}H${WIDTH - left - r}A$r $r 0 0 1 ${WIDTH - left} ${raisedTop + r}V${sheet.bottom}")
        }
        if (hasShoulders && KeyCode.CLIPBOARD_PASTE in rows.flatten()) {
            val left = plan.spots.flatten()[rows.flatten().indexOf(KeyCode.CLIPBOARD_PASTE)].visible.left - 0.25f
            append("M$left ${sheet.bottom}V${raisedTop + 10}A10 10 0 0 1 ${left + 10} ${raisedTop}H$WIDTH")
        }
    }.takeIf { it.isNotEmpty() }?.let { paths.svg(it) }

    /** The foot under a board that has no dock: the frame closes there. */
    private val foot = if (sheet.docks.isNotEmpty()) null else Path().apply {
        op(paths.cut(frame, 0f, sheet.lettersEnd + 1.5f, WIDTH, sheet.bottom), tab, PathOperation.Difference)
    }

    /** Where words and signs stand on the frame: a hard line of light goes out under them ([HullSheen]). */
    val sheenShade by lazy(LazyThreadSafetyMode.NONE) {
        HullSheen.shade(
            listOf(
                Rect(8f, sheet.lettersEnd - 25, 54f, sheet.lettersEnd - 6), Rect(24f, sheet.dockEdge - 34, 62f, sheet.dockEdge - 15),
                Rect(418f, deleteMiddle - 10, 439f, deleteMiddle + 10), Rect(420f - sheet.sizes.inset, spaceMiddle - 14, 458f, spaceMiddle + 13),
            ) + caps.filter { it.row >= dockRow }.map { cap ->
                val (x, y) = labelX(cap) to cellMiddle(cap)
                val across = if (cap.id < 0) 18f else 13f
                Rect(x - across, y - 14, x + across, y + 14)
            },
            sheet.bottom,
        )
    }

    /** The middle of a dock key's face, and how much smaller than on the designed sheet its sign has to be. */
    private fun cellMiddle(cap: HullCap): Float =
        (cap.spot.visible.top + (sheet.docks.getOrNull(cap.row - dockRow)?.endInclusive ?: cap.spot.visible.bottom)) / 2
    private fun fit(cap: HullCap) = ((cellMiddle(cap) - cap.spot.visible.top) / 22.5f).coerceIn(0.6f, 1f)
    private fun labelX(cap: HullCap) = when (cap.id) {
        inner -> (cap.spot.visible.right + 9.5f) / 2 + 2
        else -> cap.spot.visible.centerX
    }

    /** The field, and the parts of the frame that are not keys: under the app name, the spine, the right-hand rule. */
    fun HullPen.frame(live: Color?, corner: Color, willFix: Boolean) {
        // The seams between the parts are the field's colour: the scene stays out of them.
        edgeLight(frame, voice, shoulders)
        fill(frame, paint.field)
        fill(voice, paint.field)
        if (!paint.isLight) fill(deleteBack, paint.field)
        appCorner(app, edge, live, corner, willFix)
        solid(spine, paint.spine, HullPart.FRAME)
        solid(voice, live ?: paint.voice, HullPart.FRAME)
        foot?.let { solid(it, paint.corner, HullPart.FRAME) }
        cursorBar?.let { strip(it, paint.live) }
    }

    fun HullPen.key(cap: HullCap, now: HullMoment, isPressed: Boolean, held: HullCap? = null) {
        when (cap.kind) {
            HullCap.Kind.CHARACTER -> character(cap, now, isPressed, held)
            HullCap.Kind.PAGE -> {
                solid(cap.pressed, if (isPressed) paint.on else cap.color, HullPart.FRAME)
                stroke(shiftScore, paint.field, SCORE)
                val word = if (cap.id == KeyCode.VIEW_SYMBOLS2) "MORE" else "123"
                squeezed(10f, sheet.lettersEnd - 9, LABEL, word, if (isPressed) paint.onInk else paint.shiftInk, maxWidth = 45f)
            }
            HullCap.Kind.SPECIAL -> special(cap, now, isPressed)
        }
    }

    /**
     * A letter, digit or sign on the field, with what holding it types beside it. While another letter
     * is [held], the letters step back, and those its tab covers are left out.
     */
    private fun HullPen.character(cap: HullCap, now: HullMoment, isPressed: Boolean, held: HullCap?) {
        if (cap === held) return
        val x = cap.spot.visible.centerX
        val label = cap.key.label.orEmpty()
        val worn = wear(skin, cap, isPressed, isMark = cap.row > shiftRow)
        if (worn == null) if (isPressed) solid(cap.pressed, paint.on) else cap.rest?.let { solid(it, cap.color) }
        fun ink(rest: Color) = worn?.ink ?: if (isPressed) paint.onInk else rest
        val face = if (held == null) ink(paint.text) else worn?.dim ?: paint.dim
        val code = cap.id
        when {
            cap.row >= dockRow -> sign(label, signX(cap), dockMiddle(cap), DOCK_SIGN * fit(cap), ink(if (isLow(cap.row)) paint.cornerInk else if (code == '|'.code) paint.word else paint.cellInk))
            cap.row < firstRow -> if (held == null || !HullTab.over(held).covers(cap)) {
                sign(label, x, numbersMiddle, 27f, if (held == null) ink(paint.num) else worn?.dim ?: paint.dimHint)
            }
            isPad && code in '0'.code..'9'.code ->
                sign(label, x, padMiddle(cap), if (cap.row > shiftRow) minOf(60f, sheet.sizes.space) else 60f * letterFit, ink(paint.pad))
            isPad && label == "." -> (spaceMiddle + 12).let { y ->
                if (type.isFine) dot(x, y, 4.4f, ink(paint.sign)) else box(x - 5f, y - 5, x + 5f, y + 5, ink(paint.sign))
            }
            cap.row > shiftRow -> mark(cap, face)
            !isLetters -> sign(
                label, x + padShift(cap), padMiddle(cap), (if (isPad) 32f else 36f) * letterFit, ink(paint.sign),
            )
        }
        if (!isLetters || cap.row < firstRow) return

        val isCovered = held != null && HullTab.over(held).covers(cap)
        if (!isCovered && cap.row <= shiftRow) letter(cap, face)
        if (isPressed) return
        val isTop = cap.row == firstRow
        val top = cap.spot.visible.top - sheet.sizes.seamDown / 2
        if (now.isCtrl) {
            // Ctrl is latched: the hint says what the chord does, and the rest go blank.
            if (cap.row <= shiftRow) CtrlReveal.plateLabel(cap.key.computedData.code)
                ?.let { text(x, top + 18f, 15f, it, worn?.hint ?: paint.side, Anchor.MIDDLE) }
            return
        }
        // Under a number row the digits would stand twice, one right below the other. Holding still types them.
        cap.key.hintedLabel?.takeUnless { isTop && plan.hasNumbers }?.let {
            // The cells of two rows are lower: the dash and both of its hints would be three bars in a heap.
            val second = cap.secondHint.takeUnless { cap.row >= dockRow && sheet.isDouble }
            val isDock = cap.row >= dockRow
            val y = if (isDock) cap.spot.visible.top + (if (sheet.isDouble) 9.5f else 8.5f) else top + if (isTop) 10f else 12f
            val at = when {
                isDock -> if (sheet.isDouble) 17f else 11f
                isTop && cap.index == 9 -> 10f
                // Two of them: Q's needs more room on its right.
                isTop && second != null -> 7f
                else -> 16f
            }
            fun hint(label: String, dx: Float) =
                sign(
                    label, x + dx, y, HullSigns.BASE,
                    if (held == null) worn?.hint ?: hintColor(label) else worn?.dim ?: paint.dimHint,
                )
            hint(it, at)
            // On the side that a finger slides to for it, see [HullTab].
            if (second != null) hint(second, if (cap.spot.visible.left < CURSOR) at + 11f else at - if (isDock) 2 * at - 2f else 12.5f)
        }
    }

    private fun HullPen.letter(cap: HullCap, color: Color) {
        val label = cap.key.label.orEmpty()
        val isCapital = label.firstOrNull()?.isUpperCase() == true && type.capitalScale < 1f
        squeezed(
            // A wide Q would lean on the frame.
            cap.spot.visible.centerX + if (isCapital && cap.row == firstRow && cap.index == 0) 2f else 0f,
            // Its middle is the tile's, however tall that is, and it leaves its hint some room.
            rowMiddle(cap) + 16.5f * letterFit + (1 - letterFit) * 6,
            (if (isCapital) 42f * type.capitalScale else 42f) * letterFit, label, color,
            maxWidth = minOf(42f, cap.spot.visible.width), Anchor.MIDDLE, Face.LETTER,
        )
    }

    private fun rowMiddle(cap: HullCap) = sheet.letterRow(cap.row - firstRow) + sheet.letter / 2

    /** Letters are smaller where their row has no room for them and their hints. */
    private val letterFit = (sheet.letter / 68f).coerceIn(0.6f, 1f)
    private val numbersMiddle = (sheet.numberTop + sheet.row1) / 2

    /** The middles of the pad's rows, a little closer together than the letters'. */
    private fun padMiddle(cap: HullCap) =
        if (cap.row > shiftRow) spaceMiddle - 2 else rowMiddle(cap) - 2.5f - 2 * (cap.row - firstRow)

    /** A dock sign makes room for the hints beside it: on one side, or on both. */
    private fun signX(cap: HullCap) =
        cap.spot.visible.centerX - if (sheet.isDouble && isLetters && cap.key.hintedLabel != null) 2f else 0f

    /** The comma or the full stop beside the space bar. */
    private fun HullPen.mark(cap: HullCap, color: Color) {
        val x = cap.spot.visible.centerX
        when (val label = cap.key.label.orEmpty()) {
            "," -> fill(if (type.isFine) fineComma else comma, color)
            "." -> if (type.isFine) dot(x, markY, 3.1f, color) else box(x - 3.5f, markY - 4, x + 3.5f, markY + 3.5f, color)
            else -> text(x, markY + 5, 38f, label, color, Anchor.MIDDLE)
        }
    }

    /** In a dock of one row the dash stands lower, or it would make an = with the _ over it. */
    private fun dockMiddle(cap: HullCap) =
        cellMiddle(cap) + (if (sheet.isDouble) (if (isLetters && cap.key.hintedLabel != null) 1.5f else 0f) else if (cap.id == '-'.code) 6f else 0f) * fit(cap)

    /** On the pad, ! and ( keep clear of the frame, and ? stands under the signs above it. */
    private fun padShift(cap: HullCap) = when {
        !isPad || cap.index > 1 -> 0f
        cap.row == shiftRow -> 11.5f
        cap.index == 0 -> 8f
        else -> 0f
    }

    private fun HullPen.hintColor(label: String) = if (label[0].isDigit()) paint.num else paint.sign

    /**
     * The held letter with its tab: an outline, the character, and a gauge that fills until the hold
     * counts. Then the tab floods with the character's colour and letting go types it. Where there is a second
     * character the tab has two halves, and the one that the finger is on floods.
     */
    fun HullPen.heldKey(cap: HullCap, charge: Int, taken: Int?) {
        val isTaken = taken != null
        val label = cap.key.hintedLabel ?: return
        val tab = HullTab.over(cap)
        val color = hintColor(label)
        val (l, t, r, b) = tab.box
        val isDock = cap.row >= dockRow
        val top = cap.spot.visible.top
        val isMark = cap.row > shiftRow
        val foot = if (isDock || isMark) cap.spot.visible.bottom - 1 else top + sheet.letter - 5 // Clear of the descenders of g, j, p, q and y.
        fill(paths.svg("M$l ${top}H${r}V${foot}H${l + 12}A12 12 0 0 1 $l ${foot - 12}Z"), paint.held)
        if (isDock) sign(cap.key.label.orEmpty(), signX(cap), dockMiddle(cap), DOCK_SIGN * fit(cap), paint.heldInk)
        else if (isMark) mark(cap, paint.heldInk) else letter(cap, paint.heldInk)
        // P stands beside the right-hand rule: no sliver of it between the two.
        if (cap.row == 0 && cap.index == 9) box(r, HullGeometry.KEYS_TOP, 471f, 67f, paint.field)
        val whole = tab.whole
        fun shape(d: Float) = paths.svg(
            "M${whole.left + d} ${b - d}V${t + 18}A${18 - d} ${18 - d} 0 0 1 ${whole.left + 18} ${t + d}H${whole.right - d}V${b - d}Z",
        )
        stroke(shape(0f), paint.field, 5f)
        fill(shape(0f), paint.field)
        val size = if (cap.row == 0) 33f else 39f
        val second = cap.secondHint
        fun half(at: HullBox, label: String, isOn: Boolean) {
            val ground = hintColor(label)
            if (isOn) clipped(shape(0f)) { box(at.left, at.top, at.right, at.bottom, ground) }
            sign(label, at.centerX + 1, (t + b - 8.5f) / 2, size, if (isOn) paint.field else ground)
        }
        val isSecond = second != null && taken == second[0].code
        half(tab.box, label, isOn = isTaken && !isSecond)
        if (second != null && tab.second != null) half(tab.second, second, isOn = isSecond)
        if (isTaken) {
            if (second != null) stroke(shape(1f), if (isSecond) hintColor(second) else color, 2f)
            return
        }
        stroke(shape(1f), color, 2f)
        val step = (r - l - 8 - 2 * (HullHold.STEPS - 1)) / HullHold.STEPS
        for (i in 0 until HullHold.STEPS) {
            val x = l + 4 + i * (step + 2)
            box(x, b - 9.5f, x + step, b - 4f, if (i < charge) color else paint.dimHint)
        }
    }

    private fun HullPen.special(cap: HullCap, now: HullMoment, isPressed: Boolean) {
        val isOn = when (cap.id) {
            KeyCode.SHIFT -> now.shift != InputShiftState.UNSHIFTED || now.isCtrl || now.isAlt
            KeyCode.TMUX_PREFIX -> now.isMod
            KeyCode.CTRL -> now.isCtrl
            else -> false
        }
        if (wear(skin, cap, isPressed) != null) {
            // Its texture has its own sign. The stops show only while they are news.
            if (cap.id == KeyCode.SPACE && now.willFix) spaceStops(cap, now, isPressed)
            return
        }
        val shape = if (isPressed) cap.pressed else cap.rest
        val isEmptyPaste = cap.id == KeyCode.CLIPBOARD_PASTE && !now.canPaste
        val color = when {
            // Delete shows its meter instead, see [litBars].
            cap.id == KeyCode.DELETE -> cap.color
            isPressed -> paint.on
            isOn -> paint.latch
            isEmptyPaste && !isLow(cap.row) -> paint.cell
            else -> cap.color
        }
        val part = when (cap.id) {
            KeyCode.SPACE, KeyCode.DELETE -> HullPart.BAR
            KeyCode.ESCAPE, KeyCode.CTRL, KeyCode.IME_UI_MODE_MEDIA -> if (isLow(cap.row)) HullPart.FRAME else HullPart.KEY
            KeyCode.CLIPBOARD_PASTE -> if (isEmptyPaste && !isLow(cap.row)) HullPart.KEY else HullPart.FRAME
            else -> HullPart.FRAME
        }
        if (cap.id == KeyCode.DELETE) bars.forEach { solid(it, color, part) } else if (shape != null) solid(shape, color, part)
        fun ink(rest: Color) = if (isPressed) paint.onInk else if (isOn) paint.latchInk else rest
        // As large as they are over two rows, they are loud enough in the tone of the words.
        val arrowInk = if (sheet.isDouble) paint.word else paint.navInk
        fun word(word: String, x: Float, width: Float, rest: Color = paint.word) =
            squeezed(x, cellMiddle(cap) + 6.5f * fit(cap), LABEL * fit(cap), word, ink(rest), maxWidth = width, Anchor.MIDDLE)
        // Keys that stand in the number row or the space row instead of the dock.
        if (cap.row < dockRow && cap.id in STRAYS) {
            val middle = if (cap.row < firstRow) numbersMiddle else spaceMiddle
            // The two at the ends of the number row are narrower: the frame's thin sides are beside them.
            val side = if (cap.row >= firstRow) 0 else if (cap.index == 0) 1 else if (cap.index == rows[cap.row].lastIndex) -1 else 0
            val x = cap.spot.visible.centerX + side * 4f
            return squeezed(x, middle + 5.5f, 16f, STRAYS.getValue(cap.id), ink(paint.word), maxWidth = if (side != 0) 22f else 30f, Anchor.MIDDLE)
        }
        when (cap.id) {
            KeyCode.SHIFT -> {
                stroke(shiftScore, paint.field, SCORE)
                squeezed(
                    10f, sheet.lettersEnd - 9, LABEL,
                    when {
                        now.isCtrl -> "CTRL"
                        now.isAlt -> "ALT"
                        now.shift == InputShiftState.CAPS_LOCK -> "CAPS"
                        else -> "SHIFT"
                    },
                    ink(paint.shiftInk), maxWidth = 41f,
                )
            }
            KeyCode.TAB -> squeezed(26f, sheet.dockEdge - 18, LABEL * minOf(1f, sheet.sizes.space / 40), "TAB", ink(paint.tabInk), maxWidth = 34f)
            KeyCode.TMUX_PREFIX, KeyCode.VIEW_SYMBOLS, KeyCode.VIEW_CHARACTERS -> {
                if (cap.id == outer) nestOnTop(now)
                val word = when (cap.id) {
                    KeyCode.TMUX_PREFIX -> "MOD"
                    KeyCode.VIEW_SYMBOLS -> "123"
                    else -> "ABC"
                }
                val room = cap.spot.touch.width - 13
                val size = (if (room <= 50) 18f else if (sheet.isDouble) 26f else 30f) * fit(cap)
                squeezed(labelX(cap), cellMiddle(cap) + size * 0.33f, size, word, ink(paint.cornerInk), maxWidth = room, Anchor.MIDDLE)
            }
            KeyCode.ESCAPE -> {
                if (cap.id == inner || cap.id == outer) nestOnTop(now, from = cap.id)
                word("ESC", labelX(cap), 30f, if (cap.id == outer) paint.cornerInk else paint.word)
            }
            // On the light band the word stands in a window cut out of it, like REC in the launcher's dock.
            KeyCode.CTRL -> squeezed(
                cap.spot.visible.centerX.also {
                    val b = cap.spot.visible
                    if (isLow(cap.row) && !isPressed && !isOn) box(b.left + 6, b.top + 5.5f, b.right - 6, sheet.bottom - 9, paint.field)
                },
                cellMiddle(cap) + if (isLow(cap.row)) 3.7f else 5.5f, if (cap.spot.visible.width > 40) 18f * fit(cap) else 16f,
                "CTRL", ink(paint.word), maxWidth = minOf(38f, cap.spot.touch.width - 5), Anchor.MIDDLE,
            )
            KeyCode.IME_UI_MODE_MEDIA -> sign(HullSigns.EMOJI, cap.spot.visible.centerX, cellMiddle(cap), DOCK_SIGN * fit(cap), ink(paint.word))
            KeyCode.CLIPBOARD_PASTE -> sign(
                HullSigns.PASTE, cap.spot.visible.centerX, cellMiddle(cap) - if (hasShoulders) 2 else 0, DOCK_SIGN * fit(cap),
                ink(
                    when {
                        isLow(cap.row) -> if (isEmptyPaste) lerp(paint.corner, paint.cornerInk, 0.65f) else paint.cornerInk
                        isEmptyPaste -> paint.pasteOff
                        else -> paint.pasteInk
                    },
                ),
            )
            KeyCode.ARROW_UP, KeyCode.ARROW_DOWN -> fill(
                paths.around(if (cap.id == KeyCode.ARROW_UP) "M0 -9L10 3V8H-10V3Z" else "M0 9L10 -3V-8H-10V-3Z", cap.spot.visible.centerX, cellMiddle(cap), fit(cap)),
                ink(paint.navInk),
            )
            KeyCode.MOVE_START_OF_LINE, KeyCode.MOVE_END_OF_LINE -> fill(
                paths.around(if (cap.id == KeyCode.MOVE_START_OF_LINE) "M-10 -9H-6V9H-10ZM-3 0L6 -9H10V9H6Z" else "M10 -9H6V9H10ZM3 0L-6 -9H-10V9H-6Z", cap.spot.visible.centerX, cellMiddle(cap), fit(cap)),
                ink(paint.navInk),
            )
            // A ball in its ring; pressed, the ring closes.
            KeyCode.CURSOR_JOYSTICK -> {
                val x = cap.spot.visible.centerX
                val r = minOf(15f, sheet.sizes.space / 2 - 8)
                stroke(paths.around("M${-r} 0A$r $r 0 1 0 $r 0A$r $r 0 1 0 ${-r} 0Z", x, spaceMiddle, 1f), ink(paint.navInk), if (isPressed) 4f else 2f)
                dot(x, spaceMiddle, r * 0.45f, ink(paint.navInk))
            }
            KeyCode.DELETE -> stroke(deleteCross, paint.deleteInk, CROSS)
            KeyCode.SPACE -> spaceStops(cap, now, isPressed)
            KeyCode.ENTER -> {
                // GO, SEARCH, SEND: when the app names what Enter does, the key says so.
                val word = cap.key.label?.uppercase()?.takeIf { it.length in 2..6 && it != "ENTER" }
                if (word != null) squeezed(436f - sheet.sizes.inset, spaceMiddle + 7, 22f, word, ink(paint.liveInk), maxWidth = 50f, Anchor.MIDDLE)
                else stroke(enterArrow, ink(paint.liveInk), 3f)
            }
            KeyCode.ARROW_LEFT -> fill(arrowLeft, ink(arrowInk))
            KeyCode.ARROW_RIGHT -> fill(arrowRight, ink(arrowInk))
        }
    }

    /** The stops of the space bar light up while space is about to change the word. */
    private fun HullPen.spaceStops(cap: HullCap, now: HullMoment, isPressed: Boolean) {
        val (t, b) = spaceEdges(isPressed)
        val right = cap.spot.touch.right
        val stop = if (now.willFix) paint.live else if (isPressed) paint.on else paint.stop
        solid(paths.svg("M${right - 25} ${t}H${right - 15}V${b}H${right - 25}Z"), stop, HullPart.BAR)
        solid(paths.svg("M${right - 12} ${t}H${right - 8}V${b}H${right - 12}Z"), stop, HullPart.BAR)
    }

    /** The character key at a place on the board, in px, for the scene to answer. */
    fun characterAt(x: Float, y: Float): HullCap? {
        val (sx, sy) = x / scale.sx to (y - scale.offset) / scale.sy + scale.top
        return caps.firstOrNull { it.kind == HullCap.Kind.CHARACTER && it.row in firstRow..shiftRow && it.spot.touch.contains(sx, sy) }
    }

    /** What is nested in the corner of the dock goes back on top of the band around it: ESC over two rows, and Tab. */
    private fun HullPen.nestOnTop(now: HullMoment, from: Int = outer) {
        if (from != inner && inner != 0) {
            caps.firstOrNull { it.id == inner }?.let { special(it, now, isPressed = it.key.isPressed) }
            return
        }
        clipped(frame) { stroke(tab, paint.field, 2 * SEAM) }
        caps.firstOrNull { it.id == KeyCode.TAB }?.let { special(it, now, isPressed = it.key.isPressed) }
    }

    fun HullPen.bandScore() = bandScore?.let { stroke(it, paint.field, SCORE) }

    /** Delete's meter: head and bars light up while it repeats or a delete swipe grows. */
    fun HullPen.litBars() {
        val delete = caps.firstOrNull { it.id == KeyCode.DELETE } ?: return
        // A skin's Delete has no bars. The space bar still counts a delete swipe.
        if (skin?.wornBy(delete, isPressed = false) != null) return
        val isPressed = delete.key.isPressed
        val filled = barsLit(BoardMotion.grilleLit, isPressed, DeleteSwipeReadout.level)
        for (i in 0 until filled) solid(litBars[i], paint.live)
        if (filled > 0) stroke(deleteCross, paint.liveInk, CROSS)
    }

    /** While a delete swipe or a cursor slide runs, the space bar shows how far it has gone. */
    fun HullPen.spaceReadout() {
        val delete = DeleteSwipeReadout.level
        val travel = DeleteSwipeReadout.cursorTravel
        if (delete == 0 && travel == 0) return
        val space = caps.first { it.id == KeyCode.SPACE }
        val color = skin?.wornBy(space, isPressed = false)?.ink ?: paint.field
        val run = space.spot.touch
        val middle = run.centerX
        val pitch = (run.width - 60f) / SPACE_DOT_COUNT
        for (i in 0 until SPACE_DOT_COUNT) {
            val isLit = if (delete > 0) {
                (if (DeleteSwipeReadout.isForward) i else SPACE_DOT_COUNT - 1 - i) < deleteSwipeLitDots(delete)
            } else {
                i == cursorTravelDot(travel)
            }
            dot(middle + (i - (SPACE_DOT_COUNT - 1) / 2f) * pitch, spaceMiddle, if (isLit) 6f else 3f, color)
        }
    }

    companion object {
        /** Size of the words on the frame. */
        const val LABEL = 19f

        /** The parts of Delete that light up one by one. */
        private const val BARS = 3

        /** Width of the strokes of Delete's cross. */
        private const val CROSS = 4f

        /** Size of the dock's signs. */
        private const val DOCK_SIGN = 31f

        /** Between the arrows stands the cursor. */
        private const val CURSOR = 237.5f
        private const val WIDTH = HullGeometry.WIDTH

        /** How the band around the nested one turns. */
        private const val NEST = 18f

        /** What each of two bands gives to the gap between them, so that it is far wider than the hairlines in them. */
        private const val BAND_GAP = 1.2f

        /** From the top row to the space row on the scenes' sheet. */
        private const val SCENE_LETTERS = 229f

        /** Keys that are words where they do not stand in the dock. */
        private val STRAYS = mapOf(
            KeyCode.ESCAPE to "ESC", KeyCode.VIEW_SYMBOLS to "123", KeyCode.VIEW_CHARACTERS to "ABC",
            KeyCode.CTRL to "CTRL", KeyCode.TMUX_PREFIX to "MOD",
        )

        /** Between Tab and the band around it. */
        private const val SEAM = 3f

        /** Width of the line scored into Shift. */
        private const val SCORE = 1.4f

        /** The corner under the app's name: a block, and a strip at the screen's edge that lights with the line. */
        fun HullPen.appCorner(block: Path, edge: Path, live: Color?, color: Color, willFix: Boolean) {
            solid(block, live ?: color, HullPart.FRAME)
            if (live != null) return
            box(HullFrame.EDGE, 0f, HullFrame.EDGE_SEAM, HullFrame.APP_BOTTOM, paint.field)
            strip(edge, if (willFix) paint.live else paint.edge)
        }

        /** Delete bars lit: one when pressed, then more as the repeat runs or a delete swipe grows. */
        internal fun barsLit(repeats: Int, isPressed: Boolean, swipe: Int): Int = when {
            swipe > 0 && !DeleteSwipeReadout.isForward -> swipe.coerceIn(1, BARS)
            repeats > 0 -> (1 + repeats / 3).coerceAtMost(BARS)
            isPressed -> 1
            else -> 0
        }
    }
}
