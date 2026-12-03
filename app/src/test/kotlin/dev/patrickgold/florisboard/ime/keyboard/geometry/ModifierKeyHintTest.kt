/*
 * Copyright (C) 2025 The FlorisBoard Contributors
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

import dev.patrickgold.florisboard.ime.keyboard.addRowHints
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.key.KeyType
import dev.patrickgold.florisboard.ime.text.keyboard.TextKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Stage 09 renamed `TextKey.isAlpha` to `isHintable`. The historical rename also dropped the
 * `isHintable == false` marking on spliced modifier keys and the matching filter in `addRowHints`,
 * which let column-aligned symbol hints (`_` on period, `+` on Tab, ...) land on modifier-row keys.
 * These tests pin the behavior the rename must preserve.
 */
class ModifierKeyHintTest {

    private fun hintable(code: Int) = GeometryFixtures.key(code, isHintable = true)

    private fun modifier(code: Int, type: KeyType = KeyType.CHARACTER) =
        GeometryFixtures.key(code, isHintable = false, type = type)

    private fun symbolRow(vararg codes: Int): Array<TextKey> =
        codes.map { GeometryFixtures.key(it, isHintable = true) }.toTypedArray()

    @Test
    fun `text keys are hintable by default`() {
        assertTrue(TextKey(data = dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData.UNSPECIFIED).isHintable)
    }

    @Test
    fun `non-hintable spliced keys receive no symbol hint`() {
        // A primary-action style row: Tab | comma | Space | period | Enter, each non-hintable,
        // above a symbols row with a CHARACTER-typed symbol in every column.
        val primary = arrayOf(
            modifier(KeyCode.TAB, KeyType.MODIFIER),
            modifier(','.code),
            modifier(KeyCode.SPACE),
            modifier('.'.code),
            modifier(KeyCode.ENTER, KeyType.ENTER_EDITING),
        )
        val symbols = symbolRow('+'.code, '-'.code, '='.code, '_'.code, '~'.code)

        addRowHints(primary, symbols, KeyType.CHARACTER)

        for (key in primary) {
            assertNull(key.computedSymbolHint, "modifier key ${key.computedData.code} must stay unhinted")
        }
    }

    @Test
    fun `hintable letter keys still receive hints in the same pass`() {
        val letters = arrayOf(hintable('q'.code), hintable('w'.code), modifier('.'.code), hintable('e'.code))
        val symbols = symbolRow('1'.code, '2'.code, '3'.code, '4'.code)

        addRowHints(letters, symbols, KeyType.CHARACTER)

        assertEquals('1'.code, assertNotNull(letters[0].computedSymbolHint).code)
        assertEquals('2'.code, assertNotNull(letters[1].computedSymbolHint).code)
        assertNull(letters[2].computedSymbolHint, "the spliced period key in the middle stays unhinted")
        assertEquals('4'.code, assertNotNull(letters[3].computedSymbolHint).code)
    }

    @Test
    fun `non-hintable keys receive no number hint either`() {
        val numberRow = arrayOf(hintable('q'.code), modifier(KeyCode.TAB, KeyType.MODIFIER))
        val numbers = arrayOf(
            GeometryFixtures.key('1'.code, isHintable = true, type = KeyType.NUMERIC),
            GeometryFixtures.key('2'.code, isHintable = true, type = KeyType.NUMERIC),
        )

        addRowHints(numberRow, numbers, KeyType.NUMERIC)

        assertEquals('1'.code, assertNotNull(numberRow[0].computedNumberHint).code)
        assertNull(numberRow[1].computedNumberHint)
    }
}
