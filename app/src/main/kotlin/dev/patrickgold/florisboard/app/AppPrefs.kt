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

package dev.patrickgold.florisboard.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import dev.patrickgold.florisboard.ime.text.gestures.GlideTrailShape
import androidx.compose.ui.platform.LocalConfiguration
import dev.patrickgold.florisboard.app.settings.theme.ColorPreferenceSerializer
import dev.patrickgold.florisboard.app.settings.theme.DisplayKbdAfterDialogs
import dev.patrickgold.florisboard.app.settings.theme.SnyggLevel
import dev.patrickgold.florisboard.app.setup.MicPermissionState
import dev.patrickgold.florisboard.app.setup.NotificationPermissionState
import dev.patrickgold.florisboard.app.setup.StoragePermissionState
import dev.patrickgold.florisboard.ime.clipboard.CLIPBOARD_HISTORY_NUM_GRID_COLUMNS_AUTO
import dev.patrickgold.florisboard.ime.clipboard.ClipboardSyncBehavior
import dev.patrickgold.florisboard.ime.core.DisplayLanguageNamesIn
import dev.patrickgold.florisboard.ime.core.Subtype
import dev.patrickgold.florisboard.ime.input.CapitalizationBehavior
import dev.patrickgold.florisboard.ime.input.HapticVibrationMode
import dev.patrickgold.florisboard.ime.input.InputFeedbackActivationMode
import dev.patrickgold.florisboard.ime.keyboard.IncognitoMode
import dev.patrickgold.florisboard.ime.keyboard.KeyboardProfile
import dev.patrickgold.florisboard.ime.keyboard.BoardShape
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullLook
import dev.patrickgold.florisboard.ime.keyboard.SpaceBarMode
import dev.patrickgold.florisboard.ime.landscapeinput.LandscapeInputUiMode
import dev.patrickgold.florisboard.ime.media.emoji.EmojiHairStyle
import dev.patrickgold.florisboard.ime.media.emoji.EmojiHistory
import dev.patrickgold.florisboard.ime.media.emoji.EmojiSkinTone
import dev.patrickgold.florisboard.ime.media.emoji.EmojiSuggestionType
import dev.patrickgold.florisboard.ime.nlp.SpellingLanguageMode
import dev.patrickgold.florisboard.ime.onehanded.OneHandedMode
import dev.patrickgold.florisboard.ime.smartbar.CandidatesDisplayMode
import dev.patrickgold.florisboard.ime.smartbar.ExtendedActionsPlacement
import dev.patrickgold.florisboard.ime.smartbar.IncognitoDisplayMode
import dev.patrickgold.florisboard.ime.smartbar.SmartbarLayout
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickAction
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickActionArrangement
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickActionJsonConfig
import dev.patrickgold.florisboard.ime.text.gestures.SwipeAction
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.key.KeyHintConfiguration
import dev.patrickgold.florisboard.ime.text.key.KeyHintMode
import dev.patrickgold.florisboard.ime.text.key.UtilityKeyAction
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import dev.patrickgold.florisboard.ime.theme.ThemeMode
import dev.patrickgold.florisboard.ime.theme.extCoreTheme
import dev.patrickgold.florisboard.lib.ext.ExtensionComponentName
import dev.patrickgold.florisboard.lib.observeAsTransformingState
import dev.patrickgold.florisboard.lib.util.VersionName
import dev.patrickgold.jetpref.datastore.annotations.Preferences
import dev.patrickgold.jetpref.datastore.jetprefDataStoreOf
import dev.patrickgold.jetpref.datastore.model.LocalTime
import dev.patrickgold.jetpref.datastore.model.PreferenceData
import dev.patrickgold.jetpref.datastore.model.PreferenceMigrationEntry
import dev.patrickgold.jetpref.datastore.model.PreferenceModel
import dev.patrickgold.jetpref.datastore.model.PreferenceType
import dev.patrickgold.jetpref.datastore.model.observeAsState
import dev.patrickgold.jetpref.material.ui.ColorRepresentation
import kotlinx.serialization.json.Json
import org.florisboard.lib.android.AndroidVersion
import org.florisboard.lib.android.isOrientationPortrait
import org.florisboard.lib.color.DEFAULT_GREEN

val FlorisPreferenceStore = jetprefDataStoreOf(FlorisPreferenceModel::class)

/**
 * Old global preference key to new Coding-scoped key, for the Stage 04 profile split.
 *
 * Derived from one list of suffixes so the migration targets cannot drift away from the keys
 * `FlorisPreferenceModel.Keyboard.Profile` actually declares — the two are built the same way. A
 * mismatch here would not fail to compile; it would silently rename a user's settings onto a key
 * nothing reads, which is why this is generated rather than typed out twice.
 */
internal val STAGE_04_PROFILE_SCOPED_KEYS: Map<String, String> = listOf(
    // Row visibility
    "number_row",
    "dev_row",
    "mod_rows_visible",
    // Overall keyboard height. The most arguably device-level entry in this list, but the solver
    // consumes it and a six-row Coding keyboard genuinely wants a different height from prose.
    "height_factor_portrait",
    "height_factor_landscape",
    // Solver geometry
    "alpha_key_width",
    "mod_key_width",
    "key_spacing_vertical",
    "key_spacing_horizontal",
    "bottom_row_height_factor",
    "alpha_row_height_factor",
    "mod_row_upper_gap",
    "mod_row_inner_gap",
    "mod_row_lower_gap",
    // Layout customization
    "key_customizations",
).associate { suffix ->
    "keyboard__$suffix" to "keyboard__${KeyboardProfile.CODING.id}__$suffix"
}

@Preferences
abstract class FlorisPreferenceModel : PreferenceModel() {
    companion object {
        const val NAME = "florisboard-app-prefs"
    }

    val clipboard = Clipboard()
    inner class Clipboard {
        val useInternalClipboard = boolean(
            key = "clipboard__use_internal_clipboard",
            default = true,
        )
        val syncToFloris = enum(
            key = "clipboard__sync_to_floris",
            default = ClipboardSyncBehavior.ALL_EVENTS,
        )
        val syncToSystem = enum(
            key = "clipboard__sync_to_system",
            default = ClipboardSyncBehavior.NO_EVENTS,
        )
        val suggestionEnabled = boolean(
            key = "clipboard__suggestion_enabled",
            default = true,
        )
        val suggestionTimeout = int(
            key = "clipboard__suggestion_timeout",
            default = 60,
        )
        val historyEnabled = boolean(
            key = "clipboard__history_enabled",
            default = true,
        )
        val historyNumGridColumnsPortrait = int(
            key = "clipboard__history_num_grid_columns_portrait",
            default = CLIPBOARD_HISTORY_NUM_GRID_COLUMNS_AUTO,
        )
        val historyNumGridColumnsLandscape = int(
            key = "clipboard__history_num_grid_columns_landscape",
            default = CLIPBOARD_HISTORY_NUM_GRID_COLUMNS_AUTO,
        )
        @Composable
        fun historyNumGridColumns(): PreferenceData<Int> {
            val configuration = LocalConfiguration.current
            return if (configuration.isOrientationPortrait()) {
                historyNumGridColumnsPortrait
            } else {
                historyNumGridColumnsLandscape
            }
        }
        val historyAutoCleanOldEnabled = boolean(
            key = "clipboard__history_auto_clean_old_enabled",
            default = false,
        )
        val historyAutoCleanOldAfter = int(
            key = "clipboard__history_auto_clean_old_after",
            default = 20,
        )
        val historyAutoCleanSensitiveEnabled = boolean(
            key = "clipboard__history_auto_clean_sensitive_enabled",
            default = false,
        )
        val historyAutoCleanSensitiveAfter = int(
            key = "clipboard__history_auto_clean_sensitive_after",
            default = 20,
        )
        val historySizeLimitEnabled = boolean(
            key = "clipboard__history_size_limit_enabled",
            default = true,
        )
        val historySizeLimit = int(
            key = "clipboard__history_size_limit",
            default = 20,
        )
        val historyHideOnPaste = boolean(
            key = "clipboard__history_hide_on_paste",
            default = false,
        )
        val historyHideOnNextTextField = boolean(
            key = "clipboard__history_hide_on_next_text_field",
            default = true,
        )
        val clearPrimaryClipAffectsHistoryIfUnpinned = boolean(
            key = "clipboard__clear_primary_clip_affects_history_if_unpinned",
            default = true,
        )
    }

    val correction = Correction()
    inner class Correction {
        val autoCapitalization = boolean(
            key = "correction__auto_capitalization",
            default = true,
        )
        val autoSpacePunctuation = boolean(
            key = "correction__auto_space_punctuation",
            default = false,
        )
        val doubleSpacePeriod = boolean(
            key = "correction__double_space_period",
            default = true,
        )
        val rememberCapsLockState = boolean(
            key = "correction__remember_caps_lock_state",
            default = false,
        )
        /**
         * Autocorrect inside raw input editors (terminals such as Termux, which report
         * inputType=NULL). Off: Sam asked on 2026-12-12 for no correction in Termux at all.
         * A terminal line is a command or a CLI prompt, the keyboard cannot read it back, and
         * a correction there is applied as invisible backspaces plus new text, which TUIs
         * render as stray characters and flicker. Turning it on also turns on terminal
         * suggestions; RawEditorCorrection still guards case and line shape if it is.
         */
        val rawEditorAutoCorrect = boolean(
            key = "correction__raw_editor_auto_correct",
            default = false,
        )
    }

    val devtools = Devtools()
    inner class Devtools {
        val enabled = boolean(
            key = "devtools__enabled",
            default = false,
        )
        val showPrimaryClip = boolean(
            key = "devtools__show_primary_clip",
            default = false,
        )
        val showInputStateOverlay = boolean(
            key = "devtools__show_input_state_overlay",
            default = false,
        )
        val showSpellingOverlay = boolean(
            key = "devtools__show_spelling_overlay",
            default = false,
        )
        val showInlineAutofillOverlay = boolean(
            key = "devtools__show_inline_autofill_overlay",
            default = false,
        )
        val showKeyTouchBoundaries = boolean(
            key = "devtools__show_touch_boundaries",
            default = false,
        )
        val showDragAndDropHelpers = boolean(
            key = "devtools__show_drag_and_drop_helpers",
            default = false,
        )
    }

    val dictionary = Dictionary()
    inner class Dictionary {
        val enableSystemUserDictionary = boolean(
            key = "suggestion__enable_system_user_dictionary",
            default = true,
        )
        val enableFlorisUserDictionary = boolean(
            key = "suggestion__enable_floris_user_dictionary",
            default = true,
        )
        val userDictionaryVaultUri = string(
            key = "dictionary__user_dictionary_vault_uri",
            default = "",
        )
    }

    val emoji = Emoji()
    inner class Emoji {
        val preferredSkinTone = enum(
            key = "emoji__preferred_skin_tone",
            default = EmojiSkinTone.DEFAULT,
        )
        val preferredHairStyle = enum(
            key = "emoji__preferred_hair_style",
            default = EmojiHairStyle.DEFAULT,
        )
        val historyEnabled = boolean(
            key = "emoji__history_enabled",
            default = true,
        )
        val historyData = custom(
            key = "emoji__history_data",
            default = EmojiHistory.Empty,
            serializer = EmojiHistory.Serializer,
        )
        val historyPinnedUpdateStrategy = enum(
            key = "emoji__history_pinned_update_strategy",
            default = EmojiHistory.UpdateStrategy.MANUAL_SORT_PREPEND,
        )
        val historyPinnedMaxSize = int(
            key = "emoji__history_pinned_max_size",
            default = EmojiHistory.MaxSizeUnlimited,
        )
        val historyRecentUpdateStrategy = enum(
            key = "emoji__history_recent_update_strategy",
            default = EmojiHistory.UpdateStrategy.AUTO_SORT_PREPEND,
        )
        val historyRecentMaxSize = int(
            key = "emoji__history_recent_max_size",
            default = 90,
        )
        val suggestionEnabled = boolean(
            key = "emoji__suggestion_enabled",
            default = true,
        )
        val suggestionType = enum(
            key = "emoji__suggestion_type",
            default = EmojiSuggestionType.LEADING_COLON,
        )
        val suggestionUpdateHistory = boolean(
            key = "emoji__suggestion_update_history",
            default = true,
        )
        val suggestionCandidateShowName = boolean(
            key = "emoji__suggestion_candidate_show_name",
            default = false,
        )
        val suggestionQueryMinLength = int(
            key = "emoji__suggestion_query_min_length",
            default = 3,
        )
        val suggestionCandidateMaxCount = int(
            key = "emoji__suggestion_candidate_max_count",
            default = 5,
        )
        /** One emoji on the smart bar for a whole typed word ("pizza" -> 🍕). OmniBoard. */
        val predictionEnabled = boolean(
            key = "emoji__prediction_enabled",
            default = true,
        )
    }

    val gestures = Gestures()
    inner class Gestures {
        val swipeUp = enum(
            key = "gestures__swipe_up",
            default = SwipeAction.SHIFT,
        )
        val swipeDown = enum(
            key = "gestures__swipe_down",
            default = SwipeAction.HIDE_KEYBOARD,
        )
        val swipeLeft = enum(
            key = "gestures__swipe_left",
            default = SwipeAction.SWITCH_TO_NEXT_SUBTYPE,
        )
        val swipeRight = enum(
            key = "gestures__swipe_right",
            default = SwipeAction.SWITCH_TO_PREV_SUBTYPE,
        )
        val spaceBarSwipeUp = enum(
            key = "gestures__space_bar_swipe_up",
            default = SwipeAction.NO_ACTION,
        )
        val spaceBarSwipeLeft = enum(
            key = "gestures__space_bar_swipe_left",
            default = SwipeAction.MOVE_CURSOR_LEFT,
        )
        val spaceBarSwipeRight = enum(
            key = "gestures__space_bar_swipe_right",
            default = SwipeAction.MOVE_CURSOR_RIGHT,
        )
        val spaceBarLongPress = enum(
            key = "gestures__space_bar_long_press",
            default = SwipeAction.SHOW_INPUT_METHOD_PICKER,
        )
        val deleteKeySwipeLeft = enum(
            key = "gestures__delete_key_swipe_left",
            default = SwipeAction.DELETE_CHARACTERS_PRECISELY,
        )
        val deleteKeyLongPress = enum(
            key = "gestures__delete_key_long_press",
            default = SwipeAction.DELETE_CHARACTER,
        )
        val swipeDistanceThreshold = int(
            key = "gestures__swipe_distance_threshold",
            default = 32,
        )
        val swipeVelocityThreshold = int(
            key = "gestures__swipe_velocity_threshold",
            default = 1900,
        )
    }

    val glide = Glide()
    inner class Glide {
        val enabled = boolean(
            key = "glide__enabled",
            default = true,
        )
        val showTrail = boolean(
            key = "glide__show_trail",
            default = true,
        )
        val trailDuration = int(
            key = "glide__trail_fade_duration",
            default = 200,
        )
        val trailColor = custom(
            key = "glide__trail_color",
            default = Color.Green,
            serializer = ColorPreferenceSerializer,
        )
        val trailShape = enum(
            key = "glide__trail_shape",
            default = GlideTrailShape.ROUND,
        )
        val trailWidth = int(
            key = "glide__trail_width",
            default = 10,
        )
        val showPreview = boolean(
            key = "glide__show_preview",
            default = true,
        )
        val previewRefreshDelay = int(
            key = "glide__preview_refresh_delay",
            default = 150,
        )
        val immediateBackspaceDeletesWord = boolean(
            key = "glide__immediate_backspace_deletes_word",
            default = true,
        )
    }

    val inputFeedback = InputFeedback()
    inner class InputFeedback {
        val audioEnabled = boolean(
            key = "input_feedback__audio_enabled",
            default = true,
        )
        val audioActivationMode = enum(
            key = "input_feedback__audio_activation_mode",
            default = InputFeedbackActivationMode.RESPECT_SYSTEM_SETTINGS,
        )
        val audioVolume = int(
            key = "input_feedback__audio_volume",
            default = 50,
        )
        val audioFeatKeyPress = boolean(
            key = "input_feedback__audio_feat_key_press",
            default = true,
        )
        val audioFeatKeyLongPress = boolean(
            key = "input_feedback__audio_feat_key_long_press",
            default = false,
        )
        val audioFeatKeyRepeatedAction = boolean(
            key = "input_feedback__audio_feat_key_repeated_action",
            default = false,
        )
        val audioFeatGestureSwipe = boolean(
            key = "input_feedback__audio_feat_gesture_swipe",
            default = false,
        )
        val audioFeatGestureMovingSwipe = boolean(
            key = "input_feedback__audio_feat_gesture_moving_swipe",
            default = false,
        )

        val hapticEnabled = boolean(
            key = "input_feedback__haptic_enabled",
            default = true,
        )
        val hapticActivationMode = enum(
            key = "input_feedback__haptic_activation_mode",
            default = InputFeedbackActivationMode.RESPECT_SYSTEM_SETTINGS,
        )
        val hapticVibrationMode = enum(
            key = "input_feedback__haptic_vibration_mode",
            default = HapticVibrationMode.USE_HAPTIC_FEEDBACK_INTERFACE,
        )
        val hapticVibrationDuration = int(
            key = "input_feedback__haptic_vibration_duration",
            default = 50,
        )
        val hapticVibrationStrength = int(
            key = "input_feedback__haptic_vibration_strength",
            default = 50,
        )
        val hapticFeatKeyPress = boolean(
            key = "input_feedback__haptic_feat_key_press",
            default = true,
        )
        val hapticFeatKeyLongPress = boolean(
            key = "input_feedback__haptic_feat_key_long_press",
            default = false,
        )
        val hapticFeatKeyRepeatedAction = boolean(
            key = "input_feedback__haptic_feat_key_repeated_action",
            default = true,
        )
        val hapticFeatGestureSwipe = boolean(
            key = "input_feedback__haptic_feat_gesture_swipe",
            default = false,
        )
        val hapticFeatGestureMovingSwipe = boolean(
            key = "input_feedback__haptic_feat_gesture_moving_swipe",
            default = true,
        )
    }

    val internal = Internal()
    inner class Internal {
        val homeIsBetaToolboxCollapsed = boolean(
            key = "internal__home_is_beta_toolbox_collapsed_040a01",
            default = false,
        )
        val isImeSetUp = boolean(
            key = "internal__is_ime_set_up",
            default = false,
        )
        val versionOnInstall = string(
            key = "internal__version_on_install",
            default = VersionName.DEFAULT_RAW,
        )
        val versionLastUse = string(
            key = "internal__version_last_use",
            default = VersionName.DEFAULT_RAW,
        )
        val versionLastChangelog = string(
            key = "internal__version_last_changelog",
            default = VersionName.DEFAULT_RAW,
        )
        val notificationPermissionState = enum(
            key = "internal__notification_permission_state",
            default = NotificationPermissionState.NOT_SET,
        )
        val micPermissionState = enum(
            key = "internal__mic_permission_state",
            default = MicPermissionState.NOT_SET,
        )
        val storagePermissionState = enum(
            key = "internal__storage_permission_state",
            default = StoragePermissionState.NOT_SET,
        )
    }

    val keyboard = Keyboard()
    inner class Keyboard {
        /**
         * Which [KeyboardProfile] the user is arranging. Persisted as the profile's id rather than
         * its enum name, and always read back through [KeyboardProfile.fromId] so an unrecognised
         * or corrupt value cannot stop the keyboard from coming up.
         */
        val activeProfileId = string(
            key = "keyboard__active_profile_id",
            default = KeyboardProfile.Default.id,
        )

        /**
         * Which layout pack the keyboard composes from, by the pack's own stable id.
         *
         * Deliberately its own preference rather than a field of the subtype or a property of the
         * profile. A pack is a serialized arrangement of semantic rows; a subtype is a language and
         * its component selection; a profile is an experience and its geometry. Collapsing the pack
         * into either of the others would mean a user could not keep one arrangement across two
         * languages, or two arrangements within one profile, and it would make the pack's identity
         * change whenever an unrelated setting did.
         *
         * Blank — the default, and the state of every install that has never applied a pack — means
         * no pack is selected and the keyboard composes from the bundled extension layouts, which is
         * what every install does today. `LayoutPackStore.restore` resolves this at startup and uses
         * the no-pack fallback when the named pack is missing, corrupt, invalid, or written by a
         * newer build. The stored id is retained so the failure remains diagnosable and a temporarily
         * unavailable file can be restored later.
         */
        val selectedLayoutPackId = string(
            key = "keyboard__selected_layout_pack_id",
            default = "",
        )

        /**
         * The geometry, row visibility, and key customization belonging to one profile.
         *
         * These were global preferences until Stage 04. Everything that stayed global did so
         * because it describes the device or the person rather than the keyboard being drawn —
         * window offsets, one-handed mode, hint behaviour, popup timing. Scoping something later is
         * additive; un-scoping it needs a second migration, so the split errs narrow.
         */
        inner class Profile(profileId: String) {
            /**
             * The Text profile is the LCARS Jefferies mockup's board, so its geometry defaults are the
             * reference's proportions measured with `tools/visual/measure.py`: keys about 1.74 times
             * as tall as they are wide and a black band between rows about 0.41 of the column pitch.
             * Coding keeps the stock defaults. Only defaults differ; a value the user sets wins.
             */
            private val isText = profileId == KeyboardProfile.TEXT.id
            /**
             * Retired 2026-12-19: Sam asked for no number row on either profile. Shift puts the
             * digits on the top row's plates instead (`HintRowPairing.Pairing.shiftHint`), so the
             * letters keep the room. Nothing in the app sets this any more, and a stored `true` is
             * reset by `migrate`. Still declared because the profile-scope migration and the layout
             * pack conditions name it.
             */
            val numberRow = boolean(
                key = "keyboard__${profileId}__number_row",
                default = false,
            )
            val devRow = boolean(
                key = "keyboard__${profileId}__dev_row",
                default = false,
            )
            val modRowsVisible = boolean(
                key = "keyboard__${profileId}__mod_rows_visible",
                default = true,
            )
            val heightFactorPortrait = int(
                key = "keyboard__${profileId}__height_factor_portrait",
                default = if (isText) 100 else 80,
            )
            val heightFactorLandscape = int(
                key = "keyboard__${profileId}__height_factor_landscape",
                default = 100,
            )
            val alphaKeyWidth = int(
                key = "keyboard__${profileId}__alpha_key_width",
                default = 100,
            )
            val modKeyWidth = int(
                key = "keyboard__${profileId}__mod_key_width",
                default = 100,
            )
            val keySpacingVertical = float(
                key = "keyboard__${profileId}__key_spacing_vertical",
                default = if (isText) 16.5f else 2.0f,
            )
            val keySpacingHorizontal = float(
                key = "keyboard__${profileId}__key_spacing_horizontal",
                default = if (isText) 5.0f else 2.0f,
            )
            val bottomRowHeightFactor = int(
                key = "keyboard__${profileId}__bottom_row_height_factor",
                default = 75,
            )
            val alphaRowHeightFactor = int(
                key = "keyboard__${profileId}__alpha_row_height_factor",
                default = if (isText) 135 else 100,
            )
            val numberRowHeightIndependent = boolean(
                key = "keyboard__${profileId}__number_row_height_independent",
                default = false,
            )
            val numberRowHeightFactor = int(
                key = "keyboard__${profileId}__number_row_height_factor",
                default = 75,
            )
            val primaryActionRowHeightIndependent = boolean(
                key = "keyboard__${profileId}__primary_action_row_height_independent",
                default = false,
            )
            val primaryActionRowHeightFactor = int(
                key = "keyboard__${profileId}__primary_action_row_height_factor",
                default = 100,
            )
            val primaryActionRowInsetHorizontal = int(
                key = "keyboard__${profileId}__primary_action_row_inset_horizontal",
                default = 0,
            )
            val primaryActionKeySpacingIndependent = boolean(
                key = "keyboard__${profileId}__primary_action_key_spacing_independent",
                default = false,
            )
            val primaryActionKeySpacingVertical = float(
                key = "keyboard__${profileId}__primary_action_key_spacing_vertical",
                default = 2.0f,
            )
            val primaryActionKeySpacingHorizontal = float(
                key = "keyboard__${profileId}__primary_action_key_spacing_horizontal",
                default = 2.0f,
            )
            val primaryActionRowGapAbove = int(
                key = "keyboard__${profileId}__primary_action_row_gap_above",
                default = 0,
            )
            val primaryActionRowGapBelow = int(
                key = "keyboard__${profileId}__primary_action_row_gap_below",
                default = 0,
            )
            val modRowUpperGap = int(
                key = "keyboard__${profileId}__mod_row_upper_gap",
                default = 0,
            )
            val modRowInnerGap = int(
                key = "keyboard__${profileId}__mod_row_inner_gap",
                default = 0,
            )
            val modRowLowerGap = int(
                key = "keyboard__${profileId}__mod_row_lower_gap",
                default = 0,
            )
            val keyCustomizations = string(
                key = "keyboard__${profileId}__key_customizations",
                default = "{}",
            )
        }

        val textProfile = Profile(KeyboardProfile.TEXT.id)
        val codingProfile = Profile(KeyboardProfile.CODING.id)

        /** The scoped block belonging to [profile]. Total over [KeyboardProfile]. */
        fun profile(profile: KeyboardProfile): Profile = when (profile) {
            KeyboardProfile.TEXT -> textProfile
            KeyboardProfile.CODING -> codingProfile
        }

        /**
         * The profile in effect right now. Never throws and never returns a profile that has no
         * runtime behind it — see [KeyboardProfile.fromId].
         */
        fun activeProfile(): KeyboardProfile = KeyboardProfile.fromId(activeProfileId.get())

        /** The scoped block in effect right now. */
        fun activeProfilePrefs(): Profile = profile(activeProfile())

        val hintedNumberRowEnabled = boolean(
            key = "keyboard__hinted_number_row_enabled",
            default = true,
        )
        val hintedNumberRowMode = enum(
            key = "keyboard__hinted_number_row_mode",
            default = KeyHintMode.SMART_PRIORITY,
        )
        val hintedSymbolsEnabled = boolean(
            key = "keyboard__hinted_symbols_enabled",
            default = true,
        )
        val hintedSymbolsMode = enum(
            key = "keyboard__hinted_symbols_mode",
            default = KeyHintMode.SMART_PRIORITY,
        )
        val keyHintsVisible = boolean(
            key = "keyboard__key_hints_visible",
            default = false,
        )
        val utilityKeyEnabled = boolean(
            key = "keyboard__utility_key_enabled",
            default = true,
        )
        val utilityKeyAction = enum(
            key = "keyboard__utility_key_action",
            default = UtilityKeyAction.DYNAMIC_SWITCH_LANGUAGE_EMOJIS,
        )
        /**
         * How the daily board arranges its terminal keys (see [BoardShape]). Global rather than
         * per profile: it only changes the Coding board.
         */
        val boardShape = enum(
            key = "keyboard__board",
            default = BoardShape.Default,
        )
        /** The hull board's colours and typeface (see [HullLook]). */
        val hullLook = enum(
            key = "keyboard__hull_look",
            default = HullLook.Default,
        )
        val spaceBarMode = enum(
            key = "keyboard__space_bar_display_mode",
            default = SpaceBarMode.NOTHING,
        )
        val capitalizationBehavior = enum(
            key = "keyboard__capitalization_behavior",
            default = CapitalizationBehavior.CAPSLOCK_BY_DOUBLE_TAP,
        )
        val fontSizeMultiplierPortrait = int(
            key = "keyboard__font_size_multiplier_portrait",
            default = 100,
        )
        val fontSizeMultiplierLandscape = int(
            key = "keyboard__font_size_multiplier_landscape",
            default = 100,
        )
        val oneHandedMode = enum(
            key = "keyboard__one_handed_mode",
            default = OneHandedMode.END,
        )
        val oneHandedModeEnabled = boolean(
            key = "keyboard__one_handed_mode_enabled",
            default = false,
        )
        val oneHandedModeScaleFactor = int(
            key = "keyboard__one_handed_mode_scale_factor",
            default = 87,
        )
        val landscapeInputUiMode = enum(
            key = "keyboard__landscape_input_ui_mode",
            default = LandscapeInputUiMode.DYNAMICALLY_SHOW,
        )
        // Geometry, row visibility, and key customization moved into `Profile` in Stage 04; their
        // former global keys are renamed into Coding scope by `migrate` below. What is left here is
        // global on purpose — it describes the device or the person, not the keyboard being drawn.
        //
        // The four per-region spacing preferences `keyboard__alpha_spacing_{vertical,horizontal}`
        // and `keyboard__mod_spacing_{vertical,horizontal}` were declared here until Stage 03,
        // where they were removed as dead. A comment then claimed their persisted entries survived
        // for Stage 07 to read. That was wrong: `DataStore.loadAndUpdate` seeds its map from
        // `declaredPreferenceEntries` and drops any key it does not recognise, so those entries are
        // discarded on the first write after the declarations went away. Stage 07 has no old values
        // to migrate, which matches the Stage 03 decision that historical geometry is forensic
        // evidence rather than a migration seed.
        val bottomOffsetPortrait = int(
            key = "keyboard__bottom_offset_portrait",
            default = 0,
        )
        val bottomOffsetLandscape = int(
            key = "keyboard__bottom_offset_landscape",
            default = 0,
        )
        val popupEnabled = boolean(
            key = "keyboard__popup_enabled",
            default = true,
        )
        val mergeHintPopupsEnabled = boolean(
            key = "keyboard__merge_hint_popups_enabled",
            default = false,
        )
        val longPressDelay = int(
            key = "keyboard__long_press_delay",
            default = 200,
        )
        val spaceBarSwitchesToCharacters = boolean(
            key = "keyboard__space_bar_switches_to_characters",
            default = true,
        )
        val incognitoDisplayMode = enum(
            key = "keyboard__incognito_indicator",
            default = IncognitoDisplayMode.DISPLAY_BEHIND_KEYBOARD,
        )

        fun keyHintConfiguration(): KeyHintConfiguration {
            return KeyHintConfiguration(
                numberHintMode = when {
                    hintedNumberRowEnabled.get() -> hintedNumberRowMode.get()
                    else -> KeyHintMode.DISABLED
                },
                symbolHintMode = when {
                    hintedSymbolsEnabled.get() -> hintedSymbolsMode.get()
                    else -> KeyHintMode.DISABLED
                },
                mergeHintPopups = mergeHintPopupsEnabled.get(),
            )
        }

        @Composable
        fun fontSizeMultiplier(): Float {
            val configuration = LocalConfiguration.current
            val oneHandedModeEnabled by oneHandedModeEnabled.observeAsState()
            val oneHandedModeFactor by oneHandedModeScaleFactor.observeAsTransformingState { it / 100.0f }
            val fontSizeMultiplierBase by if (configuration.isOrientationPortrait()) {
                fontSizeMultiplierPortrait
            } else {
                fontSizeMultiplierLandscape
            }.observeAsTransformingState { it / 100.0f }
            val fontSizeMultiplier = fontSizeMultiplierBase * if (oneHandedModeEnabled && configuration.isOrientationPortrait()) {
                oneHandedModeFactor
            } else {
                1.0f
            }
            return fontSizeMultiplier
        }
    }

    val localization = Localization()
    inner class Localization {
        val displayLanguageNamesIn = enum(
            key = "localization__display_language_names_in",
            default = DisplayLanguageNamesIn.SYSTEM_LOCALE,
        )
        val displayKeyboardLabelsInSubtypeLanguage = boolean(
            key = "localization__display_keyboard_labels_in_subtype_language",
            default = false,
        )
        val activeSubtypeId = long(
            key = "localization__active_subtype_id",
            default = Subtype.DEFAULT.id,
        )
        val subtypes = string(
            key = "localization__subtypes",
            default = "[]",
        )
    }

    val other = Other()
    inner class Other {
        val settingsTheme = enum(
            key = "other__settings_theme",
            default = AppTheme.AUTO,
        )
        val accentColor = custom(
            key = "other__accent_color",
            default = when (AndroidVersion.ATLEAST_API31_S) {
                true -> Color.Unspecified
                false -> DEFAULT_GREEN
            },
            serializer = ColorPreferenceSerializer,
        )
        val settingsLanguage = string(
            key = "other__settings_language",
            default = "auto",
        )
        val showAppIcon = boolean(
            key = "other__show_app_icon",
            default = true,
        )
    }

    val physicalKeyboard = PhysicalKeyboard()
    inner class PhysicalKeyboard {
        val showOnScreenKeyboard = boolean(
            key = "physical_keyboard__show_on_screen_keyboard",
            default = false,
        )
    }

    val smartbar = Smartbar()
    inner class Smartbar {
        val enabled = boolean(
            key = "smartbar__enabled",
            default = true,
        )
        val layout = enum(
            key = "smartbar__layout",
            default = SmartbarLayout.SUGGESTIONS_ACTIONS_SHARED,
        )
        val actionArrangement = custom(
            key = "smartbar__action_arrangement",
            default = QuickActionArrangement.Default,
            serializer = QuickActionArrangement.Serializer,
        )
        val flipToggles = boolean(
            key = "smartbar__flip_toggles",
            default = false,
        )
        val sharedActionsExpanded = boolean(
            key = "smartbar__shared_actions_expanded",
            default = false,
        )
        @Deprecated("Always enabled due to UX issues")
        val sharedActionsAutoExpandCollapse = boolean(
            key = "smartbar__shared_actions_auto_expand_collapse",
            default = true,
        )
        val sharedActionsExpandWithAnimation = boolean(
            key = "smartbar__shared_actions_expand_with_animation",
            default = true,
        )
        val extendedActionsExpanded = boolean(
            key = "smartbar__extended_actions_expanded",
            default = false,
        )
        val extendedActionsPlacement = enum(
            key = "smartbar__extended_actions_placement",
            default = ExtendedActionsPlacement.ABOVE_CANDIDATES,
        )
        val phraseRowEnabled = boolean(
            key = "smartbar__phrase_row_enabled",
            default = true,
        )
    }

    val spelling = Spelling()
    inner class Spelling {
        val languageMode = enum(
            key = "spelling__language_mode",
            default = SpellingLanguageMode.USE_KEYBOARD_SUBTYPES,
        )
        val useContacts = boolean(
            key = "spelling__use_contacts",
            default = true,
        )
        val useUdmEntries = boolean(
            key = "spelling__use_udm_entries",
            default = true,
        )
    }

    val suggestion = Suggestion()
    inner class Suggestion {
        val api30InlineSuggestionsEnabled = boolean(
            key = "suggestion__api30_inline_suggestions_enabled",
            default = true,
        )
        val enabled = boolean(
            key = "suggestion__enabled",
            default = true,
        )
        val displayMode = enum(
            key = "suggestion__display_mode",
            default = CandidatesDisplayMode.DYNAMIC_SCROLLABLE,
        )
        val blockPossiblyOffensive = boolean(
            key = "suggestion__block_possibly_offensive",
            default = true,
        )
        val neuralScorerShadow = boolean(
            key = "suggestion__neural_scorer_shadow",
            default = true,
        )
        val useNeuralScorer = boolean(
            key = "suggestion__use_neural_scorer",
            default = false,
        )
        val neuralThreshold = float(
            key = "suggestion__neural_threshold",
            default = 0.30f,
        )
        val incognitoMode = enum(
            key = "suggestion__incognito_mode",
            default = IncognitoMode.DYNAMIC_ON_OFF,
        )
        // Internal pref
        val forceIncognitoModeFromDynamic = boolean(
            key = "suggestion__force_incognito_mode_from_dynamic",
            default = false,
        )
    }

    val theme = Theme()
    inner class Theme {
        val mode = enum(
            key = "theme__mode",
            default = ThemeMode.FOLLOW_SYSTEM,
        )
        val dayThemeId = custom(
            key = "theme__day_theme_id",
            default = extCoreTheme("lcars_neon"),
            serializer = ExtensionComponentName.Serializer,
        )
        val nightThemeId = custom(
            key = "theme__night_theme_id",
            default = extCoreTheme("lcars_neon"),
            serializer = ExtensionComponentName.Serializer,
        )
        val accentColor = custom(
            key = "theme__accent_color",
            default = when (AndroidVersion.ATLEAST_API31_S) {
                true -> Color.Unspecified
                false -> DEFAULT_GREEN
            },
            serializer = ColorPreferenceSerializer,
        )
        val sunriseTime = localTime(
            key = "theme__sunrise_time",
            default = LocalTime(6, 0),
        )
        val sunsetTime = localTime(
            key = "theme__sunset_time",
            default = LocalTime(18, 0),
        )
        val editorColorRepresentation = enum(
            key = "theme__editor_color_representation",
            default = ColorRepresentation.HEX,
        )
        val editorDisplayKbdAfterDialogs = enum(
            key = "theme__editor_display_kbd_after_dialogs",
            default = DisplayKbdAfterDialogs.REMEMBER,
        )
        val editorLevel = enum(
            key = "theme__editor_level",
            default = SnyggLevel.ADVANCED,
        )
        /**
         * How opaque the keyboard's own background plate is, as a percentage.
         *
         * Every bundled theme paints `window.background` with an opaque colour, so the keyboard sits
         * on a solid plate whatever is behind it. This scales that colour's alpha at the stylesheet
         * seam, which is the one place all three readers of the window background agree on.
         *
         * 100 is the default and leaves the theme exactly as authored. Lower values are visual only:
         * `FlorisImeService.onComputeInsets` still claims the whole keyboard region as touchable, so
         * a see-through keyboard does not become a tap-through one.
         */
        val windowBackgroundOpacity = int(
            key = "theme__window_background_opacity",
            default = 100,
        )

        /**
         * The backdrop drawn behind the key field, independent of the theme. Stored as a
         * [dev.patrickgold.florisboard.ime.theme.backdrop.BackdropId] string and always read back
         * through `BackdropId.parse`, so a missing file or unknown id falls back to no backdrop.
         * Blank, the default, draws nothing and leaves the theme exactly as it was.
         */
        val backdropId = string(
            key = "theme__backdrop_id",
            default = "",
        )
        /** How strongly the backdrop shows over the theme's chassis colour, 0-100. */
        val backdropOpacity = int(
            key = "theme__backdrop_opacity",
            default = 60,
        )
        /**
         * Board motion: the sweep that lights the keys when the keyboard opens, the plates changing
         * over on the Text/Code switch, the delete grille meter and the spacebar typing rhythm.
         */
        val boardMotion = boolean(
            key = "theme__board_motion",
            default = true,
        )
        /** Now and then, while the board sits idle, a faint cyan ring spreads from the spacebar. */
        val idlePulse = boolean(
            key = "theme__idle_pulse",
            default = true,
        )
        /** Play animated GIF/WebP backdrops instead of showing their first frame. */
        val backdropAnimate = boolean(
            key = "theme__backdrop_animate",
            default = true,
        )
        /**
         * Hue shift per image backdrop, as `id=degrees` pairs; see
         * [dev.patrickgold.florisboard.ime.theme.backdrop.BackdropHue]. Blank means every backdrop
         * shows its original colours.
         */
        val backdropHueShifts = string(
            key = "theme__backdrop_hue_shifts",
            default = "",
        )

        /**
         * The key skin: textures that replace the theme's key surfaces, one per key slot. Stored
         * as a [dev.patrickgold.florisboard.ime.theme.keyskin.KeySkinId] string and read back
         * through `KeySkinId.parse`. Blank, the default, leaves the theme's keys untouched.
         */
        val keySkinId = string(
            key = "theme__key_skin_id",
            default = "",
        )
    }

    override fun migrate(entry: PreferenceMigrationEntry): PreferenceMigrationEntry {
        return when (entry.key) {

            // The com.brokentooth.lcars theme extension was a stale fork of the
            // themes already shipped in org.florisboard.themes. It was removed and
            // its two unique themes (neon_synthwave, vaporwave) were moved into the
            // canonical extension under the same component ids. A stored theme id
            // pointing at the removed extension resolves to no extension, and
            // ThemeManager silently leaves the previous theme in place rather than
            // reporting a load failure, so rewrite the extension id here.
            // Keep migration rule until: 0.7 dev cycle
            "theme__day_theme_id", "theme__night_theme_id" -> {
                if (entry.rawValue.startsWith("com.brokentooth.lcars:")) {
                    entry.transform(
                        rawValue = entry.rawValue.replaceFirst(
                            "com.brokentooth.lcars:",
                            "org.florisboard.themes:",
                        ),
                    )
                } else {
                    entry.keepAsIs()
                }
            }

            // Stage 04 — move the formerly global geometry, row visibility, and key customization
            // preferences into Coding scope, so Text can later be tuned without disturbing them.
            //
            // An upgrading user keeps their exact current keyboard: every old key is renamed, not
            // reset, and Coding is the default profile. A fresh install has none of these keys on
            // disk, so nothing runs and the scoped declarations supply their own defaults. Text
            // starts from those defaults rather than inheriting Coding's tuning, which is the point
            // of the split.
            //
            // This is idempotent by construction rather than by a version counter: `transform`
            // renames the entry, so after one pass the old key no longer exists on disk and no rule
            // below can match again. Adding a version int would create a second, redundant source
            // of truth for whether the migration has run.
            //
            // Keep migration rules until: 0.7 dev cycle
            in STAGE_04_PROFILE_SCOPED_KEYS -> {
                entry.transform(key = STAGE_04_PROFILE_SCOPED_KEYS.getValue(entry.key))
            }

            // Migrate media prefs to emoji prefs
            // Keep migration rule until: 0.6 dev cycle
            "media__emoji_recently_used" -> {
                val emojiValues = entry.rawValue.split(";")
                val recent = emojiValues.map {
                    dev.patrickgold.florisboard.ime.media.emoji.Emoji(it, "", emptyList())
                }
                val data = EmojiHistory(emptyList(), recent)
                entry.transform(key = "emoji__history_data", rawValue = Json.encodeToString(data))
            }
            "media__emoji_recently_used_max_size" -> {
                entry.transform(key = "emoji__history_recent_max_size")
            }

            // Migrate advanced prefs to other prefs
            // Keep migration rules until: 0.7 dev cycle
            "advanced__settings_theme" -> {
                entry.transform(key = "other__settings_theme")
            }
            "advanced__accent_color" -> {
                entry.transform(key = "other__accent_color")
            }
            "advanced__settings_language" -> {
                entry.transform(key = "other__settings_language")
            }
            "advanced__show_app_icon" -> {
                entry.transform(key = "other__show_app_icon")
            }
            "advanced__incognito_mode" -> {
                entry.transform(key = "suggestion__incognito_mode")
            }
            "advanced__force_incognito_mode_from_dynamic" -> {
                entry.transform(key = "suggestion__force_incognito_mode_from_dynamic")
            }
            // Migrate clipboard suggestion prefs to clipboard
            // Keep migration rules until: 0.7 dev cycle
            "suggestion__clipboard_content_enabled" -> {
                entry.transform(key = "clipboard__suggestion_enabled")
            }
            "suggestion__clipboard_content_timeout" -> {
                entry.transform(key = "clipboard__suggestion_timeout")
            }

            // The number row was retired for Shift-to-digits plates. Its Σ toggle key and settings
            // switch are gone, so a stored `true` would leave a row nobody can switch off.
            "keyboard__${KeyboardProfile.CODING.id}__number_row",
            "keyboard__${KeyboardProfile.TEXT.id}__number_row" -> {
                entry.reset()
            }

            // The hull became the default board on 2026-12-22. A shape chosen before that is dropped
            // once, so the hull shows; `keyboard__board` holds whatever is picked from then on.
            "keyboard__board_shape" -> {
                entry.reset()
            }

            // Three looks were redrawn on 2026-12-24 and renamed after what they became.
            "keyboard__hull_look" -> {
                val renamed = HullLook.renamed(entry.rawValue)
                if (renamed != null) entry.transform(rawValue = renamed.name) else entry.keepAsIs()
            }

            //Migrate one hand mode prefs keep until: 0.7 dev cycle
            "keyboard__one_handed_mode" -> {
                if (entry.rawValue == "OFF") {
                    entry.reset()
                } else {
                    entry.keepAsIs()
                }
            }
            "smartbar__action_arrangement" -> {
                fun migrateAction(action: QuickAction): QuickAction {
                    return if (action is QuickAction.InsertKey && action.data.code == KeyCode.COMPACT_LAYOUT_TO_RIGHT) {
                        action.copy(TextKeyData.TOGGLE_COMPACT_LAYOUT)
                    } else {
                        action
                    }
                }

                val arrangement = QuickActionJsonConfig.decodeFromString<QuickActionArrangement>(entry.rawValue)
                var newArrangement = arrangement.copy(
                    stickyAction = arrangement.stickyAction?.let{ migrateAction(it) },
                    dynamicActions = arrangement.dynamicActions.map { migrateAction(it) },
                    hiddenActions = arrangement.hiddenActions.map { migrateAction(it) },
                )
                if (QuickAction.InsertKey(TextKeyData.LANGUAGE_SWITCH) !in newArrangement) {
                    newArrangement = newArrangement.copy(
                        dynamicActions = newArrangement.dynamicActions.plus(QuickAction.InsertKey(TextKeyData.LANGUAGE_SWITCH))
                    )
                }
                if (QuickAction.InsertKey(TextKeyData.FORWARD_DELETE) !in newArrangement) {
                    newArrangement = newArrangement.copy(
                        dynamicActions = newArrangement.dynamicActions.plus(QuickAction.InsertKey(TextKeyData.FORWARD_DELETE))
                    )
                }
                val json = QuickActionJsonConfig.encodeToString(newArrangement.distinct())
                entry.transform(rawValue = json)
            }

            // Migrate theme editor fine-tuning
            // Keep migration rule until: 0.6 dev cycle
            "theme__editor_display_colors_as" -> {
                val colorRepresentation = when (entry.rawValue) {
                    "RGBA" -> ColorRepresentation.RGB
                    else -> ColorRepresentation.HEX
                }
                entry.transform(
                    key = "theme__editor_color_representation",
                    rawValue = colorRepresentation.name,
                )
            }

            // Migrate clipboard history pref names
            // Keep migration rules until: 0.7 dev cycle
            "clipboard__sync_to_floris", "clipboard__sync_to_system" -> {
                entry.transform(
                    type = PreferenceType.string(),
                    rawValue = when (entry.rawValue) {
                        "true" -> ClipboardSyncBehavior.ALL_EVENTS
                        else -> ClipboardSyncBehavior.NO_EVENTS
                    }.name,
                )
            }
            "clipboard__num_history_grid_columns_portrait" -> {
                entry.transform(key = "clipboard__history_num_grid_columns_portrait")
            }
            "clipboard__num_history_grid_columns_landscape" -> {
                entry.transform(key = "clipboard__history_num_grid_columns_landscape")
            }
            "clipboard__clean_up_old" -> {
                entry.transform(key = "clipboard__history_auto_clean_old_enabled")
            }
            "clipboard__clean_up_after" -> {
                entry.transform(key = "clipboard__history_auto_clean_old_after")
            }
            "clipboard__auto_clean_sensitive" -> {
                entry.transform(key = "clipboard__history_auto_clean_sensitive_enabled")
            }
            "clipboard__auto_clean_sensitive_after" -> {
                entry.transform(key = "clipboard__history_auto_clean_sensitive_after")
            }
            "clipboard__limit_history_size" -> {
                entry.transform(key = "clipboard__history_size_limit_enabled")
            }
            "clipboard__max_history_size" -> {
                entry.transform(key = "clipboard__history_size_limit")
            }
            "clipboard__clear_primary_clip_deletes_last_item" -> {
                entry.transform(key = "clipboard__clear_primary_clip_affects_history_if_unpinned")
            }

            // Default: keep entry
            else -> entry.keepAsIs()
        }
    }
}
