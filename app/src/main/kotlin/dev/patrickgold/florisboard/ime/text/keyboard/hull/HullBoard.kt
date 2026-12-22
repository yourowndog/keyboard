package dev.patrickgold.florisboard.ime.text.keyboard.hull

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import dev.patrickgold.florisboard.editorInstance
import dev.patrickgold.florisboard.hotspotController
import dev.patrickgold.florisboard.ime.input.InputShiftState
import dev.patrickgold.florisboard.ime.keyboard.ComputingEvaluator
import dev.patrickgold.florisboard.ime.keyboard.KeyboardMode
import dev.patrickgold.florisboard.ime.phone.HotspotState
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.keyboard.CtrlReveal
import dev.patrickgold.florisboard.ime.text.keyboard.DeleteSwipeReadout
import dev.patrickgold.florisboard.ime.text.keyboard.SPACE_DOT_COUNT
import dev.patrickgold.florisboard.ime.text.keyboard.TextKey
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyboard
import dev.patrickgold.florisboard.ime.text.keyboard.cursorTravelDot
import dev.patrickgold.florisboard.ime.text.keyboard.deleteSwipeLitDots
import dev.patrickgold.florisboard.ime.text.keyboard.rhythmLitDots
import dev.patrickgold.florisboard.ime.theme.lcars.BoardLight
import dev.patrickgold.florisboard.ime.theme.lcars.BoardMotion
import dev.patrickgold.florisboard.ime.theme.lcars.boardLight
import dev.patrickgold.florisboard.nlpManager
import kotlinx.coroutines.delay
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullColors as C

/** Everything the drawing needs to know about the moment, besides each key's own pressed state. */
internal data class HullMoment(
    val shift: InputShiftState,
    val isCtrl: Boolean,
    val isAlt: Boolean,
    val isMod: Boolean,
    val isTerminal: Boolean,
    val packageName: String?,
    val hotspot: HotspotState,
    val isAdbOn: Boolean,
    val isLanOn: Boolean,
)

/**
 * Draws the hull board for [keyboard], whose bounds [HullGeometry.applyTo] has already placed.
 *
 * Layers, so that a frame only redraws what moved: the chassis and line work, which change with the
 * size and the app; the keys at rest, which change with the page and the modifiers; the pressed keys
 * and delete's lit fins on top of them; and the instruments (commit line, window, telemetry). The
 * first two are kept as textures, because the backdrop, the board light and a held Delete ask for a
 * frame many times a second. Touch, popups and glide stay with `TextKeyboardLayout`.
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

    val nlpManager by context.nlpManager()
    val editorInstance by context.editorInstance()
    val hotspotController by context.hotspotController()
    val candidates by nlpManager.activeCandidatesFlow.collectAsState()
    val content by editorInstance.activeContentFlow.collectAsState()
    val hotspot by hotspotController.state.collectAsState()
    val typed = if (content.selection.isSelectionMode) "" else content.currentWordText
    val suggestions = remember(candidates, typed) { HullSuggestions.of(candidates, typed) }
    val state = evaluator.state
    val moment = HullMoment(
        shift = state.inputShiftState,
        isCtrl = state.isCtrlPressed || state.isCtrlLocked,
        isAlt = state.isAltPressed,
        isMod = state.isTmuxPrefixActive,
        isTerminal = evaluator.editorInfo.isRawInputEditor,
        packageName = evaluator.editorInfo.packageName,
        hotspot = hotspot,
        isAdbOn = rememberAdbOn(),
        isLanOn = rememberLanOn(),
    )

    if (!isPreview) {
        SideEffect {
            for (cap in art.caps) {
                val accent = cap.accent
                if (accent != null) BoardLight.keyAccents[cap.key] = accent else BoardLight.keyAccents.remove(cap.key)
            }
        }
    }
    DrainInstruments()

    // The opening sweep runs over the keys only: they light up on a hull that is already there.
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

    // A light runs down the commit line once, when space starts to have a fix to make.
    val flow = remember { Animatable(1f) }
    val fixWord = suggestions.commits.takeIf { suggestions.willFix }
    LaunchedEffect(fixWord != null) {
        if (fixWord == null || !BoardMotion.enabled || isPreview) {
            flow.snapTo(1f)
        } else {
            flow.snapTo(0f)
            flow.animateTo(1f, tween(FLOW_MS, easing = LinearEasing))
        }
    }

    val texture = Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    val packageName = moment.packageName
    Canvas(texture) {
        with(art) { HullPen(this@Canvas, scale, measurer, font).chassis(packageName) }
    }
    Box(Modifier.fillMaxSize().then(if (isPreview) Modifier else Modifier.boardLight { Offset.Zero })) {
        Canvas(texture) {
            val pen = HullPen(this, scale, measurer, font)
            for (cap in art.caps) {
                if (!cap.key.isVisible) continue
                val phase = phaseOf(cap)
                if (phase == BoardMotion.Phase.DARK) continue
                with(art) { pen.key(cap, moment, isLit = phase == BoardMotion.Phase.LIT) }
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val pen = HullPen(this, scale, measurer, font)
            for (cap in art.caps) {
                if (cap.key.isPressed && cap.key.isVisible) with(art) { pen.key(cap, moment, isLit = true) }
            }
            with(art) { pen.litFins() }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        with(art) { HullPen(this@Canvas, scale, measurer, font).instruments(moment, suggestions, flow.value) }
    }
}

private const val FLOW_MS = 420

/** Empties the delete fins and the rhythm dots once their key stops. */
@Composable
private fun DrainInstruments() {
    val grille = BoardMotion.grilleBump
    LaunchedEffect(grille) {
        delay(BoardMotion.GRILLE_HOLD_MS)
        while (BoardMotion.grilleLit > 0) {
            BoardMotion.drainGrilleStep()
            delay(BoardMotion.GRILLE_DRAIN_STEP_MS)
        }
    }
    val rhythm = BoardMotion.rhythmBump
    LaunchedEffect(rhythm) {
        while (BoardMotion.rhythm > 0f) {
            delay(BoardMotion.RHYTHM_DECAY_STEP_MS)
            BoardMotion.decayRhythmStep()
        }
    }
}

/** Whether USB or wireless debugging is switched on, checked each time the keyboard opens. */
@Composable
private fun rememberAdbOn(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(BoardMotion.sweep?.id) {
        listOf(Settings.Global.ADB_ENABLED, "adb_wifi_enabled").any { name ->
            runCatching { Settings.Global.getInt(resolver, name, 0) == 1 }.getOrDefault(false)
        }
    }
}

/** Whether the phone is on Wi-Fi, a cable or a VPN, which is how it reaches Sam's machines. */
@Composable
private fun rememberLanOn(): Boolean {
    val context = LocalContext.current
    var isOn by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                isOn = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            }

            override fun onLost(network: Network) {
                isOn = false
            }
        }
        val registered = runCatching { manager?.registerDefaultNetworkCallback(callback) }.isSuccess && manager != null
        onDispose { if (registered) runCatching { manager?.unregisterNetworkCallback(callback) } }
    }
    return isOn
}

/** One key's outline and paint. */
internal class HullCap(
    val id: Int,
    val key: TextKey,
    val spot: HullSpot,
    val path: Path,
    val color: Color,
    /** Dark keys light up to slate and carry light type; the others light up white. */
    val isDark: Boolean = false,
    /** The colour this key ripples in when tapped, or null for the plain ones. */
    val accent: Color? = null,
    val kind: Kind = Kind.SPECIAL,
    /** Position in its row, for the hint's bite and the commit line's cut. */
    val row: Int = 0,
) {
    enum class Kind { LETTER, SYMBOL, SPECIAL }
}

/** The hull's outlines for one board at one size, and how to draw them. Coordinates are design units. */
internal class HullBoardArt(keyboard: TextKeyboard, private val scale: HullScale) {
    private val paths = HullPaths(scale)
    private val isLetters = keyboard.mode == KeyboardMode.CHARACTERS

    val caps: List<HullCap> = buildList {
        val ids = HullGeometry.idsOf(keyboard)
        val spots = HullGeometry.place(ids) ?: return@buildList
        val lastLetterRow = ids.size - 4
        for ((r, row) in ids.withIndex()) {
            for ((k, id) in row.withIndex()) {
                val key = keyboard.arrangement[r][k]
                val spot = spots[r][k]
                val isLastRow = r == lastLetterRow
                val isCell = r < lastLetterRow || (isLastRow && k in 1..7)
                add(
                    when {
                        isCell && isLetters -> letter(id, key, spot, r, if (isLastRow) k - 1 else k)
                        isCell -> symbol(id, key, spot, r, k, row.size)
                        // The page key of the symbol pages takes Shift's place.
                        isLastRow && k == 0 -> special(id, key, spot, isPageKey = true)
                        else -> special(id, key, spot)
                    },
                )
            }
        }
    }

    private fun letter(id: Int, key: TextKey, spot: HullSpot, row: Int, index: Int): HullCap {
        val lineAfter = if (row == 2) 3 else 4
        val x = spot.visible.left + if (index == lineAfter + 1) 5f else 0f
        val x2 = spot.visible.right - if (index == lineAfter) 4f else 0f
        val y = spot.visible.top
        val y2 = spot.visible.bottom
        val cuts = LETTER_CUTS[row * 10 + index] ?: listOf(0f, 0f, 0f)
        fun cut(i: Int) = cuts[i].takeIf { it > 0f } ?: PLAIN_CUT
        val path = when (row) {
            0 -> paths.outline(
                c(x, y, cut(0)), c(x2 - BITE_W, y, PLAIN_CUT), c(x2 - BITE_W, y + BITE_H, 6),
                c(x2, y + BITE_H, PLAIN_CUT), c(x2, y2, cut(1)), c(x, y2, cut(2)),
            )
            1 -> {
                val shelf = x + (x2 - x) * 0.26f
                paths.outline(
                    c(x, y, PLAIN_CUT), c(shelf, y, 4), c(shelf + 12, y + 13, 7),
                    c(x2, y + 13, PLAIN_CUT), c(x2, y2, cut(1)), c(x, y2, cut(2)),
                )
            }
            else -> {
                val a = cut(0)
                val b = cut(1)
                paths.svg(
                    "M$x ${y + a}A$a $a 0 0 1 ${x + a} ${y}H${x2 - 18}A18 18 0 0 0 $x2 ${y + 18}V${y2 - b}" +
                        "A$b $b 0 0 1 ${x2 - b} ${y2}H${x}Z",
                )
            }
        }
        val isLeftHand = index <= lineAfter
        return HullCap(
            id, key, HullSpot(HullBox(x, y, x2, y2), spot.touch), path,
            color = if (isLeftHand) C.Mid else C.Light, kind = HullCap.Kind.LETTER, row = row,
        )
    }

    private fun symbol(id: Int, key: TextKey, spot: HullSpot, row: Int, index: Int, count: Int): HullCap {
        val b = spot.visible
        val path = paths.outline(
            c(b.left, b.top, if (index == 0) 9 else PLAIN_CUT), c(b.right, b.top, PLAIN_CUT),
            c(b.right, b.bottom, if (index == count - 1) 9 else PLAIN_CUT), c(b.left, b.bottom, PLAIN_CUT),
        )
        return HullCap(
            id, key, spot, path,
            color = if (b.centerX < HullGeometry.WIDTH / 2) C.Mid else C.Light, kind = HullCap.Kind.SYMBOL, row = row,
        )
    }

    private fun special(id: Int, key: TextKey, spot: HullSpot, isPageKey: Boolean = false): HullCap {
        fun cap(path: Path, color: Color, dark: Boolean = false, accent: Color? = null) =
            HullCap(id, key, spot, path, color, dark, accent)
        return when {
            isPageKey -> cap(paths.outline(c(0, 190), c(82, 190, 20), c(82, 241, 1), c(0, 241)), C.Key)
            id == KeyCode.TAB -> cap(paths.outline(c(0, 244), c(82, 244, 1), c(82, 297, 26), c(0, 297)), C.Slate, dark = true)
            id == KeyCode.ESCAPE -> cap(
                paths.outline(c(0, 300), c(42, 300), c(42, 304, 4), c(59, 304, 2), c(59, 338, 1), c(0, 338)),
                C.Red, accent = C.Red,
            )
            id == KeyCode.TMUX_PREFIX -> cap(
                paths.outline(
                    c(0, 341), c(59, 341, 1), c(59, 380, 7), c(186, 380), c(186, 384), c(150, 384), c(150, 389), c(0, 389, 28),
                ),
                C.Deep, dark = true, accent = C.Coral,
            )
            id == KeyCode.DELETE -> cap(
                paths.outline(c(441, 190, 1), c(473, 190, 1), c(473, 241, 1), c(447, 241), c(447, 235), c(441, 235)),
                C.Slate, dark = true, accent = C.Coral,
            )
            id == ','.code -> cap(
                paths.outline(
                    c(86, 250, 1), c(107, 250, 1), c(107, 263, 6), c(123, 263, 1), c(123, 294, 1), c(86, 294, 16),
                ),
                C.Key,
            )
            id == KeyCode.SPACE -> cap(
                paths.outline(
                    c(126, 250, 2), c(259, 250), c(259, 253), c(269, 253), c(269, 250), c(349, 250, 2),
                    c(349, 290), c(322, 290), c(322, 295), c(126, 295, 2),
                ),
                C.Light,
            )
            id == '.'.code -> cap(
                paths.outline(
                    c(352, 250, 1), c(374, 250, 1), c(374, 263, 6), c(392, 263, 1), c(392, 294, 1), c(352, 294, 1),
                ),
                C.Key,
            )
            id == KeyCode.ENTER -> cap(
                paths.outline(
                    c(396, 246, 1), c(473, 246, 26), c(473, 345, 1), c(462, 345, 1), c(462, 295, 17), c(396, 295, 1),
                ),
                C.Coral, accent = C.Coral,
            )
            id == KeyCode.CTRL -> cap(
                paths.outline(c(416, 304, 1), c(454, 304, 11), c(454, 376, 1), c(416, 376, 1)),
                C.Blue, dark = true, accent = C.Cyan,
            )
            id == KeyCode.TOGGLE_HOTSPOT -> cap(
                paths.outline(c(103, 304), c(135, 304, 9), c(135, 337, 1), c(103, 337)), C.Key, accent = C.Cyan,
            )
            id == KeyCode.DEV_SETTINGS -> cap(
                paths.outline(
                    c(139.5, 303.5, 1), c(172, 303.5, 1), c(172, 311, 1), c(181.5, 311, 1), c(181.5, 336.5, 1),
                    c(139.5, 336.5, 1),
                ),
                C.Black, dark = true, accent = C.Cyan,
            )
            id == KeyCode.VIEW_SYMBOLS || id == KeyCode.VIEW_CHARACTERS -> cap(
                paths.outline(c(62, 341, 1), c(122, 341, 1), c(122, 376, 1), c(62, 376, 12)), C.Light,
            )
            id == KeyCode.IME_UI_MODE_MEDIA -> cap(
                paths.outline(
                    c(125, 341, 1), c(182, 341, 1), c(182, 350), c(176, 350, 2), c(176, 376, 1), c(125, 376, 1),
                ),
                C.Slate, dark = true, accent = C.Salmon,
            )
            id == KeyCode.ARROW_UP -> cap(ringPart(-137f, -43f), C.Light)
            id == KeyCode.ARROW_DOWN -> cap(ringPart(43f, 137f), C.Light)
            id == KeyCode.ARROW_LEFT -> cap(ringArm(-1), C.Mid)
            id == KeyCode.ARROW_RIGHT -> cap(ringArm(1), C.Mid)
            id == KeyCode.VOICE_INPUT -> cap(
                paths.outline(
                    c(339, 341, 1), c(412, 341, 1), c(412, 370), c(404, 370), c(404, 376, 1), c(339, 376, 14),
                ),
                C.Deep, dark = true, accent = C.Cyan,
            )
            HullGeometry.isAppSlot(id) -> cap(
                when (HullGeometry.slotOf(id)) {
                    0 -> paths.outline(
                        c(291, 304, 1), c(358, 304, 1), c(358, 331), c(352, 331), c(352, 337), c(291, 337, 1),
                    )
                    1 -> paths.outline(
                        c(361, 304, 1), c(412, 304, 1), c(412, 337, 1), c(355, 337), c(355, 334), c(361, 334),
                    )
                    else -> paths.outline(c(291, 341, 14), c(336, 341, 1), c(336, 376, 1), c(291, 376, 1))
                },
                if (HullGeometry.slotOf(id) == 1) C.Black else C.Bay, dark = true, accent = C.Cyan,
            )
            else -> cap(paths.box(spot.visible.left, spot.visible.top, spot.visible.right, spot.visible.bottom), C.Key)
        }
    }

    // ---- Arrow ring

    private fun polar(r: Float, degrees: Float): Pair<Float, Float> {
        val a = Math.toRadians(degrees.toDouble())
        return HullGeometry.RING_X + r * Math.cos(a).toFloat() to HullGeometry.RING_Y + r * Math.sin(a).toFloat()
    }

    private fun ringPart(from: Float, to: Float): Path {
        val (ax, ay) = polar(RING_OUT, from)
        val (bx, by) = polar(RING_OUT, to)
        val (cx, cy) = polar(RING_IN, to)
        val (dx, dy) = polar(RING_IN, from)
        return paths.pinned(
            "M$ax ${ay}A$RING_OUT $RING_OUT 0 0 1 $bx ${by}L$cx ${cy}A$RING_IN $RING_IN 0 0 0 $dx ${dy}Z",
            HullGeometry.RING_X, HullGeometry.RING_Y,
        )
    }

    private fun ringArm(side: Int): Path {
        val end = HullGeometry.RING_X + side * 50f
        val (from, to) = if (side < 0) 143f to 217f else -37f to 37f
        val (ax, ay) = polar(RING_OUT, from)
        val (bx, by) = polar(RING_OUT, to)
        val (cx, cy) = polar(RING_IN, to)
        val (dx, dy) = polar(RING_IN, from)
        val data = if (side < 0) {
            "M$ax ${ay}L$end ${ay - 6}V${by + 6}L$bx ${by}L$cx ${cy}A$RING_IN $RING_IN 0 0 0 $dx ${dy}Z"
        } else {
            "M$bx ${by}L$end ${by - 6}V${ay + 6}L$ax ${ay}L$dx ${dy}A$RING_IN $RING_IN 0 0 1 $cx ${cy}Z"
        }
        return paths.pinned(data, HullGeometry.RING_X, HullGeometry.RING_Y)
    }

    private fun triangle(x: Float, y: Float, turn: Int): Path {
        val points = when (turn) {
            0 -> listOf(-4.5f to 3.2f, 0f to -4f, 4.5f to 3.2f)
            90 -> listOf(-3.2f to -4.5f, 4f to 0f, -3.2f to 4.5f)
            180 -> listOf(4.5f to -3.2f, 0f to 4f, -4.5f to -3.2f)
            else -> listOf(3.2f to 4.5f, -4f to 0f, 3.2f to -4.5f)
        }
        val (p, q, r) = points.map { (dx, dy) -> "${x + dx} ${y + dy}" }
        return paths.pinned("M${p}L${q}L${r}Z", HullGeometry.RING_X, HullGeometry.RING_Y)
    }

    private val triangles = mapOf(
        KeyCode.ARROW_UP to triangle(HullGeometry.RING_X, HullGeometry.RING_Y - 28.5f, 0),
        KeyCode.ARROW_DOWN to triangle(HullGeometry.RING_X, HullGeometry.RING_Y + 28.5f, 180),
        KeyCode.ARROW_LEFT to triangle(HullGeometry.RING_X - 33, HullGeometry.RING_Y, 270),
        KeyCode.ARROW_RIGHT to triangle(HullGeometry.RING_X + 33, HullGeometry.RING_Y, 90),
    )

    // ---- Chassis: line work behind everything, and the left side that isn't a key

    private val rightRail = paths.svg("M473 50V187")
    private val rule1 = paths.svg("M30 124.2H150l3 3.6H30zM156 124.2H200v3.6H156zM203 124.2h8v3.6h-8z")
    private val rule2 = paths.svg("M36 184.4H96v3.6H36zM99 184.4H222l3 3.6H99z")
    private val shadowLine = paths.svg("M245.6 56V114.6A6.8 6.8 0 0 0 252.4 121.4A16 16 0 0 1 268.4 137.4V246")
    private val enterSeam = paths.svg("M396 299H444A14 14 0 0 1 458 313V345")
    private val appRail = paths.svg("M0 50H11V121H0z")
    private val innerRail = paths.outline(c(13.5, 53, 14), c(92, 53), c(92, 64), c(17, 64, 9), c(17, 121), c(13.5, 121))
    /** The rail swells into Shift; lower on the digits page, whose second row starts at the rail. */
    private val shoulder = if (caps.size == SHORT_BOARD_KEYS) {
        paths.outline(c(0, 124), c(17, 124), c(17, 131, 6), c(36.5, 131, 12), c(36.5, 187), c(0, 187))
    } else {
        paths.outline(c(0, 124), c(15, 124), c(15, 148, 6), c(36.5, 148, 12), c(36.5, 187), c(0, 187))
    }
    private val underside = paths.outline(
        c(462, 348), c(473, 348), c(473, 389, 20), c(292, 389), c(292, 386.5), c(380, 386.5), c(380, 381), c(462, 381, 10),
    )
    private val shiftSeam = paths.svg("M0 193.5H61A17.5 17.5 0 0 1 78.5 211V241")
    private val tabSeam = paths.svg("M0 292H57A20 20 0 0 0 77 272V244")
    private val modSeam = paths.svg("M4.5 341V361A23 23 0 0 0 27.5 384.5H146")
    private val enterEdge = paths.svg("M396 290.5H450A17 17 0 0 1 467.5 308V345")
    private val tabArrow = paths.pinned("M52 270h14m-5 -5l5 5l-5 5M69 264v12", 60f, 270f)
    private val enterArrow = paths.pinned("M456 262v15h-22m5.5 -5.5l-5.5 5.5l5.5 5.5", 445f, 271f)
    private val shiftArrow = paths.pinned("M54 210l7 7.5h-4v6h-6v-6h-4z", DIAL_X, DIAL_Y)
    private val face = paths.pinned("M139.3 360.3q3.7 3.6 7.4 0", 143f, 358.5f)
    private val hotWaves = (0..2).map { i ->
        paths.pinned(
            "M${119 - 4 - i * 3.4f} ${314 - i * 2.2f}q${4 + i * 3.4f} ${-(4 + i)} ${8 + i * 6.8f} 0", 119f, 312f,
        )
    }
    private val hotState = paths.outline(c(62, 304, 9), c(70, 304), c(70, 337), c(62, 337, 9))
    private val devEdge = paths.svg("M174.5 303.5h7v5")
    private val window = paths.outline(
        c(164, 257, 7), c(311, 257, 2), c(311, 279, 2), c(290, 279, 4), c(290, 287, 2), c(164, 287, 7),
    )
    private val conduit = paths.svg("M241 50V114.6A11.4 11.4 0 0 0 252.4 126A11.4 11.4 0 0 1 263.8 137.4V262")
    private val conduitLength = PathMeasure().apply { setPath(conduit, false) }.length
    private val fins = FINS.mapIndexed { i, left ->
        val y = 190f + i * 10.8f
        val cut = if (i == 2) 3.9f else 1f
        paths.outline(c(left, y, cut), c(438, y, 1), c(438, y + 7.8f, 1), c(left, y + 7.8f, cut))
    }

    fun HullPen.chassis(packageName: String?) {
        ring(HullGeometry.RING_X, HullGeometry.RING_Y, 47f, C.Deep)
        ring(HullGeometry.RING_X, HullGeometry.RING_Y, 62f, C.Faint, 1.5f)
        line(157.5f, 339f, 317.5f, 339f, C.Deep)
        stroke(rightRail, C.Slate, 1.5f)
        line(469f, 58f, 469f, 128f, C.Deep)
        line(473f, 84f, 473f, 106f, C.Light, 3.5f)
        line(469f, 98f, 469f, 112f, C.Slate, 3f)
        if (isLetters) {
            fill(rule1, C.Slate)
            fill(rule2, C.Deep)
            line(276f, 126f, 440f, 126f, C.Deep)
            line(282f, 186.3f, 394f, 186.3f, C.Slate)
            for (i in 0..5) box(300f + i * 4, 124.4f, 301.8f + i * 4, 127.6f, C.Slate)
            box(372f, 184.6f, 392f, 188f, C.Deep)
            stroke(shadowLine, C.Slate, 1.6f)
        }
        line(84f, 246.5f, 236f, 246.5f, C.Deep)
        line(282f, 246.5f, 392f, 246.5f, C.Deep)
        stroke(enterSeam, C.Salmon, 2f)
        fill(appRail, AppCap.color(packageName))
        fill(innerRail, C.Light)
        box(94f, 53f, 103f, 64f, C.Slate)
        fill(shoulder, C.Deep)
        line(3.5f, 124f, 3.5f, 187f, C.Black)
        fill(underside, C.Deep)
    }

    // ---- Keys

    fun HullPen.key(cap: HullCap, now: HullMoment, isLit: Boolean) {
        val isLatched = when (cap.id) {
            KeyCode.TMUX_PREFIX -> now.isMod
            else -> false
        }
        val lit = isLit || isLatched
        val color = when {
            !lit -> cap.color
            cap.isDark -> C.Light
            else -> Color.White
        }
        val ink = if (cap.isDark && !lit) C.Bright else C.Black
        when (cap.kind) {
            HullCap.Kind.LETTER -> letterCap(cap, now, color)
            HullCap.Kind.SYMBOL -> {
                fill(cap.path, color)
                val b = cap.spot.visible
                val short = b.height < 40
                text(
                    b.centerX, b.bottom - if (short) 8.5f else 14f, if (short) 21f else 24f,
                    cap.key.label.orEmpty(), C.Black, Anchor.MIDDLE, maxWidth = b.width - 6,
                )
            }
            HullCap.Kind.SPECIAL -> special(cap, now, color, ink, lit)
        }
    }

    private fun HullPen.letterCap(cap: HullCap, now: HullMoment, color: Color) {
        val b = cap.spot.visible
        fill(cap.path, color)
        val label = cap.key.label.orEmpty()
        text((b.left + b.right) / 2 - 3, b.bottom - 12, 25f, label, C.Black, Anchor.MIDDLE)
        if (label.lowercase() in HOME_KEYS) {
            for (i in 0..2) chip(b.left, b.bottom, 5f + i * 4, -6f, 2.2f, 2.2f, C.Black)
        }
        if (now.isCtrl) {
            // Ctrl is latched: the hint says what the chord does, and the rest go blank.
            CtrlReveal.plateLabel(cap.key.computedData.code)?.let { chord ->
                if (cap.row == 1) {
                    text(b.right - 1, b.top + 10, 10f, chord, C.Cyan, Anchor.END)
                } else {
                    text(b.left + 5, b.top + 11.5f, 9f, chord, C.Black)
                }
            }
            return
        }
        val hint = cap.key.hintedLabel ?: return
        val isDigit = hint.length == 1 && hint[0].isDigit()
        val isSmall = hint in SMALL_HINTS
        val drop = when {
            hint == "_" -> 7f
            hint == "`" -> 17f
            isSmall -> 13f
            cap.row == 1 -> 10f
            else -> 11.5f
        }
        text(
            b.right - BITE_W / 2 + 1.5f, b.top + drop, if (isSmall) 15f else 12.5f,
            hint, if (isDigit) C.Cyan else C.Ink, Anchor.MIDDLE,
        )
    }

    private fun HullPen.special(cap: HullCap, now: HullMoment, color: Color, ink: Color, lit: Boolean) {
        val id = cap.id
        if (id == KeyCode.TOGGLE_HOTSPOT) return hotspotSwitch(cap, now, lit)
        fill(cap.path, color)
        when (id) {
            KeyCode.SHIFT -> shiftDial(now)
            KeyCode.VIEW_SYMBOLS2, KeyCode.VIEW_SYMBOLS -> if (cap.spot.visible.top < 200f) {
                stroke(shiftSeam, C.Black)
                text(72f, 229f, 24f, if (id == KeyCode.VIEW_SYMBOLS2) "#+=" else "!@#", C.Black, Anchor.END)
            } else {
                line(68f, 341f, 68f, 376f, C.Black)
                text(117f, 371f, 21f, "123", C.Black, Anchor.END)
            }
            KeyCode.VIEW_CHARACTERS -> {
                line(68f, 341f, 68f, 376f, C.Black)
                text(117f, 371f, 21f, "ABC", C.Black, Anchor.END)
            }
            KeyCode.TAB -> {
                stroke(tabSeam, C.Black)
                text(7f, 286f, 15f, "TAB", ink)
                stroke(tabArrow, if (lit) C.Black else C.Light, 1.8f)
            }
            KeyCode.ESCAPE -> text(7f, 331f, 16f, "ESC", C.Black)
            KeyCode.TMUX_PREFIX -> {
                stroke(modSeam, C.Black)
                text(10f, 372f, 16f, "MOD", ink)
                text(54f, 354f, 8.5f, "^B", if (lit) C.Black else C.Light, Anchor.END)
            }
            KeyCode.DELETE -> {
                for (fin in fins) fill(fin, C.Key)
                box(441f, 190f, 473f, 193f, C.Red)
                text(469f, 231f, 12.5f, "DEL", if (lit) C.Black else C.Salmon, Anchor.END)
            }
            ','.code -> {
                text(101f, 288f, 24f, cap.key.label.orEmpty(), C.Black, Anchor.MIDDLE)
                holdMark(cap, 116f, 261f)
            }
            '.'.code -> {
                text(367f, 287f, 26f, cap.key.label.orEmpty(), C.Black, Anchor.MIDDLE)
                holdMark(cap, 384f, 261f)
            }
            KeyCode.SPACE -> {
                line(132f, 250f, 132f, 295f, C.Black)
                for (i in 0..4) line(319f + i * 5, 259f, 319f + i * 5, 279f - i * 3, C.Black, 1.6f)
                chip(138f, 285f, 0f, 0f, 2.4f, 2.4f, C.Black)
                chip(138f, 285f, 5f, 0f, 2.4f, 2.4f, C.Black)
                chip(138f, 285f, 0f, -5f, 2.4f, 2.4f, C.Black)
                fill(window, C.Black)
            }
            KeyCode.ENTER -> {
                stroke(enterEdge, C.Black)
                text(402f, 266f, 15.5f, cap.key.label?.takeIf { it.length in 2..6 }?.uppercase() ?: "ENTER", C.Black)
                stroke(enterArrow, C.Black, 2.2f)
            }
            KeyCode.CTRL -> {
                if (now.isCtrl) box(420f, 308f, 440f, 312f, C.Salmon) else box(420f, 308f, 428f, 312f, C.Cyan)
                text(450f, 369f, 15f, "CTRL", ink, Anchor.END)
            }
            KeyCode.DEV_SETTINGS -> {
                stroke(cap.path, C.Cyan, 1.6f)
                stroke(devEdge, C.Cyan, 1.6f)
                text(177f, 331f, 14.5f, "DEV", if (lit) C.Black else C.Cyan, Anchor.END)
            }
            KeyCode.IME_UI_MODE_MEDIA -> {
                dot(143f, 358.5f, 12f, C.Black)
                ring(143f, 358.5f, 8f, C.Salmon, 1.6f)
                dot(143f, 358.5f, 1.1f, C.Salmon, dx = -2.7f, dy = -2f)
                dot(143f, 358.5f, 1.1f, C.Salmon, dx = 2.7f, dy = -2f)
                stroke(face, C.Salmon, 1.4f)
                hatch(164f, 343f, 180f, 348f, cap.path)
                text(172f, 372f, 9.5f, "CLIP", ink, Anchor.END)
            }
            KeyCode.VOICE_INPUT -> {
                VOICE_BARS.forEachIndexed { i, h ->
                    chip(349f, 358.5f, i * 3.6f - 0.9f, -h / 2f, 1.8f, h.toFloat(), if (lit) C.Blue else C.Cyan)
                }
                text(408f, 366f, 12f, "VOICE", ink, Anchor.END)
            }
            KeyCode.ARROW_UP, KeyCode.ARROW_DOWN, KeyCode.ARROW_LEFT, KeyCode.ARROW_RIGHT ->
                fill(triangles.getValue(id), C.Black)
            else -> if (HullGeometry.isAppSlot(id)) appKey(cap, now, lit)
        }
    }

    /** Delete's meter: its fins fill while it repeats or a delete swipe grows. */
    fun HullPen.litFins() {
        val isPressed = caps.any { it.id == KeyCode.DELETE && it.key.isPressed }
        val filled = finsLit(BoardMotion.grilleLit, isPressed, DeleteSwipeReadout.level)
        for (i in 0 until filled) fill(fins[i], C.Coral)
    }

    /** The first thing a hold offers, in the bite: the key's own popup, when it has one. */
    private fun HullPen.holdMark(cap: HullCap, x: Float, y: Float) =
        if (cap.key.computedPopups.main != null || cap.key.computedPopups.relevant.isNotEmpty()) {
            text(x, y, 12f, "…", C.Ink, Anchor.MIDDLE)
            Unit
        } else {
            Unit
        }

    private fun HullPen.shiftDial(now: HullMoment) {
        val isLocked = now.shift == InputShiftState.CAPS_LOCK
        val isOn = now.shift != InputShiftState.UNSHIFTED
        val isForward = DeleteSwipeReadout.isForward && DeleteSwipeReadout.level > 0
        stroke(shiftSeam, C.Black)
        dot(DIAL_X, DIAL_Y, 20f, C.Black)
        if (isLocked) {
            ring(DIAL_X, DIAL_Y, 16.5f, C.Coral, 3f)
        } else {
            for (i in 0..3) arc(DIAL_X, DIAL_Y, 16.5f, -80f + i * 90f, 69.5f, C.Slate, 3f)
        }
        dot(DIAL_X, DIAL_Y, 11f, if (isOn || isForward) C.Coral else C.Deep)
        fill(shiftArrow, if (isOn || isForward) C.Black else C.Light)
        if (isLocked) line(49f, 226f, 59f, 226f, C.Black, 2f)
        if (isOn && !isLocked) arc(DIAL_X, DIAL_Y, 20f, -90f, 90f, C.Salmon, 1.5f)
        text(5f, 236f, 10.5f, "SHIFT", C.Black)
        val word = when {
            now.isAlt -> "ALT"
            now.isCtrl -> "CTRL"
            isLocked -> "LOCK"
            isOn -> "ONCE"
            else -> ""
        }
        text(5f, 208f, 8.5f, word, C.Black)
    }

    private fun HullPen.hotspotSwitch(cap: HullCap, now: HullMoment, isPressed: Boolean) {
        val isOn = now.hotspot == HotspotState.ON
        val word = when (now.hotspot) {
            HotspotState.ON -> "ON"
            HotspotState.OFF, HotspotState.UNKNOWN -> "OFF"
            else -> "WAIT"
        }
        fill(hotState, if (isOn) C.Cyan else C.Slate)
        text(
            86.5f, 328f, if (isOn) 22f else 18f, word,
            if (isOn || now.hotspot.isSwitching) C.Cyan else C.Key, Anchor.MIDDLE, maxWidth = 29f,
        )
        fill(cap.path, if (isPressed) Color.White else if (isOn) C.Blue else C.Key)
        val ink = if (isOn && !isPressed) C.Bright else C.Black
        text(131f, 332f, 12f, "HOT", ink, Anchor.END)
        for (wave in hotWaves) stroke(wave, ink, 1.3f)
    }

    private fun HullPen.appKey(cap: HullCap, now: HullMoment, lit: Boolean) {
        val slot = HullGeometry.slotOf(cap.id)
        val label = AppKeys.forPackage(now.packageName)[slot].label
        val ink = when {
            lit -> C.Black
            cap.key.isEnabled -> C.Cyan
            else -> C.Blue
        }
        if (slot == 1) stroke(cap.path, C.Blue, 1.5f)
        if (slot == 0) {
            box(297f, 309f, 313f, 311f, ink)
            box(316f, 309f, 321f, 311f, ink)
        }
        val size = if (label.length > 8) 11f else 12.5f
        when (slot) {
            0 -> text(297f, 331f, size, label, ink, maxWidth = 54f)
            1 -> text(408f, 332f, size, label, ink, Anchor.END, maxWidth = 46f)
            else -> text(332f, 370f, size, label, ink, Anchor.END, maxWidth = 38f)
        }
    }

    // ---- Instruments

    fun HullPen.instruments(now: HullMoment, suggestions: HullSuggestions, flow: Float) {
        // The hub of the ring.
        val x = HullGeometry.RING_X
        val y = HullGeometry.RING_Y
        dot(x, y, 16.5f, C.Black)
        ring(x, y, 14f, C.Slate, 2.5f, PathEffect.dashPathEffect(floatArrayOf(16 * scale.u, 6 * scale.u)))
        ring(x, y, 8f, C.Cyan, 1.5f)
        val pull = RING_PULL.entries.firstOrNull { (code, _) -> caps.any { it.id == code && it.key.isPressed } }?.value
        dot(x, y, 3.6f, C.Coral, dx = pull?.first ?: 0f, dy = pull?.second ?: 0f)

        telemetry(now, suggestions)
        if (isLetters) rhythmMatrix()
        statusLights(now)

        val fix = suggestions.willFix
        if (isLetters) {
            stroke(conduit, C.Black, 7f)
            stroke(conduit, if (fix) C.Coral else C.Deep, 3.2f)
            if (flow < 1f) {
                val at = flow * conduitLength
                val light = Path()
                PathMeasure().apply { setPath(conduit, false) }.getSegment(at - 14 * scale.u, at, light, true)
                stroke(light, C.Bright, 3.2f)
            }
            dot(263.8f, 267f, 7f, C.Black)
            ring(263.8f, 267f, 5.6f, if (fix) C.Coral else C.Slate, 2.4f)
            dot(263.8f, 267f, 2f, if (fix) C.Salmon else C.Deep)
            clamp(241.8f, 90f)
            clamp(263.8f, 152f)
            clamp(263.8f, 211f)
        }
        spaceWindow(suggestions)
    }

    private fun HullPen.clamp(x: Float, y: Float) {
        chip(x, y, -4.6f, 0f, 9.2f, 9f, C.Slate)
        chip(x, y, -4.6f, 4f, 9.2f, 1f, C.Black)
    }

    /** The word space is about to commit, or a row of lights while there is none. */
    private fun HullPen.spaceWindow(suggestions: HullSuggestions) {
        val delete = DeleteSwipeReadout.level
        val travel = DeleteSwipeReadout.cursorTravel
        val word = suggestions.commits
        if (delete == 0 && travel == 0 && word.isNotEmpty()) {
            // The commit line ends at 257 on the letters; the word stops short of it.
            val room = if (isLetters) 80f else 118f
            text(174f, 281f, 21f, word, if (suggestions.willFix) C.Salmon else C.Ink, maxWidth = room)
            return
        }
        for (i in 0 until SPACE_DOT_COUNT) {
            val color = when {
                delete > 0 -> {
                    val at = if (DeleteSwipeReadout.isForward) i else SPACE_DOT_COUNT - 1 - i
                    if (at < deleteSwipeLitDots(delete)) C.Coral else C.Deep
                }
                travel != 0 -> if (i == cursorTravelDot(travel)) C.Cyan else C.Deep
                else -> if (i < rhythmLitDots(BoardMotion.rhythm)) C.Cyan else C.Deep
            }
            dot(178f + i * 10, 272f, 2.6f, color)
        }
    }

    private fun HullPen.telemetry(now: HullMoment, suggestions: HullSuggestions) {
        val speed = HullReadout.wpm?.toString() ?: "0"
        val wide = text(108f, 64f, 13f, speed, C.Cyan)
        text(108f + wide * scale.u / scale.sx + 3f, 64f, 9f, "WPM", C.Light)
        val fix = when {
            now.isTerminal -> "FIX OFF"
            suggestions.willFix -> "WILL FIX"
            else -> "NO FIX"
        }
        text(170f, 64f, 9f, fix, if (suggestions.willFix) C.Coral else C.Light)
        val held = when {
            now.isCtrl && now.isAlt -> "CTRL ALT"
            now.isCtrl -> "CTRL HELD"
            now.isAlt -> "ALT HELD"
            now.isMod -> "MOD NEXT"
            now.shift == InputShiftState.CAPS_LOCK -> "CAPS LOCK"
            else -> null
        }
        text(300f, 64f, 9f, held ?: "TAP DRIFT", if (held != null) C.Cyan else C.Light)
        line(362f, 58.5f, 442f, 58.5f, C.Slate)
        for (i in 0..10) {
            val long = i % 5 == 0
            line(
                362f + i * 8, if (long) 53.5f else 56f, 362f + i * 8, if (long) 63.5f else 61f,
                if (i == 5) C.Bright else C.Slate,
            )
        }
        val at = 402f + HullReadout.drift * 36f
        val px = scale.x(at)
        val top = scale.y(63.5f)
        val pointer = Path().apply {
            moveTo(px - 3 * scale.u, top + 3 * scale.u)
            lineTo(px + 3 * scale.u, top + 3 * scale.u)
            lineTo(px, top)
            close()
        }
        fill(pointer, C.Coral)
    }

    private fun HullPen.rhythmMatrix() {
        HullReadout.beats.forEachIndexed { i, lit ->
            for (j in 0..4) {
                val color = if (j >= lit) C.Black else if (i == HullReadout.BEATS - 1) C.Cyan else C.Light
                chip(9f, 139f, j * 4.8f, i * 5.2f, 2.8f, 2.8f, color)
            }
        }
    }

    private fun HullPen.statusLights(now: HullMoment) {
        // The digits page has keys where the lights sit.
        if (caps.size != SHORT_BOARD_KEYS) return
        val lights = listOf("ADB" to now.isAdbOn, "HOT" to (now.hotspot == HotspotState.ON), "LAN" to now.isLanOn)
        lights.forEachIndexed { i, (name, isOn) ->
            val y = 135f + i * 16
            line(446f, y, 446f, y + 12, C.Slate)
            line(446f, y, 466f, y, C.Slate)
            text(449f, y + 11, 8.5f, name, C.Light)
            dot(465.5f, y + 7, 2.3f, if (isOn) C.Cyan else C.Red)
        }
    }

    companion object {
        private const val PLAIN_CUT = 1.5f
        private const val BITE_W = 16f
        private const val BITE_H = 15f
        private const val RING_OUT = 37.5f
        private const val RING_IN = 20f
        private const val DIAL_X = 54f
        private const val DIAL_Y = 217.5f

        /** Keys on every page but the first symbol page, which has a row of digits as well. */
        private const val SHORT_BOARD_KEYS = 48

        private val HOME_KEYS = setOf("f", "j")
        private val SMALL_HINTS = setOf("`", "~", "\"", "'")
        private val VOICE_BARS = listOf(4, 9, 15, 22, 13, 18, 8, 12, 5)
        private val FINS = listOf(416f, 407f, 398f, 407f, 416f)

        /** Letters on the hull's edges and beside the commit line are cut to it: top left, bottom right, bottom left. */
        private val LETTER_CUTS = mapOf(
            0 to listOf(11f, 0f, 0f),
            4 to listOf(0f, 5f, 0f),
            5 to listOf(0f, 0f, 17f),
            9 to listOf(0f, 14f, 0f),
            10 to listOf(0f, 0f, 13f),
            18 to listOf(0f, 14f, 0f),
            20 to listOf(13f, 0f, 0f),
            26 to listOf(0f, 12f, 0f),
        )

        private val RING_PULL = mapOf(
            KeyCode.ARROW_UP to (0f to -3f),
            KeyCode.ARROW_DOWN to (0f to 3f),
            KeyCode.ARROW_LEFT to (-3f to 0f),
            KeyCode.ARROW_RIGHT to (3f to 0f),
        )

        /** Delete fins lit: one when pressed, then more as the repeat runs or a delete swipe grows. */
        internal fun finsLit(repeats: Int, isPressed: Boolean, swipe: Int): Int = when {
            swipe > 0 && !DeleteSwipeReadout.isForward -> swipe.coerceIn(1, FINS.size)
            repeats > 0 -> (1 + repeats / 2).coerceAtMost(FINS.size)
            isPressed -> 1
            else -> 0
        }
    }
}
