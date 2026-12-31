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

package dev.patrickgold.florisboard.app.console

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.FlorisPreferenceModel
import dev.patrickgold.jetpref.datastore.ui.PreferenceUiContent
import dev.patrickgold.jetpref.datastore.ui.PreferenceUiScope
import org.florisboard.lib.compose.stringRes

/** Lets a search result open the page it leads to with its [MoreSettings] already unfolded. */
object MoreSettingsState {
    private var openNext = false

    fun openOnNextPage(open: Boolean) {
        openNext = open
    }

    fun consume(): Boolean = openNext.also { openNext = false }
}

/**
 * The folded end of a settings page: controls that work but are set once, or never. A page shows
 * what people come for; the rest waits here instead of on a page of its own, so nothing is more
 * than one tap away and nothing rarely used stands in the way.
 */
@Composable
fun PreferenceUiScope<FlorisPreferenceModel>.MoreSettings(content: PreferenceUiContent<FlorisPreferenceModel>) {
    val fromSearch = remember { MoreSettingsState.consume() }
    var open by rememberSaveable { mutableStateOf(fromSearch) }
    // Unfolding happens at the foot of the page, so without this it looks as if nothing did.
    var reveal by remember { mutableStateOf(fromSearch) }
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(reveal) {
        if (reveal) {
            repeat(2) { withFrameNanos { } }
            requester.bringIntoView()
            reveal = false
        }
    }
    Column(modifier = Modifier.bringIntoViewRequester(requester)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    open = !open
                    reveal = open
                }
                .padding(horizontal = 16.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringRes(if (open) R.string.settings__more__hide else R.string.settings__more__show).uppercase(),
                color = Lcars.Cyan,
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                text = if (open) "–" else "+",
                color = Lcars.Cyan,
                style = MaterialTheme.typography.titleMedium,
            )
        }
        if (open) {
            content(this@MoreSettings)
        }
    }
}
