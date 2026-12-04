/*
 * Copyright (C) 2026 The OmniBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.patrickgold.florisboard.ime.theme.lcars

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.patrickgold.florisboard.ime.ImeUiMode

/**
 * How whole panels move, in the manner of Sam's LCARS launcher: a panel is one solid block that slides
 * in over the keys from the left and stops hard, and slides back out the same way. Nothing fades, scales
 * or bounces, and the keys underneath do not move.
 */
object LcarsMotion {
    /**
     * Even travel and a short, firm stop, with no overshoot. The first version front-loaded the
     * travel (90% of it in the first quarter), and with the phone's 0.5x animator scale the slide
     * was over before the eye caught it, so it read as a cut.
     */
    private val HardStop = CubicBezierEasing(0.3f, 0.1f, 0.6f, 1f)
    private const val PANEL_MS = 420

    /**
     * How long the board is kept under an opening panel beyond the slide itself. The slide waits
     * for the panel's first frames (see [panelEdge]) and this covers that wait.
     */
    private const val HOLD_MS = 300

    /** The leading edge drawn on a panel while it moves, so the slide reads as a block being driven in. */
    private val EdgeColor = Color(0xFFFF6A4D)
    private val EdgeWidth = 6.dp

    /**
     * Drives an opening panel's slide and draws a coral bar on its leading (right) edge while it
     * moves. The board itself never gets either.
     *
     * The slide is not a plain enter transition because a panel's first frame is expensive (the
     * emoji panel loads its whole grid), and Compose times a transition from the frame it starts
     * in: one long first frame and the slide is already over when the next frame draws, so on the
     * phone it read as a cut. Here the slide waits until the panel has drawn twice, then runs.
     */
    @Composable
    fun AnimatedVisibilityScope.panelEdge(mode: ImeUiMode): Modifier {
        if (isBoard(mode)) return Modifier
        val slide = remember {
            Animatable(if (transition.currentState == EnterExitState.PreEnter) -1f else 0f)
        }
        LaunchedEffect(Unit) {
            if (slide.value != 0f) {
                withFrameNanos { }
                withFrameNanos { }
                slide.animateTo(0f, tween(PANEL_MS, easing = HardStop))
            }
        }
        val leaving = transition.targetState != EnterExitState.Visible
        return Modifier
            .graphicsLayer { translationX = slide.value * size.width }
            .drawWithContent {
                drawContent()
                if (slide.value != 0f || leaving) {
                    val w = EdgeWidth.toPx()
                    drawRect(EdgeColor, topLeft = Offset(size.width - w, 0f), size = Size(w, size.height))
                }
            }
    }

    /** Holds the board under an opening panel while [panelEdge] slides the panel in. */
    private val HoldBoard = fadeIn(tween(PANEL_MS + HOLD_MS), initialAlpha = 1f)

    /** Text and voice are the same board, so switching between them is not a panel move. */
    fun panelKey(mode: ImeUiMode): ImeUiMode = if (mode == ImeUiMode.VOICE) ImeUiMode.TEXT else mode

    private fun isBoard(mode: ImeUiMode) = panelKey(mode) == ImeUiMode.TEXT

    fun panelTransition(scope: AnimatedContentTransitionScope<ImeUiMode>): ContentTransform = with(scope) {
        // Panels can differ in height from the board; take the new height at once rather than animating it.
        val size = SizeTransform(clip = true) { _: IntSize, _: IntSize -> snap() }
        when {
            // Opening a panel: it slides over the board, which stays put until the panel covers it.
            isBoard(initialState) && !isBoard(targetState) -> ContentTransform(
                targetContentEnter = HoldBoard,
                initialContentExit = ExitTransition.KeepUntilTransitionsFinished,
                targetContentZIndex = 1f,
                sizeTransform = size,
            )
            // Closing a panel: it slides back out over the board, which is already in place beneath it.
            !isBoard(initialState) && isBoard(targetState) -> ContentTransform(
                targetContentEnter = EnterTransition.None,
                initialContentExit = slideOutHorizontally(tween(PANEL_MS, easing = HardStop)) { -it },
                targetContentZIndex = -1f,
                sizeTransform = size,
            )
            // Panel to panel: the new one slides over the old.
            else -> ContentTransform(
                targetContentEnter = HoldBoard,
                initialContentExit = ExitTransition.KeepUntilTransitionsFinished,
                targetContentZIndex = 1f,
                sizeTransform = size,
            )
        }
    }
}
