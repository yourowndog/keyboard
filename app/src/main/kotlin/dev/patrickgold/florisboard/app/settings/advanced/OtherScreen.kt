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

package dev.patrickgold.florisboard.app.settings.advanced

import dev.patrickgold.florisboard.app.console.ConsolePanel

import android.content.Intent
import android.content.res.Configuration
import android.provider.Settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.ui.platform.LocalConfiguration
import dev.patrickgold.florisboard.BuildConfig
import dev.patrickgold.florisboard.clipboardManager
import dev.patrickgold.florisboard.lib.util.launchUrl
import org.florisboard.lib.android.showShortToastSync
import androidx.compose.material.icons.filled.Adb
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.SettingsBackupRestore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.LocalNavController
import dev.patrickgold.florisboard.app.Routes
import dev.patrickgold.florisboard.lib.compose.FlorisScreen
import dev.patrickgold.jetpref.datastore.ui.Preference
import dev.patrickgold.jetpref.datastore.ui.PreferenceGroup
import dev.patrickgold.jetpref.datastore.ui.SwitchPreference
import org.florisboard.lib.compose.stringRes


@Composable
fun OtherScreen() = FlorisScreen {
    panel = ConsolePanel.SYSTEM
    title = stringRes(R.string.settings__system__title)
    previewFieldVisible = false

    val navController = LocalNavController.current
    val context = LocalContext.current
    val clipboardManager by context.clipboardManager()
    val appVersion = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

    content {
        PreferenceGroup(title = stringRes(R.string.backup_and_restore__title)) {
            Preference(
                icon = Icons.Default.Archive,
                title = stringRes(R.string.backup_and_restore__back_up__title),
                summary = stringRes(R.string.backup_and_restore__back_up__summary),
                onClick = { navController.navigate(Routes.Settings.Backup) },
            )
            Preference(
                icon = Icons.Default.SettingsBackupRestore,
                title = stringRes(R.string.backup_and_restore__restore__title),
                summary = stringRes(R.string.backup_and_restore__restore__summary),
                onClick = { navController.navigate(Routes.Settings.Restore) },
            )
        }

        PreferenceGroup(title = stringRes(R.string.physical_keyboard__title)) {
            SwitchPreference(
                prefs.physicalKeyboard.showOnScreenKeyboard,
                icon = ImageVector.vectorResource(R.drawable.ic_keyboard_keys),
                title = stringRes(R.string.physical_keyboard__show_on_screen_keyboard__title),
                summary = stringRes(R.string.physical_keyboard__show_on_screen_keyboard__summary),
            )
            // Android's own page for an attached keyboard exists only while one is attached.
            if (LocalConfiguration.current.keyboard != Configuration.KEYBOARD_NOKEYS) {
                Preference(
                    title = stringRes(R.string.physical_keyboard__system_settings__title),
                    summary = stringRes(R.string.physical_keyboard__system_settings__summary),
                    onClick = { context.startActivity(Intent(Settings.ACTION_HARD_KEYBOARD_SETTINGS)) },
                )
            }
        }

        PreferenceGroup(title = stringRes(R.string.settings__system__group_diagnostics)) {
            Preference(
                icon = Icons.Outlined.Build,
                title = stringRes(R.string.settings__nlp_debug__title),
                summary = stringRes(R.string.settings__nlp_debug__summary),
                onClick = { navController.navigate(Routes.Settings.NlpDebug) },
            )
            Preference(
                icon = Icons.Outlined.Description,
                title = stringRes(R.string.settings__debug_log__title),
                summary = stringRes(R.string.settings__debug_log__summary),
                onClick = { navController.navigate(Routes.Devtools.ExportDebugLog) },
            )
            Preference(
                icon = Icons.Default.Adb,
                title = stringRes(R.string.devtools__title),
                summary = stringRes(R.string.devtools__summary),
                onClick = { navController.navigate(Routes.Devtools.Home) },
            )
        }

        PreferenceGroup(title = stringRes(R.string.about__title)) {
            Preference(
                icon = Icons.Outlined.Info,
                title = stringRes(R.string.about__version__title),
                summary = appVersion,
                onClick = {
                    clipboardManager.addNewPlaintext(appVersion)
                    context.showShortToastSync(R.string.about__version_copied__title)
                },
            )
            Preference(
                icon = Icons.Default.Code,
                title = stringRes(R.string.about__repository__title),
                summary = stringRes(R.string.about__repository__summary),
                onClick = { context.launchUrl(R.string.omniboard__repo_url) },
            )
            Preference(
                icon = Icons.Outlined.Description,
                title = stringRes(R.string.about__project_license__title),
                summary = stringRes(R.string.about__project_license__summary, "license_name" to "Apache 2.0"),
                onClick = { navController.navigate(Routes.Settings.ProjectLicense) },
            )
            Preference(
                icon = Icons.Outlined.Description,
                title = stringRes(R.string.about__third_party_licenses__title),
                summary = stringRes(R.string.about__third_party_licenses__summary),
                onClick = { navController.navigate(Routes.Settings.ThirdPartyLicenses) },
            )
        }
    }
}
