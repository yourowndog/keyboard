package dev.patrickgold.florisboard.ime.voice.visualizer

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.isUnspecified
import dev.patrickgold.florisboard.ime.theme.FlorisImeUi
import org.florisboard.lib.snygg.ui.rememberSnyggThemeQuery
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

private const val MODE_HANDOFF_MS = 180
private const val SCAN_BAR_COUNT = 70

private data class VisualizerMotionState(
    val themeColor: Color,
    val processingProgress: Float,
    val phase: Float,
    val scanOffset: Float,
    val ghostOffset: Float,
    val shimmer: Float,
)

@Composable
private fun rememberVisualizerMotionState(isTranscribing: Boolean): VisualizerMotionState {
    val themeQuery = rememberSnyggThemeQuery(FlorisImeUi.SmartbarCandidateWord.elementName)
    val themeColor = themeQuery.foreground().let { if (it.isUnspecified) Color.White else it }

    // A short, explicit LCARS handoff: listening resolves cleanly into the processing scan
    // without tearing down and remounting the canvas.
    val modeTransition = updateTransition(targetState = isTranscribing, label = "voiceMode")
    val processingProgress by modeTransition.animateFloat(
        transitionSpec = { tween(MODE_HANDOFF_MS, easing = FastOutSlowInEasing) },
        label = "processingProgress",
    ) { processing -> if (processing) 1f else 0f }

    val infiniteTransition = rememberInfiniteTransition(label = "visualizer")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(3000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "phase",
    )
    val scanOffset by infiniteTransition.animateFloat(
        initialValue = -0.4f,
        targetValue = 1.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(4000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "scanOffset",
    )
    val ghostOffset by infiniteTransition.animateFloat(
        initialValue = 1.4f,
        targetValue = -0.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(6000, easing = LinearOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ghostOffset",
    )
    val shimmer by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(8000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmer",
    )

    return VisualizerMotionState(
        themeColor = themeColor,
        processingProgress = processingProgress,
        phase = phase,
        scanOffset = scanOffset,
        ghostOffset = ghostOffset,
        shimmer = shimmer,
    )
}

private fun triangleWave(x: Float): Float {
    val t = (x % 1f + 1f) % 1f
    return if (t < 0.5f) 4f * t - 1f else 3f - 4f * t
}

private fun DrawScope.drawProcessingScanBars(
    themeColor: Color,
    processingProgress: Float,
    scanOffset: Float,
    ghostOffset: Float,
    shimmer: Float,
) {
    val canvasWidth = size.width
    val canvasHeight = size.height
    val maxBarHeight = canvasHeight * 0.7f
    val minBarHeight = canvasHeight * 0.15f
    val totalUnits = SCAN_BAR_COUNT * 1.4f
    val unitWidth = canvasWidth / totalUnits
    val barWidth = unitWidth * 0.9f
    val gapWidth = unitWidth * 0.5f

    for (i in 0 until SCAN_BAR_COUNT) {
        val x = (i * (barWidth + gapWidth)) + (gapWidth / 2f)
        val fraction = i.toFloat() / SCAN_BAR_COUNT

        val dist = (fraction - scanOffset).let { it * it }
        val pulse = exp((-dist * 20.0)).toFloat()

        val ghostDist = (fraction - ghostOffset).let { it * it }
        val ghostPulse = exp((-ghostDist * 15.0)).toFloat() * 0.4f

        val secondaryWave = 0.08f * sin((fraction * 4.0 * PI) + shimmer).toFloat()
        val combinedPulse = (pulse + ghostPulse + abs(secondaryWave)).coerceIn(0f, 1f)
        val height = minBarHeight + (maxBarHeight - minBarHeight) * combinedPulse
        val alpha = (0.1f + 0.8f * combinedPulse) * processingProgress

        val y = (canvasHeight - height) / 2f
        drawRoundRect(
            color = themeColor.copy(alpha = alpha),
            topLeft = Offset(x, y),
            size = Size(barWidth, height),
            cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
        )
    }
}

/**
 * Multi-lane signal display (3 lanes x 96 points, 1.35x gain, 45ms smoothing) that collapses
 * smoothly over 180ms into the 70-bar layered processing scan.
 */
object MultiLaneVoiceVisualizerRenderer : VoiceVisualizerRenderer {
    private const val LANE_COUNT = 3
    private const val POINT_COUNT = 96

    @Composable
    override fun Render(
        amplitude: Float,
        isTranscribing: Boolean,
        modifier: Modifier,
    ) {
        val motion = rememberVisualizerMotionState(isTranscribing)
        val smoothAmplitude by animateFloatAsState(
            targetValue = (amplitude * 1.35f).coerceIn(0f, 1f),
            animationSpec = tween(45),
            label = "multiLaneSmoothAmplitude",
        )
        val lanePaths = remember { Array(LANE_COUNT) { Path() } }
        val primaryStroke = remember {
            Stroke(width = 3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        }
        val secondaryStroke = remember {
            Stroke(width = 2.25f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        }

        Canvas(modifier = modifier.fillMaxSize()) {
            val canvasWidth = size.width
            val canvasHeight = size.height
            val centerY = canvasHeight / 2f

            if (motion.processingProgress > 0f) {
                drawProcessingScanBars(
                    themeColor = motion.themeColor,
                    processingProgress = motion.processingProgress,
                    scanOffset = motion.scanOffset,
                    ghostOffset = motion.ghostOffset,
                    shimmer = motion.shimmer,
                )
            }

            if (motion.processingProgress < 1f) {
                val listeningWeight = 1f - motion.processingProgress
                val maxDeflection = canvasHeight * 0.45f

                for (lane in 0 until LANE_COUNT) {
                    val laneStrength = when (lane) {
                        0 -> 1f
                        1 -> 0.72f
                        else -> 0.48f
                    }
                    val laneAlpha = when (lane) {
                        0 -> 0.92f
                        1 -> 0.42f
                        else -> 0.20f
                    } * listeningWeight
                    val lanePhase = motion.phase * (1f + lane * 0.11f) + lane * 0.73f
                    val path = lanePaths[lane]
                    path.rewind()

                    for (i in 0..POINT_COUNT) {
                        val fraction = i.toFloat() / POINT_COUNT
                        val x = fraction * canvasWidth
                        val wave = (
                            0.7f * triangleWave(fraction * (5f + lane) + lanePhase) +
                                0.3f * triangleWave(fraction * (11f + lane * 1.7f) + lanePhase * 1.3f) +
                                0.15f * triangleWave(fraction * (23f + lane * 2.1f) + lanePhase * 0.7f)
                            )
                        val y = centerY - smoothAmplitude * laneStrength * maxDeflection *
                            listeningWeight * wave
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }

                    drawPath(
                        path = path,
                        color = motion.themeColor.copy(alpha = laneAlpha),
                        style = if (lane == 0) primaryStroke else secondaryStroke,
                    )
                }

                drawRect(
                    color = motion.themeColor.copy(alpha = 0.15f * listeningWeight),
                    topLeft = Offset(0f, centerY - 1f),
                    size = Size(canvasWidth, 2f),
                )
            }
        }
    }
}

/**
 * Classic 200-point jagged heartbeat standing wave with smooth 180ms transition into the
 * 70-bar layered processing scan.
 */
object ClassicWaveVoiceVisualizerRenderer : VoiceVisualizerRenderer {
    private const val POINT_COUNT = 200

    @Composable
    override fun Render(
        amplitude: Float,
        isTranscribing: Boolean,
        modifier: Modifier,
    ) {
        val motion = rememberVisualizerMotionState(isTranscribing)
        val smoothAmplitude by animateFloatAsState(
            targetValue = amplitude.coerceIn(0f, 1f),
            animationSpec = tween(80),
            label = "classicSmoothAmplitude",
        )
        val wavePath = remember { Path() }
        val waveStroke = remember {
            Stroke(width = 4.0f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        }

        Canvas(modifier = modifier.fillMaxSize()) {
            val canvasWidth = size.width
            val canvasHeight = size.height
            val centerY = canvasHeight / 2f

            if (motion.processingProgress > 0f) {
                drawProcessingScanBars(
                    themeColor = motion.themeColor,
                    processingProgress = motion.processingProgress,
                    scanOffset = motion.scanOffset,
                    ghostOffset = motion.ghostOffset,
                    shimmer = motion.shimmer,
                )
            }

            if (motion.processingProgress < 1f) {
                val listeningWeight = 1f - motion.processingProgress
                val maxDeflection = canvasHeight * 0.45f
                wavePath.rewind()

                for (i in 0..POINT_COUNT) {
                    val fraction = i.toFloat() / POINT_COUNT
                    val x = fraction * canvasWidth
                    val wave = (
                        0.7f * triangleWave(fraction * 5.0f + motion.phase) +
                            0.3f * triangleWave(fraction * 11.0f + motion.phase * 1.3f) +
                            0.15f * triangleWave(fraction * 23.0f + motion.phase * 0.7f)
                        )
                    val y = centerY - smoothAmplitude * maxDeflection * listeningWeight * wave
                    if (i == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
                }

                drawPath(
                    path = wavePath,
                    color = motion.themeColor.copy(alpha = 0.9f * listeningWeight),
                    style = waveStroke,
                )

                drawRect(
                    color = motion.themeColor.copy(alpha = 0.15f * listeningWeight),
                    topLeft = Offset(0f, centerY - 1f),
                    size = Size(canvasWidth, 2f),
                )
            }
        }
    }
}

/**
 * Segmented LCARS level meter during capture transitioning cleanly over 180ms into an
 * LCARS horizontal scanning beam during processing.
 */
object LcarsBarsVoiceVisualizerRenderer : VoiceVisualizerRenderer {
    private const val COLUMN_COUNT = 28
    private const val SEGMENTS_PER_HALF = 4

    @Composable
    override fun Render(
        amplitude: Float,
        isTranscribing: Boolean,
        modifier: Modifier,
    ) {
        val motion = rememberVisualizerMotionState(isTranscribing)
        val smoothAmplitude by animateFloatAsState(
            targetValue = (amplitude * 1.35f).coerceIn(0f, 1f),
            animationSpec = tween(45),
            label = "lcarsBarsSmoothAmplitude",
        )

        Canvas(modifier = modifier.fillMaxSize()) {
            val canvasWidth = size.width
            val canvasHeight = size.height
            val centerY = canvasHeight / 2f

            if (motion.processingProgress < 1f) {
                val listeningWeight = 1f - motion.processingProgress
                val slotWidth = canvasWidth / COLUMN_COUNT
                val barWidth = (slotWidth * 0.68f).coerceAtLeast(2f)
                val barOffsetX = (slotWidth - barWidth) / 2f
                val maxHalfHeight = canvasHeight * 0.42f
                val segGap = (canvasHeight * 0.03f).coerceAtLeast(1.5f)
                val segHeight = ((maxHalfHeight - segGap * SEGMENTS_PER_HALF) / SEGMENTS_PER_HALF)
                    .coerceAtLeast(2f)
                val corner = CornerRadius(barWidth * 0.35f, barWidth * 0.35f)

                for (col in 0 until COLUMN_COUNT) {
                    val fraction = (col + 0.5f) / COLUMN_COUNT
                    // Center-weighted envelope with live harmonic modulation
                    val centerEnvelope = 1f - abs(fraction - 0.5f) * 1.25f
                    val modulation = 0.65f + 0.35f * abs(
                        sin((fraction * 5.0 * PI) + motion.phase * 1.6f).toFloat(),
                    )
                    val level = ((0.14f + smoothAmplitude * 0.92f) * centerEnvelope * modulation)
                        .coerceIn(0.08f, 1f) * listeningWeight
                    val litSegments = (level * SEGMENTS_PER_HALF).coerceIn(0f, SEGMENTS_PER_HALF.toFloat())
                    val x = col * slotWidth + barOffsetX

                    for (seg in 0 until SEGMENTS_PER_HALF) {
                        val segFill = (litSegments - seg).coerceIn(0f, 1f)
                        val alpha = if (segFill > 0.05f) {
                            (0.28f + 0.67f * segFill) * listeningWeight
                        } else {
                            0.09f * listeningWeight
                        }
                        val distance = segGap * 0.5f + seg * (segHeight + segGap)
                        val topY = centerY - distance - segHeight
                        val bottomY = centerY + distance
                        val color = motion.themeColor.copy(alpha = alpha)

                        drawRoundRect(
                            color = color,
                            topLeft = Offset(x, topY),
                            size = Size(barWidth, segHeight),
                            cornerRadius = corner,
                        )
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(x, bottomY),
                            size = Size(barWidth, segHeight),
                            cornerRadius = corner,
                        )
                    }
                }
            }

            if (motion.processingProgress > 0f) {
                val p = motion.processingProgress
                val trackHeight = (canvasHeight * 0.16f).coerceAtLeast(3f)
                val trackCorner = CornerRadius(trackHeight / 2f, trackHeight / 2f)

                // Telemetry guide rail
                drawRoundRect(
                    color = motion.themeColor.copy(alpha = 0.16f * p),
                    topLeft = Offset(0f, centerY - trackHeight / 2f),
                    size = Size(canvasWidth, trackHeight),
                    cornerRadius = trackCorner,
                )

                // Segmented LCARS scanning blocks riding along the rail
                val blockCount = 24
                val slotWidth = canvasWidth / blockCount
                val blockWidth = (slotWidth * 0.72f).coerceAtLeast(2f)
                val blockOffset = (slotWidth - blockWidth) / 2f
                val maxBlockHeight = canvasHeight * 0.52f

                for (i in 0 until blockCount) {
                    val fraction = (i + 0.5f) / blockCount
                    val primaryDist = (fraction - motion.scanOffset).let { it * it }
                    val primaryBeam = exp((-primaryDist * 26.0)).toFloat()
                    val ghostDist = (fraction - motion.ghostOffset).let { it * it }
                    val ghostBeam = exp((-ghostDist * 18.0)).toFloat() * 0.45f
                    val intensity = (primaryBeam + ghostBeam).coerceIn(0f, 1f)

                    val height = trackHeight + (maxBlockHeight - trackHeight) * intensity
                    val alpha = (0.14f + 0.82f * intensity) * p
                    val x = i * slotWidth + blockOffset
                    drawRoundRect(
                        color = motion.themeColor.copy(alpha = alpha),
                        topLeft = Offset(x, centerY - height / 2f),
                        size = Size(blockWidth, height),
                        cornerRadius = CornerRadius(blockWidth * 0.3f, blockWidth * 0.3f),
                    )
                }
            }
        }
    }
}
