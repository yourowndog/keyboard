package dev.patrickgold.florisboard.ime.text.keyboard.hull

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import dev.patrickgold.florisboard.FlorisImeService
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.editorInstance
import dev.patrickgold.florisboard.ime.ImeUiMode
import dev.patrickgold.florisboard.ime.keyboard.ComputingEvaluator
import dev.patrickgold.florisboard.ime.nlp.HarvestRoute
import dev.patrickgold.florisboard.ime.nlp.RecallCandidate
import dev.patrickgold.florisboard.ime.nlp.SuggestionCandidate
import dev.patrickgold.florisboard.ime.smartbar.BarCell
import dev.patrickgold.florisboard.ime.smartbar.QuickMenu
import dev.patrickgold.florisboard.ime.smartbar.SelectionCommand
import dev.patrickgold.florisboard.ime.smartbar.cycleTranscriptionProvider
import dev.patrickgold.florisboard.ime.smartbar.rememberLayoutCells
import dev.patrickgold.florisboard.ime.smartbar.rememberQuickCells
import dev.patrickgold.florisboard.ime.smartbar.shortName
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickAction
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyboard
import dev.patrickgold.florisboard.ime.text.keyboard.appShortName
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.florisboard.nlpManager
import dev.patrickgold.florisboard.subtypeManager
import dev.patrickgold.florisboard.voiceManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.florisboard.lib.compose.stringRes
import kotlin.math.abs
import kotlin.math.sqrt

/** What the middle of the hull's smart bar holds. */
internal enum class HullBarContent {
    /** The three suggestion slots, empty ones included. */
    SUGGESTIONS,

    /** What can be done with the selected text ([SelectionCommand]), in the shut bar. */
    SELECTION,

    /** Something else brings its own content: autofill, a copied item, an agent. */
    OTHER,

    /** A swatch of each look, to pick one. */
    LOOKS,

    /** The quick menu's keys ([rememberQuickCells]), in the shut bar. */
    KEYS,

    /** The boards to switch to ([rememberLayoutCells]), in the shut bar. */
    LAYOUTS,
}

/** Whether the board now on screen is the hull, so the smart bar above it should match. */
@Composable
internal fun rememberIsHull(): Boolean {
    val keyboardManager by LocalContext.current.keyboardManager()
    val evaluator by keyboardManager.activeEvaluator.collectAsState()
    val keyboard = evaluator.keyboard as? TextKeyboard ?: return false
    return remember(keyboard) { HullGeometry.isHull(keyboard) }
}

/** Whether that board is the command deck, which has a smart bar of its own ([DeckBar]). */
@Composable
internal fun rememberIsDeck(): Boolean {
    val keyboardManager by LocalContext.current.keyboardManager()
    val evaluator by keyboardManager.activeEvaluator.collectAsState()
    val keyboard = evaluator.keyboard as? TextKeyboard ?: return false
    return remember(keyboard) { HullGeometry.isDeck(keyboard) }
}

/** The bar's touch areas, left to right; both ends are a key and a half wide, like Shift and Delete. */
private const val CAP = HullGeometry.PITCH * 1.5f
private const val MIDDLE_START = 182f
private const val MIDDLE_END = 293f
private const val VOICE_START = HullGeometry.WIDTH - CAP

/** The app's name keeps its place and size when the bar opens or shuts. */
private const val NAME_LEFT = 14f
private const val NAME_WIDTH = 54f

/** The window between the frame's two rounded ends. */
private const val WINDOW_LEFT = 95.7f
private const val WINDOW_RIGHT = 379f
private const val WINDOW = "M91 7H384A17.5 17.5 0 0 1 384 42H91A17.5 17.5 0 0 1 91 7Z"

private val SWATCH_PITCH = (WINDOW_RIGHT - WINDOW_LEFT) / HullLook.entries.size

private val PROFILE_ACTION = QuickAction.InsertKey(TextKeyData.TOGGLE_KEYBOARD_PROFILE)
private val MENU_ACTION = QuickAction.InsertKey(TextKeyData.TOGGLE_ACTIONS_OVERFLOW)
private val AGENT_ACTION = QuickAction.InsertKey(TextKeyData.TOGGLE_AGENT_PANEL)
private val ESCAPE_ACTION = QuickAction.InsertKey(TextKeyData.ESCAPE)
private val VOICE_ACTION = QuickAction.InsertKey(TextKeyData.VOICE_INPUT)

/**
 * The top of the hull: the app's name, three suggestions in a window, and VOICE. With nothing to
 * suggest the window is shut and the bar is cut into the quick menu's keys ([HullDock]).
 *
 * Every other board has the same bar in the launcher's colours, with round ends because no frame
 * goes on below it.
 *
 * Tapping the app's name mid-sentence shows the quick menu ([QuickMenu]); where that shows already it
 * opens MENU, the overflow panel. It opens the question of an agent that waits for an answer; holding
 * it switches between Text and Code. Holding VOICE opens voice history. [other] fills the window when
 * [content] is [HullBarContent.OTHER].
 *
 * While MENU is open over the hull the window shows a swatch of each [HullLook]. Tapping one paints the board in it
 * and closes MENU, but leaves the swatches up, so that looks can be tried on the board itself. DONE
 * brings the suggestions back; typing works meanwhile.
 */
@Composable
internal fun RowScope.HullSmartbar(
    evaluator: ComputingEvaluator,
    content: HullBarContent,
    isMenuOpen: Boolean,
    isAgentWaiting: Boolean,
    other: @Composable RowScope.() -> Unit,
) {
    val context = LocalContext.current
    val nlpManager by context.nlpManager()
    val editorInstance by context.editorInstance()
    val keyboardManager by context.keyboardManager()
    val subtypeManager by context.subtypeManager()
    val prefs by FlorisPreferenceStore

    val candidates by nlpManager.activeCandidatesFlow.collectAsState()
    val editorContent by editorInstance.activeContentFlow.collectAsState()
    val typed = editorContent.currentWordText
    val suggestions = remember(candidates, typed) { HullSuggestions.of(candidates, typed) }
    val slots = listOf(suggestions.left, suggestions.middle, suggestions.right)
    val isHull = rememberIsHull()
    val isDeck = rememberIsDeck()
    val style = rememberHullStyle(isHull)
    val paint = style.paint
    val scope = rememberCoroutineScope()

    fun run(action: QuickAction) {
        action.onPointerDown(context)
        action.onPointerUp(context)
    }

    val commandCells = SelectionCommand.entries.map { command ->
        val word = stringRes(command.labelRes).uppercase()
        BarCell(word, word, isEnabled = evaluator.evaluateEnabled(command.data)) { run(command.action) }
    }
    val quickCells = rememberQuickCells()
    val layoutCells = rememberLayoutCells()
    var isPicking by remember { mutableStateOf(false) }
    val shown = if (isHull && !isDeck && (isPicking || isMenuOpen && !isAgentWaiting)) HullBarContent.LOOKS else content
    val showsSlots = shown == HullBarContent.SUGGESTIONS
    val cells = when (shown) {
        HullBarContent.KEYS -> quickCells
        HullBarContent.LAYOUTS -> layoutCells
        HullBarContent.SELECTION -> commandCells
        else -> null
    }
    val dock = cells?.let(HullDock::place)
    var pressed by remember { mutableStateOf<String?>(null) }

    val name = if (isAgentWaiting) "AGENT" else appShortName(evaluator.editorInfo.packageName) ?: "OMNI"

    fun press(id: String) = pressFeedback { pressed = if (it) id else null }

    fun tapApp() = when {
        isAgentWaiting -> run(AGENT_ACTION)
        isMenuOpen -> run(MENU_ACTION)
        QuickMenu.request == QuickMenu.Request.LAYOUTS -> QuickMenu.request = null
        shown == HullBarContent.KEYS -> run(MENU_ACTION)
        else -> QuickMenu.request = QuickMenu.Request.KEYS
    }

    fun pick(look: HullLook) {
        isPicking = true
        if (isMenuOpen) run(MENU_ACTION)
        scope.launch { prefs.keyboard.hullLook.set(look) }
    }

    fun holdCandidate(candidate: SuggestionCandidate): Boolean = when {
        // A recall entry (a plate, "No cams") is not a word to add to the dictionary.
        candidate is RecallCandidate -> false
        candidate.isEligibleForUserRemoval -> nlpManager.removeSuggestion(subtypeManager.activeSubtype, candidate)
        else -> {
            nlpManager.addToUserDictionary(subtypeManager.activeSubtype, candidate)
            true
        }
    }

    val owner = remember { Any() }
    DisposableEffect(Unit) { onDispose { HullLink.clear(owner) } }
    if (isDeck) {
        SideEffect { HullLink.set(owner, showsSlots && suggestions.willFix, appColor = null, isDocked = false) }
        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
            DeckBar(
                suggestions.takeIf { showsSlots }, slots, cells, isMenuOpen, isAgentWaiting, prefs.keyboard.longPressDelay.get().toLong(),
                onDown = pressFeedback { },
                onEsc = { run(ESCAPE_ACTION) },
                onMenu = { tapApp() },
                onMenuHold = { run(PROFILE_ACTION) },
                onEmoji = { keyboardManager.activeState.imeUiMode = ImeUiMode.MEDIA },
                onEmojiHold = { keyboardManager.activeState.imeUiMode = ImeUiMode.CLIPBOARD },
                onVoice = { run(VOICE_ACTION) },
                onVoiceHold = { keyboardManager.activeState.imeUiMode = ImeUiMode.VOICE_HISTORY },
                onPick = { keyboardManager.commitCandidate(it, HarvestRoute.BAR_PICK) },
                onHold = { holdCandidate(it) },
                other = other,
            )
        }
        return
    }
    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
        val appColor = when {
            pressed == "app" || isMenuOpen -> paint.on
            isAgentWaiting || isPicking -> paint.live
            else -> paint.app
        }
        val appInk = when (appColor) {
            paint.on -> paint.onInk
            paint.live -> paint.liveInk
            else -> paint.appInk
        }
        // The tab of a held top-row letter stands in the window: what it would cut in two steps aside.
        val tab = HullHold.tab
        fun isFree(left: Float, right: Float) = tab?.isOver(left, right) != true
        val showsMiddle = isFree(MIDDLE_START, MIDDLE_END)
        val willFix = showsSlots && suggestions.willFix && showsMiddle
        SideEffect { HullLink.set(owner, willFix, appColor, isDocked = dock != null) }
        BarCanvas(
            style, appColor, if (willFix) paint.live else paint.line, if (pressed == "voice") paint.on else paint.voice,
            isHull = isHull, isDocked = dock != null, isForeign = shown == HullBarContent.OTHER,
        ) {
            val isClosing = shown == HullBarContent.LAYOUTS
            val word = if (isPicking) "DONE" else if (isClosing) "CLOSE" else name
            val wordInk = if (isClosing && appColor == paint.app) paint.cellInk else appInk
            if (isFree(NAME_LEFT, CAP)) squeezed(NAME_LEFT, 40.5f, HullBoardArt.LABEL, word, wordInk, maxWidth = NAME_WIDTH)
            squeezed(
                if (isHull) 465f else 462f, 40.5f, HullBoardArt.LABEL, if (isPicking) style.look.name else "VOICE",
                if (pressed == "voice") paint.onInk else paint.voiceInk, maxWidth = 56f, Anchor.END,
            )
            if (shown == HullBarContent.LOOKS) swatches(style.look)
            dock?.let { with(HullDock) { cells(it, pressed, ::isFree) } }
            if (showsSlots) {
                if (isFree(102f, 174f)) side(suggestions.left, 138f, pressed == "0")
                if (showsMiddle) middle(suggestions, pressed == "1")
                if (isFree(301f, 373f)) side(suggestions.right, 337f, pressed == "2")
            }
        }
        Row(Modifier.fillMaxSize()) {
            if (showsSlots) {
                Box(
                    Modifier.weight(CAP).fillMaxHeight().hullButton(
                        "$name, menu", onDown = press("app"),
                        onHold = { run(PROFILE_ACTION); true },
                        onTap = { tapApp() },
                    ),
                )
                val widths = listOf(MIDDLE_START - CAP, MIDDLE_END - MIDDLE_START, VOICE_START - MIDDLE_END)
                slots.forEachIndexed { i, candidate ->
                    if (candidate == null) {
                        Spacer(Modifier.weight(widths[i]))
                    } else {
                        Box(
                            Modifier.weight(widths[i]).fillMaxHeight().hullButton(
                                candidate.text.toString(), onDown = press("$i"),
                                holdMs = prefs.keyboard.longPressDelay.get().toLong(),
                                onHold = { holdCandidate(candidate) },
                                onTap = { keyboardManager.commitCandidate(candidate, HarvestRoute.BAR_PICK) },
                            ),
                        )
                    }
                }
                Box(
                    Modifier.weight(CAP).fillMaxHeight().hullButton(
                        "Voice", onDown = press("voice"),
                        onHold = { keyboardManager.activeState.imeUiMode = ImeUiMode.VOICE_HISTORY; true },
                        onTap = { run(VOICE_ACTION) },
                    ),
                )
            } else if (dock != null) {
                Box(
                    Modifier.weight(HullDock.APP_RIGHT + HullDock.SEAM / 2).fillMaxHeight().hullButton(
                        if (shown == HullBarContent.LAYOUTS) "Close" else "$name, menu", onDown = press("app"),
                        onHold = { run(PROFILE_ACTION); true },
                        onTap = { tapApp() },
                    ),
                )
                for (place in dock) {
                    val cell = place.cell
                    Box(
                        Modifier.weight(place.touchWidth).fillMaxHeight()
                            .semantics { selected = cell.isOn }
                            .hullButton(
                                cell.spoken, onDown = press(cell.word), onHold = { false },
                                onTap = { if (cell.isEnabled) cell.onTap() },
                            ),
                    )
                }
                Box(
                    Modifier.weight(HullGeometry.WIDTH - HullDock.VOICE_LEFT + HullDock.SEAM / 2).fillMaxHeight().hullButton(
                        "Voice", onDown = press("voice"),
                        onHold = { keyboardManager.activeState.imeUiMode = ImeUiMode.VOICE_HISTORY; true },
                        onTap = { run(VOICE_ACTION) },
                    ),
                )
            } else if (shown == HullBarContent.LOOKS) {
                Box(
                    Modifier.weight(WINDOW_LEFT).fillMaxHeight().hullButton(
                        if (isPicking) "Done" else "$name, menu", onDown = press("app"),
                        onHold = { if (!isPicking) run(PROFILE_ACTION); !isPicking },
                        onTap = { if (isPicking) isPicking = false else run(MENU_ACTION) },
                    ),
                )
                for (look in HullLook.entries) {
                    Box(
                        Modifier.weight(SWATCH_PITCH).fillMaxHeight()
                            .semantics { selected = look == style.look }
                            .hullButton("${look.name} look", onDown = press("look"), onHold = { false }, onTap = { pick(look) }),
                    )
                }
                Box(
                    Modifier.weight(HullGeometry.WIDTH - WINDOW_RIGHT).fillMaxHeight().hullButton(
                        if (isPicking) "Next look" else "Voice", onDown = press("voice"), onHold = { false },
                        onTap = { if (isPicking) pick(style.look.next) else run(VOICE_ACTION) },
                    ),
                )
            } else {
                // What is not a suggestion stays inside the window, clear of its rounded ends.
                Box(
                    Modifier.weight(WINDOW_LEFT).fillMaxHeight().hullButton(
                        "$name, menu", onDown = press("app"),
                        onHold = { run(PROFILE_ACTION); true },
                        onTap = { tapApp() },
                    ),
                )
                Row(Modifier.weight(WINDOW_RIGHT - WINDOW_LEFT).fillMaxHeight()) {
                    other()
                }
                Box(
                    Modifier.weight(HullGeometry.WIDTH - WINDOW_RIGHT).fillMaxHeight().hullButton(
                        "Voice", onDown = press("voice"),
                        onHold = { keyboardManager.activeState.imeUiMode = ImeUiMode.VOICE_HISTORY; true },
                        onTap = { run(VOICE_ACTION) },
                    ),
                )
            }
        }
    }
}

/**
 * The same bar while voice runs: the frame's two ends stay where they are, light up
 * ([voiceLight]), and hold the wave between them.
 *
 * Left cancels, right sends (or tries again after a failed take), the wave pauses and resumes, and
 * the name at its end is the transcription provider, which a tap changes.
 */
@Composable
internal fun HullVoiceBar(modifier: Modifier = Modifier, isHull: Boolean = true) {
    val context = LocalContext.current
    val keyboardManager by context.keyboardManager()
    val voiceManager by context.voiceManager()
    val state by keyboardManager.activeState.collectAsState()
    val provider by voiceManager.transcriptionProvider.collectAsState()
    val isDeck = rememberIsDeck()
    val style = rememberHullStyle(isHull && !isDeck)
    val paint = style.paint
    val isListening = state.isRecording
    val isWorking = state.isTranscribing && !isListening
    val isPaused = isListening && state.isPaused
    var pressed by remember { mutableStateOf<String?>(null) }
    val wave = remember { FloatArray(WAVE_BARS) }
    var clock by remember { mutableLongStateOf(0L) }

    // The wave moves on by one bar at a steady pace, newest loudness at the right.
    LaunchedEffect(isListening, isPaused) {
        if (!isListening) wave.fill(0f)
        while (isListening && !isPaused) {
            wave.copyInto(wave, 0, 1)
            wave[wave.lastIndex] = sqrt(keyboardManager.whisperAmplitude.value.coerceIn(0f, 1f))
            clock = SystemClock.uptimeMillis()
            delay(WAVE_STEP_MS)
        }
    }
    LaunchedEffect(isWorking) {
        while (isWorking) withFrameMillis { clock = SystemClock.uptimeMillis() }
    }

    fun press(id: String) = pressFeedback { pressed = if (it) id else null }

    val deckStyle = rememberDeckStyle()
    val deckMeasurer = rememberTextMeasurer(cacheSize = 32)
    Box(modifier.fillMaxSize()) {
        val live = voiceLight(state, paint)
        val right = if (isWorking) "WAIT" else if (isListening) "SEND" else "RETRY"
        val left = if (isListening || isWorking) "CANCEL" else "CLOSE"
        fun HullPen.middle() {
            when {
                isWorking -> workingWave(clock)
                isPaused -> text(207f, 33f, 24f, "PAUSED", paint.listen, Anchor.MIDDLE)
                isListening -> {
                    clock // Redraws once per step: the array itself is not observable.
                    listeningWave(wave)
                }
                else -> text(207f, 33f, 24f, "HISTORY", paint.text, Anchor.MIDDLE)
            }
            if (!isWorking) text(372f, 32f, 15f, provider.shortName(), paint.side, Anchor.END, maxWidth = 48f)
        }
        if (isDeck) Canvas(Modifier.fillMaxSize().clipToBounds()) {
            val scale = HullScale(size.width, size.height, top = 0f, bottom = HullGeometry.KEYS_TOP)
            HullPen(this, scale, deckMeasurer, deckStyle).run {
                deckBar(left, right, if (pressed == "right") "voice" else pressed, live, hasButtons = false)
                middle()
            }
        } else {
            val color = live ?: paint.app
            val ink = if (live == null) paint.appInk else paint.liveInk
            BarCanvas(
                style, if (pressed == "left") paint.on else color, color, if (pressed == "right") paint.on else color, isHull = isHull,
            ) {
                squeezed(if (isHull) 10f else 14f, 40f, HullBoardArt.LABEL, left, if (pressed == "left") paint.onInk else ink, maxWidth = 60f)
                squeezed(
                    if (isHull) 465f else 462f, 40f, HullBoardArt.LABEL, right, if (pressed == "right") paint.onInk else ink, maxWidth = 60f, Anchor.END,
                )
                middle()
            }
        }
        Row(Modifier.fillMaxSize()) {
            Box(
                Modifier.weight(CAP).fillMaxHeight().hullButton(
                    "Cancel voice", onDown = press("left"), onHold = { false },
                    onTap = { keyboardManager.cancelVoiceInput() },
                ),
            )
            Box(
                Modifier.weight(PROVIDER_START - CAP).fillMaxHeight().hullButton(
                    if (isListening) "Pause or resume" else "Voice history", onDown = {}, onHold = { false },
                    onTap = {
                        when {
                            isWorking -> Unit
                            isPaused -> keyboardManager.resumeVoiceCapture()
                            isListening -> keyboardManager.pauseVoiceCapture()
                            else -> keyboardManager.activeState.imeUiMode = ImeUiMode.VOICE_HISTORY
                        }
                    },
                ),
            )
            Box(
                Modifier.weight(VOICE_START - PROVIDER_START).fillMaxHeight().hullButton(
                    "Transcription by ${provider.shortName()}", onDown = press("provider"), onHold = { false },
                    onTap = { if (!isWorking) voiceManager.cycleTranscriptionProvider() },
                ),
            )
            Box(
                Modifier.weight(CAP).fillMaxHeight().hullButton(
                    if (isListening) "Send" else "Try again", onDown = press("right"), onHold = { false },
                    onTap = {
                        when {
                            isWorking -> Unit
                            isListening -> keyboardManager.submitVoiceCapture()
                            else -> keyboardManager.retryTranscription()
                        }
                    },
                ),
            )
        }
    }
}

private const val PROVIDER_START = 322f
private const val WAVE_BARS = 34
private const val WAVE_PITCH = 6.5f
private const val WAVE_STEP_MS = 45L
private const val WORK_LOOP_MS = 1_600L

private fun HullPen.waveBar(i: Int, height: Float, color: Color) {
    val x = WINDOW_LEFT + i * WAVE_PITCH
    box(x, 25f - height / 2, x + 3.6f, 25f + height / 2, color)
}

private fun HullPen.listeningWave(wave: FloatArray) = wave.forEachIndexed { i, loudness ->
    // The far end fades down into the frame's round corner.
    val height = 2.5f + loudness * 29f * ((i + 1) / 6f).coerceAtMost(1f)
    waveBar(i, height, if (height > 18f) paint.text else paint.wave)
}

/** A light runs through the window while the words are on their way. */
private fun HullPen.workingWave(clock: Long) {
    val at = (clock % WORK_LOOP_MS) / WORK_LOOP_MS.toFloat() * 1.1f
    val count = ((WINDOW_RIGHT - WINDOW_LEFT) / WAVE_PITCH).toInt()
    for (i in 0 until count) {
        val distance = at - i / count.toFloat()
        when {
            abs(distance) < 0.04f -> waveBar(i, 26f, paint.text)
            abs(distance) < 0.09f -> waveBar(i, 14f, paint.text)
            else -> waveBar(i, 6f, if (distance > 0f) paint.work else paint.line)
        }
    }
}

/** Paints the frame's top, in one drawing, and [content] over it. */
@Composable
private fun BarCanvas(
    style: HullStyle,
    app: Color,
    bar: Color,
    voice: Color,
    /** Whether the frame goes on in the board below. */
    isHull: Boolean = true,
    /** Without a window: [HullDock]. */
    isDocked: Boolean = false,
    /** The window holds what others draw, in colours that count on a dark ground. */
    isForeign: Boolean = false,
    content: HullPen.() -> Unit,
) {
    val measurer = rememberTextMeasurer(cacheSize = 64)
    // The shapes run on into the board below, which draws its own part of them.
    Canvas(
        Modifier.fillMaxSize().clipToBounds()
            .hullGlitch(style.paint.live, style.paint.latch, top = 0f, bottom = HullGeometry.KEYS_TOP),
    ) {
        val scale = HullScale(size.width, size.height, top = 0f, bottom = HullGeometry.KEYS_TOP)
        val paths = HullPaths(scale)
        val shape = BarShape(paths, isHull, isDocked)
        HullPen(this, scale, measurer, style).run {
            box(0f, 0f, HullGeometry.WIDTH, HullGeometry.KEYS_TOP, paint.field)
            edgeLight(shape.app, shape.voice)
            if (isForeign && paint.isLight) fill(paths.svg(WINDOW), paint.corner)
            solid(shape.app, app, HullPart.FRAME)
            shape.bar?.let { strip(it, bar) }
            solid(shape.voice, voice, HullPart.FRAME)
            content()
            if (isDocked) stroke(paths.svg(HullDock.cutLine(isClosed = !isHull)), paint.field, HullDock.CUT)
        }
    }
    // On its own, so that the light can move without setting any type again.
    Canvas(Modifier.fillMaxSize().clipToBounds()) {
        val scale = HullScale(size.width, size.height, top = 0f, bottom = HullGeometry.KEYS_TOP)
        HullPen(this, scale, measurer, style).run {
            val shape = BarShape(paths, isHull, isDocked)
            sheen(
                listOfNotNull(
                    SheenPiece(SheenPiece.APP, shape.app, isTiled = true),
                    shape.bar?.let { SheenPiece(SheenPiece.BAR, it, takesLine = true) },
                    SheenPiece(SheenPiece.VOICE, shape.voice, isTiled = true),
                ),
            )
        }
    }
}

/** The bar's own part of the frame: its two ends, and the rail over the window while that is open. */
private class BarShape(paths: HullPaths, isHull: Boolean, isDocked: Boolean) {
    private val frame = if (isDocked) null else paths.svg(HullFrame.FRAME)
    val app = when {
        frame == null -> paths.svg(HullDock.app(isClosed = !isHull))
        isHull -> paths.cut(frame, 0f, 0f, HullFrame.APP_RIGHT, HullGeometry.KEYS_TOP)
        else -> paths.svg(HullDock.CLOSED_APP)
    }
    val bar = frame?.let { paths.cut(it, HullFrame.BAR_LEFT, 0f, HullFrame.BAR_RIGHT, HullGeometry.KEYS_TOP) }
    val voice = paths.svg(
        when {
            isDocked -> HullDock.voice(isClosed = !isHull)
            isHull -> HullFrame.VOICE
            else -> HullDock.CLOSED_VOICE
        },
    )
}

internal fun pressFeedback(onDown: (Boolean) -> Unit) = { isDown: Boolean ->
    onDown(isDown)
    if (isDown) FlorisImeService.inputFeedbackController()?.keyPress(TextKeyData.UNSPECIFIED)
    Unit
}

/** One swatch per look: its field, frame, bar and live colour. The look in use stands taller. */
private fun HullPen.swatches(current: HullLook) = HullLook.entries.forEachIndexed { i, look ->
    val x = WINDOW_LEFT + (i + 0.5f) * SWATCH_PITCH - 17f
    val (top, bottom) = if (look == current) 10f to 40f else 17f to 33f
    val p = look.paint
    // The outline shows a field that is the same as the one it lies on.
    box(x - 1.5f, top - 1.5f, x + 35.5f, bottom + 1.5f, if (look == current) paint.text else paint.line)
    box(x, top, x + 34f, bottom, p.field)
    box(x, top, x + 10f, bottom, p.shift)
    box(x + 12f, top, x + 20f, bottom, p.space)
    box(x + 22f, top, x + 26f, bottom, p.num)
    box(x + 28f, top, x + 34f, bottom, p.live)
}

private fun HullPen.side(candidate: SuggestionCandidate?, x: Float, isPressed: Boolean) {
    val word = candidate?.text?.toString() ?: return
    text(x, 35f, 21f, word, if (isPressed) paint.text else paint.side, Anchor.MIDDLE, maxWidth = 72f)
}

/** The word space is about to commit; coral when that changes what was typed. */
private fun HullPen.middle(suggestions: HullSuggestions, isPressed: Boolean) {
    val word = suggestions.middle?.text?.toString() ?: suggestions.commits
    val color = when {
        isPressed -> paint.num
        suggestions.willFix -> paint.live
        // A prediction for the next word: nothing is committed yet, so it isn't lit.
        suggestions.commits.isEmpty() -> paint.side
        else -> paint.text
    }
    text(237.5f, 35f, 31f, word, color, Anchor.MIDDLE, maxWidth = 122f, face = Face.LETTER)
}

/**
 * A press area without a look of its own: the bar is painted as one drawing. [onHold] returns
 * whether the hold did something; if not, letting go still taps.
 */
@Composable
internal fun Modifier.hullButton(
    label: String,
    onDown: (Boolean) -> Unit,
    holdMs: Long = 400,
    onHold: () -> Boolean,
    onTap: () -> Unit,
): Modifier {
    val hold by rememberUpdatedState(onHold)
    val tap by rememberUpdatedState(onTap)
    val down by rememberUpdatedState(onDown)
    return this
        .semantics {
            role = Role.Button
            contentDescription = label
        }
        .pointerInput(holdMs) {
            awaitEachGesture {
                awaitFirstDown().consume()
                down(true)
                try {
                    var isTap = false
                    try {
                        withTimeout(holdMs) {
                            waitForUpOrCancellation()?.let {
                                it.consume()
                                isTap = true
                            }
                        }
                    } catch (_: PointerEventTimeoutCancellationException) {
                        val isHandled = hold()
                        waitForUpOrCancellation()?.let {
                            it.consume()
                            isTap = !isHandled
                        }
                    }
                    if (isTap) tap()
                } finally {
                    down(false)
                }
            }
        }
}
