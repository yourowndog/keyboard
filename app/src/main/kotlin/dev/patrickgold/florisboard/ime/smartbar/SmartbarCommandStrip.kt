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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.patrickgold.florisboard.FlorisImeService
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.agentAttentionController
import dev.patrickgold.florisboard.editorInstance
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickAction
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickActionButton
import dev.patrickgold.florisboard.ime.text.keyboard.DeleteSwipeReadout
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullBarContent
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullSmartbar
import dev.patrickgold.florisboard.ime.text.keyboard.hull.rememberIsHull
import dev.patrickgold.florisboard.ime.theme.FlorisImeUi
import dev.patrickgold.florisboard.keyboardManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import org.florisboard.lib.compose.stringRes
import org.florisboard.lib.snygg.SnyggSelector
import org.florisboard.lib.snygg.ui.SnyggBox
import org.florisboard.lib.snygg.ui.SnyggText

/**
 * The commands on the LCARS command strip that never move, in reading order, with the share of the
 * bar's width each takes. The keys of [QuickMenu] or the suggestions stand between EMOJI and VOICE.
 */
internal enum class SmartbarCommand(val data: TextKeyData, val labelRes: Int, val widthWeight: Float) {
    MENU(TextKeyData.TOGGLE_ACTIONS_OVERFLOW, R.string.smartbar__command__menu, 0.14f),
    EMOJI(TextKeyData.IME_UI_MODE_MEDIA, R.string.smartbar__command__emoji, 0.15f),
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

/** Opens or closes the question of the agent that is waiting. */
private val AGENT_ACTION = QuickAction.InsertKey(TextKeyData.TOGGLE_AGENT_PANEL)

/** All quick keys take the theme's look for CLIP: light words on black, outlined. */
private val QUICK_KEY_CODE = TextKeyData.IME_UI_MODE_CLIPBOARD.code

private const val RULE_WEIGHT = 0.028f
/**
 * Weights are shares of the whole bar, so the middle takes exactly what the commands leave. Giving it
 * weight 1 instead made Row normalise over ~1.7 and shrank every command to about 8% of the bar.
 */
private val TYPING_CANDIDATES_WEIGHT =
    1f - SmartbarCommand.MENU.widthWeight - SmartbarCommand.VOICE.widthWeight - 2 * RULE_WEIGHT

/**
 * EMOJI stays while the middle changes between the quick menu and the candidates. Hiding it took the
 * emoji panel out of reach whenever a word or a prediction was showing, and a tap aimed at it
 * committed a suggestion instead.
 */
private val MIDDLE_WEIGHT = TYPING_CANDIDATES_WEIGHT - SmartbarCommand.EMOJI.widthWeight

/**
 * The MENU | EMOJI | ... | VOICE strip from the LCARS Jefferies reference. Its middle holds the
 * quick menu ([QuickMenu]) while there is nothing to suggest, and [candidates] while the user types.
 * MENU brings the quick menu back mid-sentence; while that shows, the same key reads MORE and opens
 * the overflow panel. Voice mode is handled by the caller, which shows the existing WhisperBar.
 *
 * [hasOwnContent] says that [candidates] is more than words (autofill chips, a copied picture). The
 * hull board draws its own bar ([HullSmartbar]) and only shows [candidates] then. [hasRecall] says that
 * they include something Sam fills in often, which an empty field should offer at once.
 *
 * Buttons are ordinary quick actions, so haptics, enabled state and VOICE's long press for voice
 * history behave exactly as on the square action buttons.
 */
@Composable
internal fun RowScope.SmartbarCommandStrip(
    isTyping: Boolean,
    hasOwnContent: Boolean = false,
    hasRecall: Boolean = false,
    candidates: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val keyboardManager by context.keyboardManager()
    val evaluator by keyboardManager.activeSmartbarEvaluator.collectAsState()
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
                label = stringRes(command.labelRes).uppercase(),
                onLongPress = if (command != SmartbarCommand.EMOJI) null else {
                    { CLIPBOARD_ACTION.let { it.onPointerDown(context); it.onPointerUp(context) } }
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

    val editorInstance by context.editorInstance()
    val editorContent by editorInstance.activeContentFlow.collectAsState()
    var isQuiet by remember { mutableStateOf(false) }
    val mayBeQuiet = !isTyping && editorContent.currentWordText.isBlank()
    LaunchedEffect(mayBeQuiet) {
        isQuiet = false
        if (mayBeQuiet) {
            delay(QuickMenu.QUIET_MS)
            isQuiet = true
        }
    }
    LaunchedEffect(Unit) {
        editorInstance.activeContentFlow.map { it.text }.distinctUntilChanged().drop(1).collect { QuickMenu.request = null }
    }
    val request = QuickMenu.request
    val showsQuestion = question != null && !isPanelVisible && !isTyping && !isSelecting && request == null
    val page = QuickMenu.page(
        request,
        isIdle = !isSelecting && !showsQuestion &&
            QuickMenu.isIdle(editorContent.text.isBlank(), hasFill = hasOwnContent || hasRecall, isQuiet),
    )

    if (rememberIsHull()) {
        HullSmartbar(
            evaluator = evaluator,
            content = if (page != null) {
                if (page == QuickMenu.Page.KEYS) HullBarContent.KEYS else HullBarContent.LAYOUTS
            } else if (isSelecting) {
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
        val isPanelOpen = keyboardState.isActionsOverflowVisible
        StripKey(
            word = stringRes(
                when {
                    isPanelOpen || page == null -> R.string.smartbar__command__menu
                    page == QuickMenu.Page.KEYS -> R.string.smartbar__command__more
                    else -> R.string.smartbar__command__done
                },
            ).uppercase(),
            isOn = isPanelOpen,
            code = SmartbarCommand.MENU.code,
            modifier = Modifier.weight(SmartbarCommand.MENU.widthWeight),
        ) {
            when {
                isPanelOpen || page == QuickMenu.Page.KEYS -> SmartbarCommand.MENU.action.let {
                    it.onPointerDown(context)
                    it.onPointerUp(context)
                }
                page == null -> QuickMenu.request = QuickMenu.Request.KEYS
                else -> QuickMenu.request = null
            }
        }
    }
    // The coral and cyan rules stay in both states, so the strip keeps its frame while the
    // candidates take the middle.
    Rule(beside = SmartbarCommand.MENU)
    if (page != null) {
        Command(SmartbarCommand.EMOJI)
        val cells = if (page == QuickMenu.Page.KEYS) rememberQuickCells(hasMore = false) else rememberLayoutCells()
        Row(modifier = Modifier.weight(MIDDLE_WEIGHT).fillMaxHeight()) {
            for (cell in cells) {
                StripKey(cell.word, cell.isOn, Modifier.weight(cell.weight), cell.spoken, QUICK_KEY_CODE, cell.onTap)
            }
        }
        Rule(beside = SmartbarCommand.VOICE)
    } else if (isSelecting) {
        SelectionCommands(TYPING_CANDIDATES_WEIGHT)
        Rule(beside = SmartbarCommand.VOICE)
    } else if (isTyping) {
        Command(SmartbarCommand.EMOJI)
        Box(modifier = Modifier.weight(MIDDLE_WEIGHT).fillMaxHeight()) {
            candidates()
        }
        Rule(beside = SmartbarCommand.VOICE)
    } else {
        Command(SmartbarCommand.EMOJI)
        if (showsQuestion) {
            Agent(
                label = listOf(question!!.agent, question.title).filter { it.isNotEmpty() }.joinToString(": "),
                weight = MIDDLE_WEIGHT,
            )
        } else {
            Spacer(modifier = Modifier.weight(MIDDLE_WEIGHT))
        }
        Rule(beside = SmartbarCommand.VOICE)
    }
    Command(SmartbarCommand.VOICE)
}

/** A key of the strip that is not a plain quick action. A word too wide for it is squeezed. */
@Composable
private fun StripKey(
    word: String,
    isOn: Boolean,
    modifier: Modifier,
    spoken: String = word,
    code: Int? = null,
    onTap: () -> Unit,
) {
    val feedback = FlorisImeService.inputFeedbackController()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    SnyggBox(
        elementName = FlorisImeUi.SmartbarActionKey.elementName,
        attributes = if (code != null) mapOf(FlorisImeUi.Attr.Code to code) else emptyMap(),
        selector = if (isPressed || isOn) SnyggSelector.PRESSED else null,
        modifier = modifier.fillMaxHeight(),
        clickAndSemanticsModifier = Modifier
            .semantics {
                contentDescription = spoken
                selected = isOn
            }
            .clickable(interactionSource, indication = null, role = Role.Button) {
                feedback?.keyPress(TextKeyData.UNSPECIFIED)
                onTap()
            },
        contentAlignment = Alignment.Center,
    ) {
        SnyggText(text = word, maxLines = 1, modifier = Modifier.padding(horizontal = 2.dp).squeezeToFit())
    }
}

private fun Modifier.squeezeToFit() = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity))
    val width = minOf(placeable.width, constraints.maxWidth)
    layout(width, placeable.height) {
        placeable.placeWithLayer((width - placeable.width) / 2, 0) { scaleX = width / placeable.width.coerceAtLeast(1).toFloat() }
    }
}
