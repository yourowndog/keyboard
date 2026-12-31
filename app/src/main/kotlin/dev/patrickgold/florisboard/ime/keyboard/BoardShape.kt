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

package dev.patrickgold.florisboard.ime.keyboard

import dev.patrickgold.florisboard.lib.ext.ExtensionComponentName

/**
 * Which rows the daily (Coding) board has around its letters.
 *
 * All of them are placed by `ime/text/keyboard/hull` and follow the size settings. All but [DECK] are drawn in the
 * chosen look. They keep what Sam fixed: Space and the arrows centred, and Tab at the left end of the space-bar
 * row. The shape only applies to the `qwerty_wide` family; any other
 * modifier layout, including the Text profile's, is left alone.
 */
enum class BoardShape {
    /**
     * The command deck, redrawn from the picture Sam sent on 2026-12-31: keys with caps, a sign on a plate over every
     * letter, and two rows around a cluster of arrows under the space bar. It has colours of its own
     * (`ime/text/keyboard/hull/DeckArt`), whatever the look.
     */
    DECK,

    /**
     * Two rows under the space bar, every key in the column it had on Sam's old board. The
     * arrows are one large pair over both rows.
     */
    CLASSIC,

    /**
     * Five rows like a PC keyboard. Esc, 123 and Ctrl sit at the ends of the number row (always
     * shown), MOD moves onto the space-bar row, and a cursor joystick right of Space replaces the
     * arrow keys. Nothing is under the space bar.
     */
    FIVE_ROW_JOYSTICK,

    /** One row under the space bar, with all four arrows, Home and End in the middle of it. */
    CENTER_BAND,

    /** One row under the space bar, with the signs of the two rows in it. */
    HULL;

    companion object {
        val Default = DECK
    }
}

internal object BoardShapeLayouts {
    private const val EXTENSION = "org.florisboard.layouts"
    private const val CODING_MOD = "qwerty_wide_mod"

    const val JOYSTICK_MOD = "qwerty_wide_mod_joystick"
    const val BAND_MOD = "qwerty_wide_mod_band"
    const val HULL_MOD = "qwerty_wide_mod_hull"
    const val TWO_ROWS_MOD = "qwerty_wide_mod_two"
    const val DECK_MOD = "qwerty_wide_mod_deck"
    private const val CODING_SYMBOLS_MOD = "western_wide_mod"
    private const val CODING_SYMBOLS = "western_wide"
    const val HULL_SYMBOLS = "western_wide_hull"
    const val HULL_SYMBOLS_MOD = "western_wide_mod_hull"

    /** Which rows the symbol pages have in each shape: the same as under the letters, so that no key moves. */
    private val SYMBOLS_MODS = mapOf(
        BoardShape.DECK to "western_wide_mod_deck",
        BoardShape.CLASSIC to "western_wide_mod_two",
        BoardShape.FIVE_ROW_JOYSTICK to "western_wide_mod_joystick",
        BoardShape.CENTER_BAND to "western_wide_mod_band",
        BoardShape.HULL to HULL_SYMBOLS_MOD,
    )
    private val HULL_MODS = SYMBOLS_MODS.values + listOf(DECK_MOD, TWO_ROWS_MOD, JOYSTICK_MOD, BAND_MOD, HULL_MOD)
    const val TERMINAL_NUMBER_ROW = "western_arabic_terminal"

    /** The modifier layout [shape] uses in place of [modifier]. */
    fun modifier(shape: BoardShape, modifier: ExtensionComponentName): ExtensionComponentName {
        if (modifier.extensionId != EXTENSION || modifier.componentId != CODING_MOD) return modifier
        return when (shape) {
            BoardShape.DECK -> ExtensionComponentName(EXTENSION, DECK_MOD)
            BoardShape.CLASSIC -> ExtensionComponentName(EXTENSION, TWO_ROWS_MOD)
            BoardShape.FIVE_ROW_JOYSTICK -> ExtensionComponentName(EXTENSION, JOYSTICK_MOD)
            BoardShape.CENTER_BAND -> ExtensionComponentName(EXTENSION, BAND_MOD)
            BoardShape.HULL -> ExtensionComponentName(EXTENSION, HULL_MOD)
        }
    }

    /** The modifier layout a symbol page uses in place of [modifier]. */
    fun symbolsModifier(shape: BoardShape, modifier: ExtensionComponentName): ExtensionComponentName =
        if (modifier.extensionId == EXTENSION && (modifier.componentId == CODING_SYMBOLS_MOD || modifier.componentId == HULL_SYMBOLS_MOD)) {
            ExtensionComponentName(EXTENSION, SYMBOLS_MODS.getValue(shape))
        } else {
            modifier
        }

    /** The symbol page shown in place of [symbols]: the hull has a number pad and its own second page. */
    fun symbols(symbols: ExtensionComponentName): ExtensionComponentName =
        if (symbols.extensionId == EXTENSION && symbols.componentId == CODING_SYMBOLS) {
            ExtensionComponentName(EXTENSION, HULL_SYMBOLS)
        } else {
            symbols
        }

    /** Whether [modifier] is one of the hull's own. */
    fun isHullModifier(modifier: ExtensionComponentName?): Boolean =
        modifier?.extensionId == EXTENSION && modifier.componentId in HULL_MODS

    /** Whether [modifier] is the one under the letters of [BoardShape.DECK]. */
    fun isDeckModifier(modifier: ExtensionComponentName?): Boolean =
        modifier?.extensionId == EXTENSION && modifier.componentId == DECK_MOD

    /** The letter layouts that load [CODING_MOD] (see `extension.json`). */
    private val CODING_MOD_CHARACTERS = setOf("qwerty_wide", "qwerty_wide_full")

    /**
     * Whether [shape] replaces the number row with the terminal one on a board whose letters are
     * [characters] (after the profile's swap). That row carries Esc and Ctrl, so it shows even with
     * the number row switched off. Decided from the letters because the number row is chosen
     * before the letter layout, and with it the modifier name, is loaded.
     */
    fun usesTerminalNumberRow(shape: BoardShape, characters: ExtensionComponentName): Boolean =
        shape == BoardShape.FIVE_ROW_JOYSTICK &&
            characters.extensionId == EXTENSION && characters.componentId in CODING_MOD_CHARACTERS

    val terminalNumberRow = ExtensionComponentName(EXTENSION, TERMINAL_NUMBER_ROW)
}
