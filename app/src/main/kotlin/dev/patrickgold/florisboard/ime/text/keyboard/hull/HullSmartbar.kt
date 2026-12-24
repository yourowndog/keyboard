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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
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
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickAction
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyboard
import dev.patrickgold.florisboard.ime.text.keyboard.appShortName
import dev.patrickgold.florisboard.ime.voice.VoiceManager
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.florisboard.nlpManager
import dev.patrickgold.florisboard.subtypeManager
import dev.patrickgold.florisboard.voiceManager
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sqrt
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullColors as C

/** What the middle of the hull's smart bar holds. */
internal enum class HullBarContent {
    /** The three suggestion slots, empty ones included. */
    SUGGESTIONS,

    /** Something else brings its own content: autofill, a copied item, selection commands, an agent. */
    OTHER,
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

private val PROFILE_ACTION = QuickAction.InsertKey(TextKeyData.TOGGLE_KEYBOARD_PROFILE)
private val MENU_ACTION = QuickAction.InsertKey(TextKeyData.TOGGLE_ACTIONS_OVERFLOW)
private val AGENT_ACTION = QuickAction.InsertKey(TextKeyData.TOGGLE_AGENT_PANEL)
private val VOICE_ACTION = QuickAction.InsertKey(TextKeyData.VOICE_INPUT)

/**
 * The top of the hull: the app's name, three suggestions in a window, and VOICE.
 *
 * Tapping the app's name opens MENU, or the question of an agent that waits for an answer; holding
 * it switches between Text and Code. Holding VOICE opens voice history. [other] fills the window
 * when [content] is [HullBarContent.OTHER].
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
    val showsSlots = content == HullBarContent.SUGGESTIONS
    var pressed by remember { mutableStateOf<String?>(null) }

    val name = if (isAgentWaiting) "AGENT" else appShortName(evaluator.editorInfo.packageName) ?: "OMNI"

    fun run(action: QuickAction) {
        action.onPointerDown(context)
        action.onPointerUp(context)
    }

    fun press(id: String) = pressFeedback { pressed = if (it) id else null }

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
            pressed == "app" || isMenuOpen -> C.Bright
            isAgentWaiting -> C.Coral
            else -> C.Slate2
        }
        // The tab of a held top-row letter stands in the window: what it would cut in two steps aside.
        val tab = HullHold.tab
        fun isFree(left: Float, right: Float) = tab?.isOver(left, right) != true
        val showsMiddle = isFree(MIDDLE_START, MIDDLE_END)
        val willFix = showsSlots && suggestions.willFix && showsMiddle
        SideEffect { HullLink.set(owner, willFix, appColor) }
        BarCanvas(
            appColor, if (willFix) C.Coral else C.Slate4, if (pressed == "voice") C.Bright else C.Deep, willFix = willFix,
        ) {
            if (isFree(NAME_LEFT, CAP)) squeezed(NAME_LEFT, 40f, HullBoardArt.LABEL, name, C.Black, maxWidth = 43f)
            text(465f, 40f, HullBoardArt.LABEL, "VOICE", if (pressed == "voice") C.Black else C.Bright, Anchor.END)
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
                        onTap = { run(if (isAgentWaiting) AGENT_ACTION else MENU_ACTION) },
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
            } else {
                // What others draw stays inside the window, clear of its rounded ends.
                Box(
                    Modifier.weight(WINDOW_LEFT).fillMaxHeight().hullButton(
                        "$name, menu", onDown = press("app"),
                        onHold = { run(PROFILE_ACTION); true },
                        onTap = { run(if (isAgentWaiting) AGENT_ACTION else MENU_ACTION) },
                    ),
                )
                Row(Modifier.weight(WINDOW_RIGHT - WINDOW_LEFT).fillMaxHeight()) { other() }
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
        val live = voiceLight(state) ?: C.Slate2
        BarCanvas(
            if (pressed == "left") C.Bright else live, live, if (pressed == "right") C.Bright else live, isLive = true,
        ) {
            val right = if (isWorking) "WAIT" else if (isListening) "SEND" else "RETRY"
            text(10f, 40f, HullBoardArt.LABEL, if (isListening || isWorking) "CANCEL" else "CLOSE", C.Black, maxWidth = 60f)
            text(465f, 40f, HullBoardArt.LABEL, right, C.Black, Anchor.END)
            when {
                isWorking -> workingWave(clock)
                isPaused -> text(207f, 33f, 24f, "PAUSED", C.Cyan, Anchor.MIDDLE)
                isListening -> {
                    clock // Redraws once per step: the array itself is not observable.
                    listeningWave(wave)
                }
                else -> text(207f, 33f, 24f, "HISTORY", C.Bright, Anchor.MIDDLE)
            }
            if (!isWorking) text(372f, 32f, 15f, provider.shortName(), C.Slate1, Anchor.END, maxWidth = 48f)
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
                    onTap = {
                        val all = VoiceManager.TranscriptionProvider.entries
                        if (!isWorking) voiceManager.setTranscriptionProvider(all[(provider.ordinal + 1) % all.size])
                    },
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

private fun VoiceManager.TranscriptionProvider.shortName(): String = when (this) {
    VoiceManager.TranscriptionProvider.OPENAI_CLOUD -> "OPENAI"
    VoiceManager.TranscriptionProvider.TITAN_LOCAL -> "TITAN"
    VoiceManager.TranscriptionProvider.WEAKLING_LOCAL -> "WEAKLING"
}

private fun HullPen.waveBar(i: Int, height: Float, color: Color) {
    val x = WINDOW_LEFT + i * WAVE_PITCH
    box(x, 25f - height / 2, x + 3.6f, 25f + height / 2, color)
}

private fun HullPen.listeningWave(wave: FloatArray) = wave.forEachIndexed { i, loudness ->
    // The far end fades down into the frame's round corner.
    val height = 2.5f + loudness * 29f * ((i + 1) / 6f).coerceAtMost(1f)
    waveBar(i, height, if (height > 18f) C.Bright else C.Cyan)
}

/** A light runs through the window while the words are on their way. */
private fun HullPen.workingWave(clock: Long) {
    val at = (clock % WORK_LOOP_MS) / WORK_LOOP_MS.toFloat() * 1.1f
    val count = ((WINDOW_RIGHT - WINDOW_LEFT) / WAVE_PITCH).toInt()
    for (i in 0 until count) {
        val distance = at - i / count.toFloat()
        when {
            abs(distance) < 0.04f -> waveBar(i, 26f, C.Bright)
            abs(distance) < 0.09f -> waveBar(i, 14f, C.Bright)
            else -> waveBar(i, 6f, if (distance > 0f) C.Peach else C.Slate4)
        }
    }
}

/** Paints the frame's top, in one drawing, and [content] over it. */
@Composable
private fun BarCanvas(
    app: Color,
    bar: Color,
    voice: Color,
    willFix: Boolean = false,
    isLive: Boolean = false,
    content: HullPen.() -> Unit,
) {
    val context = LocalContext.current
    val font = remember { hullFont(context.assets) }
    val measurer = rememberTextMeasurer(cacheSize = 64)
    // The shapes run on into the board below, which draws its own part of them.
    Canvas(Modifier.fillMaxSize().clipToBounds()) {
        val scale = HullScale(size.width, size.height, top = 0f, bottom = HullGeometry.KEYS_TOP)
        val paths = HullPaths(scale)
        val frame = paths.svg(HullFrame.FRAME)
        HullPen(this, scale, measurer, font).run {
            box(0f, 0f, HullGeometry.WIDTH, HullGeometry.KEYS_TOP, C.Black)
            with(HullBoardArt) {
                appCorner(
                    paths.cut(frame, 0f, 0f, HullFrame.APP_RIGHT, HullGeometry.KEYS_TOP),
                    paths.cut(frame, 0f, 0f, HullFrame.EDGE, HullGeometry.KEYS_TOP),
                    app.takeIf { isLive }, app, willFix,
                )
            }
            fill(paths.cut(frame, HullFrame.BAR_LEFT, 0f, HullFrame.BAR_RIGHT, HullGeometry.KEYS_TOP), bar)
            fill(paths.svg(HullFrame.VOICE), voice)
            content()
        }
    }
}

private fun pressFeedback(onDown: (Boolean) -> Unit) = { isDown: Boolean ->
    onDown(isDown)
    if (isDown) FlorisImeService.inputFeedbackController()?.keyPress(TextKeyData.UNSPECIFIED)
    Unit
}

private fun HullPen.side(candidate: SuggestionCandidate?, x: Float, isPressed: Boolean) {
    val word = candidate?.text?.toString() ?: return
    text(x, 35f, 21f, word, if (isPressed) C.Bright else C.Slate1, Anchor.MIDDLE, maxWidth = 72f)
}

/** The word space is about to commit; coral when that changes what was typed. */
private fun HullPen.middle(suggestions: HullSuggestions, isPressed: Boolean) {
    val word = suggestions.middle?.text?.toString() ?: suggestions.commits
    val color = when {
        isPressed -> Color.White
        suggestions.willFix -> C.Coral
        // A prediction for the next word: nothing is committed yet, so it isn't lit.
        suggestions.commits.isEmpty() -> C.Ink
        else -> C.Bright
    }
    text(237.5f, 35f, 32f, word, color, Anchor.MIDDLE, maxWidth = 122f)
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
