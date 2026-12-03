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

package dev.patrickgold.florisboard.ime.keyboard

import dev.patrickgold.florisboard.ime.text.key.KeyCode

/**
 * Pure modifier-chord state mirrored from keyboard active state.
 *
 * Keeps Ctrl latch/lock, Alt latch, and Shift lock transitions testable on the JVM without
 * Android or `KeyboardManager` dependencies.
 */
data class ModifierChordState(
    val isCtrlPressed: Boolean = false,
    val isCtrlLocked: Boolean = false,
    val isAltPressed: Boolean = false,
    val isShiftLocked: Boolean = false,
) {
    /** True while Ctrl is latched or locked (drives chord dispatch and Ctrl-reveal plates). */
    val isCtrlActive: Boolean
        get() = isCtrlPressed || isCtrlLocked

    /** True while any chord modifier (Ctrl or Alt) is active. */
    val hasChordModifier: Boolean
        get() = isCtrlActive || isAltPressed
}

/**
 * Pure state-transition policy for Ctrl/Alt/Shift modifier chording.
 *
 * In particular, [afterChordedKeyUp] preserves `isCtrlPressed = true` whenever `isCtrlLocked` is
 * true, fixing the bug where releasing a chorded key unconditionally cleared `isCtrlPressed` and
 * broke Ctrl lock after the first chord.
 */
object ModifierChordPolicy {
    const val DEFAULT_DOUBLE_TAP_TIMEOUT_MS: Long = 300L

    /**
     * Handles a Ctrl key-down event using explicit timestamps for double-tap detection.
     *
     * - If Ctrl is already locked, pressing Ctrl unlocks and clears it.
     * - If this press follows [lastCtrlUpMs] within [doubleTapTimeoutMs], Ctrl locks on.
     * - Otherwise, single-tapping toggles the one-shot Ctrl latch.
     */
    fun onCtrlDown(
        state: ModifierChordState,
        nowMs: Long,
        lastCtrlUpMs: Long?,
        doubleTapTimeoutMs: Long = DEFAULT_DOUBLE_TAP_TIMEOUT_MS,
    ): ModifierChordState {
        val isDoubleTap = lastCtrlUpMs != null &&
            doubleTapTimeoutMs >= 0L &&
            nowMs >= lastCtrlUpMs &&
            (nowMs - lastCtrlUpMs) <= doubleTapTimeoutMs
        return onCtrlDown(state = state, isConsecutiveDown = isDoubleTap)
    }

    /**
     * Handles a Ctrl key-down event when double-tap detection has already been decided by the
     * caller (for example `InputEventDispatcher.isConsecutiveDown`).
     */
    fun onCtrlDown(
        state: ModifierChordState,
        isConsecutiveDown: Boolean,
    ): ModifierChordState = when {
        state.isCtrlLocked -> state.copy(isCtrlPressed = false, isCtrlLocked = false)
        isConsecutiveDown -> state.copy(isCtrlPressed = true, isCtrlLocked = true)
        else -> state.copy(isCtrlPressed = !state.isCtrlPressed, isCtrlLocked = false)
    }

    /**
     * Handles a Ctrl key-up event.
     *
     * - When Ctrl is locked, releasing the key keeps both `isCtrlLocked` and `isCtrlPressed` on.
     * - When [preserveLatch] is true and no chord was already consumed while holding Ctrl
     *   ([consumedWhileHeld] is false), releasing keeps the one-shot latch active.
     * - Otherwise (released without lock in hold-only mode, or after a chord already fired while
     *   held), clears `isCtrlPressed`.
     */
    fun onCtrlUp(
        state: ModifierChordState,
        preserveLatch: Boolean = true,
        consumedWhileHeld: Boolean = false,
    ): ModifierChordState = when {
        state.isCtrlLocked -> state.copy(isCtrlPressed = true)
        preserveLatch && !consumedWhileHeld -> state
        else -> state.copy(isCtrlPressed = false)
    }

    /** Cancels Ctrl (e.g. pointer dragged off key / gesture cancelled): clears press and lock. */
    fun onCtrlCancel(state: ModifierChordState): ModifierChordState =
        state.copy(isCtrlPressed = false, isCtrlLocked = false)

    /** Latches one-shot Alt (e.g. from the Shift dial slide). */
    fun onAltLatch(state: ModifierChordState): ModifierChordState =
        state.copy(isAltPressed = true)

    /** Cancels Alt latch without touching Ctrl or Shift lock. */
    fun onAltCancel(state: ModifierChordState): ModifierChordState =
        state.copy(isAltPressed = false)

    /**
     * Whether releasing [keyCode] should consume an active Ctrl modifier.
     * Ctrl's own key-up never consumes itself.
     */
    fun shouldConsumeCtrlForKey(state: ModifierChordState, keyCode: Int): Boolean =
        state.isCtrlActive && keyCode != KeyCode.CTRL && keyCode != KeyCode.CTRL_LOCK

    /**
     * Whether releasing [keyCode] should consume an active Alt latch.
     * Shift's own key-up is excluded because the dial slide that latches Alt ends on Shift;
     * Ctrl/Alt modifier keys themselves also do not consume Alt.
     */
    fun shouldConsumeAltForKey(state: ModifierChordState, keyCode: Int): Boolean =
        state.isAltPressed &&
            keyCode != KeyCode.SHIFT &&
            keyCode != KeyCode.CTRL &&
            keyCode != KeyCode.CTRL_LOCK &&
            keyCode != KeyCode.ALT &&
            keyCode != KeyCode.ALT_LOCK

    /**
     * Updates modifier state after a chorded key is released.
     *
     * Only clears `isCtrlPressed` when `!isCtrlLocked`; locked Ctrl stays active across multiple
     * consecutive chords. Alt latch is cleared when [consumeAlt] is true. Shift lock is untouched.
     */
    fun afterChordedKeyUp(
        state: ModifierChordState,
        consumeCtrl: Boolean = true,
        consumeAlt: Boolean = true,
    ): ModifierChordState = state.copy(
        isCtrlPressed = when {
            state.isCtrlLocked -> true
            consumeCtrl -> false
            else -> state.isCtrlPressed
        },
        isAltPressed = if (consumeAlt) false else state.isAltPressed,
    )

    /**
     * Key-aware wrapper around [afterChordedKeyUp] for `KeyboardManager.onInputKeyUp`, ensuring
     * modifier keys themselves (and Shift's dial-slide release) never consume latched modifiers.
     */
    fun afterKeyUp(state: ModifierChordState, keyCode: Int): ModifierChordState =
        afterChordedKeyUp(
            state = state,
            consumeCtrl = shouldConsumeCtrlForKey(state, keyCode),
            consumeAlt = shouldConsumeAltForKey(state, keyCode),
        )
}
