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

package dev.patrickgold.florisboard.ime.theme.backdrop

import android.animation.ValueAnimator
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.request.ImageRequest
import coil3.request.allowHardware
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.ime.theme.lcars.BoardLight
import dev.patrickgold.jetpref.datastore.model.observeAsState
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random
import org.florisboard.lib.android.AndroidVersion

/**
 * The user's chosen backdrop, drawn behind the key field and above the theme's chassis colour.
 *
 * Draws nothing for [BackdropId.None], so a keyboard without a backdrop renders exactly as before.
 * It is purely visual: no pointer input, so it can never steal a touch from a key.
 */
@Composable
fun KeyboardBackdrop(modifier: Modifier = Modifier) {
    val prefs by FlorisPreferenceStore
    val rawId by prefs.theme.backdropId.observeAsState()
    val opacity by prefs.theme.backdropOpacity.observeAsState()
    val animate by prefs.theme.backdropAnimate.observeAsState()
    val rawHueShifts by prefs.theme.backdropHueShifts.observeAsState()
    val huePreview by BackdropHue.preview.collectAsState()
    val id = remember(rawId) { BackdropId.parse(rawId) }
    if (id == BackdropId.None || opacity <= 0) return

    val alpha = opacity.coerceIn(0, 100) / 100f
    when (id) {
        is BackdropId.Builtin -> {
            val clock = rememberBackdropClock(id.kind, animate)
            Canvas(modifier.alpha(alpha)) {
                if (id.kind == BuiltinBackdrop.TYPING_WAKE) {
                    // Read in the draw phase only: a frame redraws the canvas without recomposing.
                    drawTypingWake(clock.value, BoardLight.taps)
                } else {
                    drawBuiltin(id.kind, clock.value)
                }
            }
        }
        is BackdropId.PrivateAsset, is BackdropId.Imported -> {
            val context = LocalContext.current
            val store = remember(context) { BackdropStore(context) }
            val model = remember(id) { store.imageModel(id) } ?: return
            // A slider drag in settings wins over the saved shift until it is saved.
            val hueDegrees = huePreview?.takeIf { it.first == id.storedValue }?.second
                ?: BackdropHue.shiftFor(rawHueShifts, id)
            // Applied by the painter at draw time (Drawable.setColorFilter for animated images), so
            // changing it never re-decodes the GIF; null keeps the plain, filter-free draw path.
            val hueFilter = remember(hueDegrees) {
                if (hueDegrees == 0) null
                else ColorFilter.colorMatrix(ColorMatrix(BackdropHue.matrix(hueDegrees.toFloat())))
            }
            Box(modifier.alpha(alpha)) {
                AsyncImage(
                    model = remember(model, animate) {
                        ImageRequest.Builder(context)
                            .data(model)
                            // Matches SnyggBox: hardware bitmaps have crashed inside the IME window.
                            .allowHardware(false)
                            .apply {
                                // Animated GIF/WebP play only when asked; otherwise the first frame.
                                if (animate) {
                                    decoderFactory(
                                        if (AndroidVersion.ATLEAST_API28_P) AnimatedImageDecoder.Factory()
                                        else GifDecoder.Factory()
                                    )
                                }
                            }
                            .build()
                    },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    colorFilter = hueFilter,
                    modifier = Modifier.matchParentSize(),
                )
            }
        }
        BackdropId.None -> Unit
    }
}

private val LcarsCyan = Color(0xFF6FD3E8)
private val LcarsAmber = Color(0xFFFF9C3A)
private val LauncherCyan = Color(0xFF5AC7E0)
private val LauncherCoral = Color(0xFFFF6A4D)

/** Frames per second the animated backdrops run at: slow motion needs few frames. */
private const val BACKDROP_FPS = 20
/** A Typing wake ripple, from press to gone. */
private const val WAKE_MS = 600L

/**
 * The clock an animated builtin draws from, in ms. Advances at [BACKDROP_FPS] while the keyboard is
 * shown; Typing wake only runs while a ripple is on screen. Static kinds, or [animate] off, stay at 0.
 */
@Composable
private fun rememberBackdropClock(kind: BuiltinBackdrop, animate: Boolean): State<Long> {
    val clock = remember { mutableLongStateOf(0L) }
    val tapSerial = if (kind == BuiltinBackdrop.TYPING_WAKE) BoardLight.tapSerial else 0
    LaunchedEffect(kind, animate, tapSerial) {
        if (!animate || !ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        when {
            kind.isAnimated -> while (true) {
                if (!BoardLight.isWindowShown) {
                    delay(500)
                    continue
                }
                withFrameMillis { clock.longValue = SystemClock.uptimeMillis() }
                delay(1000L / BACKDROP_FPS)
            }
            kind == BuiltinBackdrop.TYPING_WAKE -> {
                // Restarted by every press; runs until the newest ripple has faded.
                val until = (BoardLight.taps.lastOrNull()?.at ?: 0L) + WAKE_MS
                while (SystemClock.uptimeMillis() <= until + 32) {
                    withFrameMillis { clock.longValue = SystemClock.uptimeMillis() }
                }
            }
        }
    }
    return clock
}

/**
 * Draws a builtin backdrop at [timeMs]. Static kinds ignore the time; the settings gallery passes a
 * fixed moment so its thumbnails show the animated kinds mid-motion.
 */
internal fun DrawScope.drawBuiltin(kind: BuiltinBackdrop, timeMs: Long = THUMBNAIL_MS) = when (kind) {
    BuiltinBackdrop.GRID -> drawGrid()
    BuiltinBackdrop.STARFIELD -> drawStarfield()
    BuiltinBackdrop.SCANLINES -> drawScanlines()
    BuiltinBackdrop.SENSOR_SWEEP -> drawSensorSweep(timeMs)
    BuiltinBackdrop.DATA_COLUMNS -> drawDataColumns(timeMs)
    BuiltinBackdrop.DRIFTING_STARS -> drawDriftingStars(timeMs)
    BuiltinBackdrop.TYPING_WAKE -> drawTypingWake(
        timeMs,
        listOf(
            BoardLight.Tap(size.width * 0.3f, size.height * 0.4f, timeMs - 150),
            BoardLight.Tap(size.width * 0.7f, size.height * 0.6f, timeMs - 350),
        ),
    )
}

private const val THUMBNAIL_MS = 4_200L

// ---- Sensor sweep ----

private const val SWEEP_PERIOD_MS = 12_000L
private const val SWEEP_TRAIL_STEPS = 18
private const val SWEEP_TRAIL_RAD = 0.5f
private const val BLIPS_PER_TURN = 7
private const val BLIP_LIFE_MS = 2_500L

private fun DrawScope.drawSensorSweep(timeMs: Long) {
    drawGrid(LauncherCyan.copy(alpha = 0.07f), LauncherCyan.copy(alpha = 0.16f))
    val origin = Offset(size.width / 2f, size.height * 0.9f)
    val reach = hypot(max(origin.x, size.width - origin.x), max(origin.y, size.height - origin.y))
    val turn = timeMs / SWEEP_PERIOD_MS
    val phase = (timeMs % SWEEP_PERIOD_MS).toFloat() / SWEEP_PERIOD_MS
    val arm = phase * 2f * PI.toFloat() - PI.toFloat() / 2f
    val stroke = 1.5f.dp.toPx()
    // The arm and its fading trail.
    for (i in 0 until SWEEP_TRAIL_STEPS) {
        val a = arm - i * (SWEEP_TRAIL_RAD / SWEEP_TRAIL_STEPS)
        val fade = 1f - i.toFloat() / SWEEP_TRAIL_STEPS
        drawLine(
            LauncherCyan.copy(alpha = 0.30f * fade * fade),
            origin,
            Offset(origin.x + cos(a) * reach, origin.y + sin(a) * reach),
            stroke,
        )
    }
    // Returns: fixed per turn, shown once the arm has passed them, fading out.
    for (t in (turn - 1)..turn) {
        val random = Random(t.toInt() * 7919 + 17)
        repeat(BLIPS_PER_TURN) {
            val blipPhase = random.nextFloat()
            val distance = (0.15f + random.nextFloat() * 0.8f) * reach
            val passedAt = t * SWEEP_PERIOD_MS + (blipPhase * SWEEP_PERIOD_MS).toLong()
            val age = timeMs - passedAt
            if (age < 0 || age > BLIP_LIFE_MS) return@repeat
            val a = blipPhase * 2f * PI.toFloat() - PI.toFloat() / 2f
            val p = Offset(origin.x + cos(a) * distance, origin.y + sin(a) * distance)
            if (p.x !in 0f..size.width || p.y !in 0f..size.height) return@repeat
            val half = 2.5f.dp.toPx()
            drawRect(
                LauncherCoral.copy(alpha = 0.8f * (1f - age.toFloat() / BLIP_LIFE_MS)),
                topLeft = Offset(p.x - half, p.y - half),
                size = Size(half * 2, half * 2),
            )
        }
    }
}

// ---- Data columns ----

private val readoutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }

private fun DrawScope.drawDataColumns(timeMs: Long) {
    val pitchX = 46.dp.toPx()
    val pitchY = 15.dp.toPx()
    readoutPaint.textSize = 10.dp.toPx()
    val columns = (size.width / pitchX).toInt() + 1
    val rows = (size.height / pitchY).toInt() + 2
    val canvas = drawContext.canvas.nativeCanvas
    for (c in 0 until columns) {
        val seed = Random(c * 104729 + 3)
        // Each column climbs at its own slow speed, 4 to 10 dp a second.
        val speed = (4f + seed.nextFloat() * 6f).dp.toPx() / 1000f
        val climb = (timeMs * speed) % pitchY
        val firstRow = ((timeMs * speed) / pitchY).toLong()
        // Now and then a column lights coral for about a second.
        val hot = ((timeMs / 1000L + c * 13L) % 29L) == 0L
        readoutPaint.color = (if (hot) LauncherCoral.copy(alpha = 0.7f) else LauncherCyan.copy(alpha = 0.22f)).toArgb()
        val x = c * pitchX + 3.dp.toPx()
        for (r in 0 until rows) {
            // Row (firstRow + r) sits at its index times the pitch, minus the distance climbed.
            val y = (r + 1) * pitchY - climb
            val n = Random((firstRow + r) * 31 + c).nextInt(10_000)
            canvas.drawText(n.toString().padStart(4, '0'), x, y, readoutPaint)
        }
    }
}

// ---- Drifting starfield ----

private fun DrawScope.drawDriftingStars(timeMs: Long) {
    drawStarLayer(timeMs, seed = 1701, perArea = 14_000f, speedDpPerS = 3f, maxRadiusDp = 1.1f, alpha = 0.45f)
    drawStarLayer(timeMs, seed = 74656, perArea = 40_000f, speedDpPerS = 9f, maxRadiusDp = 1.8f, alpha = 0.85f)
}

private fun DrawScope.drawStarLayer(
    timeMs: Long,
    seed: Int,
    perArea: Float,
    speedDpPerS: Float,
    maxRadiusDp: Float,
    alpha: Float,
) {
    val random = Random(seed)
    val count = (size.width * size.height / perArea).toInt().coerceIn(12, 300)
    val shift = timeMs / 1000f * speedDpPerS.dp.toPx()
    repeat(count) {
        val bright = random.nextFloat()
        val x = ((random.nextFloat() * size.width + shift) % size.width)
        val y = random.nextFloat() * size.height
        val color = if (bright > 0.97f) LauncherCoral else Color.White
        drawCircle(
            color = color.copy(alpha = alpha * (0.35f + 0.65f * bright)),
            radius = (0.5f + bright * maxRadiusDp).dp.toPx(),
            center = Offset(x, y),
        )
    }
}

// ---- Typing wake ----

private fun DrawScope.drawTypingWake(timeMs: Long, taps: List<BoardLight.Tap>) {
    val band = 12.dp.toPx()
    val reach = 90.dp.toPx()
    for (tap in taps) {
        val age = timeMs - tap.at
        if (age < 0 || age > WAKE_MS) continue
        val t = age.toFloat() / WAKE_MS
        val radius = (1f - (1f - t) * (1f - t)) * reach
        val outer = radius + band
        val inner = max(0f, radius - band) / outer
        drawCircle(
            brush = Brush.radialGradient(
                0f to Color.Transparent,
                inner to Color.Transparent,
                (radius / outer).coerceIn(inner, 1f) to LauncherCyan.copy(alpha = 0.55f * (1f - t)),
                1f to Color.Transparent,
                center = Offset(tap.x, tap.y),
                radius = outer,
            ),
            radius = outer,
            center = Offset(tap.x, tap.y),
        )
    }
}

private fun DrawScope.drawGrid(
    minor: Color = LcarsCyan.copy(alpha = 0.10f),
    major: Color = LcarsCyan.copy(alpha = 0.22f),
) {
    val pitch = 18.dp.toPx()
    val stroke = 1.dp.toPx()
    var i = 0
    var x = 0f
    while (x <= size.width) {
        drawLine(if (i % 5 == 0) major else minor, Offset(x, 0f), Offset(x, size.height), stroke)
        x += pitch; i++
    }
    i = 0
    var y = size.height
    while (y >= 0f) {
        drawLine(if (i % 5 == 0) major else minor, Offset(0f, y), Offset(size.width, y), stroke)
        y -= pitch; i++
    }
}

private fun DrawScope.drawStarfield() {
    // Fixed seed: the same stars every frame and every launch.
    val random = Random(1701)
    val count = (size.width * size.height / 9000f).toInt().coerceIn(40, 400)
    repeat(count) {
        val bright = random.nextFloat()
        val color = if (bright > 0.97f) LcarsAmber else Color.White
        drawCircle(
            color = color.copy(alpha = 0.25f + bright * 0.55f),
            radius = (0.6f + bright * 1.2f).dp.toPx(),
            center = Offset(random.nextFloat() * size.width, random.nextFloat() * size.height),
        )
    }
}

private fun DrawScope.drawScanlines() {
    val pitch = 3.dp.toPx()
    val stroke = 1.dp.toPx()
    var y = 0f
    while (y <= size.height) {
        val fade = y / size.height
        drawLine(LcarsCyan.copy(alpha = 0.04f + 0.14f * fade), Offset(0f, y), Offset(size.width, y), stroke)
        y += pitch
    }
}
