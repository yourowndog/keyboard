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

package dev.patrickgold.florisboard.app.settings.keyboard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.FlorisPreferenceModel
import dev.patrickgold.florisboard.app.LocalNavController
import dev.patrickgold.florisboard.app.Routes
import dev.patrickgold.florisboard.app.console.ConsolePanel
import dev.patrickgold.florisboard.app.console.MoreSettings
import dev.patrickgold.florisboard.app.enumDisplayEntriesOf
import dev.patrickgold.florisboard.ime.keyboard.BoardShape
import dev.patrickgold.florisboard.ime.keyboard.KeyboardProfile
import dev.patrickgold.florisboard.ime.keyboard.SpaceBarMode
import dev.patrickgold.florisboard.ime.landscapeinput.LandscapeInputUiMode
import dev.patrickgold.florisboard.ime.text.key.KeyHintMode
import dev.patrickgold.florisboard.lib.compose.FlorisScreen
import dev.patrickgold.jetpref.datastore.model.observeAsState
import dev.patrickgold.jetpref.datastore.ui.ListPreference
import dev.patrickgold.jetpref.datastore.ui.Preference
import dev.patrickgold.jetpref.datastore.ui.PreferenceGroup
import dev.patrickgold.jetpref.datastore.ui.PreferenceUiScope
import dev.patrickgold.jetpref.datastore.ui.SwitchPreference
import kotlinx.coroutines.launch
import org.florisboard.lib.compose.stringRes

/**
 * Which board the page below is about, and the switch to the other one. On every page whose values
 * are kept per profile, so it is never a guess which board a slider changes.
 */
@Composable
fun PreferenceUiScope<FlorisPreferenceModel>.ProfilePreference() {
    val activeProfileId by prefs.keyboard.activeProfileId.observeAsState()
    val scope = rememberCoroutineScope()
    val activeProfile = KeyboardProfile.fromId(activeProfileId)
    Preference(
        title = stringRes(R.string.pref__keyboard__active_profile__label, "v" to stringRes(activeProfile.labelRes)),
        summary = stringRes(
            R.string.pref__keyboard__active_profile__summary_single,
            "other" to stringRes(activeProfile.toggled().labelRes),
        ),
        onClick = { scope.launch { prefs.keyboard.activeProfileId.set(activeProfile.toggled().id) } },
    )
}

@Composable
fun KeyboardScreen() = FlorisScreen {
    panel = ConsolePanel.LAYOUT
    dockKeyboard = true
    title = stringRes(R.string.settings__layout__title)
    previewFieldVisible = true
    iconSpaceReserved = false

    val navController = LocalNavController.current

    content {
        ProfilePreference()
        // The shape only rearranges the Code board.
        ListPreference(
            prefs.keyboard.boardShape,
            title = stringRes(R.string.pref__keyboard__board_shape__label),
            entries = enumDisplayEntriesOf(BoardShape::class),
            visibleIf = { prefs.keyboard.activeProfileId isEqualTo KeyboardProfile.CODING.id },
        )
        Preference(
            title = stringRes(R.string.settings__keyboard_geometry__title),
            summary = stringRes(R.string.settings__keyboard_geometry__summary),
            onClick = { navController.navigate(Routes.Settings.KeyboardGeometry) },
        )
        Preference(
            title = stringRes(R.string.pref__keyboard__key_customization__title),
            summary = stringRes(R.string.pref__keyboard__key_customization__summary),
            onClick = { navController.navigate(Routes.Settings.KeyCustomization) },
        )

        PreferenceGroup(title = stringRes(R.string.pref__keyboard__group_hints__label)) {
            SwitchPreference(
                prefs.keyboard.hintedNumberRowEnabled,
                title = stringRes(R.string.pref__keyboard__hinted_number_row__label),
                summary = stringRes(R.string.pref__keyboard__hinted_number_row__summary),
            )
            SwitchPreference(
                prefs.keyboard.hintedSymbolsEnabled,
                title = stringRes(R.string.pref__keyboard__hinted_symbols__label),
                summary = stringRes(R.string.pref__keyboard__hinted_symbols__summary),
            )
            SwitchPreference(
                prefs.keyboard.mergeHintPopupsEnabled,
                title = stringRes(R.string.pref__keyboard__merge_hint_popups_enabled__label),
                summary = stringRes(R.string.pref__keyboard__merge_hint_popups_enabled__summary),
            )
        }

        PreferenceGroup(title = stringRes(R.string.pref__keyboard__group_space_bar__label)) {
            ListPreference(
                prefs.keyboard.spaceBarMode,
                title = stringRes(R.string.pref__keyboard__space_bar_mode__label),
                entries = enumDisplayEntriesOf(SpaceBarMode::class),
            )
            SwitchPreference(
                prefs.keyboard.spaceBarSwitchesToCharacters,
                title = stringRes(R.string.pref__keyboard__space_bar_switches_to_characters__label),
                summary = stringRes(R.string.pref__keyboard__space_bar_switches_to_characters__summary),
            )
        }

        MoreSettings {
            Preference(
                title = stringRes(R.string.settings__localization__title),
                summary = stringRes(R.string.settings__localization__summary),
                onClick = { navController.navigate(Routes.Settings.Localization) },
            )
            ListPreference(
                prefs.keyboard.hintedNumberRowMode,
                title = stringRes(R.string.pref__keyboard__hinted_number_row_mode__label),
                entries = enumDisplayEntriesOf(KeyHintMode::class),
                visibleIf = { prefs.keyboard.hintedNumberRowEnabled isEqualTo true },
            )
            ListPreference(
                prefs.keyboard.hintedSymbolsMode,
                title = stringRes(R.string.pref__keyboard__hinted_symbols_mode__label),
                entries = enumDisplayEntriesOf(KeyHintMode::class),
                visibleIf = { prefs.keyboard.hintedSymbolsEnabled isEqualTo true },
            )
            ListPreference(
                prefs.keyboard.landscapeInputUiMode,
                title = stringRes(R.string.pref__keyboard__landscape_input_ui_mode__label),
                entries = enumDisplayEntriesOf(LandscapeInputUiMode::class),
            )
        }
    }
}
