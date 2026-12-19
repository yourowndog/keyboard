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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.editorInstance
import dev.patrickgold.florisboard.ime.ImeUiMode
import dev.patrickgold.florisboard.ime.input.LocalInputFeedbackController
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import dev.patrickgold.florisboard.ime.theme.FlorisImeUi
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.florisboard.subtypeManager
import dev.patrickgold.jetpref.datastore.model.observeAsState
import kotlinx.coroutines.launch
import org.florisboard.lib.snygg.ui.SnyggBox
import org.florisboard.lib.snygg.ui.SnyggIcon
import org.florisboard.lib.snygg.ui.SnyggIconButton
import org.florisboard.lib.snygg.ui.SnyggText

/**
 * The smart bar while emoji search is open ([EmojiSearchState]): a back arrow, the query being
 * typed on the letter board below, and the live results. With the phrase row on, the smart bar
 * is two rows tall and the results get a row of their own; otherwise they share the row.
 */
@Composable
fun EmojiSearchBar(twoRows: Boolean, modifier: Modifier = Modifier) {
    val prefs by FlorisPreferenceStore
    val context = LocalContext.current
    val keyboardManager by context.keyboardManager()
    val editorInstance by context.editorInstance()
    val subtypeManager by context.subtypeManager()
    val inputFeedbackController = LocalInputFeedbackController.current
    val scope = rememberCoroutineScope()

    val query by EmojiSearchState.query.collectAsState()
    val activeSubtype by subtypeManager.activeSubtypeFlow.collectAsState()
    val preferredSkinTone by prefs.emoji.preferredSkinTone.observeAsState()
    val activeEditorInfo by editorInstance.activeInfoFlow.collectAsState()
    val emojiCompatInstance by FlorisEmojiCompat.getAsFlow(activeEditorInfo.emojiCompatReplaceAll).collectAsState()

    var loaded by remember { mutableStateOf<LoadedEmojiIndex?>(null) }
    LaunchedEffect(activeSubtype) {
        loaded = LoadedEmojiIndex.get(context, activeSubtype.primaryLocale)
    }

    val results = remember(query, loaded, preferredSkinTone) {
        val q = query?.trim().orEmpty()
        val idx = loaded
        when {
            // Nothing typed yet: show what gets used, so a repeat is one tap.
            q.isEmpty() -> prefs.emoji.historyData.get().let { it.pinned + it.recent }.distinct()
            idx == null -> emptyList()
            else -> idx.index.search(q, limit = 80).map { idx.setFor(it).base(preferredSkinTone) }
        }
    }

    fun close() {
        inputFeedbackController.keyPress(TextKeyData.UNSPECIFIED)
        EmojiSearchState.stop()
        keyboardManager.activeState.imeUiMode = ImeUiMode.MEDIA
    }

    @Composable
    fun RowScope.QueryField(modifier: Modifier) {
        SnyggIconButton(
            elementName = FlorisImeUi.SmartbarSharedActionsToggle.elementName,
            onClick = { close() },
            modifier = Modifier.fillMaxHeight().aspectRatio(1f),
        ) {
            SnyggIcon(imageVector = Icons.AutoMirrored.Filled.ArrowBack)
        }
        SnyggBox(
            elementName = FlorisImeUi.MediaEmojiKeyPopupBox.elementName,
            modifier = modifier.fillMaxHeight().padding(vertical = 4.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SnyggIcon(
                    elementName = FlorisImeUi.MediaEmojiSubheader.elementName,
                    imageVector = Icons.Filled.Search,
                )
                SnyggText(
                    elementName = FlorisImeUi.MediaEmojiSubheader.elementName,
                    // A block cursor: this is where the letter board types.
                    text = query.orEmpty().ifEmpty { "" } + "\u258F",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    @Composable
    fun Results(modifier: Modifier) {
        if (results.isEmpty() && !query.isNullOrBlank()) {
            Box(modifier = modifier, contentAlignment = Alignment.CenterStart) {
                SnyggText(
                    elementName = FlorisImeUi.MediaEmojiSubheader.elementName,
                    modifier = Modifier.padding(horizontal = 12.dp),
                    text = "NO MATCH",
                )
            }
            return
        }
        // A list keeps its first visible item by key, so each new query would open scrolled to
        // wherever the old best match moved; always start from the new best match.
        val rowState = rememberLazyListState()
        LaunchedEffect(results) { rowState.scrollToItem(0) }
        LazyRow(
            modifier = modifier,
            state = rowState,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(results, key = { it.value }) { emoji ->
                SnyggBox(
                    elementName = FlorisImeUi.MediaEmojiKey.elementName,
                    modifier = Modifier.fillMaxHeight().aspectRatio(1f),
                    clickAndSemanticsModifier = Modifier.clickable {
                        inputFeedbackController.keyPress(TextKeyData.UNSPECIFIED)
                        editorInstance.commitEmoji(emoji.value)
                        scope.launch { EmojiHistoryHelper.markEmojiUsed(prefs, emoji) }
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    EmojiText(text = emoji.value, emojiCompatInstance = emojiCompatInstance)
                }
            }
        }
    }

    if (twoRows) {
        Column(modifier = modifier.fillMaxSize()) {
            Row(modifier = Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                QueryField(Modifier.weight(1f).padding(end = 8.dp))
            }
            Results(Modifier.fillMaxWidth().weight(1f))
        }
    } else {
        Row(modifier = modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            QueryField(Modifier.widthIn(min = 96.dp, max = 160.dp))
            Results(Modifier.weight(1f).fillMaxHeight())
        }
    }
}
