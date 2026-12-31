/*
 * Copyright (C) 2021-2025 The FlorisBoard Contributors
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

package dev.patrickgold.florisboard.app.settings.smartbar

import androidx.compose.runtime.Composable
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.console.ConsolePanel
import dev.patrickgold.florisboard.app.console.MoreSettings
import dev.patrickgold.florisboard.app.enumDisplayEntriesOf
import dev.patrickgold.florisboard.ime.smartbar.CandidatesDisplayMode
import dev.patrickgold.florisboard.ime.smartbar.ExtendedActionsPlacement
import dev.patrickgold.florisboard.ime.smartbar.IncognitoDisplayMode
import dev.patrickgold.florisboard.ime.smartbar.SmartbarLayout
import dev.patrickgold.florisboard.lib.compose.FlorisScreen
import dev.patrickgold.jetpref.datastore.ui.ListPreference
import dev.patrickgold.jetpref.datastore.ui.SwitchPreference
import org.florisboard.lib.compose.stringRes

@Composable
fun SmartbarScreen() = FlorisScreen {
    panel = ConsolePanel.SMART_BAR
    dockKeyboard = true
    title = stringRes(R.string.settings__smartbar__title)
    previewFieldVisible = true
    iconSpaceReserved = false

    content {
        SwitchPreference(
            prefs.smartbar.enabled,
            title = stringRes(R.string.pref__smartbar__enabled__label),
            summary = stringRes(R.string.pref__smartbar__enabled__summary),
        )
        SwitchPreference(
            prefs.smartbar.phraseRowEnabled,
            title = stringRes(R.string.pref__smartbar__phrase_row__label),
            summary = stringRes(R.string.pref__smartbar__phrase_row__summary),
            visibleIf = { prefs.smartbar.enabled isEqualTo true },
        )
        ListPreference(
            prefs.suggestion.displayMode,
            title = stringRes(R.string.pref__suggestion__display_mode__label),
            entries = enumDisplayEntriesOf(CandidatesDisplayMode::class),
            visibleIf = {
                prefs.smartbar.enabled isEqualTo true &&
                    prefs.smartbar.layout isNotEqualTo SmartbarLayout.ACTIONS_ONLY
            },
        )

        MoreSettings {
            ListPreference(
                listPref = prefs.smartbar.layout,
                title = stringRes(R.string.pref__smartbar__layout__label),
                entries = enumDisplayEntriesOf(SmartbarLayout::class),
            )
            // These only exist on FlorisBoard's own bars, so they show once one of those is picked.
            SwitchPreference(
                prefs.smartbar.flipToggles,
                title = stringRes(R.string.pref__smartbar__flip_toggles__label),
                summary = stringRes(R.string.pref__smartbar__flip_toggles__summary),
                visibleIf = {
                    prefs.smartbar.layout isEqualTo SmartbarLayout.SUGGESTIONS_ACTIONS_SHARED ||
                        prefs.smartbar.layout isEqualTo SmartbarLayout.SUGGESTIONS_ACTIONS_EXTENDED
                },
            )
            ListPreference(
                listPref = prefs.keyboard.incognitoDisplayMode,
                title = stringRes(R.string.pref__keyboard__incognito_indicator__label),
                entries = enumDisplayEntriesOf(IncognitoDisplayMode::class),
                visibleIf = { prefs.smartbar.layout isEqualTo SmartbarLayout.SUGGESTIONS_ACTIONS_SHARED },
            )
            ListPreference(
                listPref = prefs.smartbar.extendedActionsPlacement,
                title = stringRes(R.string.pref__smartbar__extended_actions_placement__label),
                entries = enumDisplayEntriesOf(ExtendedActionsPlacement::class),
                visibleIf = { prefs.smartbar.layout isEqualTo SmartbarLayout.SUGGESTIONS_ACTIONS_EXTENDED },
            )
        }
    }
}
