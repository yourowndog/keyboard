/*
 * Copyright (C) 2022-2025 The FlorisBoard Contributors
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

package dev.patrickgold.florisboard.ime.smartbar.quickaction

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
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
import dev.patrickgold.florisboard.ime.ImeUiMode
import dev.patrickgold.florisboard.ime.keyboard.ComputingEvaluator
import dev.patrickgold.florisboard.ime.keyboard.FlorisImeSizing
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import dev.patrickgold.florisboard.ime.text.keyboard.rememberHotspotLit
import dev.patrickgold.florisboard.ime.theme.FlorisImeUi
import dev.patrickgold.florisboard.keyboardManager
import org.florisboard.lib.compose.stringRes
import org.florisboard.lib.snygg.SnyggSelector
import org.florisboard.lib.snygg.ui.SnyggBox
import org.florisboard.lib.snygg.ui.SnyggIcon
import org.florisboard.lib.snygg.ui.SnyggText

internal sealed interface MenuConsoleEntry {
    data class Key(val data: TextKeyData) : MenuConsoleEntry
    data object VoiceInbox : MenuConsoleEntry
}

/**
 * What MENU on the command strip opens: an LCARS console in three labelled bands instead of
 * FlorisBoard's unordered action grid.
 *
 * - EDIT: the editing commands worth having at the thumb.
 * - CONSOLE: quick changes to how the keyboard behaves, without leaving the app being typed in.
 * - SYSTEM: clipboard history, voice inbox, language, full settings, and the phone's hotspot and
 *   Developer options.
 *
 * The bands are fixed so the same command is always in the same place. Each tile matches the
 * rest of the strip's haptics, enabled state and Snygg theming.
 */
internal object MenuConsoleBands {
    val edit = listOf(
        TextKeyData.CLIPBOARD_SELECT_ALL,
        TextKeyData.CLIPBOARD_COPY,
        TextKeyData.CLIPBOARD_CUT,
        TextKeyData.CLIPBOARD_PASTE,
        TextKeyData.UNDO,
        TextKeyData.REDO,
    )
    val console = listOf(
        TextKeyData.TOGGLE_KEYBOARD_PROFILE,
        TextKeyData.TOGGLE_COMPACT_LAYOUT,
        TextKeyData.TOGGLE_AUTOCORRECT,
        TextKeyData.TOGGLE_INCOGNITO_MODE,
        TextKeyData.ESCAPE,
        TextKeyData.IME_HIDE_UI,
    )
    val system = listOf(
        TextKeyData.IME_UI_MODE_CLIPBOARD,
        TextKeyData.LANGUAGE_SWITCH,
        TextKeyData.SETTINGS,
        TextKeyData.TOGGLE_HOTSPOT,
        TextKeyData.DEV_SETTINGS,
    )
    val systemEntries: List<MenuConsoleEntry> = listOf(
        MenuConsoleEntry.Key(TextKeyData.IME_UI_MODE_CLIPBOARD),
        MenuConsoleEntry.VoiceInbox,
        MenuConsoleEntry.Key(TextKeyData.LANGUAGE_SWITCH),
        MenuConsoleEntry.Key(TextKeyData.SETTINGS),
        MenuConsoleEntry.Key(TextKeyData.TOGGLE_HOTSPOT),
        MenuConsoleEntry.Key(TextKeyData.DEV_SETTINGS),
    )
}

private const val TilesPerRow = 3

@Composable
fun QuickActionsOverflowPanel() {
    val context = LocalContext.current
    val keyboardManager by context.keyboardManager()
    val evaluator by keyboardManager.activeSmartbarEvaluator.collectAsState()

    SnyggBox(
        elementName = FlorisImeUi.SmartbarActionsOverflow.elementName,
        modifier = Modifier
            .fillMaxWidth()
            .height(FlorisImeSizing.keyboardUiHeight()),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 4.dp),
        ) {
            MenuBand(
                title = stringRes(R.string.menu_console__band_edit),
                entries = MenuConsoleBands.edit.map(MenuConsoleEntry::Key),
                evaluator = evaluator,
                onOpenVoiceInbox = {
                    keyboardManager.activeState.batchEdit {
                        it.isActionsOverflowVisible = false
                        it.imeUiMode = ImeUiMode.VOICE_HISTORY
                    }
                },
            )
            MenuBand(
                title = stringRes(R.string.menu_console__band_console),
                entries = MenuConsoleBands.console.map(MenuConsoleEntry::Key),
                evaluator = evaluator,
                onOpenVoiceInbox = {
                    keyboardManager.activeState.batchEdit {
                        it.isActionsOverflowVisible = false
                        it.imeUiMode = ImeUiMode.VOICE_HISTORY
                    }
                },
            )
            MenuBand(
                title = stringRes(R.string.menu_console__band_system),
                entries = MenuConsoleBands.systemEntries,
                evaluator = evaluator,
                onOpenVoiceInbox = {
                    keyboardManager.activeState.batchEdit {
                        it.isActionsOverflowVisible = false
                        it.imeUiMode = ImeUiMode.VOICE_HISTORY
                    }
                },
            )
        }
    }
}

@Composable
private fun MenuBand(
    title: String,
    entries: List<MenuConsoleEntry>,
    evaluator: ComputingEvaluator,
    onOpenVoiceInbox: () -> Unit,
) {
    SnyggText(
        elementName = FlorisImeUi.SmartbarActionsOverflowCustomizeButton.elementName,
        text = title,
        modifier = Modifier.padding(start = 8.dp, top = 6.dp, bottom = 2.dp),
    )
    for (row in entries.chunked(TilesPerRow)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            for (entry in row) {
                when (entry) {
                    is MenuConsoleEntry.Key -> QuickActionButton(
                        action = QuickAction.InsertKey(entry.data),
                        evaluator = evaluator,
                        type = QuickActionBarType.INTERACTIVE_TILE,
                        square = false,
                        active = rememberHotspotLit(entry.data.code),
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp),
                    )
                    MenuConsoleEntry.VoiceInbox -> VoiceInboxMenuTile(
                        onClick = onOpenVoiceInbox,
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp),
                    )
                }
            }
            repeat(TilesPerRow - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun VoiceInboxMenuTile(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val inputFeedbackController = FlorisImeService.inputFeedbackController()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val elementName = FlorisImeUi.SmartbarActionTile.elementName
    val selector = if (isPressed) SnyggSelector.PRESSED else null

    SnyggBox(
        elementName = elementName,
        selector = selector,
        modifier = modifier,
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
            SnyggBox(
                elementName = "$elementName-icon",
                selector = selector,
            ) {
                SnyggIcon(imageVector = Icons.Default.History)
            }
            SnyggText(
                elementName = "$elementName-text",
                selector = selector,
                text = "Voice Inbox",
            )
        }
    }
}
