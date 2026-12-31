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

    /** What can be done with the selected text ([SelectionCommand]). */
    SELECTION,

    /** Something else brings its own content: autofill, a copied item, an agent. */
    OTHER,

    /** A swatch of each look, to pick one. */
    LOOKS,

    /** The quick menu's keys and MORE ([rememberQuickCells]). */
    KEYS,

    /** The boards to switch to ([rememberLayoutCells]). */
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

/** The bar's touch areas, left to right; both ends are a key and a half wide, like Shift and Delete. */
private const val CAP = HullGeometry.PITCH * 1.5f
private const val MIDDLE_START = 182f
private const val MIDDLE_END = 293f
private const val VOICE_START = HullGeometry.WIDTH - CAP

/** Where the app's name starts, clear of the strip at the screen's edge. */
private const val NAME_LEFT = 23f

/** The window between the frame's two rounded ends. */
private const val WINDOW_LEFT = 95.7f
private const val WINDOW_RIGHT = 379f
private const val WINDOW = "M91 7H384A17.5 17.5 0 0 1 384 42H91A17.5 17.5 0 0 1 91 7Z"

private val COMMAND_PITCH = (WINDOW_RIGHT - WINDOW_LEFT) / SelectionCommand.entries.size
private val SWATCH_PITCH = (WINDOW_RIGHT - WINDOW_LEFT) / HullLook.entries.size

private val PROFILE_ACTION = QuickAction.InsertKey(TextKeyData.TOGGLE_KEYBOARD_PROFILE)
private val MENU_ACTION = QuickAction.InsertKey(TextKeyData.TOGGLE_ACTIONS_OVERFLOW)
private val AGENT_ACTION = QuickAction.InsertKey(TextKeyData.TOGGLE_AGENT_PANEL)
private val VOICE_ACTION = QuickAction.InsertKey(TextKeyData.VOICE_INPUT)

/**
 * The top of the hull: the app's name, three suggestions in a window, and VOICE.
 *
 * Tapping the app's name puts the quick menu ([QuickMenu]) in the window or takes it out again, or
 * opens the question of an agent that waits for an answer; holding it switches between Text and Code.
 * MORE in the quick menu opens MENU. Holding VOICE opens voice history. [other] fills the window when
 * [content] is [HullBarContent.OTHER].
 *
 * While MENU is open the window shows a swatch of each [HullLook]. Tapping one paints the board in it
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
    val style = rememberHullStyle()
    val paint = style.paint
    val scope = rememberCoroutineScope()

    fun run(action: QuickAction) {
        action.onPointerDown(context)
        action.onPointerUp(context)
    }

    val commands = SelectionCommand.entries.map { it to stringRes(it.labelRes).uppercase() }
    val quickCells = rememberQuickCells(hasMore = true)
    val layoutCells = rememberLayoutCells()
    var isPicking by remember { mutableStateOf(false) }
    val shown = if (isPicking || isMenuOpen && !isAgentWaiting) HullBarContent.LOOKS else content
    val showsSlots = shown == HullBarContent.SUGGESTIONS
    val cells = when (shown) {
        HullBarContent.KEYS -> quickCells
        HullBarContent.LAYOUTS -> layoutCells
        else -> null
    }
    var pressed by remember { mutableStateOf<String?>(null) }

    val name = if (isAgentWaiting) "AGENT" else appShortName(evaluator.editorInfo.packageName) ?: "OMNI"

    fun press(id: String) = pressFeedback { pressed = if (it) id else null }

    fun tapApp() = when {
        isAgentWaiting -> run(AGENT_ACTION)
        isMenuOpen -> run(MENU_ACTION)
        QuickMenu.request == QuickMenu.Request.LAYOUTS -> QuickMenu.request = null
        else -> QuickMenu.request =
            if (shown == HullBarContent.KEYS) QuickMenu.Request.SUGGESTIONS else QuickMenu.Request.KEYS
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
    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
        val appColor = when {
            pressed == "app" || isMenuOpen -> paint.on
            isAgentWaiting || isPicking || shown == HullBarContent.LAYOUTS -> paint.live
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
        SideEffect { HullLink.set(owner, willFix, appColor) }
        BarCanvas(
            style, appColor, if (willFix) paint.live else paint.line, if (pressed == "voice") paint.on else paint.voice,
            willFix = willFix, isForeign = shown == HullBarContent.OTHER,
        ) {
            val word = if (isPicking || shown == HullBarContent.LAYOUTS) "DONE" else name
            if (isFree(NAME_LEFT, CAP)) squeezed(NAME_LEFT, 40f, HullBoardArt.LABEL, word, appInk, maxWidth = 43f)
            squeezed(
                465f, 40f, HullBoardArt.LABEL, if (isPicking) style.look.name else "VOICE",
                if (pressed == "voice") paint.onInk else paint.voiceInk, maxWidth = 56f, Anchor.END,
            )
            if (shown == HullBarContent.LOOKS) swatches(style.look)
            cells?.let { quickCells(it, pressed, ::isFree) }
            if (shown == HullBarContent.SELECTION) {
                commands.forEachIndexed { i, (command, word) ->
                    val color = when {
                        !evaluator.evaluateEnabled(command.data) -> paint.dim
                        pressed == command.name -> paint.num
                        else -> paint.text
                    }
                    squeezed(
                        WINDOW_LEFT + (i + 0.5f) * COMMAND_PITCH, 33f, 24f, word, color, maxWidth = 60f, Anchor.MIDDLE,
                    )
                }
            }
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
                    if (cells != null) for (cell in cells) {
                        Box(
                            Modifier.weight(cell.weight).fillMaxHeight()
                                .semantics { selected = cell.isOn }
                                .hullButton(cell.spoken, onDown = press(cell.word), onHold = { false }, onTap = cell.onTap),
                        )
                    } else if (shown != HullBarContent.SELECTION) other() else for ((command, word) in commands) {
                        Box(
                            Modifier.weight(1f).fillMaxHeight().hullButton(
                                word, onDown = press(command.name), onHold = { false },
                                onTap = { if (evaluator.evaluateEnabled(command.data)) run(command.action) },
                            ),
                        )
                    }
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
internal fun HullVoiceBar(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val keyboardManager by context.keyboardManager()
    val voiceManager by context.voiceManager()
    val state by keyboardManager.activeState.collectAsState()
    val provider by voiceManager.transcriptionProvider.collectAsState()
    val style = rememberHullStyle()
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

    Box(modifier.fillMaxSize()) {
        val live = voiceLight(state, paint)
        val color = live ?: paint.app
        val ink = if (live == null) paint.appInk else paint.liveInk
        BarCanvas(
            style, if (pressed == "left") paint.on else color, color, if (pressed == "right") paint.on else color, isLive = true,
        ) {
            val right = if (isWorking) "WAIT" else if (isListening) "SEND" else "RETRY"
            val left = if (isListening || isWorking) "CANCEL" else "CLOSE"
            squeezed(10f, 40f, HullBoardArt.LABEL, left, if (pressed == "left") paint.onInk else ink, maxWidth = 60f)
            squeezed(
                465f, 40f, HullBoardArt.LABEL, right, if (pressed == "right") paint.onInk else ink, maxWidth = 60f, Anchor.END,
            )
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
    willFix: Boolean = false,
    isLive: Boolean = false,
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
        val frame = paths.svg(HullFrame.FRAME)
        HullPen(this, scale, measurer, style).run {
            box(0f, 0f, HullGeometry.WIDTH, HullGeometry.KEYS_TOP, paint.field)
            edgeLight(frame, paths.svg(HullFrame.VOICE))
            if (isForeign && paint.isLight) fill(paths.svg(WINDOW), paint.corner)
            with(HullBoardArt) {
                appCorner(
                    paths.cut(frame, 0f, 0f, HullFrame.APP_RIGHT, HullGeometry.KEYS_TOP),
                    paths.cut(frame, 0f, 0f, HullFrame.EDGE, HullGeometry.KEYS_TOP),
                    app.takeIf { isLive }, app, willFix,
                )
            }
            strip(paths.cut(frame, HullFrame.BAR_LEFT, 0f, HullFrame.BAR_RIGHT, HullGeometry.KEYS_TOP), bar)
            solid(paths.svg(HullFrame.VOICE), voice, HullPart.FRAME)
            content()
        }
    }
    // On its own, so that the light can move without setting any type again.
    Canvas(Modifier.fillMaxSize().clipToBounds()) {
        val scale = HullScale(size.width, size.height, top = 0f, bottom = HullGeometry.KEYS_TOP)
        HullPen(this, scale, measurer, style).run {
            val frame = paths.svg(HullFrame.FRAME)
            sheen(
                listOf(
                    SheenPiece(SheenPiece.APP, paths.cut(frame, 0f, 0f, HullFrame.APP_RIGHT, HullGeometry.KEYS_TOP), isTiled = true),
                    SheenPiece(SheenPiece.BAR, paths.cut(frame, HullFrame.BAR_LEFT, 0f, HullFrame.BAR_RIGHT, HullGeometry.KEYS_TOP), takesLine = true),
                    SheenPiece(SheenPiece.VOICE, paths.svg(HullFrame.VOICE), isTiled = true),
                ),
            )
        }
    }
}

private fun pressFeedback(onDown: (Boolean) -> Unit) = { isDown: Boolean ->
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

/** The keys of the quick menu. One that is on is a block of its own, like a latched key. */
private fun HullPen.quickCells(cells: List<BarCell>, pressed: String?, isFree: (Float, Float) -> Boolean) {
    val unit = (WINDOW_RIGHT - WINDOW_LEFT) / cells.fold(0f) { sum, cell -> sum + cell.weight }
    val (size, squeeze) = fitRow(cells.map { it.word to it.weight * unit - 7f }, 21f)
    var right = WINDOW_LEFT
    cells.forEachIndexed { i, cell ->
        val left = right
        right += cell.weight * unit
        if (!isFree(left, right)) return@forEachIndexed
        if (i > 0) box(left - 0.75f, 17f, left + 0.75f, 33f, paint.line)
        if (cell.isOn) box(left + 3f, 11f, right - 3f, 38f, paint.latch)
        val color = when {
            cell.isOn -> paint.latchInk
            pressed == cell.word -> paint.num
            cell.isState -> paint.side
            else -> paint.text
        }
        rowWord((left + right) / 2, 25f + size * 0.36f, size, squeeze, cell.word, color)
    }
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
private fun Modifier.hullButton(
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
