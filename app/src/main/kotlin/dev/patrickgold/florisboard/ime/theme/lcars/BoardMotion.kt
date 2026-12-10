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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.min

/**
 * The board's own motion, from the Jefferies mockup, done the LCARS way: blocks switch between flat
 * colours in a sweep, nothing fades, grows or bounces (docs/theming/lcars-jefferies.md, Motion).
 *
 * - [Sweep.OPEN]: when the keyboard window opens, every key lights in a sweep from the top left to
 *   the bottom right, row by row, in about half a second.
 * - [Sweep.PROFILE]: on the Text/Code switch the hint plates change over left to right like a
 *   departure board: each plate is blank, flashes lit, then shows its new symbol.
 * - [grilleLit]: the delete grille fills one cell per auto-repeat and drains when the key is let go.
 * - [rhythm]: the spacebar dot run lights with typing speed and empties when typing stops.
 *
 * The state is global because the keyboard is rebuilt on a profile switch: keys composed after a
 * sweep starts still join it at the right moment, since timing is taken from [SweepRun.startedAt].
 */
internal object BoardMotion {
    enum class Sweep { OPEN, PROFILE }

    /** What a block shows at one moment of a sweep. */
    enum class Phase {
        /** Not reached yet: the key is dark ([Sweep.OPEN]) or its plate is blank ([Sweep.PROFILE]). */
        DARK,
        /** The sweep is passing over it: drawn with the theme's lit (pressed) colours. */
        LIT,
        /** Done: drawn normally. */
        SETTLED,
    }

    data class SweepRun(val kind: Sweep, val id: Int, val startedAt: Long)

    /** Set from the motion preference; off, nothing here moves. */
    var enabled = true

    var sweep by mutableStateOf<SweepRun?>(null)
        private set
    private var nextId = 0

    fun startSweep(kind: Sweep, now: Long = SystemClock.uptimeMillis()) {
        if (!enabled || !systemAnimationsOn()) return
        sweep = SweepRun(kind, nextId++, now)
    }

    /**
     * When the sweep reaches a key at ([xDp], [yDp]) from the board's top left, in ms after it started.
     * OPEN runs down the rows and across each; PROFILE runs across, with a small step per row so the
     * plates of one column do not change in unison.
     */
    fun reachMs(kind: Sweep, xDp: Float, yDp: Float): Long = when (kind) {
        Sweep.OPEN -> (yDp * OPEN_MS_PER_DP_Y + xDp * OPEN_MS_PER_DP_X).toLong()
        Sweep.PROFILE -> (xDp * PROFILE_MS_PER_DP_X + yDp * PROFILE_MS_PER_DP_Y).toLong()
    }

    /** What a key reached at [reachMs] shows [elapsedMs] into its sweep. Pure, for tests. */
    fun phaseAt(reachMs: Long, elapsedMs: Long): Phase = when {
        elapsedMs < reachMs -> Phase.DARK
        elapsedMs < reachMs + LIT_MS -> Phase.LIT
        else -> Phase.SETTLED
    }

    /** A sweep older than this has finished everywhere, so late-composed keys skip it. */
    const val SWEEP_MAX_MS = 900L
    const val LIT_MS = 70L

    // OPEN: a 300 dp tall board in about 330 ms, a 400 dp wide row in about 100 ms.
    private const val OPEN_MS_PER_DP_Y = 1.1f
    private const val OPEN_MS_PER_DP_X = 0.25f

    // PROFILE: a 400 dp row in about 220 ms.
    private const val PROFILE_MS_PER_DP_X = 0.55f
    private const val PROFILE_MS_PER_DP_Y = 0.15f

    // ---- Delete grille ----

    const val GRILLE_CELLS = 16

    /** Grille cells lit by the delete auto-repeat now in progress. */
    var grilleLit by mutableIntStateOf(0)
        private set

    /** Bumped on each repeat, so the grille's drain restarts whenever delete is still repeating. */
    var grilleBump by mutableIntStateOf(0)
        private set

    fun onDeleteRepeat() {
        if (!enabled || !systemAnimationsOn()) return
        grilleLit = min(GRILLE_CELLS, grilleLit + 1)
        grilleBump++
    }

    fun drainGrilleStep() {
        grilleLit = max(0, grilleLit - 1)
    }

    /** The repeat stopped this long ago when the grille starts to drain. */
    const val GRILLE_HOLD_MS = 160L
    const val GRILLE_DRAIN_STEP_MS = 45L

    // ---- Typing rhythm on the spacebar dot run ----

    /** Lit dots of the run, 0 to 8; fractional so slow typing fills it gradually. */
    var rhythm by mutableFloatStateOf(0f)
        private set
    var rhythmBump by mutableIntStateOf(0)
        private set
    private var lastTypedAt = 0L

    fun onCharacterTyped(now: Long = SystemClock.uptimeMillis()) {
        if (!enabled || !systemAnimationsOn()) return
        rhythm = nextRhythm(rhythm, now - lastTypedAt)
        lastTypedAt = now
        rhythmBump++
    }

    fun decayRhythmStep() {
        rhythm = max(0f, rhythm - RHYTHM_DECAY)
    }

    /** One keystroke [sinceLastMs] after the previous one: quick bursts climb faster. Pure, for tests. */
    fun nextRhythm(level: Float, sinceLastMs: Long): Float {
        val step = when {
            sinceLastMs < 180 -> 1.6f
            sinceLastMs < 400 -> 1.1f
            else -> 0.8f
        }
        return min(RHYTHM_MAX, level + step)
    }

    const val RHYTHM_MAX = 8f
    const val RHYTHM_DECAY = 0.5f
    const val RHYTHM_DECAY_STEP_MS = 260L

    /** Honour the system's "Remove animations" setting. */
    private fun systemAnimationsOn(): Boolean = ValueAnimator.areAnimatorsEnabled()
}

/**
 * Where the current [BoardMotion.Sweep] of [kind] stands for a key at ([xDp], [yDp]). The first
 * value is computed during composition so a key composed mid-sweep never shows a wrong frame.
 */
@Composable
internal fun rememberSweepPhase(kind: BoardMotion.Sweep, xDp: Float, yDp: Float): BoardMotion.Phase {
    val run = BoardMotion.sweep?.takeIf { it.kind == kind }
    val reach = BoardMotion.reachMs(kind, xDp, yDp)
    fun now(): BoardMotion.Phase {
        if (run == null) return BoardMotion.Phase.SETTLED
        val elapsed = SystemClock.uptimeMillis() - run.startedAt
        if (elapsed > BoardMotion.SWEEP_MAX_MS) return BoardMotion.Phase.SETTLED
        return BoardMotion.phaseAt(reach, elapsed)
    }
    var phase by remember(run?.id) { mutableStateOf(now()) }
    LaunchedEffect(run?.id, reach) {
        while (phase != BoardMotion.Phase.SETTLED) {
            val elapsed = SystemClock.uptimeMillis() - (run?.startedAt ?: 0L)
            val next = if (phase == BoardMotion.Phase.DARK) reach else reach + BoardMotion.LIT_MS
            delay(max(0L, next - elapsed))
            phase = now()
        }
    }
    return phase
}
