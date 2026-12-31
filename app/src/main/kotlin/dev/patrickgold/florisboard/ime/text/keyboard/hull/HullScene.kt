package dev.patrickgold.florisboard.ime.text.keyboard.hull

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import dev.patrickgold.florisboard.ime.theme.lcars.BoardLight
import dev.patrickgold.florisboard.ime.theme.lcars.BoardMotion
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** A press on a character key: the middle of that key in design units, and how long ago it was. */
internal class SceneTap(val key: HullBox, val ageMs: Float, val cap: HullCap) {
    val x get() = key.centerX
    val y get() = (key.top + key.bottom) / 2
}

/** All letters looking for their shape, when a board opens. */
internal class SceneStir(private val seed: Int, val ageMs: Float) {
    /** How much of another shape covers letter [id]: 1, then less and less, then 0. */
    fun strength(id: Int): Float =
        ((LENGTH_MS * (0.4f + 0.6f * HullScene.noise(id, seed)) - ageMs) / FADE_MS).coerceIn(0f, 1f)

    companion object {
        const val LENGTH_MS = 1_300f

        /** The last part of it, in which the letter shows through. */
        const val FADE_MS = 260f
    }
}

/** One frame of a scene. */
internal class SceneMoment(
    /** Seconds of scene time. It runs faster while keys are being typed. */
    val t: Float,
    /** How busy the typing is, 0 to 1. */
    val energy: Float,
    /** Oldest first. */
    val taps: List<SceneTap> = emptyList(),
    val isPad: Boolean = false,
    /** Puts a key's box on the scenes' sheet. */
    val onScene: (HullBox) -> HullBox = { it },
    val stir: SceneStir? = null,
    /** Seconds of real time, for what must not hurry. */
    val calm: Float = t,
)

/**
 * What is on the field behind the letters. Each [HullLook] has its own. It stays quiet: people see this
 * screen, and it never carries meaning that the board needs.
 *
 * A scene draws under the frame and the keys, which are textures of their own, so a frame of it costs
 * only the scene.
 */
internal abstract class HullScene(protected val scale: HullScale) {
    abstract fun HullPen.draw(now: SceneMoment)

    /** What passes in front of the [letters], if anything. */
    open fun HullPen.drawOver(now: SceneMoment, letters: List<HullCap>) = Unit

    /**
     * Softly dark where letters and signs stand, so that what is behind passes under them: [letter] and [hint]
     * say how dark, 0 to 1, and [reach] how far around a sign. The places are those of the letters unless told otherwise.
     */
    protected fun shade(
        letter: Float, hint: Float, reach: Float = 9f,
        letters: List<Pair<Float, Float>> = LETTERS, hints: List<Pair<Float, Float>> = HINTS,
    ): ImageBitmap {
        val size = 2f
        val picture = Bitmap.createBitmap((HullGeometry.WIDTH / size).toInt(), (HullGeometry.SCENE_BOTTOM / size).toInt(), Bitmap.Config.ALPHA_8)
        val canvas = android.graphics.Canvas(picture)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { maskFilter = BlurMaskFilter(4.5f, BlurMaskFilter.Blur.NORMAL) }
        fun spot(x: Float, y: Float, rx: Float, ry: Float) =
            canvas.drawOval((x - rx) / size, (y - ry) / size, (x + rx) / size, (y + ry) / size, ink)
        ink.alpha = (255 * letter).toInt()
        for ((x, y) in letters) spot(x, y + 7, 14f, 18f)
        ink.alpha = (255 * hint).toInt()
        for ((x, y) in hints) spot(x, y + 1, reach, reach)
        return picture.asImageBitmap()
    }

    /** The answer to a tap in every look but Matrix: hair lines that close on the key, clear of the letters beside it. */
    protected fun HullPen.crosshair(now: SceneMoment, color: Color, isBlade: Boolean = false) {
        val tap = now.taps.lastOrNull()?.takeIf { it.ageMs < CROSS_MS } ?: return
        val x = tap.x
        val y = tap.y + if (now.isPad) 0f else 7f
        val gap = (12 - tap.ageMs * 0.16f).coerceAtLeast(0f)
        val half = if (isBlade) 1.2f else 0.75f
        fun arm(dx: Int, dy: Int, near: Float, far: Float) {
            val (l, t) = x + dx * (near + gap) to y + dy * (near + gap)
            val (r, b) = x + dx * (far + gap) to y + dy * (far + gap)
            if (isBlade) {
                fill(paths.svg("M${l - dy * half} ${t - dx * half}L${l + dy * half} ${t + dx * half}L${r + dx * 3} ${b + dy * 3}Z"), color)
            } else {
                box(minOf(l, r) - half * abs(dy), minOf(t, b) - half * abs(dx), maxOf(l, r) + half * abs(dy), maxOf(t, b) + half * abs(dx), color)
            }
        }
        // The number pad's keys are wider, and have nothing between them.
        val side = if (now.isPad) 24f else 15f
        arm(-1, 0, side, side + 9)
        arm(1, 0, side, side + 9)
        val isTop = tap.key.top <= HullGeometry.KEYS_TOP
        val isBottom = tap.key.bottom > 270f
        // On the middle row the line above would stand beside a sign, and make another one with it.
        if (tap.key.top > 200f) arm(0, -1, 24f, 36f)
        if (!isBottom) arm(0, 1, 24f, if (isTop) 29f else 36f)
    }

    companion object {
        private const val CROSS_MS = 240f

        /** The middles of the letters, and of the characters that holding them types. */
        val LETTERS: List<Pair<Float, Float>> = rowOf(10, 23.75f, 90f) + rowOf(9, 47.5f, 165f) + rowOf(7, 95f, 240f)
        val HINTS: List<Pair<Float, Float>> =
            rowOf(9, 39.75f, 60f) + (30.75f to 60f) + (461.25f to 60f) + rowOf(9, 63.5f, 139f) + rowOf(4, 111f, 214f) +
                // Beside the comma and the full stop.
                listOf(115.75f to 291f, 383.5f to 291f, 396f to 291f)

        private fun rowOf(count: Int, x: Float, y: Float) = List(count) { x + it * HullGeometry.PITCH to y }

        fun isNearLetter(x: Float, y: Float, distance: Float) = LETTERS.any { hypot(it.first - x, it.second - y) < distance }
        fun isNearHint(x: Float, y: Float, distance: Float) = HINTS.any { hypot(it.first - x, it.second - y) < distance }

        /** The same number between 0 and 1 for the same arguments, every time. */
        fun noise(a: Int, b: Int = 0): Float {
            var h = a * 374761393 + b * 668265263
            h = (h xor (h ushr 13)) * 1274126177
            return ((h xor (h ushr 16)).toLong() and 0xffffffffL) / 4294967296f
        }
    }
}

/**
 * Time for a scene. It stands still when nobody has typed for [IDLE_MS], when the keyboard is hidden,
 * and when board motion or the system's animations are off, so an open keyboard costs no battery.
 */
internal class SceneClock {
    /** Changes with every frame, so that whoever draws a [moment] draws the next one too. */
    private var frame by mutableIntStateOf(0)
    private var t = START_S
    private var calm = START_S
    private var energy = 0f
    private var taps = emptyList<BoardLight.Tap>()

    private class Stir(val at: Long, val seed: Int)

    private var stir: Stir? = null

    private fun stir(now: Long) {
        stir = Stir(now, Random.nextInt(1000))
    }

    /** Call it while drawing, not in the composition. */
    fun moment(art: HullBoardArt): SceneMoment {
        frame
        val now = SystemClock.uptimeMillis()
        return SceneMoment(
            // The clock may have stopped right after a tap, so its age is checked here as well.
            t, energy, taps.filter { now - it.at < MatrixScene.DECRYPT_MS }.mapNotNull { tap ->
                val key = art.characterAt(tap.x, tap.y) ?: return@mapNotNull null
                SceneTap(art.onScene(key.spot.touch), (now - tap.at).toFloat(), key)
            },
            art.isPad,
            art::onScene,
            stir?.takeIf { now - it.at < SceneStir.LENGTH_MS }?.let { SceneStir(it.seed, (now - it.at).toFloat()) },
            calm,
        )
    }

    suspend fun run(hasGlitch: Boolean) {
        var last = SystemClock.uptimeMillis()
        var activeAt = last
        var seenTaps = BoardLight.tapSerial
        var glitchAt = last + nextGlitch()
        // A board that opens decrypts into place.
        if (hasGlitch) stir(last)
        try {
            while (true) {
                val isMoving = BoardMotion.enabled && ValueAnimator.areAnimatorsEnabled()
                HullTilt.isAwake = BoardLight.isWindowShown && isMoving
                if (!BoardLight.isWindowShown || !isMoving) {
                    HullGlitch.seed = 0
                    if (taps.isNotEmpty()) {
                        taps = emptyList()
                        frame++
                    }
                    delay(HIDDEN_POLL_MS)
                    last = SystemClock.uptimeMillis()
                    activeAt = last
                    if (hasGlitch && isMoving && BoardLight.isWindowShown) stir(last)
                    continue
                }
                withFrameMillis { }
                val now = SystemClock.uptimeMillis()
                val dt = ((now - last) / 1000f).coerceAtMost(MAX_STEP_S)
                last = now
                val typed = BoardLight.tapSerial - seenTaps
                if (typed > 0) {
                    seenTaps += typed
                    activeAt = now
                    glitchAt = maxOf(glitchAt, now + GLITCH_IDLE_MS)
                    stir = null
                }
                energy = energyAfter(energy, dt, typed)
                calm += dt
                t += dt * (1f + TYPING_SPEED_UP * energy)
                taps = BoardLight.taps.filter { now - it.at < if (hasGlitch) MatrixScene.DECRYPT_MS else TAP_MS }
                HullGlitch.seed = if (!hasGlitch || now < glitchAt) 0 else 1 + ((now - glitchAt) / GLITCH_STEP_MS).toInt()
                if (HullGlitch.seed > GLITCH_STEPS) {
                    HullGlitch.seed = 0
                    glitchAt = now + nextGlitch()
                }
                if (stir?.let { now - it.at > SceneStir.LENGTH_MS } == true) stir = null
                frame++
                if (now - activeAt > IDLE_MS && HullGlitch.seed == 0 && stir == null) {
                    // Asleep until the next key, or until the keyboard has been away and come back.
                    HullTilt.isAwake = false
                    while (BoardLight.isWindowShown && BoardLight.tapSerial == seenTaps) {
                        withTimeoutOrNull(HIDDEN_POLL_MS) { snapshotFlow { BoardLight.tapSerial }.first { it != seenTaps } }
                    }
                    last = SystemClock.uptimeMillis()
                    activeAt = last
                    continue
                }
                // A tap is answered at once, not at the next tick.
                val pause = if (taps.isEmpty() && energy < 0.05f && stir == null) CALM_FRAME_MS else BUSY_FRAME_MS
                withTimeoutOrNull(pause) { snapshotFlow { BoardLight.tapSerial }.first { it != seenTaps } }
            }
        } finally {
            HullGlitch.seed = 0
            HullTilt.isAwake = false
        }
    }

    companion object {
        const val IDLE_MS = 45_000L
        private const val TAP_MS = 420f
        private const val HIDDEN_POLL_MS = 400L
        private const val CALM_FRAME_MS = 42L
        private const val BUSY_FRAME_MS = 25L
        private const val MAX_STEP_S = 0.1f
        private const val TYPING_SPEED_UP = 1.3f

        /** Where a scene starts, and where it stands when it may not move. */
        private const val START_S = 5f

        /** The glitch waits until typing has stopped for a moment, and any key ends it. */
        private const val GLITCH_IDLE_MS = 1_500L
        private const val GLITCH_STEP_MS = 90L
        private const val GLITCH_STEPS = 3
        private fun nextGlitch() = 18_000L + Random.nextLong(16_000L)

        private const val ENERGY_PER_KEY = 0.13f
        private const val ENERGY_FADE_S = 1.2f

        /** Typing energy [dt] seconds on, with [keys] more pressed: about 6 keys a second fill it. */
        fun energyAfter(energy: Float, dt: Float, keys: Int): Float =
            (energy * exp(-dt / ENERGY_FADE_S) + keys * ENERGY_PER_KEY).coerceIn(0f, 1f)
    }
}

@Composable
internal fun rememberSceneClock(style: HullStyle, isPreview: Boolean): SceneClock {
    val clock = remember { SceneClock() }
    val hasGlitch = style.dress == HullDress.PHOSPHOR
    LaunchedEffect(hasGlitch, isPreview) { if (!isPreview) clock.run(hasGlitch) }
    if (!isPreview) {
        val context = LocalContext.current
        LaunchedEffect(context) { HullTilt.follow(context) }
    }
    return clock
}

/** The picture tears for an instant, in the smart bar and the board at once. */
internal object HullGlitch {
    /** 0 is a whole picture; every other number is another way of tearing it. */
    var seed by mutableIntStateOf(0)

    /** A strip of the board that moves [dx] units aside. */
    class Tear(val top: Float, val bottom: Float, val dx: Float)

    /** Bands that hold no letters, digits or signs can tear all the way. */
    val LOOSE = HullSheet(HullSizes(), docks = 1, hasNumbers = false).loose

    /** What must stay readable moves no further than this. */
    const val READABLE = 2f

    fun tears(seed: Int, from: Float, to: Float, bands: List<ClosedFloatingPointRange<Float>> = LOOSE): List<Tear> = buildList {
        var y = from
        var i = 0
        while (y < to) {
            val loose = bands.firstOrNull { y >= it.start && y < it.endInclusive }
            val end = minOf(y + 6f + HullScene.noise(i, seed) * 26f, loose?.endInclusive ?: bands.firstOrNull { it.start > y }?.start ?: to, to)
            val reach = if (loose != null) 12f else READABLE
            add(Tear(y, end, if (HullScene.noise(i, seed + 40) > 0.35f) (HullScene.noise(i, seed + 80) * 2 - 1) * reach else 0f))
            y = end
            i++
        }
    }
}

/** Tears what this draws, the part of the sheet from [top] to [bottom], while [HullGlitch] is on. */
internal fun Modifier.hullGlitch(
    bright: Color, ghost: Color, top: Float, bottom: Float, loose: List<ClosedFloatingPointRange<Float>> = HullGlitch.LOOSE,
): Modifier = drawWithContent {
    val seed = HullGlitch.seed
    if (seed == 0) drawContent() else drawTorn(seed, HullScale(size.width, size.height, top, bottom), bottom, bright, ghost, loose)
}

private fun ContentDrawScope.drawTorn(seed: Int, scale: HullScale, bottom: Float, bright: Color, ghost: Color, loose: List<ClosedFloatingPointRange<Float>>) {
    HullGlitch.tears(seed, scale.top, bottom, loose).forEachIndexed { i, tear ->
        clipRect(0f, scale.y(tear.top), size.width, scale.y(tear.bottom)) {
            translate(left = tear.dx * scale.sx) { this@drawTorn.drawContent() }
        }
        if (abs(tear.dx) > HullGlitch.READABLE) {
            val left = HullScene.noise(i, seed + 5) * size.width * 0.7f
            val width = size.width * (0.1f + 0.25f * HullScene.noise(i, seed + 7))
            val color = if (HullScene.noise(i, seed + 6) > 0.6f) ghost else bright
            drawRect(color, Offset(left, scale.y(tear.top)), Size(width, 1.5f * scale.sy))
        }
    }
}
