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

package dev.patrickgold.florisboard.ime.agent.attention

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.patrickgold.florisboard.FlorisImeService
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.agentAttentionController
import dev.patrickgold.florisboard.ime.keyboard.FlorisImeSizing
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import dev.patrickgold.florisboard.ime.theme.FlorisImeUi
import org.florisboard.lib.compose.stringRes
import org.florisboard.lib.snygg.SnyggSelector
import org.florisboard.lib.snygg.ui.SnyggBox
import org.florisboard.lib.snygg.ui.SnyggText

/** Takes the keys' place: who is asking, the full command, and the agent's own choices as buttons. */
@Composable
fun AgentAttentionPanel() {
    val controller by LocalContext.current.agentAttentionController()
    val state by controller.state.collectAsState()

    SnyggBox(
        elementName = FlorisImeUi.SmartbarActionsOverflow.elementName,
        modifier = Modifier
            .fillMaxWidth()
            .height(FlorisImeSizing.keyboardUiHeight()),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)) {
            val sent = state.sent
            val question = state.question
            if (sent != null) {
                Text(stringRes(R.string.agent_attention__sent, "choice" to sent.label), Modifier.weight(1f))
                Row(Modifier.fillMaxWidth().height(64.dp)) {
                    PanelButton(stringRes(R.string.agent_attention__undo), "", controller::undo)
                }
            } else if (question != null) {
                Header(question, state.waitingCount)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Text(question.title)
                    Text(question.detail)
                    if (question.isDetailCut) Text(stringRes(R.string.agent_attention__cut))
                }
                Row(Modifier.fillMaxWidth().height(64.dp)) {
                    for (choice in question.choices) {
                        val detail = if (choice.isIrreversible) {
                            stringRes(R.string.agent_attention__irreversible)
                        } else {
                            choice.detail
                        }
                        PanelButton(choice.label, detail) { controller.answer(question, choice) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(question: AgentQuestion, waitingCount: Int) {
    val who = listOf(question.agent, question.project).filter { it.isNotEmpty() }.joinToString(" · ")
    val more = if (waitingCount > 1) {
        "  " + stringRes(R.string.agent_attention__more, "count" to waitingCount - 1)
    } else {
        ""
    }
    SnyggText(
        elementName = FlorisImeUi.SmartbarActionsOverflowCustomizeButton.elementName,
        text = who + more,
        modifier = Modifier.padding(start = 8.dp, top = 6.dp, bottom = 2.dp),
    )
}

@Composable
private fun Text(text: String, modifier: Modifier = Modifier) {
    // No element of its own: it takes the panel's foreground, where tile text is made for light tiles.
    SnyggText(
        text = text,
        modifier = modifier.padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
private fun RowScope.PanelButton(label: String, detail: String, onClick: () -> Unit) {
    val inputFeedbackController = FlorisImeService.inputFeedbackController()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val selector = if (isPressed) SnyggSelector.PRESSED else null
    SnyggBox(
        elementName = FlorisImeUi.SmartbarActionTile.elementName,
        selector = selector,
        modifier = Modifier.weight(1f).fillMaxHeight(),
        clickAndSemanticsModifier = Modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = {
                inputFeedbackController?.keyPress(TextKeyData.UNSPECIFIED)
                onClick()
            },
        ),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            for (line in listOf(label, detail).filter { it.isNotEmpty() }) {
                SnyggText(
                    elementName = FlorisImeUi.SmartbarActionTileText.elementName,
                    selector = selector,
                    text = line,
                )
            }
        }
    }
}
