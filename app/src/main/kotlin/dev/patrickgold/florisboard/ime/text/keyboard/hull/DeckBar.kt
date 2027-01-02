package dev.patrickgold.florisboard.ime.text.keyboard.hull

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import dev.patrickgold.florisboard.ime.nlp.SuggestionCandidate
import dev.patrickgold.florisboard.ime.smartbar.BarCell
import dev.patrickgold.florisboard.ime.smartbar.QuickKey
import kotlin.math.min

/** Where the parts of the command deck's smart bar are, in design units of a sheet [HullGeometry.KEYS_TOP] high. */
internal object DeckBarSheet {
    const val TOP = 4.8f
    const val BOTTOM = 42.7f
    const val BASELINE = 29f
    val ESC = 3.2f..64.8f
    val MENU = 81.3f..142.7f
    val EMOJI = 144.1f..205.5f
    val FRAME = 208.7f..393.7f
    val WINDOW = 212.5f..389.9f
    val VOICE = 410.2f..471.8f

    /** Touch: the ends of ESC, MENU, EMOJI, and the beginning of VOICE. */
    const val ESC_END = 73f
    const val MENU_END = 143.4f
    const val EMOJI_END = 207.1f
    const val VOICE_START = 401.8f

    /** The middles of the three suggestions. */
    val SLOTS = listOf(241.5f, 302.5f, 361.2f)
    const val SLOT_WIDTH = 55f
}

/** The bar's own frame: two round caps with a coloured tick beside each, and the window between them. */
internal fun HullPen.deckBar(left: String, right: String, pressed: String?, live: Color?, hasButtons: Boolean = true) = with(DeckBarSheet) {
    box(0f, 0f, HullGeometry.WIDTH, HullGeometry.KEYS_TOP, DeckPaint.FIELD)
    box(0f, 0f, HullGeometry.WIDTH, 0.8f, DeckPaint.LINE)
    val round = (BOTTOM - TOP) / 2
    fun cap(shape: String, isPressed: Boolean) = paths.svg(shape).let {
        if (isPressed) fill(it, DeckPaint.pressed(DeckPaint.KEY)) else if (live != null) fill(it, live) else lit(it, DeckPaint.KEY, DeckPaint.EDGE)
    }
    cap(roundBox(ESC.start, TOP, ESC.endInclusive, BOTTOM, tl = round, bl = round), pressed == "left")
    cap(roundBox(VOICE.start, TOP, VOICE.endInclusive, BOTTOM, tr = round, br = round), pressed == "voice")
    box(68.2f, TOP, 78f, BOTTOM, DeckPaint.TICK)
    box(396.9f, TOP, 406.8f, BOTTOM, DeckPaint.CYAN)
    val size = 15f * min(1f, 52f / widthOf(left, 15f))
    text(35.2f, BASELINE - (15f - size) * 0.35f, size, left, DeckPaint.INK, Anchor.MIDDLE)
    text(439.9f, BASELINE, 15f, right, DeckPaint.INK, Anchor.MIDDLE, maxWidth = 54f)
    val frame = if (hasButtons) FRAME.start else MENU.start
    box(frame, TOP, FRAME.endInclusive, BOTTOM, DeckPaint.FRAME)
    fill(paths.svg(roundBox(frame + 3.8f, 8.6f, WINDOW.endInclusive, 38.9f, 6f)), DeckPaint.WINDOW)
}

private fun HullPen.button(at: ClosedFloatingPointRange<Float>, word: String, isOn: Boolean, isPressed: Boolean) = with(DeckBarSheet) {
    box(at.start, TOP, at.endInclusive, BOTTOM, if (isOn) DeckPaint.CYAN else DeckPaint.BUTTON_RIM)
    box(at.start + 1.4f, TOP + 1.4f, at.endInclusive - 1.4f, BOTTOM - 1.4f, if (isPressed) DeckPaint.pressed(DeckPaint.BUTTON) else DeckPaint.BUTTON)
    text(
        (at.start + at.endInclusive) / 2, BASELINE, 15f, word, if (isPressed) Color.White else if (isOn) DeckPaint.CYAN else DeckPaint.WORD,
        Anchor.MIDDLE, maxWidth = 54f,
    )
}

/** The signs of the quick menu in the window, each around its own middle; the voice provider is a word. */
private val QUICK_SIGNS = mapOf(
    QuickKey.CLIP to "M-3 -5.4H-6V7.6H6V-5.4H3M-3 -7.4H3V-3.6H-3Z",
    QuickKey.LAYOUT to "M-9 -6H9V6H-9ZM-5.6 -2.4H-4.6M-1.9 -2.4H-.9M1.8 -2.4H2.8M5.5 -2.4H6M-4.6 2.4H4.6",
    QuickKey.HOTSPOT to "M-1 1.6A1 1 0 1 0 1 1.6A1 1 0 1 0 -1 1.6M-3.6 5.2A5 5 0 1 1 3.6 5.2M-6.4 7.8A8.8 8.8 0 1 1 6.4 7.8",
    QuickKey.DEV to "M-4.6 -5.4L-10 0L-4.6 5.4M4.6 -5.4L10 0L4.6 5.4M1.8 -7L-1.8 7",
)

/**
 * The smart bar of the command deck: ESC, MENU, EMOJI, a window with three suggestions, and VOICE, as in Sam's picture.
 *
 * While there is nothing to suggest the window holds [cells]: the quick menu as signs, the boards to switch to, or what
 * can be done with selected text. MENU brings the quick menu up mid-sentence, and from there opens the overflow panel.
 */
@Composable
internal fun DeckBar(
    suggestions: HullSuggestions?,
    slots: List<SuggestionCandidate?>,
    cells: List<BarCell>?,
    isMenuOpen: Boolean,
    isAgentWaiting: Boolean,
    holdMs: Long,
    onDown: (Boolean) -> Unit,
    onEsc: () -> Unit,
    onMenu: () -> Unit,
    onMenuHold: () -> Unit,
    onEmoji: () -> Unit,
    onEmojiHold: () -> Unit,
    onVoice: () -> Unit,
    onVoiceHold: () -> Unit,
    onPick: (SuggestionCandidate) -> Unit,
    onHold: (SuggestionCandidate) -> Boolean,
    /** What fills the window when it holds neither words nor cells. */
    other: @Composable RowScope.() -> Unit,
) {
    val style = rememberDeckStyle()
    val measurer = rememberTextMeasurer(cacheSize = 64)
    var pressed by remember { mutableStateOf<String?>(null) }
    fun press(id: String) = { isDown: Boolean ->
        pressed = if (isDown) id else null
        onDown(isDown)
    }

    val window = DeckBarSheet.WINDOW
    val pitch = (window.endInclusive - window.start) / (cells?.size ?: 1)
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize().clipToBounds()) {
            val scale = HullScale(size.width, size.height, top = 0f, bottom = HullGeometry.KEYS_TOP)
            HullPen(this, scale, measurer, style).run {
                deckBar("ESC", "VOICE", pressed, live = null)
                button(DeckBarSheet.MENU, if (isAgentWaiting) "AGENT" else "MENU", isOn = isMenuOpen || isAgentWaiting, pressed == "menu")
                button(DeckBarSheet.EMOJI, "EMOJI", isOn = false, pressed == "emoji")
                cells?.forEachIndexed { i, cell -> cell(cell, window.start + pitch * i, pitch, pressed == cell.spoken, hasSeam = i > 0) }
                if (suggestions != null) words(suggestions, pressed)
            }
        }
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(DeckBarSheet.ESC_END).fillMaxHeight().hullButton("Escape", press("left"), onHold = { false }, onTap = onEsc))
            Box(
                Modifier.weight(DeckBarSheet.MENU_END - DeckBarSheet.ESC_END).fillMaxHeight()
                    .hullButton(if (isAgentWaiting) "Agent" else "Menu", press("menu"), onHold = { onMenuHold(); true }, onTap = onMenu),
            )
            Box(
                Modifier.weight(DeckBarSheet.EMOJI_END - DeckBarSheet.MENU_END).fillMaxHeight()
                    .hullButton("Emoji", press("emoji"), onHold = { onEmojiHold(); true }, onTap = onEmoji),
            )
            Row(Modifier.weight(DeckBarSheet.VOICE_START - DeckBarSheet.EMOJI_END).fillMaxHeight()) {
                when {
                    // The braces around the loop matter: see ComposableLoopTest.
                    cells != null -> {
                        for (cell in cells) {
                            Box(
                                Modifier.weight(1f).fillMaxHeight().semantics { selected = cell.isOn }
                                    .hullButton(cell.spoken, press(cell.spoken), onHold = { false }, onTap = { if (cell.isEnabled) cell.onTap() }),
                            )
                        }
                    }
                    suggestions != null -> slots.forEachIndexed { i, candidate ->
                        if (candidate == null) Spacer(Modifier.weight(1f)) else Box(
                            Modifier.weight(1f).fillMaxHeight().hullButton(
                                candidate.text.toString(), press("$i"), holdMs, onHold = { onHold(candidate) }, onTap = { onPick(candidate) },
                            ),
                        )
                    }
                    else -> Row(Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 9.dp)) { other() }
                }
            }
            Box(
                Modifier.weight(HullGeometry.WIDTH - DeckBarSheet.VOICE_START).fillMaxHeight()
                    .hullButton("Voice", press("voice"), onHold = { onVoiceHold(); true }, onTap = onVoice),
            )
        }
    }
}

private fun HullPen.cell(cell: BarCell, left: Float, width: Float, isPressed: Boolean, hasSeam: Boolean) {
    val x = left + width / 2
    if (hasSeam) box(left - 0.6f, 14f, left + 0.6f, 33.5f, DeckPaint.RIM)
    val color = when {
        isPressed -> Color.White
        cell.isOn -> DeckPaint.CYAN
        !cell.isEnabled -> DeckPaint.LAMP
        else -> DeckPaint.WORD
    }
    val sign = QUICK_SIGNS[cell.key]
    if (sign != null) return stroke(paths.around(sign, x, 23.75f, 0.95f), color, 1.7f)
    // Two short words stand one above the other.
    val words = cell.word.split(' ')
    val size = min(12.5f, 12.5f * (width - 4) / words.maxOf { widthOf(it, 12.5f) })
    words.forEachIndexed { i, word ->
        val y = 23.75f + size * 0.35f + (i - (words.size - 1) / 2f) * 12f
        text(x, y, size, word, color, Anchor.MIDDLE)
    }
}

/** The word space is about to commit is in the middle, coral when that changes what was typed. */
private fun HullPen.words(suggestions: HullSuggestions, pressed: String?) {
    val middle = suggestions.middle?.text?.toString() ?: suggestions.commits
    val color = when {
        suggestions.willFix -> DeckPaint.FIX
        // A prediction for the next word: nothing is committed yet, so it isn't lit.
        suggestions.commits.isEmpty() -> DeckPaint.SIDE
        else -> DeckPaint.WORD
    }
    listOf(suggestions.left?.text?.toString() to DeckPaint.SIDE, middle to color, suggestions.right?.text?.toString() to DeckPaint.SIDE)
        .forEachIndexed { i, (word, rest) ->
            text(
                DeckBarSheet.SLOTS[i], DeckBarSheet.BASELINE, 14.9f, word.orEmpty(), if (pressed == "$i") Color.White else rest,
                Anchor.MIDDLE, maxWidth = DeckBarSheet.SLOT_WIDTH, face = Face.LETTER,
            )
        }
}
