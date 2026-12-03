/*
 * Copyright (C) 2025-2026 The FlorisBoard Contributors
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

package dev.patrickgold.florisboard.ime.keyboard.geometry

import dev.patrickgold.florisboard.ime.keyboard.CustomizationLayer
import dev.patrickgold.florisboard.ime.keyboard.CustomizationTarget
import dev.patrickgold.florisboard.ime.keyboard.KeyCustomization
import dev.patrickgold.florisboard.ime.keyboard.KeyCustomizationDocument
import dev.patrickgold.florisboard.ime.keyboard.KeyCustomizationEntry
import dev.patrickgold.florisboard.ime.keyboard.KeyCustomizationManager
import dev.patrickgold.florisboard.ime.keyboard.SemanticRowRole
import dev.patrickgold.florisboard.ime.keyboard.StructuralCustomization
import dev.patrickgold.florisboard.ime.keyboard.TouchCustomization
import dev.patrickgold.florisboard.ime.keyboard.VisualCustomization
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.key.KeyType
import dev.patrickgold.florisboard.lib.FlorisRect
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ResponsiveCustomizationTest {

    private fun defaultPrefs(rowBaseHeightPx: Double = 140.0) = GeometryPreferences(
        rowBaseHeightPx = rowBaseHeightPx,
        keySpacingHorizontalPx = 4.0,
        keySpacingVerticalPx = 4.0,
    )

    @Test
    fun `schema version 2 round-trips all three layers and target metadata`() {
        val original = KeyCustomizationDocument(
            schemaVersion = 2,
            entries = listOf(
                KeyCustomizationEntry(
                    target = CustomizationTarget(
                        profileId = "coding",
                        layoutId = "org.florisboard.layouts:qwerty",
                        rowId = "primary_action",
                        itemInstanceId = "primary_action#2",
                        keyCode = KeyCode.SPACE,
                    ),
                    structural = StructuralCustomization(
                        widthMultiplier = 1.4f,
                        growWeightDelta = 0.5f,
                        heightMultiplier = 1.15f,
                    ),
                    touch = TouchCustomization(
                        touchMarginHorizontalDp = 4f,
                        touchMarginVerticalDp = 2f,
                    ),
                    visual = VisualCustomization(
                        paddingTop = 2f,
                        paddingBottom = 3f,
                        paddingLeft = 4f,
                        paddingRight = 5f,
                        heightFactor = 0.9f,
                        widthFactor = 1.05f,
                    ),
                ),
            ),
        )

        val jsonStr = KeyCustomizationManager.toDocumentJson(original)
        assertTrue(jsonStr.contains("\"schemaVersion\":2"), "serialized JSON must include schemaVersion: $jsonStr")

        val parsed = KeyCustomizationManager.parseDocument(jsonStr)
        assertEquals(2, parsed.schemaVersion)
        assertEquals(1, parsed.entries.size)
        assertEquals(original.entries.first(), parsed.entries.first())
    }

    @Test
    fun `legacy v1 json migrates losslessly to v2 visual entries without fabricating structural overrides`() {
        val legacyJson = """{
            "32": {"widthFactor": 1.5, "heightFactor": 1.1, "paddingTop": 4.0, "paddingBottom": 2.0},
            "-11": {"widthFactor": 1.2, "paddingLeft": 3.0, "paddingRight": 1.0},
            "not_a_code": {"widthFactor": 1.3}
        }""".trimIndent()

        val doc = KeyCustomizationManager.parseDocument(legacyJson)
        assertEquals(KeyCustomizationDocument.CURRENT_SCHEMA_VERSION, doc.schemaVersion)
        assertEquals(2, doc.entries.size)
        assertEquals(1, doc.legacyUnresolved.size)
        assertEquals("not_a_code", doc.legacyUnresolved.first().rawKey)

        val spaceEntry = doc.entries.firstOrNull { it.target.keyCode == KeyCode.SPACE }
        assertNotNull(spaceEntry)
        assertTrue(spaceEntry.structural.isDefault(), "legacy v1 must not fabricate structural changes")
        assertTrue(spaceEntry.touch.isDefault())
        assertEquals(1.5f, spaceEntry.visual.widthFactor)
        assertEquals(1.1f, spaceEntry.visual.heightFactor)
        assertEquals(4.0f, spaceEntry.visual.paddingTop)
        assertEquals(2.0f, spaceEntry.visual.paddingBottom)

        val shiftEntry = doc.entries.firstOrNull { it.target.keyCode == KeyCode.SHIFT }
        assertNotNull(shiftEntry)
        assertTrue(shiftEntry.structural.isDefault(), "legacy v1 must not fabricate structural changes for Shift")
        assertEquals(1.2f, shiftEntry.visual.widthFactor)
        assertEquals(3.0f, shiftEntry.visual.paddingLeft)
        assertEquals(1.0f, shiftEntry.visual.paddingRight)

        // Legacy compatibility map view stays lossless
        val legacyMap = KeyCustomizationManager.parseFromJson(legacyJson)
        assertEquals(1.5f, legacyMap[KeyCode.SPACE]?.widthFactor)
        assertEquals(1.2f, legacyMap[KeyCode.SHIFT]?.widthFactor)
    }

    @Test
    fun `legacy setForKey updates visual layer while preserving existing structural and touch layers`() {
        val initialDoc = KeyCustomizationDocument(
            entries = listOf(
                KeyCustomizationEntry(
                    target = CustomizationTarget(keyCode = KeyCode.SPACE),
                    structural = StructuralCustomization(widthMultiplier = 1.25f),
                    touch = TouchCustomization(touchMarginHorizontalDp = 3f),
                    visual = VisualCustomization(paddingTop = 2f),
                ),
            ),
        )
        val initialJson = KeyCustomizationManager.toDocumentJson(initialDoc)

        val updatedJson = KeyCustomizationManager.setForKey(
            initialJson,
            KeyCode.SPACE,
            KeyCustomization(paddingTop = 6f, widthFactor = 1.1f),
        )
        val updatedDoc = KeyCustomizationManager.parseDocument(updatedJson)
        assertEquals(1, updatedDoc.entries.size)
        val entry = updatedDoc.entries.first()
        assertEquals(1.25f, entry.structural.widthMultiplier)
        assertEquals(3f, entry.touch.touchMarginHorizontalDp)
        assertEquals(6f, entry.visual.paddingTop)
        assertEquals(1.1f, entry.visual.widthFactor)

        // Resetting visual back to defaults preserves entry while structural/touch are non-default
        val clearedVisualJson = KeyCustomizationManager.setForKey(updatedJson, KeyCode.SPACE, KeyCustomization())
        val clearedVisualDoc = KeyCustomizationManager.parseDocument(clearedVisualJson)
        assertEquals(1, clearedVisualDoc.entries.size)
        assertTrue(clearedVisualDoc.entries.first().visual.isDefault())
        assertEquals(1.25f, clearedVisualDoc.entries.first().structural.widthMultiplier)
    }

    @Test
    fun `structural width multiplier reflows primary action neighbors without overlap or overflow`() {
        val keyboard = GeometryFixtures.characters()
        val width = 1080.0
        val prefs = defaultPrefs()

        val baselineResult = TextKeyboardGeometryBridge.solve(
            keyboard = keyboard,
            prefs = prefs,
            availableWidth = width,
            framePolicy = FramePolicy.Intrinsic(prefs.rowBaseHeightPx),
        ) as TextKeyboardGeometryBridge.Result.Solved

        val baselinePrimary = baselineResult.geometry.rows.single { it.role == SemanticRowRole.PRIMARY_ACTION }
        val baselineTabWidth = baselinePrimary.items[0].bounds.width
        val baselineSpaceWidth = baselinePrimary.items[2].bounds.width
        val baselineEnterWidth = baselinePrimary.items[4].bounds.width

        // Expand Tab (primary_action#0) structurally by 1.5x
        val doc = KeyCustomizationDocument(
            entries = listOf(
                KeyCustomizationEntry(
                    target = CustomizationTarget(itemInstanceId = "primary_action#0"),
                    structural = StructuralCustomization(widthMultiplier = 1.5f),
                ),
            ),
        )
        val overrides = TextKeyboardGeometryBridge.buildOverrides(keyboard, doc)
        val solved = TextKeyboardGeometryBridge.solve(
            keyboard = keyboard,
            prefs = prefs,
            availableWidth = width,
            framePolicy = FramePolicy.Intrinsic(prefs.rowBaseHeightPx),
            overrides = overrides,
        ) as TextKeyboardGeometryBridge.Result.Solved

        val primary = solved.geometry.rows.single { it.role == SemanticRowRole.PRIMARY_ACTION }
        val newTabWidth = primary.items[0].bounds.width
        val newSpaceWidth = primary.items[2].bounds.width
        val newEnterWidth = primary.items[4].bounds.width

        assertTrue(newTabWidth > baselineTabWidth, "Tab should widen structurally ($newTabWidth > $baselineTabWidth)")
        assertTrue(newSpaceWidth < baselineSpaceWidth, "Space should absorb Tab growth ($newSpaceWidth < $baselineSpaceWidth)")
        assertEquals(baselineEnterWidth, newEnterWidth, "Untouched Enter should keep its canonical width")
        assertEquals(width.toInt(), solved.geometry.frame.width)

        for (i in primary.items.indices) {
            assertTrue(primary.items[i].bounds.isContainedBy(primary.bounds))
            assertTrue(primary.items[i].bounds.isContainedBy(solved.geometry.frame))
            if (i > 0) {
                assertFalse(primary.items[i - 1].bounds.overlaps(primary.items[i].bounds))
                assertEquals(primary.items[i - 1].bounds.right, primary.items[i].bounds.left)
            }
        }
    }

    @Test
    fun `structural width multiplier on an alpha key reflows neighbors without container overflow`() {
        val keyboard = GeometryFixtures.characters()
        val width = 1000.0
        val prefs = defaultPrefs()

        val doc = KeyCustomizationDocument(
            entries = listOf(
                KeyCustomizationEntry(
                    target = CustomizationTarget(itemInstanceId = "alpha:0#0"),
                    structural = StructuralCustomization(widthMultiplier = 1.5f),
                ),
            ),
        )
        val overrides = TextKeyboardGeometryBridge.buildOverrides(keyboard, doc)
        val result = TextKeyboardGeometryBridge.solve(
            keyboard = keyboard,
            prefs = prefs,
            availableWidth = width,
            framePolicy = FramePolicy.Intrinsic(prefs.rowBaseHeightPx),
            overrides = overrides,
        )
        assertTrue(result is TextKeyboardGeometryBridge.Result.Solved, "expected clean solve, got $result")
        val solved = result as TextKeyboardGeometryBridge.Result.Solved
        val row0 = solved.geometry.rows[0]
        assertTrue(row0.items[0].bounds.width > row0.items[1].bounds.width)
        assertEquals(width.toInt(), solved.geometry.frame.width)
        for (i in row0.items.indices) {
            assertTrue(row0.items[i].bounds.isContainedBy(row0.bounds))
            if (i > 0) {
                assertFalse(row0.items[i - 1].bounds.overlaps(row0.items[i].bounds))
            }
        }
    }

    @Test
    fun `extreme visual insets clamp safely without inverting visibleBounds or modifying touchBounds`() {
        val keyboard = GeometryFixtures.characters()
        val prefs = defaultPrefs(rowBaseHeightPx = 100.0)
        val solved = TextKeyboardGeometryBridge.solve(
            keyboard = keyboard,
            prefs = prefs,
            availableWidth = 900.0,
            framePolicy = FramePolicy.Intrinsic(prefs.rowBaseHeightPx),
        ) as TextKeyboardGeometryBridge.Result.Solved

        // Record untouched touchBounds first
        TextKeyboardGeometryBridge.applyTo(keyboard, solved.geometry, extendTouchBoundariesDownwards = true)
        val targetKey = keyboard.arrangement[0][0]
        val baselineTouch = FlorisRect.from(targetKey.touchBounds)

        // Apply extreme visual padding (40dp * 4f density = 160px per side on a ~90px key) + min scale
        val extremeDoc = KeyCustomizationDocument(
            entries = listOf(
                KeyCustomizationEntry(
                    target = CustomizationTarget(itemInstanceId = "alpha:0#0"),
                    visual = VisualCustomization(
                        paddingTop = 40f,
                        paddingBottom = 40f,
                        paddingLeft = 40f,
                        paddingRight = 40f,
                        heightFactor = 0.2f,
                        widthFactor = 0.2f,
                    ),
                ),
            ),
        )

        TextKeyboardGeometryBridge.applyTo(
            keyboard = keyboard,
            geometry = solved.geometry,
            extendTouchBoundariesDownwards = true,
            customizationDoc = extremeDoc,
            density = 4.0f,
        )

        assertTrue(targetKey.visibleBounds.width >= 1.0f, "visibleBounds width must stay >= 1f, got ${targetKey.visibleBounds.width}")
        assertTrue(targetKey.visibleBounds.height >= 1.0f, "visibleBounds height must stay >= 1f, got ${targetKey.visibleBounds.height}")
        assertTrue(targetKey.visibleBounds.left < targetKey.visibleBounds.right)
        assertTrue(targetKey.visibleBounds.top < targetKey.visibleBounds.bottom)

        // touchBounds must be byte-for-byte identical to baseline
        assertEquals(baselineTouch.left, targetKey.touchBounds.left)
        assertEquals(baselineTouch.top, targetKey.touchBounds.top)
        assertEquals(baselineTouch.right, targetKey.touchBounds.right)
        assertEquals(baselineTouch.bottom, targetKey.touchBounds.bottom)
    }

    @Test
    fun `touch customization clamps shrink safely and never mutates visibleBounds`() {
        val keyboard = GeometryFixtures.characters()
        val prefs = defaultPrefs(rowBaseHeightPx = 100.0)
        val solved = TextKeyboardGeometryBridge.solve(
            keyboard = keyboard,
            prefs = prefs,
            availableWidth = 900.0,
            framePolicy = FramePolicy.Intrinsic(prefs.rowBaseHeightPx),
        ) as TextKeyboardGeometryBridge.Result.Solved

        TextKeyboardGeometryBridge.applyTo(keyboard, solved.geometry, extendTouchBoundariesDownwards = false)
        val key = keyboard.arrangement[0][0]
        val baselineVisible = FlorisRect.from(key.visibleBounds)
        val baselineTouchWidth = key.touchBounds.width

        // Extreme negative touch margin (-20dp * 4f = -80px per side = -160px on a 90px key)
        val shrinkDoc = KeyCustomizationDocument(
            entries = listOf(
                KeyCustomizationEntry(
                    target = CustomizationTarget(itemInstanceId = "alpha:0#0"),
                    touch = TouchCustomization(
                        touchMarginHorizontalDp = -20f,
                        touchMarginVerticalDp = -20f,
                    ),
                ),
            ),
        )
        TextKeyboardGeometryBridge.applyTo(
            keyboard = keyboard,
            geometry = solved.geometry,
            extendTouchBoundariesDownwards = false,
            customizationDoc = shrinkDoc,
            density = 4.0f,
        )

        assertTrue(key.touchBounds.width >= 1.0f, "touchBounds must not invert or collapse")
        assertTrue(key.touchBounds.height >= 1.0f, "touchBounds must not invert or collapse")
        assertTrue(key.touchBounds.width < baselineTouchWidth, "negative margin should shrink touchBounds within floor")

        // visibleBounds must be untouched by touch customization
        assertEquals(baselineVisible.left, key.visibleBounds.left)
        assertEquals(baselineVisible.top, key.visibleBounds.top)
        assertEquals(baselineVisible.right, key.visibleBounds.right)
        assertEquals(baselineVisible.bottom, key.visibleBounds.bottom)
    }

    @Test
    fun `itemInstanceId disambiguates two keys sharing the same keyCode in one row`() {
        val duplicateRow = arrayOf(
            GeometryFixtures.key(KeyCode.CTRL, isHintable = false, type = KeyType.MODIFIER),
            GeometryFixtures.key(KeyCode.SPACE, isHintable = false),
            GeometryFixtures.key(KeyCode.CTRL, isHintable = false, type = KeyType.MODIFIER),
        )
        val keyboard = GeometryFixtures.keyboard(
            rows = listOf(duplicateRow),
            roles = listOf(SemanticRowRole.PRIMARY_ACTION),
        )
        val prefs = defaultPrefs(rowBaseHeightPx = 120.0)

        // Customize ONLY the first CTRL instance ("primary_action#0") structurally and visually
        val doc = KeyCustomizationDocument(
            entries = listOf(
                KeyCustomizationEntry(
                    target = CustomizationTarget(
                        rowId = "primary_action",
                        itemInstanceId = "primary_action#0",
                        keyCode = KeyCode.CTRL,
                    ),
                    structural = StructuralCustomization(widthMultiplier = 1.6f),
                    visual = VisualCustomization(paddingTop = 10f),
                ),
            ),
        )

        val overrides = TextKeyboardGeometryBridge.buildOverrides(keyboard, doc)
        assertEquals(setOf("primary_action#0"), overrides.itemWidthMultiplierByStableId.keys)

        val solved = TextKeyboardGeometryBridge.solve(
            keyboard = keyboard,
            prefs = prefs,
            availableWidth = 900.0,
            framePolicy = FramePolicy.Intrinsic(prefs.rowBaseHeightPx),
            overrides = overrides,
        ) as TextKeyboardGeometryBridge.Result.Solved

        TextKeyboardGeometryBridge.applyTo(
            keyboard = keyboard,
            geometry = solved.geometry,
            extendTouchBoundariesDownwards = false,
            customizationDoc = doc,
            density = 1.0f,
        )

        val firstCtrl = keyboard.arrangement[0][0]
        val secondCtrl = keyboard.arrangement[0][2]

        assertTrue(
            firstCtrl.touchBounds.width > secondCtrl.touchBounds.width,
            "first CTRL (${firstCtrl.touchBounds.width}) should widen structurally while second CTRL (${secondCtrl.touchBounds.width}) stays canonical",
        )
        assertTrue(
            abs((firstCtrl.visibleBounds.top - secondCtrl.visibleBounds.top) - 10f) < 0.01f,
            "visual paddingTop=10 should apply only to first CTRL",
        )
    }

    @Test
    fun `customization layers enum exposes exactly structural touch and visual`() {
        assertEquals(
            setOf(CustomizationLayer.STRUCTURAL, CustomizationLayer.TOUCH, CustomizationLayer.VISUAL),
            CustomizationLayer.entries.toSet(),
        )
    }
}
