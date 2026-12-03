/*
 * Copyright (C) 2021-2026 The FlorisBoard Contributors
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

package dev.patrickgold.florisboard.ime.keyboard

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * Identifies which geometry layer a customization parameter belongs to.
 *
 * Every customization field lives in exactly one layer:
 * - [STRUCTURAL]: resolved pre-solve through `GeometryOverrides` so resizing a key cleanly reflows
 *   its neighbors inside the container.
 * - [TOUCH]: adjusts `key.touchBounds` post-solve under safe non-inverting bounds.
 * - [VISUAL]: adjusts `key.visibleBounds` only, strictly clamped so it can never invert or alter
 *   touch hitboxes.
 */
@Serializable
enum class CustomizationLayer {
    @SerialName("structural")
    STRUCTURAL,

    @SerialName("touch")
    TOUCH,

    @SerialName("visual")
    VISUAL,
}

/**
 * Explicit multi-level target for a layered customization entry.
 *
 * Resolution order in [KeyCustomizationManager.findCustomization]:
 * 1. Exact [itemInstanceId] match (disambiguates multiple keys sharing a [keyCode]).
 * 2. Row-scoped [rowId] + [keyCode] match.
 * 3. Legacy/general [keyCode]-only match.
 */
@Serializable
data class CustomizationTarget(
    val profileId: String = "",
    val layoutId: String? = null,
    val rowId: String? = null,
    val itemInstanceId: String? = null,
    val keyCode: Int? = null,
) {
    /** Compact canonical identifier for indexing and diagnostics. */
    fun toCanonicalKey(): String = buildString {
        if (profileId.isNotEmpty()) append("$profileId/")
        if (layoutId != null) append("$layoutId/")
        if (rowId != null) append("$rowId/")
        when {
            itemInstanceId != null -> append(itemInstanceId)
            keyCode != null -> append("code:$keyCode")
            else -> append("*")
        }
    }

    fun matchesScope(candidateProfileId: String, candidateLayoutId: String?): Boolean {
        if (profileId.isNotEmpty() && profileId != candidateProfileId) return false
        if (layoutId != null && layoutId != candidateLayoutId) return false
        return true
    }

    fun matches(
        candidateProfileId: String,
        candidateLayoutId: String?,
        candidateRowId: String,
        candidateInstanceId: String,
        candidateKeyCode: Int,
    ): Boolean {
        if (!matchesScope(candidateProfileId, candidateLayoutId)) return false
        if (rowId != null && rowId != candidateRowId) return false
        if (itemInstanceId != null && itemInstanceId != candidateInstanceId) return false
        if (keyCode != null && keyCode != candidateKeyCode) return false
        return true
    }

    /** Higher score wins when two entries match at the same targeting tier. */
    internal fun scopeSpecificity(): Int {
        var score = 0
        if (profileId.isNotEmpty()) score += 1
        if (layoutId != null) score += 2
        if (rowId != null) score += 4
        return score
    }
}

/**
 * Structural customization resolved pre-solve via `GeometryOverrides`.
 *
 * Changing a key's structural width or grow weight reflows neighbors through the solver rather
 * than overlapping them post-layout.
 */
@Serializable
data class StructuralCustomization(
    val widthMultiplier: Float = 1.0f,
    val growWeightDelta: Float = 0.0f,
    val heightMultiplier: Float = 1.0f,
) {
    fun isDefault(): Boolean =
        widthMultiplier == 1.0f && growWeightDelta == 0.0f && heightMultiplier == 1.0f

    fun sanitized(): StructuralCustomization = StructuralCustomization(
        widthMultiplier = if (widthMultiplier.isFinite()) widthMultiplier.coerceIn(0.25f, 3.0f) else 1.0f,
        growWeightDelta = if (growWeightDelta.isFinite()) growWeightDelta.coerceIn(-1.0f, 10.0f) else 0.0f,
        heightMultiplier = if (heightMultiplier.isFinite()) heightMultiplier.coerceIn(0.5f, 2.5f) else 1.0f,
    )
}

/**
 * Touch-layer customization applied to `key.touchBounds` in `TextKeyboardGeometryBridge.applyTo`.
 *
 * Positive values expand the hitbox in dp; negative values shrink it, clamped at application time
 * so the hitbox can never invert or collapse below a usable minimum extent.
 */
@Serializable
data class TouchCustomization(
    val touchMarginHorizontalDp: Float = 0.0f,
    val touchMarginVerticalDp: Float = 0.0f,
) {
    fun isDefault(): Boolean =
        touchMarginHorizontalDp == 0.0f && touchMarginVerticalDp == 0.0f

    fun sanitized(): TouchCustomization = TouchCustomization(
        touchMarginHorizontalDp = if (touchMarginHorizontalDp.isFinite()) {
            touchMarginHorizontalDp.coerceIn(-20f, 20f)
        } else {
            0.0f
        },
        touchMarginVerticalDp = if (touchMarginVerticalDp.isFinite()) {
            touchMarginVerticalDp.coerceIn(-20f, 20f)
        } else {
            0.0f
        },
    )
}

/**
 * Visual-layer customization applied exclusively to `key.visibleBounds`.
 *
 * Never alters structural allocation or `touchBounds`, and is strictly clamped at application time
 * so `visibleBounds` never inverts (`width >= 1f`, `height >= 1f`).
 */
@Serializable
data class VisualCustomization(
    val paddingTop: Float = 0f,
    val paddingBottom: Float = 0f,
    val paddingLeft: Float = 0f,
    val paddingRight: Float = 0f,
    val heightFactor: Float = 1.0f,
    val widthFactor: Float = 1.0f,
) {
    fun isDefault(): Boolean =
        paddingTop == 0f && paddingBottom == 0f && paddingLeft == 0f && paddingRight == 0f &&
            heightFactor == 1.0f && widthFactor == 1.0f

    fun sanitized(): VisualCustomization = VisualCustomization(
        paddingTop = if (paddingTop.isFinite()) paddingTop.coerceIn(0f, 40f) else 0f,
        paddingBottom = if (paddingBottom.isFinite()) paddingBottom.coerceIn(0f, 40f) else 0f,
        paddingLeft = if (paddingLeft.isFinite()) paddingLeft.coerceIn(0f, 40f) else 0f,
        paddingRight = if (paddingRight.isFinite()) paddingRight.coerceIn(0f, 40f) else 0f,
        heightFactor = if (heightFactor.isFinite()) heightFactor.coerceIn(0.2f, 2.0f) else 1.0f,
        widthFactor = if (widthFactor.isFinite()) widthFactor.coerceIn(0.2f, 2.0f) else 1.0f,
    )
}

/**
 * A single layered customization record stored inside [KeyCustomizationDocument].
 */
@Serializable
data class KeyCustomizationEntry(
    val target: CustomizationTarget = CustomizationTarget(),
    val structural: StructuralCustomization = StructuralCustomization(),
    val touch: TouchCustomization = TouchCustomization(),
    val visual: VisualCustomization = VisualCustomization(),
) {
    fun isDefault(): Boolean = structural.isDefault() && touch.isDefault() && visual.isDefault()

    fun sanitized(): KeyCustomizationEntry = KeyCustomizationEntry(
        target = target,
        structural = structural.sanitized(),
        touch = touch.sanitized(),
        visual = visual.sanitized(),
    )
}

/**
 * Preserves malformed or non-integer keys encountered during legacy v1 migration so nothing is
 * silently discarded.
 */
@Serializable
data class LegacyUnresolvedEntry(
    val rawKey: String,
    val rawJson: String,
    val reason: String,
)

/**
 * Versioned document schema (v2) for per-key customizations.
 */
@Serializable
data class KeyCustomizationDocument(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val entries: List<KeyCustomizationEntry> = emptyList(),
    val legacyUnresolved: List<LegacyUnresolvedEntry> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 2
    }

    fun isEmpty(): Boolean = entries.isEmpty() && legacyUnresolved.isEmpty()
}

/**
 * Backward-compatible visual per-key customization data class used by settings UI and v1 callers.
 *
 * Every field here belongs to [VisualCustomization]; layered structural and touch overrides live
 * in [KeyCustomizationEntry] inside [KeyCustomizationDocument].
 */
@Serializable
data class KeyCustomization(
    val paddingTop: Float = 0f,
    val paddingBottom: Float = 0f,
    val paddingLeft: Float = 0f,
    val paddingRight: Float = 0f,
    val heightFactor: Float = 1.0f,
    val widthFactor: Float = 1.0f,
) {
    fun isDefault(): Boolean =
        paddingTop == 0f && paddingBottom == 0f && paddingLeft == 0f && paddingRight == 0f &&
            heightFactor == 1.0f && widthFactor == 1.0f

    fun toVisual(): VisualCustomization = VisualCustomization(
        paddingTop = paddingTop,
        paddingBottom = paddingBottom,
        paddingLeft = paddingLeft,
        paddingRight = paddingRight,
        heightFactor = heightFactor,
        widthFactor = widthFactor,
    )

    companion object {
        fun fromVisual(visual: VisualCustomization): KeyCustomization = KeyCustomization(
            paddingTop = visual.paddingTop,
            paddingBottom = visual.paddingBottom,
            paddingLeft = visual.paddingLeft,
            paddingRight = visual.paddingRight,
            heightFactor = visual.heightFactor,
            widthFactor = visual.widthFactor,
        )
    }
}

/**
 * Manager for per-key customizations stored as JSON in preferences.
 */
object KeyCustomizationManager {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * The value of the customization preference when no key is customized.
     *
     * "Restore per-key defaults" stores exactly this, and nothing else. It clears the per-key
     * overrides only: row heights, region widths, spacing, boundary gaps, utility-row visibility,
     * the selected layout, subtype, theme, bottom offset and language are all separate preferences
     * and none of them is touched. A key with no override falls back to the canonical semantic
     * baseline as adjusted by its row's role settings, which is what it would have had if it had
     * never been customized.
     */
    const val NO_CUSTOMIZATIONS: String = "{}"

    /**
     * Parses either a v2 [KeyCustomizationDocument] or a legacy v1 `{ "<keyCode>": { ... } }`
     * JSON string into a normalized v2 [KeyCustomizationDocument].
     */
    fun parseDocument(jsonString: String): KeyCustomizationDocument {
        if (jsonString.isBlank() || jsonString == NO_CUSTOMIZATIONS || jsonString == "[]") {
            return KeyCustomizationDocument()
        }
        return try {
            val element = json.parseToJsonElement(jsonString)
            if (element !is JsonObject) {
                KeyCustomizationDocument()
            } else if (element.containsKey("schemaVersion") || element.containsKey("entries")) {
                json.decodeFromJsonElement<KeyCustomizationDocument>(element)
            } else {
                migrateLegacyV1(element)
            }
        } catch (_: Exception) {
            KeyCustomizationDocument()
        }
    }

    /**
     * Losslessly migrates a legacy v1 `{ "<keyCode>": { ... } }` JSON object into v2 entries.
     *
     * Legacy v1 values only ever modified `visibleBounds`, so they migrate strictly into the
     * [VisualCustomization] layer. Structural overrides are never fabricated from ambiguous legacy
     * keyCode-only entries.
     */
    fun migrateLegacyV1(root: JsonObject): KeyCustomizationDocument {
        val entries = mutableListOf<KeyCustomizationEntry>()
        val unresolved = mutableListOf<LegacyUnresolvedEntry>()

        for ((rawKey, valueElement) in root) {
            val code = rawKey.toIntOrNull()
            if (code == null) {
                unresolved.add(
                    LegacyUnresolvedEntry(
                        rawKey = rawKey,
                        rawJson = valueElement.toString(),
                        reason = "Non-integer legacy key code",
                    ),
                )
                continue
            }
            val obj = valueElement as? JsonObject
            if (obj == null) {
                unresolved.add(
                    LegacyUnresolvedEntry(
                        rawKey = rawKey,
                        rawJson = valueElement.toString(),
                        reason = "Legacy entry value is not a JSON object",
                    ),
                )
                continue
            }

            fun JsonObject.floatOrDefault(name: String, default: Float): Float {
                val parsed = (this[name] as? JsonPrimitive)?.content?.toFloatOrNull()
                return if (parsed != null && parsed.isFinite()) parsed else default
            }

            val visual = VisualCustomization(
                paddingTop = obj.floatOrDefault("paddingTop", 0f),
                paddingBottom = obj.floatOrDefault("paddingBottom", 0f),
                paddingLeft = obj.floatOrDefault("paddingLeft", 0f),
                paddingRight = obj.floatOrDefault("paddingRight", 0f),
                heightFactor = obj.floatOrDefault("heightFactor", 1.0f),
                widthFactor = obj.floatOrDefault("widthFactor", 1.0f),
            )
            if (!visual.isDefault()) {
                entries.add(
                    KeyCustomizationEntry(
                        target = CustomizationTarget(keyCode = code),
                        structural = StructuralCustomization(),
                        touch = TouchCustomization(),
                        visual = visual,
                    ),
                )
            }
        }

        return KeyCustomizationDocument(
            schemaVersion = KeyCustomizationDocument.CURRENT_SCHEMA_VERSION,
            entries = entries,
            legacyUnresolved = unresolved,
        )
    }

    /**
     * Serializes a [KeyCustomizationDocument] to JSON, returning [NO_CUSTOMIZATIONS] when empty.
     */
    fun toDocumentJson(doc: KeyCustomizationDocument): String {
        if (doc.isEmpty()) return NO_CUSTOMIZATIONS
        val normalized = if (doc.schemaVersion == KeyCustomizationDocument.CURRENT_SCHEMA_VERSION) {
            doc
        } else {
            doc.copy(schemaVersion = KeyCustomizationDocument.CURRENT_SCHEMA_VERSION)
        }
        return json.encodeToString(normalized)
    }

    /**
     * Resolves the highest-specificity customization entry matching a concrete key instance.
     *
     * Precedence:
     * 1. Exact [CustomizationTarget.itemInstanceId] match.
     * 2. Row-scoped [CustomizationTarget.rowId] + [CustomizationTarget.keyCode] match.
     * 3. General [CustomizationTarget.keyCode] match (no `itemInstanceId` or `rowId`).
     */
    fun findCustomization(
        doc: KeyCustomizationDocument,
        profileId: String,
        layoutId: String?,
        rowId: String,
        itemInstanceId: String,
        keyCode: Int,
    ): KeyCustomizationEntry? {
        if (doc.entries.isEmpty()) return null

        // Tier 1: exact itemInstanceId match (disambiguates duplicate keyCodes in the same row/keyboard)
        doc.entries
            .filter {
                it.target.itemInstanceId == itemInstanceId &&
                    it.target.matchesScope(profileId, layoutId) &&
                    (it.target.rowId == null || it.target.rowId == rowId) &&
                    (it.target.keyCode == null || it.target.keyCode == keyCode)
            }
            .maxByOrNull { it.target.scopeSpecificity() }
            ?.let { return it }

        // Tier 2: rowId + keyCode match
        doc.entries
            .filter {
                it.target.itemInstanceId == null &&
                    it.target.rowId == rowId &&
                    it.target.keyCode == keyCode &&
                    it.target.matchesScope(profileId, layoutId)
            }
            .maxByOrNull { it.target.scopeSpecificity() }
            ?.let { return it }

        // Tier 3: keyCode-only fallback
        doc.entries
            .filter {
                it.target.itemInstanceId == null &&
                    it.target.rowId == null &&
                    it.target.keyCode == keyCode &&
                    it.target.matchesScope(profileId, layoutId)
            }
            .maxByOrNull { it.target.scopeSpecificity() }
            ?.let { return it }

        return null
    }

    /**
     * Inserts, replaces, or removes a layered [KeyCustomizationEntry] by exact [CustomizationTarget].
     */
    fun setEntry(jsonString: String, entry: KeyCustomizationEntry): String {
        val doc = parseDocument(jsonString)
        val updated = doc.entries.toMutableList()
        val sanitized = entry.sanitized()
        val index = updated.indexOfFirst { it.target == sanitized.target }
        if (sanitized.isDefault()) {
            if (index >= 0) updated.removeAt(index)
        } else if (index >= 0) {
            updated[index] = sanitized
        } else {
            updated.add(sanitized)
        }
        return toDocumentJson(doc.copy(entries = updated))
    }

    /**
     * Parses a JSON string (v1 or v2) into a legacy map of KeyCode -> visual [KeyCustomization].
     */
    fun parseFromJson(jsonString: String): Map<Int, KeyCustomization> {
        val doc = parseDocument(jsonString)
        val map = LinkedHashMap<Int, KeyCustomization>()
        for (entry in doc.entries) {
            val code = entry.target.keyCode ?: continue
            if (entry.target.itemInstanceId == null && entry.target.rowId == null) {
                map[code] = KeyCustomization.fromVisual(entry.visual)
            } else if (!map.containsKey(code)) {
                map[code] = KeyCustomization.fromVisual(entry.visual)
            }
        }
        return map
    }

    /**
     * Serializes a map of KeyCode -> [KeyCustomization] to v2 JSON (or [NO_CUSTOMIZATIONS] if empty).
     */
    fun toJson(customizations: Map<Int, KeyCustomization>): String {
        val entries = customizations.mapNotNull { (code, custom) ->
            val visual = custom.toVisual().sanitized()
            if (visual.isDefault()) {
                null
            } else {
                KeyCustomizationEntry(
                    target = CustomizationTarget(keyCode = code),
                    visual = visual,
                )
            }
        }
        return toDocumentJson(KeyCustomizationDocument(entries = entries))
    }

    /**
     * Gets visual customization for a specific key code, or null if not set.
     */
    fun getForKey(jsonString: String, keyCode: Int): KeyCustomization? {
        return parseFromJson(jsonString)[keyCode]
    }

    /**
     * Updates visual customization for a specific key code while preserving any layered
     * structural/touch settings on that key's entry.
     */
    fun setForKey(jsonString: String, keyCode: Int, customization: KeyCustomization): String {
        val doc = parseDocument(jsonString)
        val updated = doc.entries.toMutableList()
        val index = updated.indexOfFirst {
            it.target.keyCode == keyCode &&
                it.target.itemInstanceId == null &&
                it.target.rowId == null &&
                it.target.profileId.isEmpty() &&
                it.target.layoutId == null
        }
        val existing = if (index >= 0) updated[index] else KeyCustomizationEntry(
            target = CustomizationTarget(keyCode = keyCode),
        )
        val next = existing.copy(visual = customization.toVisual().sanitized())
        if (next.isDefault()) {
            if (index >= 0) updated.removeAt(index)
        } else if (index >= 0) {
            updated[index] = next
        } else {
            updated.add(next)
        }
        return toDocumentJson(doc.copy(entries = updated))
    }

    /**
     * List of keys that can be customized in the UI.
     */
    val customizableKeys = listOf(
        CustomizableKey(32, "Space", "primary_action"),        // KeyCode.SPACE
        CustomizableKey(10, "Enter", "primary_action"),        // KeyCode.ENTER
        CustomizableKey(-11, "Shift", "alpha:2"),              // KeyCode.SHIFT
        CustomizableKey(-1, "Control", "coding_utility:0"),    // KeyCode.CTRL
        CustomizableKey(-7, "Backspace", "alpha:2"),           // KeyCode.DELETE
        CustomizableKey(-14, "Tab", "primary_action"),         // KeyCode.TAB
        CustomizableKey(-23, "Arrow Up", "coding_utility:0"),  // KeyCode.ARROW_UP
        CustomizableKey(-24, "Arrow Down", "coding_utility:0"),// KeyCode.ARROW_DOWN
        CustomizableKey(-21, "Arrow Left", "coding_utility:0"),// KeyCode.ARROW_LEFT
        CustomizableKey(-22, "Arrow Right", "coding_utility:0"),// KeyCode.ARROW_RIGHT
    )

    data class CustomizableKey(
        val code: Int,
        val label: String,
        val defaultRowId: String? = null,
    )
}
