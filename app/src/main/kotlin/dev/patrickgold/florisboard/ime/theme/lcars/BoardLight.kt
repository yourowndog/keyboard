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
 * - **Pulse**: while the board sits idle, now and then a faint cyan ring spreads from the spacebar
 *   out to the edges, like a sensor ping. Never while typing.
 *
 * Light is painted onto each key's own pixels only ([boardLight] composites the key offscreen and
 * draws with [BlendMode.SrcAtop]), so the gaps between keys and the backdrop stay untouched. One
 * frame clock drives every key: keys read [clockMs] in the draw phase only, so a frame redraws the
 * keys without recomposing them, and nothing ticks when no light is on the board.
 */
internal object BoardLight {
    /** From the board motion preference. Off, the shimmer never runs. */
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
    var pulseStartedAt by mutableLongStateOf(NONE)
        private set

    /** Board size in px, from the layout, for the pulse origin and travel. */
    var boardWidthPx = 0f
    var boardHeightPx = 0f
    var density = 1f

    private var lastActivityAt = 0L
    private var nextPulseAt = 0L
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

    private fun scheduleNextPulse(now: Long, first: Boolean = false) {
        val gap = if (first) PULSE_FIRST_MS else PULSE_MIN_GAP_MS + Random.nextLong(PULSE_JITTER_MS)
        nextPulseAt = now + gap
    }

    fun isLit(now: Long): Boolean =
        shimmerElapsed(now) in 0..SHIMMER_MS || pulseElapsed(now) in 0..PULSE_MS

    private fun shimmerElapsed(now: Long) = if (shimmerStartedAt == NONE) -1L else now - shimmerStartedAt
    private fun pulseElapsed(now: Long) = if (pulseStartedAt == NONE) -1L else now - pulseStartedAt

    /**
     * Runs for as long as the board is composed: frames while light is on the board, otherwise
     * sleeps until the next pulse is due or a shimmer is started.
     */
    suspend fun drive() {
        while (true) {
            val now = SystemClock.uptimeMillis()
            val untilShimmer = if (shimmerStartedAt == NONE) 0L else shimmerStartedAt - now
            if (untilShimmer > 0) {
                withTimeoutOrNull(untilShimmer) { kick.receive() }
                continue
            }
            if (isLit(now)) {
                withFrameMillis { clockMs = SystemClock.uptimeMillis() }
                continue
            }
            // Light just left the board: one last frame so every key drops its offscreen layer.
            if (isLit(clockMs)) clockMs = now
            if (now >= nextPulseAt) {
                val idle = now - lastActivityAt >= PULSE_IDLE_MS
                if (pulseEnabled && isWindowShown && idle && systemAnimationsOn()) {
                    pulseStartedAt = now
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

    /** Radius (px) and brightness of the pulse ring [elapsedMs] into it. Null outside it. Pure. */
    fun pulseRing(elapsedMs: Long, maxRadiusPx: Float): Pair<Float, Float>? {
        if (elapsedMs < 0 || elapsedMs > PULSE_MS) return null
        val t = elapsedMs.toFloat() / PULSE_MS
        val radius = (1f - (1f - t) * (1f - t)) * maxRadiusPx
        // Swells in over the first fifth, then fades as it spreads.
        val alpha = PULSE_ALPHA * min(1f, t * 5f) * (1f - t)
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

    val SHIMMER_COLOR = Color(0xFFF2F4F8) // launcher ink-bright
    val PULSE_COLOR = Color(0xFF5AC7E0) // launcher cyan
}

/**
 * Paints the board's passing light onto this element's own pixels. [originPx] is the element's top
 * left in board coordinates.
 */
internal fun Modifier.boardLight(originPx: () -> Offset): Modifier = this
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
        if (BoardLight.isLit(now)) drawBoardLight(now, originPx())
    }

private fun DrawScope.drawBoardLight(now: Long, origin: Offset) {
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
                        0.5f to BoardLight.SHIMMER_COLOR.copy(alpha = alpha),
                        1f to Color.Transparent,
                        start = start,
                        end = end,
                        tileMode = TileMode.Clamp,
                    ),
                    blendMode = BlendMode.SrcAtop,
                )
            }
    }
    if (light.pulseStartedAt != BoardLight.NONE) {
        val maxRadius = light.pulseMaxRadius()
        light.pulseRing(now - light.pulseStartedAt, maxRadius)?.let { (radius, alpha) ->
            val ring = BoardLight.PULSE_RING_DP * light.density
            val outer = radius + ring
            if (outer <= 0f || alpha <= 0f) return@let
            val inner = max(0f, radius - ring) / outer
            drawRect(
                brush = Brush.radialGradient(
                    0f to Color.Transparent,
                    inner to Color.Transparent,
                    (radius / outer).coerceIn(inner, 1f) to BoardLight.PULSE_COLOR.copy(alpha = alpha),
                    1f to Color.Transparent,
                    center = light.pulseOrigin() - origin,
                    radius = outer,
                    tileMode = TileMode.Clamp,
                ),
                blendMode = BlendMode.SrcAtop,
            )
        }
    }
}
