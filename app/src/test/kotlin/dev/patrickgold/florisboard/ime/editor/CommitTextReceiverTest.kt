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

package dev.patrickgold.florisboard.ime.editor

import kotlin.test.Test
import kotlin.test.assertEquals

class CommitTextReceiverTest {

    @Test
    fun `commit outcome maps to ok, no_field and error`() {
        val committed = mutableListOf<String>()
        val ok = decideCommitText("hello", hasField = true) { committed += it; true }
        assertEquals(CommitTextOutcome.OK, ok)
        assertEquals(listOf("hello"), committed)
        assertEquals(1, ok.resultCode)

        assertEquals(CommitTextOutcome.NO_FIELD, decideCommitText("x", hasField = false) { error("not called") })
        assertEquals(CommitTextOutcome.NO_FIELD, decideCommitText("x", hasField = true) { false })
        assertEquals(CommitTextOutcome.ERROR, decideCommitText("", hasField = true) { true })
        assertEquals(CommitTextOutcome.ERROR, decideCommitText(null, hasField = true) { true })
        assertEquals(CommitTextOutcome.ERROR, decideCommitText("x", hasField = true) { throw IllegalStateException() })
    }
}
