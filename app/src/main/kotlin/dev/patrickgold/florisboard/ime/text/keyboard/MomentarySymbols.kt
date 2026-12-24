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

package dev.patrickgold.florisboard.ime.text.keyboard

import dev.patrickgold.florisboard.ime.keyboard.KeyboardMode
import dev.patrickgold.florisboard.ime.text.key.KeyCode

/**
 * Three ways to use the page behind 123. A tap opens it and leaves it open. Holding 123 while the other
 * thumb types, and sliding from 123 onto a key, both go back to the letters on release.
 */
internal object MomentarySymbols {
    /** Whether pressing [code] on a board in [mode] opens the page behind 123. */
    fun starts(code: Int, mode: KeyboardMode): Boolean =
        code == KeyCode.VIEW_SYMBOLS && mode == KeyboardMode.CHARACTERS

    /** Whether lifting on [code] types it. Lifting on a page switch (ABC, =\<) just goes back to letters. */
    fun types(code: Int): Boolean = code !in KeyCode.VIEW_PHONE2..KeyCode.VIEW_CHARACTERS
}
