/*
 * Copyright (C) 2022-2025 The FlorisBoard Contributors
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

import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.derivedStateOf
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.unit.Dp
import dev.patrickgold.florisboard.subtypeManager
import dev.patrickgold.florisboard.ime.ImeUiMode
import dev.patrickgold.florisboard.ime.keyboard.KeyboardMode
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Popup
import androidx.emoji2.text.EmojiCompat
import androidx.emoji2.widget.EmojiTextView
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.editorInstance
import dev.patrickgold.florisboard.ime.input.LocalInputFeedbackController
import dev.patrickgold.florisboard.ime.keyboard.FlorisImeSizing
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import dev.patrickgold.florisboard.ime.theme.FlorisImeUi
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.jetpref.datastore.model.observeAsState
import kotlinx.coroutines.launch
import org.florisboard.lib.android.AndroidKeyguardManager
import org.florisboard.lib.android.showShortToast
import org.florisboard.lib.android.systemService
import org.florisboard.lib.compose.florisScrollbar
import org.florisboard.lib.compose.header
import org.florisboard.lib.compose.stringRes
import org.florisboard.lib.snygg.SnyggSelector
import org.florisboard.lib.snygg.ui.SnyggBox
import org.florisboard.lib.snygg.ui.SnyggIcon
import org.florisboard.lib.snygg.ui.SnyggRow
import org.florisboard.lib.snygg.ui.SnyggText
import org.florisboard.lib.snygg.ui.rememberSnyggThemeQuery
import kotlin.math.ceil

private val EmojiCategoryValues = EmojiCategory.entries
private val EmojiBaseWidth = 42.dp
private val EmojiDefaultFontSize = 22.sp

private val VariantsTriangleShapeLtr = GenericShape { size, _ ->
    moveTo(x = size.width, y = 0f)
    lineTo(x = size.width, y = size.height)
    lineTo(x = 0f, y = size.height)
}

private val VariantsTriangleShapeRtl = GenericShape { size, _ ->
    moveTo(x = 0f, y = 0f)
    lineTo(x = size.width, y = size.height)
    lineTo(x = 0f, y = size.height)
}

/** One block of the continuous emoji scroll: a header line, then its emoji. */
private class EmojiSection(
    val key: String,
    val title: String,
    val icon: ImageVector,
    val sets: List<EmojiSet>,
    val isPinned: Boolean = false,
    val isRecent: Boolean = false,
)

/**
 * The emoji screen: one continuous vertical scroll, Gboard style. From the top: a search bar,
 * emoji suggested by the words just typed, pinned and recent emoji, then every category in
 * order. The bottom row jumps between sections and lights the one in view.
 *
 * Tapping search hands the letter board back with the smart bar turned into the search field
 * (see [EmojiSearchState] and [EmojiSearchBar]).
 */
@Composable
fun EmojiPaletteView(
    fullEmojiMappings: EmojiData,
    modifier: Modifier = Modifier,
    bottomRowHeight: Dp = FlorisImeSizing.smartbarHeight,
    bottomLeading: @Composable RowScope.() -> Unit = {},
    bottomTrailing: @Composable RowScope.() -> Unit = {},
) {
    val prefs by FlorisPreferenceStore
    val context = LocalContext.current
    val editorInstance by context.editorInstance()
    val keyboardManager by context.keyboardManager()
    val subtypeManager by context.subtypeManager()
    val inputFeedbackController = LocalInputFeedbackController.current

    val activeEditorInfo by editorInstance.activeInfoFlow.collectAsState()
    val systemFontPaint = remember(Typeface.DEFAULT) {
        Paint().apply {
            typeface = Typeface.DEFAULT
        }
    }
    val metadataVersion = activeEditorInfo.emojiCompatMetadataVersion
    val replaceAll = activeEditorInfo.emojiCompatReplaceAll
    val emojiCompatInstance by FlorisEmojiCompat.getAsFlow(replaceAll).collectAsState()
    fun isSupported(emoji: Emoji): Boolean =
        emojiCompatInstance?.getEmojiMatch(emoji.value, metadataVersion) == EmojiCompat.EMOJI_SUPPORTED ||
            systemFontPaint.hasGlyph(emoji.value)
    val emojiMappings = remember(emojiCompatInstance, fullEmojiMappings, metadataVersion, systemFontPaint) {
        fullEmojiMappings.byCategory.mapValues { (_, emojiSetList) ->
            emojiSetList.mapNotNull { emojiSet ->
                emojiSet.emojis.filter { isSupported(it) }.let { if (it.isEmpty()) null else EmojiSet(it) }
            }
        }
    }
    val androidKeyguardManager = remember { context.systemService(AndroidKeyguardManager::class) }
    val deviceLocked = androidKeyguardManager.let { it.isDeviceLocked || it.isKeyguardLocked }

    val preferredSkinTone by prefs.emoji.preferredSkinTone.observeAsState()
    val emojiHistoryEnabled by prefs.emoji.historyEnabled.observeAsState()
    var recentlyUsedVersion by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    val activeSubtype by subtypeManager.activeSubtypeFlow.collectAsState()
    var loadedIndex by remember { mutableStateOf<LoadedEmojiIndex?>(null) }
    LaunchedEffect(activeSubtype) {
        loadedIndex = LoadedEmojiIndex.get(context, activeSubtype.primaryLocale)
    }

    // Emoji for the last few words before the cursor, newest word first.
    val suggested = remember(loadedIndex, emojiCompatInstance) {
        val loaded = loadedIndex ?: return@remember emptyList()
        val before = editorInstance.activeContent.textBeforeSelection.toString().takeLast(160)
        EmojiIndex.words(before).takeLast(5).asReversed()
            .flatMap { loaded.index.predict(it, limit = 4) }
            .distinct()
            .filter { isSupported(it) }
            .take(16)
            .map { loaded.setFor(it) }
    }

    val sections = remember(emojiMappings, suggested, recentlyUsedVersion, emojiHistoryEnabled, deviceLocked) {
        buildList {
            if (suggested.isNotEmpty()) {
                add(EmojiSection("suggested", "Suggested", Icons.Default.AutoAwesome, suggested))
            }
            if (emojiHistoryEnabled && !deviceLocked) {
                val data = prefs.emoji.historyData.get()
                if (data.pinned.isNotEmpty()) {
                    add(
                        EmojiSection(
                            "pinned", context.getString(R.string.emoji__history__pinned), Icons.Outlined.PushPin,
                            data.pinned.map { EmojiSet(listOf(it)) }, isPinned = true,
                        ),
                    )
                }
                if (data.recent.isNotEmpty()) {
                    add(
                        EmojiSection(
                            "recent", context.getString(R.string.emoji__history__recent), Icons.Default.Schedule,
                            data.recent.map { EmojiSet(listOf(it)) }, isRecent = true,
                        ),
                    )
                }
            }
            for (category in EmojiCategoryValues) {
                if (category == EmojiCategory.RECENTLY_USED) continue
                val sets = emojiMappings[category].orEmpty()
                if (sets.isEmpty()) continue
                add(EmojiSection(category.id, context.getString(category.titleRes()), category.icon(), sets))
            }
        }
    }
    // Grid position of each section's header: one header line plus its emoji, in order.
    val headerIndices = remember(sections) {
        var i = 0
        sections.map { section -> i.also { i += 1 + section.sets.size } }
    }

    val gridState = rememberLazyGridState()
    // Suggestions load a moment after the panel opens. The grid keeps its first visible item
    // by key, so without this the new Suggested block would land above the top, out of sight.
    LaunchedEffect(suggested) {
        if (suggested.isNotEmpty()) gridState.scrollToItem(0)
    }
    val currentSection by remember(headerIndices) {
        derivedStateOf {
            val first = gridState.firstVisibleItemIndex
            headerIndices.indexOfLast { it <= first }.coerceAtLeast(0)
        }
    }

    Column(modifier = modifier) {
        EmojiPanelSearchBar(
            onOpen = {
                inputFeedbackController.keyPress(TextKeyData.UNSPECIFIED)
                EmojiSearchState.start()
                keyboardManager.activeState.batchEdit {
                    it.keyboardMode = KeyboardMode.CHARACTERS
                    it.imeUiMode = ImeUiMode.TEXT
                }
            },
        )
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            LazyVerticalGrid(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .florisScrollbar(gridState),
                columns = GridCells.Adaptive(minSize = EmojiBaseWidth),
                state = gridState,
            ) {
                for (section in sections) {
                    header("header_${section.key}") {
                        SnyggText(
                            elementName = FlorisImeUi.MediaEmojiSubheader.elementName,
                            modifier = Modifier.padding(start = 8.dp, top = 6.dp, bottom = 2.dp),
                            text = section.title.uppercase(),
                        )
                    }
                    items(section.sets, key = { "${section.key}/${it.emojis.first().value}" }) { emojiSet ->
                        EmojiKey(
                            emojiSet = emojiSet,
                            emojiCompatInstance = emojiCompatInstance,
                            preferredSkinTone = preferredSkinTone,
                            isPinned = section.isPinned,
                            isRecent = section.isRecent,
                            onEmojiInput = { emoji ->
                                keyboardManager.inputEventDispatcher.sendDownUp(emoji)
                                scope.launch {
                                    EmojiHistoryHelper.markEmojiUsed(prefs, emoji)
                                }
                            },
                            onHistoryAction = {
                                recentlyUsedVersion++
                            },
                        )
                    }
                }
            }
        }
        SnyggRow(
            elementName = FlorisImeUi.MediaBottomRow.elementName,
            modifier = Modifier
                .fillMaxWidth()
                .height(bottomRowHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            bottomLeading()
            sections.forEachIndexed { index, section ->
                val selected = index == currentSection
                SnyggBox(
                    elementName = FlorisImeUi.MediaEmojiTab.elementName,
                    selector = if (selected) SnyggSelector.FOCUS else SnyggSelector.NONE,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    clickAndSemanticsModifier = Modifier.pointerInput(index, headerIndices) {
                        detectTapGestures(
                            onPress = { inputFeedbackController.keyPress(TextKeyData.UNSPECIFIED) },
                            onTap = {
                                // A hard cut to the section, like an LCARS panel change.
                                scope.launch { gridState.scrollToItem(headerIndices[index]) }
                            },
                        )
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    SnyggIcon(
                        elementName = FlorisImeUi.MediaEmojiTab.elementName,
                        selector = if (selected) SnyggSelector.FOCUS else SnyggSelector.NONE,
                        modifier = Modifier.size(18.dp),
                        imageVector = section.icon,
                    )
                }
            }
            bottomTrailing()
        }
    }
}

/** The search bar pinned above the emoji scroll. It only opens search; typing happens below. */
@Composable
private fun EmojiPanelSearchBar(onOpen: () -> Unit) {
    SnyggBox(
        elementName = FlorisImeUi.MediaEmojiKeyPopupBox.elementName,
        modifier = Modifier
            .fillMaxWidth()
            .height(FlorisImeSizing.smartbarHeight * 0.8f)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        clickAndSemanticsModifier = Modifier.pointerInput(Unit) {
            detectTapGestures(onTap = { onOpen() })
        },
        contentAlignment = Alignment.CenterStart,
    ) {
        SnyggRow(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SnyggIcon(
                elementName = FlorisImeUi.MediaEmojiSubheader.elementName,
                modifier = Modifier.size(18.dp),
                imageVector = Icons.Default.Search,
            )
            SnyggText(
                elementName = FlorisImeUi.MediaEmojiSubheader.elementName,
                modifier = Modifier.padding(start = 8.dp),
                text = "SEARCH EMOJI",
            )
        }
    }
}

private fun EmojiCategory.titleRes(): Int = when (this) {
    EmojiCategory.RECENTLY_USED -> R.string.emoji__history__recent
    EmojiCategory.SMILEYS_EMOTION -> R.string.emoji__category__smileys_emotion
    EmojiCategory.PEOPLE_BODY -> R.string.emoji__category__people_body
    EmojiCategory.ANIMALS_NATURE -> R.string.emoji__category__animals_nature
    EmojiCategory.FOOD_DRINK -> R.string.emoji__category__food_drink
    EmojiCategory.TRAVEL_PLACES -> R.string.emoji__category__travel_places
    EmojiCategory.ACTIVITIES -> R.string.emoji__category__activities
    EmojiCategory.OBJECTS -> R.string.emoji__category__objects
    EmojiCategory.SYMBOLS -> R.string.emoji__category__symbols
    EmojiCategory.FLAGS -> R.string.emoji__category__flags
}

@Composable
private fun EmojiKey(
    emojiSet: EmojiSet,
    emojiCompatInstance: EmojiCompat?,
    preferredSkinTone: EmojiSkinTone,
    isPinned: Boolean,
    isRecent: Boolean,
    onEmojiInput: (Emoji) -> Unit,
    onHistoryAction: () -> Unit,
) {
    val inputFeedbackController = LocalInputFeedbackController.current
    val base = emojiSet.base(withSkinTone = preferredSkinTone)
    val variations = emojiSet.variations(withoutSkinTone = preferredSkinTone)
    var showVariantsBox by remember { mutableStateOf(false) }

    SnyggBox(FlorisImeUi.MediaEmojiKey.elementName,
        modifier = Modifier
            .aspectRatio(1f)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        inputFeedbackController.keyPress(TextKeyData.UNSPECIFIED)
                    },
                    onTap = {
                        onEmojiInput(base)
                    },
                    onLongPress = {
                        inputFeedbackController.keyLongPress(TextKeyData.UNSPECIFIED)
                        if (variations.isNotEmpty() || isPinned || isRecent) {
                            showVariantsBox = true
                        }
                    },
                )
            },
    ) {
        EmojiText(
            modifier = Modifier.align(Alignment.Center),
            text = base.value,
            emojiCompatInstance = emojiCompatInstance,
        )
        if (variations.isNotEmpty() || isPinned || isRecent) {
            val style = rememberSnyggThemeQuery(FlorisImeUi.MediaEmojiKeyPopupExtendedIndicator.elementName)
            val shape = when (LocalLayoutDirection.current) {
                LayoutDirection.Ltr -> VariantsTriangleShapeLtr
                LayoutDirection.Rtl -> VariantsTriangleShapeRtl
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = (-4).dp, y = (-4).dp)
                    .size(4.dp)
                    .background(style.foreground(), shape),
            )
        }

        if (isPinned || isRecent) {
            EmojiHistoryPopup(
                emoji = base,
                visible = showVariantsBox,
                isCurrentlyPinned = isPinned,
                onHistoryAction = {
                    onHistoryAction()
                    showVariantsBox = false
                },
                onDismiss = {
                    showVariantsBox = false
                },
            )
        } else {
            EmojiVariationsPopup(
                variations = variations,
                visible = showVariantsBox,
                emojiCompatInstance = emojiCompatInstance,
                onEmojiTap = { emoji ->
                    onEmojiInput(emoji)
                    showVariantsBox = false
                },
                onDismiss = {
                    showVariantsBox = false
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmojiVariationsPopup(
    variations: List<Emoji>,
    visible: Boolean,
    emojiCompatInstance: EmojiCompat?,
    onEmojiTap: (Emoji) -> Unit,
    onDismiss: () -> Unit,
) {
    val emojiKeyHeight = FlorisImeSizing.smartbarHeight

    if (visible) {
        Popup(
            alignment = Alignment.TopCenter,
            offset = with(LocalDensity.current) {
                val y = -emojiKeyHeight * ceil(variations.size / 6f)
                IntOffset(x = 0, y = y.toPx().toInt())
            },
            onDismissRequest = onDismiss,
        ) {
            SnyggRow(
                elementName = FlorisImeUi.MediaEmojiKeyPopupBox.elementName,
                modifier = Modifier
                    .widthIn(max = EmojiBaseWidth * 6),
            ) {
                for (emoji in variations) {
                    SnyggBox(
                        elementName = FlorisImeUi.MediaEmojiKeyPopupElement.elementName,
                        modifier = Modifier
                            .pointerInput(Unit) {
                                detectTapGestures { onEmojiTap(emoji) }
                            }
                            .width(EmojiBaseWidth)
                            .height(emojiKeyHeight),
                    ) {
                        EmojiText(
                            modifier = Modifier.align(Alignment.Center),
                            text = emoji.value,
                            emojiCompatInstance = emojiCompatInstance,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmojiHistoryPopup(
    emoji: Emoji,
    visible: Boolean,
    isCurrentlyPinned: Boolean,
    onHistoryAction: () -> Unit,
    onDismiss: () -> Unit,
) {
    val prefs by FlorisPreferenceStore
    val scope = rememberCoroutineScope()
    val emojiKeyHeight = FlorisImeSizing.smartbarHeight
    val context = LocalContext.current
    val pinnedUS by prefs.emoji.historyPinnedUpdateStrategy.observeAsState()
    val recentUS by prefs.emoji.historyRecentUpdateStrategy.observeAsState()
    val showMoveLeft = isCurrentlyPinned && !pinnedUS.isAutomatic || !recentUS.isAutomatic
    val showMoveRight = isCurrentlyPinned && !pinnedUS.isAutomatic || !recentUS.isAutomatic

    @Composable
    fun Action(icon: ImageVector, action: suspend () -> Unit) {
        SnyggBox(
            elementName = FlorisImeUi.MediaEmojiKeyPopupElement.elementName,
            modifier = Modifier
                .pointerInput(Unit) {
                    detectTapGestures {
                        scope.launch {
                            action()
                            onHistoryAction()
                        }
                    }
                }
                .width(EmojiBaseWidth)
                .height(emojiKeyHeight),
        ) {
            SnyggIcon(
                modifier = Modifier.align(Alignment.Center),
                imageVector = icon,
            )
        }
    }

    val numActions = 1
    if (visible) {
        Popup(
            alignment = Alignment.TopCenter,
            offset = with(LocalDensity.current) {
                val y = -emojiKeyHeight * ceil(numActions / 6f)
                IntOffset(x = 0, y = y.toPx().toInt())
            },
            onDismissRequest = onDismiss,
        ) {
            SnyggRow(
                elementName = FlorisImeUi.MediaEmojiKeyPopupBox.elementName,
                modifier = Modifier
                    .widthIn(max = EmojiBaseWidth * 6),
            ) {
                if (isCurrentlyPinned) {
                    Action(
                        icon = Icons.Outlined.PushPin,
                        action = {
                            EmojiHistoryHelper.unpinEmoji(prefs, emoji)
                        },
                    )
                } else {
                    Action(
                        icon = Icons.Outlined.PushPin,
                        action = {
                            EmojiHistoryHelper.pinEmoji(prefs, emoji)
                        },
                    )
                }
                if (showMoveLeft) {
                    Action(
                        icon = Icons.AutoMirrored.Default.KeyboardArrowLeft,
                        action = {
                            EmojiHistoryHelper.moveEmoji(prefs, emoji, -1)
                        },
                    )
                }
                if (showMoveRight) {
                    Action(
                        icon = Icons.AutoMirrored.Default.KeyboardArrowRight,
                        action = {
                            EmojiHistoryHelper.moveEmoji(prefs, emoji, 1)
                        },
                    )
                }
                Action(
                    icon = Icons.Outlined.Delete,
                    action = {
                        EmojiHistoryHelper.removeEmoji(prefs, emoji)
                        context.showShortToast(
                            R.string.emoji__history__removal_success_message,
                            "emoji" to emoji.value,
                        )
                    },
                )
            }
        }
    }
}

@Composable
fun EmojiText(
    text: String,
    emojiCompatInstance: EmojiCompat?,
    modifier: Modifier = Modifier,
    color: Color = Color.Black,
    fontSize: TextUnit = EmojiDefaultFontSize,
) {
    if (emojiCompatInstance != null) {
        AndroidView(
            modifier = modifier,
            factory = { context ->
                EmojiTextView(context).also {
                    it.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSize.value)
                    it.setTextColor(color.toArgb())
                }
            },
            update = { view ->
                view.text = text
            },
        )
    } else {
        AndroidView(
            modifier = modifier,
            factory = { context ->
                TextView(context).also {
                    it.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSize.value)
                    it.setTextColor(color.toArgb())
                }
            },
            update = { view ->
                view.text = text
            },
        )
    }
}
