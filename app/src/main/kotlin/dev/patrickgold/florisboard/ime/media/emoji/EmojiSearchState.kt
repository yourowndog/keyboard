/*
 * Copyright (C) 2026 OmniBoard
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

package dev.patrickgold.florisboard.ime.media.emoji

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Emoji search typing, the Gboard way: tapping the search bar on the emoji screen brings the
 * normal letter board back, the smart bar turns into a search field with live results, and the
 * letters typed go into the query instead of the app's text field. Tapping a result types that
 * emoji into the app. The back arrow (or Enter) returns to the emoji screen.
 *
 * `null` query means search typing is off and keys go to the app as usual.
 */
object EmojiSearchState {
    private val _query = MutableStateFlow<String?>(null)
    val query: StateFlow<String?> = _query.asStateFlow()

    val isActive: Boolean get() = _query.value != null

    fun start(initial: String = "") {
        _query.value = initial
    }

    fun stop() {
        _query.value = null
    }

    fun append(text: String) {
        val q = _query.value ?: return
        // A query never starts with a space, and never holds two in a row.
        if (text.isBlank() && (q.isEmpty() || q.endsWith(' '))) return
        _query.value = q + text.lowercase()
    }

    fun backspace() {
        val q = _query.value ?: return
        if (q.isEmpty()) return
        val end = q.length - Character.charCount(q.codePointBefore(q.length))
        _query.value = q.substring(0, end)
    }

    fun clear() {
        if (_query.value != null) _query.value = ""
    }
}
