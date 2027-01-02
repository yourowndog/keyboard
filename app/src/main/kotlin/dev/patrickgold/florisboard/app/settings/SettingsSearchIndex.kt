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

import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.Routes

/**
 * One searchable control: the page [route] opens, the label shown in results, which panel it
 * belongs to, and extra words people might type for it (synonyms, old FlorisBoard names).
 *
 * A result must name something the user then sees, so [inMore] unfolds the page's More section, and
 * a control that only shows once another one is set is listed in that one's [covers]: searching for
 * it finds the control that brings it up. SettingsMapTest fails when a page gains a control that is
 * missing here.
 */
data class SettingsSearchEntry(
    val labelRes: Int,
    val panelRes: Int,
    val route: Any,
    val keywords: String = "",
    val inMore: Boolean = false,
    val covers: List<Int> = emptyList(),
)

object SettingsSearchIndex {
    private class Page(
        private val panelRes: Int,
        private val route: Any,
        private val into: MutableList<SettingsSearchEntry>,
    ) {
        fun on(labelRes: Int, keywords: String = "", covers: List<Int> = emptyList()) {
            into.add(SettingsSearchEntry(labelRes, panelRes, route, keywords, inMore = false, covers))
        }

        fun more(labelRes: Int, keywords: String = "", covers: List<Int> = emptyList()) {
            into.add(SettingsSearchEntry(labelRes, panelRes, route, keywords, inMore = true, covers))
        }
    }

    private fun MutableList<SettingsSearchEntry>.page(panelRes: Int, route: Any, block: Page.() -> Unit) {
        Page(panelRes, route, this).block()
    }

    val entries: List<SettingsSearchEntry> = buildList {
        // Look
        page(R.string.settings__look__title, Routes.Settings.Theme) {
            on(
                R.string.pref__keyboard__hull_look__label,
                "theme, colour, color, ops, pulsar, matrix, brimstone, noir, vapor, hull",
            )
            on(R.string.pref__theme__day, "theme, colour, color, lcars, light")
            on(R.string.pref__theme__night, "theme, dark, jefferies, lcars, colour, color")
            on(
                R.string.pref__theme__mode__label,
                "day, night, auto, sunrise, sunset",
                covers = listOf(
                    R.string.pref__theme__sunrise_time__label,
                    R.string.pref__theme__sunset_time__label,
                ),
            )
            on(R.string.pref__theme__backdrop__label, "background, wallpaper, gif, image, picture, photo, import")
            on(R.string.pref__theme__backdrop__opacity, "background, wallpaper, dim, opacity, transparent")
            on(R.string.pref__theme__backdrop__animate, "background, wallpaper, gif, motion")
            on(R.string.pref__theme__backdrop__hue, "hue, tint, recolour, recolor, colour shift, color shift, gif")
            on(R.string.pref__theme__key_skin__label, "key skin, texture, keycap, sci-fi, plate")
            on(R.string.pref__theme__board_motion, "animation, sweep, shimmer")
            on(R.string.pref__theme__idle_pulse, "animation, ring, glow")
            on(R.string.pref__keyboard__font_size_multiplier__label, "text size, font, letters, bigger")
            on(R.string.pref__keyboard__popup_enabled__label, "popup, preview, bubble, highlight")
            on(R.string.pref__theme__window_background_opacity__label, "transparent, opacity, see through")
        }
        // Theme files
        page(R.string.settings__look__title, Routes.Ext.List) {
            on(
                R.string.ext__list__ext_theme,
                "edit, delete, export, extension, addon, plugin",
                covers = listOf(
                    R.string.ext__list__import__title,
                ),
            )
        }
        // Layout
        page(R.string.settings__layout__title, Routes.Settings.Keyboard) {
            on(R.string.settings__layout__title, "text, code, coding, profile, switch keyboard, hint")
            on(
                R.string.pref__keyboard__board_shape__label,
                "classic, hull, joystick, center band, five rows, arrows, board",
                covers = listOf(
                    R.string.pref__keyboard__number_row_height_independent__label,
                    R.string.pref__keyboard__number_row_height__label,
                ),
            )
            on(R.string.pref__keyboard__hinted_number_row__label, "digits, hint, long press, hold")
            on(R.string.pref__keyboard__hinted_symbols__label, "hint, plates, long press, hold, punctuation")
            on(R.string.pref__keyboard__merge_hint_popups_enabled__label, "popup, hint, long press, hold")
            on(R.string.pref__keyboard__space_bar_mode__label, "spacebar, name")
            on(R.string.pref__keyboard__space_bar_switches_to_characters__label, "spacebar, symbols")
            more(R.string.settings__localization__title, "language, layout, subtype, qwerty, locale")
            more(R.string.pref__keyboard__hinted_number_row_mode__label, "priority, accent, hint, long press")
            more(R.string.pref__keyboard__hinted_symbols_mode__label, "priority, accent, hint, long press")
            more(R.string.pref__keyboard__landscape_input_ui_mode__label, "fullscreen, sideways, rotate")
        }
        // Size and spacing
        page(R.string.settings__layout__title, Routes.Settings.KeyboardGeometry) {
            on(R.string.settings__keyboard_geometry__title, "geometry, height, width, bigger, smaller, gap")
            on(R.string.pref__keyboard__height_factor__label, "size, taller, shorter, bigger")
            on(R.string.pref__keyboard__height_factor_landscape__label, "size, taller, shorter, bigger")
            on(R.string.pref__keyboard__key_spacing__label, "gap, tighter, wider")
            on(R.string.pref__keyboard__alpha_row_height__label, "size, taller, alpha")
            on(R.string.pref__keyboard__alpha_key_width__label, "size, narrow, wide, alpha")
            on(
                R.string.pref__keyboard__primary_action_row_height_independent__label,
                "spacebar, size",
                covers = listOf(
                    R.string.pref__keyboard__primary_action_row_height__label,
                ),
            )
            on(R.string.pref__keyboard__primary_action_row_inset__label, "spacebar, inset, padding")
            on(
                R.string.pref__keyboard__primary_action_key_spacing_independent__label,
                "spacebar, gap",
                covers = listOf(
                    R.string.pref__keyboard__primary_action_key_spacing__label,
                ),
            )
            on(R.string.pref__keyboard__primary_action_row_gap_above__label, "spacebar, spacing")
            on(R.string.pref__keyboard__primary_action_row_gap_below__label, "spacebar, spacing")
            on(R.string.pref__keyboard__bottom_row_height__label, "mod row, terminal, ctrl, esc, utility, size")
            on(R.string.pref__keyboard__mod_key_width__label, "mod row, terminal, utility, size")
            on(R.string.pref__keyboard__mod_row_upper_gap__label, "mod row, spacing")
            on(R.string.pref__keyboard__mod_row_inner_gap__label, "mod row, spacing")
            on(R.string.pref__keyboard__mod_row_lower_gap__label, "mod row, spacing")
            on(
                R.string.pref__keyboard__one_handed_mode__label,
                "thumb, left, right, small",
                covers = listOf(
                    R.string.pref__keyboard__one_handed_mode_scale_factor__label,
                ),
            )
            on(R.string.pref__keyboard__bottom_offset__label, "offset, higher, navigation bar, move up")
        }
        // Single keys
        page(R.string.settings__layout__title, Routes.Settings.KeyCustomization) {
            on(
                R.string.pref__keyboard__key_customization__title,
                "key size, key width, padding, per key, customize, space bar width",
            )
        }
        // Smart bar
        page(R.string.settings__smartbar__title, Routes.Settings.Smartbar) {
            on(R.string.pref__smartbar__enabled__label, "smartbar, menu, voice, toolbar, command strip, clip")
            on(R.string.pref__smartbar__phrase_row__label, "smartbar, prediction, sentences")
            on(R.string.pref__suggestion__display_mode__label, "smartbar, candidates, suggestions, width, scroll")
            more(
                R.string.pref__smartbar__layout__label,
                "smartbar, layout, actions",
                covers = listOf(
                    R.string.pref__smartbar__flip_toggles__label,
                    R.string.pref__keyboard__incognito_indicator__label,
                    R.string.pref__smartbar__extended_actions_placement__label,
                ),
            )
        }
        // Typing
        page(R.string.settings__typing__title, Routes.Settings.Typing) {
            on(R.string.pref__suggestion__enabled__label, "prediction, candidates")
            on(R.string.pref__correction__auto_correct__label, "auto-correct, correction, spelling, fix, wrong word")
            on(R.string.pref__suggestion__incognito_mode__label, "private, privacy, learning")
            on(R.string.pref__correction__auto_capitalization__label, "capitals, caps, shift, auto-cap")
            on(R.string.pref__keyboard__capitalization_behavior__label, "caps lock, shift")
            on(R.string.pref__correction__double_space_period__label, "full stop, dot, spacebar")
            on(R.string.pref__correction__auto_space_punctuation__label, "comma, period, auto-space")
            more(
                R.string.pref__suggestion__api30_inline_suggestions_enabled__label,
                "password, login, address, google, card",
            )
            more(R.string.pref__suggestion__block_possibly_offensive__label, "swear, profanity, block, filter")
            more(R.string.pref__correction__remember_caps_lock_state__label, "remember, caps")
            more(
                R.string.pref__spelling__title,
                "spell checker, spelling, underline",
                covers = listOf(
                    R.string.pref__spelling__language_mode__label,
                ),
            )
        }
        // Personal dictionary
        page(R.string.settings__typing__title, Routes.Settings.Dictionary) {
            on(
                R.string.settings__dictionary__title,
                "words, user dictionary, vocabulary, add word",
                covers = listOf(
                    R.string.pref__dictionary__enable_system_user_dictionary__label,
                    R.string.pref__dictionary__manage_system_user_dictionary__label,
                    R.string.pref__dictionary__enable_internal_user_dictionary__label,
                    R.string.pref__dictionary__manage_floris_user_dictionary__label,
                ),
            )
        }
        // Swipes & holds
        page(R.string.settings__gestures__title, Routes.Settings.Gestures) {
            on(R.string.pref__keyboard__long_press_delay__label, "long press, delay, timing")
            on(R.string.pref__gestures__space_bar_swipe_left__label, "cursor, spacebar, gesture")
            on(R.string.pref__gestures__space_bar_swipe_right__label, "cursor, spacebar, gesture")
            on(R.string.pref__gestures__space_bar_swipe_up__label, "spacebar, gesture")
            on(R.string.pref__gestures__delete_key_swipe_left__label, "backspace, word, gesture")
            on(R.string.pref__gestures__delete_key_long_press__label, "backspace, word, long press")
            on(
                R.string.pref__glide__enabled__label,
                "swipe typing, gesture",
                covers = listOf(
                    R.string.pref__gestures__swipe_up__label,
                    R.string.pref__gestures__swipe_down__label,
                    R.string.pref__gestures__swipe_left__label,
                    R.string.pref__gestures__swipe_right__label,
                ),
            )
            on(R.string.pref__glide__show_trail__label, "glide, swipe, line")
            on(R.string.pref__glide__show_preview, "glide, preview, swipe")
            on(R.string.pref__glide__immediate_backspace_deletes_word__label, "backspace, swipe")
            more(R.string.pref__gestures__swipe_distance_threshold__label, "sensitivity, threshold, distance")
            more(R.string.pref__gestures__swipe_velocity_threshold__label, "sensitivity, threshold, speed, velocity")
            more(R.string.pref__glide_trail_color, "glide, colour, line")
            more(R.string.pref__glide_trail_width, "glide, thickness, line")
            more(R.string.pref__glide_trail_shape, "glide, line")
            more(R.string.pref__glide_trail_fade_duration, "glide, line")
            more(R.string.pref__glide_preview_refresh_delay, "glide, preview")
        }
        // Sound & touch
        page(R.string.settings__sound_touch__title, Routes.Settings.InputFeedback) {
            on(R.string.pref__input_feedback__audio_enabled__label, "sound, click, audio, beep, mute, silent")
            on(R.string.pref__input_feedback__audio_volume__label, "sound, loud, quiet, audio")
            on(R.string.pref__input_feedback__haptic_enabled__label, "vibration, haptic, buzz, feel")
            on(
                R.string.pref__input_feedback__haptic_vibration_mode__label,
                "haptic, buzz",
                covers = listOf(
                    R.string.pref__input_feedback__haptic_vibration_duration__label,
                    R.string.pref__input_feedback__haptic_vibration_strength__label,
                ),
            )
            more(R.string.pref__input_feedback__audio_feat_key_press__label, "audio, click")
            more(R.string.pref__input_feedback__audio_feat_key_long_press__label, "audio, click")
            more(R.string.pref__input_feedback__audio_feat_key_repeated_action__label, "audio, click")
            more(R.string.pref__input_feedback__audio_feat_gesture_moving_swipe__label, "audio, click")
            more(R.string.pref__input_feedback__haptic_feat_key_press__label, "haptic, buzz")
            more(R.string.pref__input_feedback__haptic_feat_key_long_press__label, "haptic, buzz")
            more(R.string.pref__input_feedback__haptic_feat_key_repeated_action__label, "haptic, buzz")
            more(R.string.pref__input_feedback__haptic_feat_gesture_moving_swipe__label, "haptic, buzz")
        }
        // Clipboard
        page(R.string.settings__clipboard__title, Routes.Settings.Clipboard) {
            on(R.string.pref__clipboard__enable_clipboard_history__label, "copy, paste, clip")
            on(
                R.string.pref__clipboard__limit_history_size__label,
                "clipboard, history, size",
                covers = listOf(
                    R.string.pref__clipboard__max_history_size__label,
                ),
            )
            on(R.string.pref__clipboard__history_hide_on_paste__label, "clipboard, history, hide")
            on(
                R.string.pref__clipboard__suggestion_enabled__label,
                "clipboard, paste, suggestion",
                covers = listOf(
                    R.string.pref__clipboard__suggestion_timeout__label,
                ),
            )
            more(R.string.pref__clipboard__num_history_grid_columns__label, "clipboard, grid")
            more(
                R.string.pref__clipboard__clean_up_old__label,
                "clipboard, clean up, expire, history",
                covers = listOf(
                    R.string.pref__clipboard__clean_up_after__label,
                ),
            )
            more(
                R.string.pref__clipboard__auto_clean_sensitive__label,
                "clipboard, sensitive, otp, expire",
                covers = listOf(
                    R.string.pref__clipboard__auto_clean_sensitive_after__label,
                ),
            )
            more(R.string.pref__clipboard__history_hide_on_next_text_field__label, "clipboard, hide")
            more(R.string.pref__clipboard__clear_primary_clip_affects_history_if_unpinned__label, "clear")
            more(
                R.string.pref__clipboard__use_internal_clipboard__label,
                "internal, private, sync",
                covers = listOf(
                    R.string.pref__clipboard__sync_from_system_clipboard__label,
                    R.string.pref__clipboard__sync_to_system_clipboard__label,
                ),
            )
        }
        // Emoji
        page(R.string.settings__media__title, Routes.Settings.Media) {
            on(R.string.prefs__media__emoji_preferred_skin_tone, "emoji, color, colour")
            on(R.string.prefs__media__emoji_suggestion_enabled, "emoji, suggestions, smart bar")
            on(R.string.prefs__media__emoji_prediction_enabled, "emoji, suggestions, smart bar, prediction")
            on(R.string.prefs__media__emoji_history_enabled, "emoji, history")
            on(R.string.prefs__media__emoji_history_reset, "emoji, history, reset, delete")
            on(R.string.prefs__media__emoji_history_pinned_reset, "emoji, history, reset, delete, favorites")
            more(R.string.prefs__media__emoji_history_pinned_update_strategy, "emoji, sort, favorites")
            more(R.string.prefs__media__emoji_history_recent_update_strategy, "emoji, sort, history")
            more(R.string.prefs__media__emoji_history_max_size, "emoji, limit, history")
            more(R.string.prefs__media__emoji_suggestion_type, "emoji, trigger, colon")
            more(R.string.prefs__media__emoji_suggestion_update_history, "emoji, history")
            more(R.string.prefs__media__emoji_suggestion_candidate_show_name, "emoji")
            more(R.string.prefs__media__emoji_suggestion_query_min_length, "emoji, minimum")
            more(R.string.prefs__media__emoji_suggestion_candidate_max_count, "emoji, maximum")
        }
        // System
        page(R.string.settings__system__title, Routes.Settings.Other) {
            on(
                R.string.physical_keyboard__show_on_screen_keyboard__title,
                "physical, hardware, bluetooth",
                covers = listOf(
                    R.string.physical_keyboard__system_settings__title,
                ),
            )
            on(R.string.about__version__title, "about, build")
            on(R.string.about__repository__title, "about, github, repository")
        }
        page(R.string.settings__system__title, Routes.Settings.Backup) {
            on(R.string.backup_and_restore__back_up__title, "backup, export, save")
        }
        page(R.string.settings__system__title, Routes.Settings.Restore) {
            on(R.string.backup_and_restore__restore__title, "backup, import")
        }
        page(R.string.settings__system__title, Routes.Settings.NlpDebug) {
            on(R.string.settings__nlp_debug__title, "nlp, debug, symspell, ngram")
        }
        page(R.string.settings__system__title, Routes.Devtools.ExportDebugLog) {
            on(R.string.settings__debug_log__title, "logs, logcat, export")
        }
        // Developer tools
        page(R.string.settings__system__title, Routes.Devtools.Home) {
            on(
                R.string.devtools__title,
                "developer, devtools, debug, overlay",
                covers = listOf(
                    R.string.devtools__enabled__label,
                    R.string.devtools__clear_udm_internal_database__label,
                    R.string.devtools__reset_quick_actions_to_default__label,
                    R.string.devtools__run_setup_again__label,
                    R.string.devtools__show_key_touch_boundaries__label,
                    R.string.devtools__show_input_state_overlay__label,
                    R.string.devtools__show_spelling_overlay__label,
                    R.string.devtools__show_inline_autofill_overlay__label,
                    R.string.devtools__show_primary_clip__label,
                    R.string.devtools__show_drag_and_drop_helpers__label,
                ),
            )
        }
        page(R.string.settings__system__title, Routes.Devtools.LayoutBuilder) {
            on(R.string.devtools__layout_builder__label, "edit layout, keys, designer")
        }
        page(R.string.settings__system__title, Routes.Settings.ProjectLicense) {
            on(R.string.about__project_license__title, "about, licence, apache")
        }
        page(R.string.settings__system__title, Routes.Settings.ThirdPartyLicenses) {
            on(R.string.about__third_party_licenses__title, "about, licence, open source")
        }
    }

    /**
     * Entries whose labels or keywords contain every word of [query], case-insensitively, with the
     * ones whose own label matches first. [label] resolves a string resource so this stays testable
     * without Android resources.
     */
    fun search(query: String, label: (Int) -> String): List<SettingsSearchEntry> {
        val words = query.lowercase().split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return entries
            .filter { entry ->
                val labels = listOf(entry.labelRes, entry.panelRes) + entry.covers
                val haystack = (labels.map(label) + entry.keywords).joinToString(" ").lowercase()
                words.all { it in haystack }
            }
            .sortedBy { entry ->
                val own = label(entry.labelRes).lowercase()
                if (words.all { it in own }) 0 else 1
            }
    }
}
