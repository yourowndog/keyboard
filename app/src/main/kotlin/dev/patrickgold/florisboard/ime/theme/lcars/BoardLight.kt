/*
 * Copyright (C) 2026 The OmniBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.patrickgold.florisboard.ime.theme.lcars

import android.animation.ValueAnimator
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Light that passes over the keys, so the board reads as a powered surface rather than a picture:
 *
 * - **Shimmer**: when the keyboard opens, once the [BoardMotion.Sweep.OPEN] reveal has lit the keys,
 *   a soft white band glints across the board from the left, slanted like light off glass.
 * - **Idle pulse**: while the board sits idle, now and then a faint cyan ring spreads from the
 *   spacebar out to the edges, like a sensor ping. Never while typing.
 * - **Tap ripple**: a tap on a coloured key (Enter, Delete, Esc, MOD, CTRL, the view keys; not the
 *   letters and not space) sends a ring of that key's colour out from the finger.
 * - **Repeat tick**: while Delete auto-repeats, each repeat (the same moment as its haptic tick)
 *   sends a small quick ring from the finger.
 *
 * Light is painted onto each key's own pixels only ([boardLight] composites the key offscreen and
 * draws with [BlendMode.SrcAtop]), so the gaps between keys and the backdrop stay untouched. One
 * frame clock drives every key: keys read [clockMs] in the draw phase only, so a frame redraws the
 * keys without recomposing them, and nothing ticks when no light is on the board.
 *
 * Everything here runs on the main thread (touch handling, key repeat, drawing and [drive]).
 */
internal object BoardLight {
    /** From the board motion preference. Off, the shimmer, tap ripples and repeat ticks never run. */
    var shimmerEnabled = true

    /** From the idle pulse preference. */
    var pulseEnabled = true

    /** Set by the IME service: no pulses while the keyboard is hidden. */
    var isWindowShown = false

    /** Frame time (uptime ms) of the current light frame; only advances while light is on the board. */
    var clockMs by mutableLongStateOf(0L)
        private set
    var shimmerStartedAt by mutableLongStateOf(NONE)
        private set

    /** One expanding ring of light, in board px. */
    class Ring(
        val x: Float,
        val y: Float,
        val color: Color,
        val startedAt: Long,
        val durationMs: Long,
        val maxRadiusPx: Float,
        val peakAlpha: Float,
        val bandPx: Float,
    ) {
        fun isOn(now: Long) = now - startedAt in 0..durationMs
    }

    private val ringList = ArrayList<Ring>()
    val rings: List<Ring> get() = ringList

    /** Board size in px, from the layout, for the pulse origin and travel. */
    var boardWidthPx = 0f
    var boardHeightPx = 0f
    var density = 1f

    /**
     * Ripple colour of each key that has one, registered by the key as it composes. Weak, so the keys
     * of a keyboard that was rebuilt do not linger.
     */
    val keyAccents = java.util.WeakHashMap<Any, Color>()

    /** Recent key presses anywhere on the board (for the Typing wake backdrop). */
    class Tap(val x: Float, val y: Float, val at: Long)
    private val tapList = ArrayDeque<Tap>()
    val taps: List<Tap> get() = tapList
    var tapSerial by mutableIntStateOf(0)
        private set

    private var lastActivityAt = 0L
    private var nextPulseAt = 0L
    private var lastDownX = 0f
    private var lastDownY = 0f
    private var lastDownColor: Color? = null
    private val kick = Channel<Unit>(Channel.CONFLATED)

    fun startShimmer(now: Long = SystemClock.uptimeMillis()) {
        lastActivityAt = now
        scheduleNextPulse(now, first = true)
        if (!shimmerEnabled || !systemAnimationsOn()) return
        shimmerStartedAt = now + SHIMMER_DELAY_MS
        kick.trySend(Unit)
    }

    /** Any keystroke: pulses wait for the board to sit idle again. */
    fun onActivity(now: Long = SystemClock.uptimeMillis()) {
        lastActivityAt = now
        if (nextPulseAt - now < PULSE_IDLE_MS) nextPulseAt = now + PULSE_IDLE_MS
    }

    /**
     * A finger came down on [key] at ([x], [y]) in board px. [isSpace] keys never ripple; other keys
     * ripple only if they registered an accent in [keyAccents].
     */
    fun onKeyDown(key: Any, x: Float, y: Float, isSpace: Boolean, now: Long = SystemClock.uptimeMillis()) {
        onActivity(now)
        if (tapList.size >= MAX_TAPS) tapList.removeFirst()
        tapList.addLast(Tap(x, y, now))
        tapSerial++
        val accent = if (isSpace) null else keyAccents[key]
        lastDownX = x
        lastDownY = y
        lastDownColor = accent
        if (accent == null || !shimmerEnabled || !systemAnimationsOn()) return
        addRing(Ring(x, y, accent, now, TAP_MS, TAP_RADIUS_DP * density, TAP_ALPHA, TAP_BAND_DP * density))
    }

    /** One auto-repeat of the key last pressed (Delete): a quick small ring, in step with its haptic tick. */
    fun onRepeatTick(now: Long = SystemClock.uptimeMillis()) {
        onActivity(now)
        val color = lastDownColor ?: return
        if (!shimmerEnabled || !systemAnimationsOn()) return
        addRing(Ring(lastDownX, lastDownY, color, now, TICK_MS, TICK_RADIUS_DP * density, TICK_ALPHA, TICK_BAND_DP * density))
    }

    private fun addRing(ring: Ring) {
        if (ringList.size >= MAX_RINGS) ringList.removeAt(0)
        ringList.add(ring)
        kick.trySend(Unit)
    }

    private fun scheduleNextPulse(now: Long, first: Boolean = false) {
        val gap = if (first) PULSE_FIRST_MS else PULSE_MIN_GAP_MS + Random.nextLong(PULSE_JITTER_MS)
        nextPulseAt = now + gap
    }

    fun isLit(now: Long): Boolean =
        shimmerElapsed(now) in 0..SHIMMER_MS || ringList.any { it.isOn(now) }

    private fun shimmerElapsed(now: Long) = if (shimmerStartedAt == NONE) -1L else now - shimmerStartedAt

    /**
     * Runs for as long as the board is composed: frames while light is on the board, otherwise
     * sleeps until the next pulse is due, a shimmer is started or a ring is added.
     */
    suspend fun drive() {
        while (true) {
            val now = SystemClock.uptimeMillis()
            if (isLit(now)) {
                withFrameMillis { clockMs = SystemClock.uptimeMillis() }
                continue
            }
            ringList.clear()
            // Light just left the board: one last frame so every key drops its offscreen layer.
            if (clockMs != now) clockMs = now
            val untilShimmer = if (shimmerStartedAt == NONE) 0L else shimmerStartedAt - now
            if (untilShimmer > 0) {
                withTimeoutOrNull(untilShimmer) { kick.receive() }
                continue
            }
            if (now >= nextPulseAt) {
                val idle = now - lastActivityAt >= PULSE_IDLE_MS
                if (pulseEnabled && isWindowShown && idle && systemAnimationsOn()) {
                    val o = pulseOrigin()
                    addRing(Ring(o.x, o.y, PULSE_COLOR, now, PULSE_MS, pulseMaxRadius(), PULSE_ALPHA, PULSE_RING_DP * density))
                    scheduleNextPulse(now)
                    continue
                }
                nextPulseAt = max(nextPulseAt, lastActivityAt + PULSE_IDLE_MS)
                if (nextPulseAt <= now) scheduleNextPulse(now)
            }
            withTimeoutOrNull(max(1L, nextPulseAt - now)) { kick.receive() }
        }
    }

    /**
     * How bright the shimmer band is at its centre [elapsedMs] into the shimmer, and where that
     * centre sits along the slant axis in px. Null before or after the shimmer. Pure, for tests.
     */
    fun shimmerBand(elapsedMs: Long, boardWidthPx: Float, boardHeightPx: Float, density: Float): Pair<Float, Float>? {
        if (elapsedMs < 0 || elapsedMs > SHIMMER_MS) return null
        val halfWidth = SHIMMER_HALF_WIDTH_DP * density
        // Travel from fully off the left/top to fully off the right/bottom along the slant axis.
        val far = project(boardWidthPx, boardHeightPx)
        val t = elapsedMs.toFloat() / SHIMMER_MS
        val eased = t * t * (3f - 2f * t)
        val centre = -halfWidth + eased * (far + 2f * halfWidth)
        return centre to SHIMMER_ALPHA
    }

    /**
     * Radius (px) and brightness of a ring [elapsedMs] into its [durationMs]: it spreads fast then
     * slows, swells in over the first fifth and fades as it goes. Null outside it. Pure, for tests.
     */
    fun ringAt(elapsedMs: Long, durationMs: Long, maxRadiusPx: Float, peakAlpha: Float): Pair<Float, Float>? {
        if (elapsedMs < 0 || elapsedMs > durationMs) return null
        val t = elapsedMs.toFloat() / durationMs
        val radius = (1f - (1f - t) * (1f - t)) * maxRadiusPx
        val alpha = peakAlpha * min(1f, t * 5f) * (1f - t)
        return radius to alpha
    }

    /** Position along the shimmer's slant axis (left to right, a little top to bottom). */
    fun project(x: Float, y: Float): Float = (x + y * SLANT) / SLANT_NORM

    /** Unit vector of the slant axis. */
    fun slantAxis(): Offset = Offset(1f / SLANT_NORM, SLANT / SLANT_NORM)

    fun pulseOrigin(): Offset = Offset(boardWidthPx / 2f, boardHeightPx * PULSE_ORIGIN_Y)

    fun pulseMaxRadius(): Float {
        val o = pulseOrigin()
        return hypot(max(o.x, boardWidthPx - o.x), max(o.y, boardHeightPx - o.y))
    }

    /**
     * The colour a key ripples in: its body if the body is coloured (Enter, Esc), else its glyph if
     * that is coloured (Delete, MOD, CTRL, the view keys). Grey keys do not ripple. Pure.
     */
    fun rippleAccent(background: Color, foreground: Color): Color? = when {
        isAccent(background) -> background
        isAccent(foreground) -> foreground
        else -> null
    }

    /** Bright enough to show as light and clearly hued: near-black ink and greys are not accents. */
    private fun isAccent(c: Color): Boolean =
        c.isSpecified && maxOf(c.red, c.green, c.blue) >= MIN_ACCENT_VALUE && saturation(c) >= MIN_ACCENT_SATURATION

    private fun saturation(c: Color): Float {
        val hi = maxOf(c.red, c.green, c.blue)
        val lo = minOf(c.red, c.green, c.blue)
        return if (hi <= 0f) 0f else (hi - lo) / hi
    }

    private fun systemAnimationsOn(): Boolean = ValueAnimator.areAnimatorsEnabled()

    const val NONE = Long.MIN_VALUE

    /** The OPEN reveal takes about half a second; the glint follows it. */
    const val SHIMMER_DELAY_MS = 380L
    const val SHIMMER_MS = 900L
    const val SHIMMER_HALF_WIDTH_DP = 64f
    const val SHIMMER_ALPHA = 0.42f
    private const val SLANT = 0.45f
    private val SLANT_NORM = sqrt(1f + SLANT * SLANT)

    const val PULSE_MS = 1700L
    const val PULSE_ALPHA = 0.26f
    const val PULSE_RING_DP = 46f
    /** The ring starts at the spacebar row, low and centred. */
    private const val PULSE_ORIGIN_Y = 0.9f
    /** Quiet this long before a pulse may run. */
    const val PULSE_IDLE_MS = 6_000L
    const val PULSE_FIRST_MS = 9_000L
    const val PULSE_MIN_GAP_MS = 18_000L
    const val PULSE_JITTER_MS = 14_000L

    const val TAP_MS = 650L
    const val TAP_RADIUS_DP = 170f
    const val TAP_ALPHA = 0.7f
    const val TAP_BAND_DP = 36f

    const val TICK_MS = 260L
    const val TICK_RADIUS_DP = 70f
    const val TICK_ALPHA = 0.55f
    const val TICK_BAND_DP = 14f

    private const val MAX_RINGS = 12
    private const val MAX_TAPS = 16
    private const val MIN_ACCENT_SATURATION = 0.35f
    private const val MIN_ACCENT_VALUE = 0.4f

    val SHIMMER_COLOR = Color(0xFFF2F4F8) // launcher ink-bright
    val PULSE_COLOR = Color(0xFF5AC7E0) // launcher cyan
}

/**
 * Paints the board's passing light onto this element's own pixels. [originPx] is the element's top
 * left in board coordinates. A [tint] takes the place of the light's own white and cyan.
 */
internal fun Modifier.boardLight(tint: Color? = null, originPx: () -> Offset): Modifier = this
    .graphicsLayer {
        compositingStrategy = if (BoardLight.isLit(BoardLight.clockMs)) {
            CompositingStrategy.Offscreen
        } else {
            CompositingStrategy.Auto
        }
    }
    .drawWithContent {
        drawContent()
        val now = BoardLight.clockMs
        if (BoardLight.isLit(now)) drawBoardLight(now, originPx(), tint)
    }

private fun DrawScope.drawBoardLight(now: Long, origin: Offset, tint: Color?) {
    val light = BoardLight
    if (light.shimmerStartedAt != BoardLight.NONE) {
        light.shimmerBand(now - light.shimmerStartedAt, light.boardWidthPx, light.boardHeightPx, light.density)
            ?.let { (centre, alpha) ->
                val half = BoardLight.SHIMMER_HALF_WIDTH_DP * light.density
                // project() is a dot product with the slant axis's unit vector u, so the point at
                // distance d along the axis is u * d.
                val u = BoardLight.slantAxis()
                val start = u * (centre - half) - origin
                val end = u * (centre + half) - origin
                drawRect(
                    brush = Brush.linearGradient(
                        0f to Color.Transparent,
                        0.5f to (tint ?: BoardLight.SHIMMER_COLOR).copy(alpha = alpha),
                        1f to Color.Transparent,
                        start = start,
                        end = end,
                        tileMode = TileMode.Clamp,
                    ),
                    blendMode = BlendMode.SrcAtop,
                )
            }
    }
    for (ring in light.rings) {
        light.ringAt(now - ring.startedAt, ring.durationMs, ring.maxRadiusPx, ring.peakAlpha)?.let { (radius, alpha) ->
            val outer = radius + ring.bandPx
            if (outer <= 0f || alpha <= 0f) return@let
            val inner = max(0f, radius - ring.bandPx) / outer
            val color = tint?.takeIf { ring.color == BoardLight.PULSE_COLOR } ?: ring.color
            drawRect(
                brush = Brush.radialGradient(
                    0f to Color.Transparent,
                    inner to Color.Transparent,
                    (radius / outer).coerceIn(inner, 1f) to color.copy(alpha = alpha),
                    1f to Color.Transparent,
                    center = Offset(ring.x, ring.y) - origin,
                    radius = outer,
                    tileMode = TileMode.Clamp,
                ),
                blendMode = BlendMode.SrcAtop,
            )
        }
    }
}
