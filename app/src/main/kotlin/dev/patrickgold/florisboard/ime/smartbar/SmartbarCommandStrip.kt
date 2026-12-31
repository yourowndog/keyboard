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
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.agentAttentionController
import dev.patrickgold.florisboard.editorInstance
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickAction
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickActionButton
import dev.patrickgold.florisboard.ime.text.keyboard.DeleteSwipeReadout
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullBarContent
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullSmartbar
import dev.patrickgold.florisboard.keyboardManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map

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

/** Opens or closes the question of the agent that is waiting. */
private val AGENT_ACTION = QuickAction.InsertKey(TextKeyData.TOGGLE_AGENT_PANEL)

/** Opens and closes the overflow panel. */
private val MENU_ACTION = QuickAction.InsertKey(TextKeyData.TOGGLE_ACTIONS_OVERFLOW)

/**
 * Decides what the LCARS bar holds: the quick menu ([QuickMenu]) while there is nothing to suggest,
 * what can be done with selected text, a waiting agent's question, or [candidates] while the user
 * types. [HullSmartbar] draws it, over every board. Voice mode is handled by the caller.
 *
 * [hasOwnContent] says that [candidates] is more than words (autofill chips, a copied picture). Only
 * then are they shown; words the bar draws itself. [hasRecall] says that they include something Sam
 * fills in often, which an empty field should offer at once.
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

    /** The waiting agent's question. Holding it opens MENU. */
    @Composable
    fun Agent(label: String) {
        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
            QuickActionButton(
                action = AGENT_ACTION,
                evaluator = evaluator,
                modifier = Modifier.fillMaxSize(),
                square = false,
                label = label,
                active = true,
                onLongPress = {
                    MENU_ACTION.let { it.onPointerDown(context); it.onPointerUp(context) }
                },
            )
        }
    }

    val isSelecting = showsSelectionCommands(keyboardState.isSelectionMode, DeleteSwipeReadout.level)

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
            )
            else -> Box(modifier = Modifier.weight(1f).fillMaxHeight()) { candidates() }
        }
    }
}
