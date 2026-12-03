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
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.IntSize
import dev.patrickgold.florisboard.ime.ImeUiMode

/**
 * How whole panels move, in the manner of Sam's LCARS launcher: a panel is one solid block that slides
 * in over the keys from the left and stops hard, and slides back out the same way. Nothing fades, scales
 * or bounces, and the keys underneath do not move.
 */
object LcarsMotion {
    /** Fast start, no overshoot, a firm stop. */
    private val HardStop = CubicBezierEasing(0.2f, 0.9f, 0.1f, 1f)
    private const val PANEL_MS = 220

    /** Text and voice are the same board, so switching between them is not a panel move. */
    fun panelKey(mode: ImeUiMode): ImeUiMode = if (mode == ImeUiMode.VOICE) ImeUiMode.TEXT else mode

    private fun isBoard(mode: ImeUiMode) = panelKey(mode) == ImeUiMode.TEXT

    fun panelTransition(scope: AnimatedContentTransitionScope<ImeUiMode>): ContentTransform = with(scope) {
        // Panels can differ in height from the board; take the new height at once rather than animating it.
        val size = SizeTransform(clip = true) { _: IntSize, _: IntSize -> snap() }
        when {
            // Opening a panel: it slides over the board, which stays put until the panel covers it.
            isBoard(initialState) && !isBoard(targetState) -> ContentTransform(
                targetContentEnter = slideInHorizontally(tween(PANEL_MS, easing = HardStop)) { -it },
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
                targetContentEnter = slideInHorizontally(tween(PANEL_MS, easing = HardStop)) { -it },
                initialContentExit = ExitTransition.KeepUntilTransitionsFinished,
                targetContentZIndex = 1f,
                sizeTransform = size,
            )
        }
    }
}
