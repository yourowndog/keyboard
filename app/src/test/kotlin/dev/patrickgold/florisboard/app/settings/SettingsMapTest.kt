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

package dev.patrickgold.florisboard.app.settings

import dev.patrickgold.florisboard.app.Routes
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Guards the settings map: every preference control lives on exactly one screen (with no duplicate
 * controls across screens or within the same screen file), and search finds key subsystems by
 * everyday words.
 */
class SettingsMapTest {
    private val settingsDir: File by lazy {
        val workingDirectory = System.getProperty("user.dir") ?: error("Missing user.dir")
        val root = generateSequence(File(workingDirectory).absoluteFile) { it.parentFile }
            .first { File(it, "app/src/main/kotlin").isDirectory }
        File(root, "app/src/main/kotlin/dev/patrickgold/florisboard/app/settings")
    }

    private val controlPattern = Regex(
        """(?:SwitchPreference|ListPreference|DialogSliderPreference|ColorPickerPreference|""" +
            """LocalTimePickerPreference)\(\s*(?:pref\s*=\s*|primaryPref\s*=\s*|listPref\s*=\s*)?""" +
            """(prefs\.[A-Za-z]+\.[A-Za-z]+)\b""",
    )

    private fun findSameScreenDuplicates(sourcesByScreen: Map<String, String>): Map<String, Map<String, Int>> {
        val duplicatesByScreen = mutableMapOf<String, Map<String, Int>>()
        for ((screenName, content) in sourcesByScreen) {
            val counts = mutableMapOf<String, Int>()
            controlPattern.findAll(content).forEach { match ->
                val prefKey = match.groupValues[1]
                counts[prefKey] = (counts[prefKey] ?: 0) + 1
            }
            val repeated = counts.filterValues { it > 1 }
            if (repeated.isNotEmpty()) {
                duplicatesByScreen[screenName] = repeated
            }
        }
        return duplicatesByScreen
    }

    @Test
    fun `every preference control appears on exactly one settings screen`() {
        val owners = mutableMapOf<String, MutableSet<String>>()
        settingsDir.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            controlPattern.findAll(file.readText()).forEach { match ->
                owners.getOrPut(match.groupValues[1]) { mutableSetOf() }.add(file.name)
            }
        }
        assertTrue(owners.size > 60, "expected the scan to find the settings controls, found ${owners.size}")
        val duplicated = owners.filterValues { it.size > 1 }
        assertEquals(emptyMap(), duplicated, "preferences shown on more than one screen")
    }

    @Test
    fun `no settings screen renders the same preference control more than once`() {
        val screenSources = settingsDir.walkTopDown()
            .filter { it.extension == "kt" }
            .associate { it.name to it.readText() }
        assertEquals(
            emptyMap(),
            findSameScreenDuplicates(screenSources),
            "same preference control rendered multiple times within one screen file",
        )

        // Verify the detector catches an accidental duplicate control in the same file.
        val syntheticDuplicate = mapOf(
            "SampleScreen.kt" to """
                SwitchPreference(prefs.keyboard.numberRow, title = "Number row")
                SwitchPreference(pref = prefs.keyboard.numberRow, title = "Duplicate number row")
                ListPreference(listPref = prefs.theme.mode, title = "Theme mode")
            """.trimIndent(),
        )
        assertEquals(
            mapOf("SampleScreen.kt" to mapOf("prefs.keyboard.numberRow" to 2)),
            findSameScreenDuplicates(syntheticDuplicate),
        )
    }

    @Test
    fun `search finds settings by their everyday words across core subsystems`() {
        val labels = mapOf<Int, String>()
        fun hits(query: String) = SettingsSearchIndex.search(query) { labels[it] ?: "" }.map { it.route }

        // Verify core subsystem routes are indexed
        val indexedRoutes = SettingsSearchIndex.entries.map { it.route }.toSet()
        assertTrue(Routes.Settings.Smartbar in indexedRoutes, "Smartbar/Voice route indexed")
        assertTrue(Routes.Settings.Clipboard in indexedRoutes, "Clipboard route indexed")
        assertTrue(Routes.Settings.Theme in indexedRoutes, "Theme route indexed")
        assertTrue(Routes.Settings.KeyboardGeometry in indexedRoutes, "KeyboardGeometry route indexed")
        assertTrue(Routes.Settings.Gestures in indexedRoutes, "Gestures route indexed")

        // Verify keyword search hits across Voice/Smartbar, Clipboard, Theme, KeyboardGeometry, InputFeedback, Gestures
        assertTrue(Routes.Settings.KeyboardGeometry in hits("height"))
        assertTrue(Routes.Settings.KeyboardGeometry in hits("geometry"))
        assertTrue(Routes.Settings.InputFeedback in hits("vibration"))
        assertTrue(Routes.Settings.Smartbar in hits("smartbar"))
        assertTrue(Routes.Settings.Smartbar in hits("voice"))
        assertTrue(Routes.Settings.Clipboard in hits("paste"))
        assertTrue(Routes.Settings.Clipboard in hits("history"))
        assertTrue(Routes.Settings.Theme in hits("wallpaper"))
        assertTrue(Routes.Settings.Theme in hits("theme"))
        assertTrue(Routes.Settings.Theme in hits("lcars"))
        assertTrue(Routes.Settings.Gestures in hits("glide"))
        assertTrue(Routes.Settings.Gestures in hits("swipe"))
        assertTrue(hits("   ").isEmpty())
    }

    @Test
    fun `search knows every control on every settings page`() {
        val index = File(settingsDir, "SettingsSearchIndex.kt").readText()
        val pages = settingsDir.walkTopDown().filter { it.name.endsWith("Screen.kt") } +
            File(settingsDir.parentFile, "devtools/DevtoolsScreen.kt")
        // A preference call's first title; PreferenceGroup titles are headings, not controls.
        val titled = Regex(
            """\b\w*Preference\(\n(?:(?!\s*\)\n).*\n)*?\s+title = stringRes\((?:id = )?R\.string\.(\w+)""",
        )
        val titles = pages.flatMap { page ->
            titled.findAll(page.readText()).map { page.name to it.groupValues[1] }
        }.toList()
        assertTrue(titles.size > 100, "expected the scan to find the settings controls, found ${titles.size}")
        val missing = titles.filterNot { (_, title) -> Regex("""R\.string\.$title\b""").containsMatchIn(index) }
            // Opens the theme files page, which is indexed under its own name.
            .filterNot { (_, title) -> title == "settings__theme_manager__files__title" }
            // The Text/Code switch, indexed as the Layout page it heads.
            .filterNot { (_, title) -> title == "pref__keyboard__active_profile__label" }
        assertEquals(emptyList(), missing, "controls that search cannot find")
    }
}
