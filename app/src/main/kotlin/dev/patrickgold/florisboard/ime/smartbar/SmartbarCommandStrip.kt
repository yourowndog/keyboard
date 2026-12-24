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

package dev.patrickgold.florisboard.ime.smartbar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.agentAttentionController
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.ime.keyboard.KeyboardProfile
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickAction
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickActionButton
import dev.patrickgold.florisboard.ime.text.keyboard.DeleteSwipeReadout
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullBarContent
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullSmartbar
import dev.patrickgold.florisboard.ime.text.keyboard.hull.rememberIsHull
import dev.patrickgold.florisboard.ime.theme.FlorisImeUi
import dev.patrickgold.florisboard.keyboardManager
import org.florisboard.lib.compose.stringRes
import org.florisboard.lib.snygg.ui.SnyggBox
import dev.patrickgold.jetpref.datastore.model.observeAsState

/**
 * The commands on the LCARS command strip, in reading order, with the share of the bar's width
 * each takes. Widths follow the design reference: MENU 14%, EMOJI and MODE 15%, VOICE 14%.
 *
 * MODE sits where the reference has LANG. It switches between the Text and Coding profiles and is
 * labelled with the active one, as in the approved mockup; holding it still switches language.
 */
internal enum class SmartbarCommand(val data: TextKeyData, val labelRes: Int, val widthWeight: Float) {
    MENU(TextKeyData.TOGGLE_ACTIONS_OVERFLOW, R.string.smartbar__command__menu, 0.14f),
    EMOJI(TextKeyData.IME_UI_MODE_MEDIA, R.string.smartbar__command__emoji, 0.15f),
    MODE(TextKeyData.TOGGLE_KEYBOARD_PROFILE, R.string.smartbar__command__code, 0.15f),
    CLIP(TextKeyData.IME_UI_MODE_CLIPBOARD, R.string.smartbar__command__clip, 0.12f),
    VOICE(TextKeyData.VOICE_INPUT, R.string.smartbar__command__voice, 0.14f);

    val code: Int get() = data.code
    val action: QuickAction = QuickAction.InsertKey(data)
}

/**
 * The selection strip: while text is selected, the strip's middle offers these instead of suggestions,
 * so the edits that would otherwise need Ctrl or the system's floating toolbar sit under the thumb.
 */
internal enum class SelectionCommand(val data: TextKeyData, val labelRes: Int) {
    COPY(TextKeyData.CLIPBOARD_COPY, R.string.smartbar__command__copy),
    CUT(TextKeyData.CLIPBOARD_CUT, R.string.smartbar__command__cut),
    PASTE(TextKeyData.CLIPBOARD_PASTE, R.string.smartbar__command__paste),
    ALL(TextKeyData.CLIPBOARD_SELECT_ALL, R.string.smartbar__command__all);

    val action: QuickAction = QuickAction.InsertKey(data)
}

/**
 * Whether the strip shows [SelectionCommand]s. Not while a delete swipe is growing its selection: that
 * selection is about to be deleted, and flashing COPY and CUT under the finger would only distract.
 */
internal fun showsSelectionCommands(isSelectionMode: Boolean, deleteSwipeLevel: Int): Boolean =
    isSelectionMode && deleteSwipeLevel == 0

/** What holding EMOJI does: opens the clipboard, so clipboard history is reachable while typing too. */
private val CLIPBOARD_ACTION = QuickAction.InsertKey(TextKeyData.IME_UI_MODE_CLIPBOARD)

/** What holding MODE does: the language switch that LANG used to perform on tap. */
private val LANGUAGE_SWITCH_ACTION = QuickAction.InsertKey(TextKeyData.LANGUAGE_SWITCH)

/** Opens or closes the question of the agent that is waiting. */
private val AGENT_ACTION = QuickAction.InsertKey(TextKeyData.TOGGLE_AGENT_PANEL)

private const val RULE_WEIGHT = 0.028f
private const val CAP_WEIGHT = 0.075f

/**
 * Weights are shares of the whole bar, so the free middle takes exactly what the commands leave.
 * Giving it weight 1 instead made Row normalise over ~1.7 and shrank every command to about 8% of
 * the bar, which wrapped MENU, EMOJI and VOICE onto two lines.
 * CLIP is part of the sum: it shows while the strip is idle and gives its room to the candidates
 * while typing, like MODE.
 */
private val IDLE_GAP_WEIGHT = 1f - (
    SmartbarCommand.entries.sumOf { it.widthWeight.toDouble() }.toFloat() + 2 * RULE_WEIGHT + CAP_WEIGHT
)
private val TYPING_CANDIDATES_WEIGHT =
    1f - SmartbarCommand.MENU.widthWeight - SmartbarCommand.VOICE.widthWeight - 2 * RULE_WEIGHT

/**
 * While the user types, EMOJI keeps its idle place and only MODE gives its room to the candidates.
 * Hiding EMOJI took the emoji panel out of reach whenever a word or a prediction was showing, which
 * is almost always once a field has text, and a tap aimed at it committed a suggestion instead.
 */
private val TYPING_ROW_CANDIDATES_WEIGHT = TYPING_CANDIDATES_WEIGHT - SmartbarCommand.EMOJI.widthWeight

/**
 * The fixed MENU | EMOJI | MODE ... VOICE strip from the LCARS Jefferies reference. While the user
 * types (candidates or inline autofill present), [candidates] take MODE's place and the free middle,
 * and MENU, EMOJI and VOICE stay where they were. Voice mode is handled by the caller,
 * which shows the existing WhisperBar unchanged.
 *
 * [hasOwnContent] says that [candidates] is more than words (autofill chips, a copied picture). The
 * hull board draws its own bar ([HullSmartbar]) and only shows [candidates] then.
 *
 * Buttons are ordinary quick actions, so haptics, enabled state and VOICE's long press for voice
 * history behave exactly as on the square action buttons.
 */
@Composable
internal fun RowScope.SmartbarCommandStrip(
    isTyping: Boolean,
    hasOwnContent: Boolean = false,
    candidates: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val keyboardManager by context.keyboardManager()
    val evaluator by keyboardManager.activeSmartbarEvaluator.collectAsState()
    val prefs by FlorisPreferenceStore
    val activeProfileId by prefs.keyboard.activeProfileId.observeAsState()
    val activeProfile = KeyboardProfile.fromId(activeProfileId)
    val keyboardState by keyboardManager.activeState.collectAsState()

    val agentAttentionController by context.agentAttentionController()
    val attentionState by agentAttentionController.state.collectAsState()
    val question = attentionState.question
    val isPanelVisible = attentionState.isPanelVisible

    /** The waiting agent's question, or just AGENT where there is no room. Holding it opens MENU. */
    @Composable
    fun Agent(label: String, weight: Float) {
        Box(modifier = Modifier.weight(weight).fillMaxHeight()) {
            QuickActionButton(
                action = AGENT_ACTION,
                evaluator = evaluator,
                modifier = Modifier.fillMaxSize(),
                square = false,
                label = label,
                active = true,
                onLongPress = {
                    SmartbarCommand.MENU.action.let { it.onPointerDown(context); it.onPointerUp(context) }
                },
            )
        }
    }

    @Composable
    fun Command(command: SmartbarCommand) {
        val labelRes = when {
            command != SmartbarCommand.MODE -> command.labelRes
            activeProfile == KeyboardProfile.TEXT -> R.string.smartbar__command__text
            else -> R.string.smartbar__command__code
        }
        // The weight goes on a plain Box: QuickActionButton wraps its SnyggBox in a tooltip
        // container, so a RowScope weight passed through would not reach the Row.
        Box(
            modifier = Modifier
                .weight(command.widthWeight)
                .fillMaxHeight(),
        ) {
            QuickActionButton(
                action = command.action,
                evaluator = evaluator,
                modifier = Modifier.fillMaxSize(),
                square = false,
                label = stringRes(labelRes).uppercase(),
                // MENU stays lit while its console panel is open.
                active = command == SmartbarCommand.MENU && keyboardState.isActionsOverflowVisible,
                onLongPress = when (command) {
                    SmartbarCommand.MODE -> {
                        { LANGUAGE_SWITCH_ACTION.let { it.onPointerDown(context); it.onPointerUp(context) } }
                    }
                    SmartbarCommand.EMOJI -> {
                        { CLIPBOARD_ACTION.let { it.onPointerDown(context); it.onPointerUp(context) } }
                    }
                    else -> null
                },
            )
        }
    }

    @Composable
    fun Rule(beside: SmartbarCommand) {
        SnyggBox(
            elementName = FlorisImeUi.SmartbarCommandRule.elementName,
            attributes = mapOf(FlorisImeUi.Attr.Code to beside.code),
            modifier = Modifier
                .weight(RULE_WEIGHT)
                .fillMaxHeight(),
        ) {}
    }

    @Composable
    fun Cap(beside: SmartbarCommand) {
        SnyggBox(
            elementName = FlorisImeUi.SmartbarCommandCap.elementName,
            attributes = mapOf(FlorisImeUi.Attr.Code to beside.code),
            modifier = Modifier
                .weight(CAP_WEIGHT)
                .fillMaxHeight(),
        ) {}
    }

    val isSelecting = showsSelectionCommands(keyboardState.isSelectionMode, DeleteSwipeReadout.level)

    @Composable
    fun SelectionCommands(weight: Float) {
        Row(modifier = Modifier.weight(weight).fillMaxHeight()) {
            for (command in SelectionCommand.entries) {
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    QuickActionButton(
                        action = command.action,
                        evaluator = evaluator,
                        modifier = Modifier.fillMaxSize(),
                        square = false,
                        label = stringRes(command.labelRes).uppercase(),
                    )
                }
            }
        }
    }

    if (rememberIsHull()) {
        val showsQuestion = question != null && !isPanelVisible && !isTyping && !isSelecting
        HullSmartbar(
            evaluator = evaluator,
            content = if (isSelecting) {
                HullBarContent.SELECTION
            } else if (showsQuestion || (isTyping && hasOwnContent)) {
                HullBarContent.OTHER
            } else {
                HullBarContent.SUGGESTIONS
            },
            isMenuOpen = keyboardState.isActionsOverflowVisible,
            isAgentWaiting = isPanelVisible || (question != null && !showsQuestion),
        ) {
            when {
                showsQuestion -> Agent(
                    label = listOf(question!!.agent, question.title).filter { it.isNotEmpty() }.joinToString(": "),
                    weight = 1f,
                )
                else -> Box(modifier = Modifier.weight(1f).fillMaxHeight()) { candidates() }
            }
        }
        return
    }

    // Typing keeps the suggestions at full width, so MENU's place is the one that says AGENT.
    if (isPanelVisible || (question != null && (isTyping || isSelecting))) {
        Agent(stringRes(R.string.smartbar__command__agent).uppercase(), SmartbarCommand.MENU.widthWeight)
    } else {
        Command(SmartbarCommand.MENU)
    }
    // The coral and cyan rules stay in both states, so the strip keeps its frame while the
    // candidates take the middle.
    Rule(beside = SmartbarCommand.MENU)
    if (isSelecting) {
        SelectionCommands(TYPING_CANDIDATES_WEIGHT)
        Rule(beside = SmartbarCommand.VOICE)
    } else if (isTyping) {
        Command(SmartbarCommand.EMOJI)
        Box(modifier = Modifier.weight(TYPING_ROW_CANDIDATES_WEIGHT).fillMaxHeight()) {
            candidates()
        }
        Rule(beside = SmartbarCommand.VOICE)
    } else if (question != null && !isPanelVisible) {
        Command(SmartbarCommand.EMOJI)
        Agent(
            label = listOf(question.agent, question.title).filter { it.isNotEmpty() }.joinToString(": "),
            weight = TYPING_ROW_CANDIDATES_WEIGHT,
        )
        Rule(beside = SmartbarCommand.VOICE)
    } else {
        Command(SmartbarCommand.EMOJI)
        Command(SmartbarCommand.MODE)
        Command(SmartbarCommand.CLIP)
        Spacer(modifier = Modifier.weight(IDLE_GAP_WEIGHT))
        Cap(beside = SmartbarCommand.VOICE)
        Rule(beside = SmartbarCommand.VOICE)
    }
    Command(SmartbarCommand.VOICE)
}
