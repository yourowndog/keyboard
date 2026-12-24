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
 * How the daily (Coding) board arranges its terminal keys around the letters.
 *
 * All keep what Sam fixed: Space and the arrows centred, and Tab at the left end of the space-bar
 * row. The first three differ only in the rows outside the letters; [HULL] also draws and places its
 * own keys. The shape only applies to the `qwerty_wide` family; any other
 * modifier layout, including the Text profile's, is left alone.
 */
enum class BoardShape {
    /** Number row, the space-bar row, and two utility rows with the inverted-T arrow cluster. */
    CLASSIC,

    /**
     * Five rows like a PC keyboard. Esc, symbols and Ctrl sit at the ends of the number row (always
     * shown), MOD moves onto the space-bar row, and a cursor joystick right of Space replaces the
     * arrow keys. The utility rows are gone.
     */
    FIVE_ROW_JOYSTICK,

    /** The classic rows, with the two utility rows folded into one band whose arrows are centred. */
    CENTER_BAND,

    /**
     * One machined chassis: special keys are cut from a hull that runs down the left side, the
     * arrows are a ring, and three keys change with the app. It has its own geometry and drawing
     * (`ime/text/keyboard/hull`), its own smart bar, and its own symbol pages.
     */
    HULL;

    companion object {
        val Default = HULL
    }
}

internal object BoardShapeLayouts {
    private const val EXTENSION = "org.florisboard.layouts"
    private const val CODING_MOD = "qwerty_wide_mod"

    const val JOYSTICK_MOD = "qwerty_wide_mod_joystick"
    const val BAND_MOD = "qwerty_wide_mod_band"
    const val HULL_MOD = "qwerty_wide_mod_hull"
    private const val CODING_SYMBOLS_MOD = "western_wide_mod"
    private const val CODING_SYMBOLS = "western_wide"
    const val HULL_SYMBOLS = "western_wide_hull"
    const val HULL_SYMBOLS_MOD = "western_wide_mod_hull"
    const val TERMINAL_NUMBER_ROW = "western_arabic_terminal"

    /** The modifier layout [shape] uses in place of [modifier]. */
    fun modifier(shape: BoardShape, modifier: ExtensionComponentName): ExtensionComponentName {
        if (modifier.extensionId != EXTENSION || modifier.componentId != CODING_MOD) return modifier
        return when (shape) {
            BoardShape.CLASSIC -> modifier
            BoardShape.FIVE_ROW_JOYSTICK -> ExtensionComponentName(EXTENSION, JOYSTICK_MOD)
            BoardShape.CENTER_BAND -> ExtensionComponentName(EXTENSION, BAND_MOD)
            BoardShape.HULL -> ExtensionComponentName(EXTENSION, HULL_MOD)
        }
    }

    /** The modifier layout a symbol page uses in place of [modifier]: only the hull has its own. */
    fun symbolsModifier(shape: BoardShape, modifier: ExtensionComponentName): ExtensionComponentName =
        if (shape == BoardShape.HULL && modifier.extensionId == EXTENSION && modifier.componentId == CODING_SYMBOLS_MOD) {
            ExtensionComponentName(EXTENSION, HULL_SYMBOLS_MOD)
        } else {
            modifier
        }

    /** The symbol page [shape] shows in place of [symbols]: the hull has a number pad and its own second page. */
    fun symbols(shape: BoardShape, symbols: ExtensionComponentName): ExtensionComponentName =
        if (shape == BoardShape.HULL && symbols.extensionId == EXTENSION && symbols.componentId == CODING_SYMBOLS) {
            ExtensionComponentName(EXTENSION, HULL_SYMBOLS)
        } else {
            symbols
        }

    /** Whether [modifier] is one of the hull's own. */
    fun isHullModifier(modifier: ExtensionComponentName?): Boolean =
        modifier?.extensionId == EXTENSION && (modifier.componentId == HULL_MOD || modifier.componentId == HULL_SYMBOLS_MOD)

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
