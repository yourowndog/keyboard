package dev.patrickgold.florisboard.ime.text.keyboard.hull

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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import dev.patrickgold.florisboard.ime.editor.InputAttributes
import dev.patrickgold.florisboard.ime.keyboard.ComputingEvaluator
import dev.patrickgold.florisboard.ime.nlp.HarvestRoute
import dev.patrickgold.florisboard.ime.nlp.RecallCandidate
import dev.patrickgold.florisboard.ime.nlp.SuggestionCandidate
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickAction
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyboard
import dev.patrickgold.florisboard.ime.text.keyboard.appShortName
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.florisboard.nlpManager
import dev.patrickgold.florisboard.subtypeManager
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullColors as C

/** The app cap: the hull's coral corner, which names the focused app and takes its colour. */
internal object AppCap {
    fun color(packageName: String?): Color = when {
        packageName?.startsWith("com.termux") == true -> C.Cyan
        LastPlate.isSamsara(packageName) -> C.Light
        else -> C.Coral
    }

    fun name(packageName: String?): String = appShortName(packageName) ?: "OMNI"

    /** What kind of field this is, in one word. */
    fun field(isTerminal: Boolean, type: InputAttributes.Type, variation: InputAttributes.Variation): String = when {
        isTerminal -> "SHELL"
        type == InputAttributes.Type.NUMBER || type == InputAttributes.Type.PHONE -> "NUMBER"
        type != InputAttributes.Type.TEXT -> "TEXT"
        variation == InputAttributes.Variation.EMAIL_ADDRESS ||
            variation == InputAttributes.Variation.WEB_EMAIL_ADDRESS -> "EMAIL"
        variation == InputAttributes.Variation.URI -> "URL"
        variation == InputAttributes.Variation.PASSWORD ||
            variation == InputAttributes.Variation.WEB_PASSWORD ||
            variation == InputAttributes.Variation.VISIBLE_PASSWORD -> "SECURE"
        else -> "TEXT"
    }
}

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

private const val APP_END = 66f
private const val MIDDLE_START = 178f
private const val MIDDLE_END = 324f
private const val MENU_START = 431f
private const val BAR_HEIGHT = 50f

private val MODE_ACTION = QuickAction.InsertKey(TextKeyData.TOGGLE_KEYBOARD_PROFILE)
private val LANGUAGE_ACTION = QuickAction.InsertKey(TextKeyData.LANGUAGE_SWITCH)
private val MENU_ACTION = QuickAction.InsertKey(TextKeyData.TOGGLE_ACTIONS_OVERFLOW)
private val AGENT_ACTION = QuickAction.InsertKey(TextKeyData.TOGGLE_AGENT_PANEL)

/**
 * The top of the hull: the app cap, three suggestions and MENU.
 *
 * The suggestions get everything between the cap and MENU, 77% of the bar (the command strip gave
 * them 51% while typing). Voice, emoji and the clipboard live in the dock on this board. Tapping the
 * cap switches between Text and Code, holding it switches language, as MODE does on the strip.
 * [other] fills the middle when [content] is [HullBarContent.OTHER].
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
    val font = remember { hullFont(context.assets) }
    val measurer = rememberTextMeasurer(cacheSize = 64)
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

    val info = evaluator.editorInfo
    val name = AppCap.name(info.packageName)
    val field = AppCap.field(info.isRawInputEditor, info.inputAttributes.type, info.inputAttributes.variation)

    fun run(action: QuickAction) {
        action.onPointerDown(context)
        action.onPointerUp(context)
    }

    fun press(id: String) = { isDown: Boolean ->
        pressed = if (isDown) id else null
        if (isDown) FlorisImeService.inputFeedbackController()?.keyPress(TextKeyData.UNSPECIFIED)
        Unit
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

    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
        Canvas(Modifier.fillMaxSize()) {
            val scale = HullScale(size.width, size.height, top = 0f, bottom = BAR_HEIGHT)
            val paths = HullPaths(scale)
            HullPen(this, scale, measurer, font).run {
                stroke(paths.svg("M441 1.5H449A24 24 0 0 1 473 25.5V50"), C.Slate, 1.5f)
                val cap = paths.outline(c(0, 0, 28), c(62, 0, 1), c(62, 50, 1), c(11, 50), c(0, 50))
                fill(cap, if (pressed == "app") Color.White else AppCap.color(info.packageName))
                text(9f, 43f, 17f, name, C.Black, maxWidth = 50f)
                text(56f, 22f, 9f, field, C.Black, Anchor.END)

                val menu = paths.outline(
                    c(434, 6, 1), c(465, 6, 17), c(465, 50, 1), c(442, 50), c(442, 44), c(434, 44),
                )
                val isMenuLit = isMenuOpen || isAgentWaiting || pressed == "menu"
                fill(menu, if (isAgentWaiting) C.Coral else if (isMenuLit) C.Light else C.Slate)
                text(
                    461f, 43f, 11.5f, if (isAgentWaiting) "AGENT" else "MENU",
                    if (isMenuLit) C.Black else C.Bright, Anchor.END,
                )
                if (showsSlots) {
                    bracket(paths, 183f, 4f, 1, 1)
                    bracket(paths, 320f, 4f, -1, 1)
                    bracket(paths, 183f, 47f, 1, -1)
                    bracket(paths, 320f, 47f, -1, -1)
                    slot(slots[0], 121f, 106f, isPressed = pressed == "0")
                    middleSlot(suggestions, pressed == "1")
                    slot(slots[2], 378f, 100f, isPressed = pressed == "2")
                }
            }
        }
        Row(Modifier.fillMaxSize()) {
            Box(
                Modifier.weight(APP_END).fillMaxHeight().hullButton(
                    "$name, switch between Text and Code", onDown = press("app"),
                    onHold = { run(LANGUAGE_ACTION); true }, onTap = { run(MODE_ACTION) },
                ),
            )
            if (showsSlots) {
                val widths = listOf(MIDDLE_START - APP_END, MIDDLE_END - MIDDLE_START, MENU_START - MIDDLE_END)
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
            } else {
                Row(Modifier.weight(MENU_START - APP_END).fillMaxHeight()) { other() }
            }
            Box(
                Modifier.weight(HullGeometry.WIDTH - MENU_START).fillMaxHeight().hullButton(
                    if (isAgentWaiting) "Agent question" else "Menu", onDown = press("menu"),
                    onHold = { run(MENU_ACTION); true },
                    onTap = { run(if (isAgentWaiting) AGENT_ACTION else MENU_ACTION) },
                ),
            )
        }
    }
}

/** A double corner around the middle suggestion; [dx], [dy] point into the frame. */
private fun HullPen.bracket(paths: HullPaths, x: Float, y: Float, dx: Int, dy: Int) {
    stroke(paths.svg("M${x + dx * 14} ${y}H${x + dx * 7}Q$x $y $x ${y + dy * 7}V${y + dy * 13}"), C.Light, 3f)
    val i = x + dx * 3.6f
    val j = y + dy * 3.6f
    stroke(paths.svg("M${x + dx * 14} ${j}H${x + dx * 9}Q$i $j $i ${y + dy * 9}V${y + dy * 13}"), C.Slate, 1.2f)
}

private fun HullPen.slot(candidate: SuggestionCandidate?, x: Float, room: Float, isPressed: Boolean) {
    candidate ?: return
    text(x, 32f, 19f, candidate.text.toString(), if (isPressed) Color.White else C.Ink, Anchor.MIDDLE, maxWidth = room)
    score(x - 24f, 40f, candidate.confidence, C.Slate, step = 5f, width = 3.4f)
}

private fun HullPen.middleSlot(suggestions: HullSuggestions, isPressed: Boolean) {
    val word = suggestions.middle?.text?.toString() ?: suggestions.commits
    if (word.isEmpty()) return
    val color = when {
        isPressed -> Color.White
        suggestions.willFix -> C.Salmon
        // A prediction for the next word: nothing is committed yet, so it isn't lit.
        suggestions.commits.isEmpty() -> C.Ink
        else -> C.Bright
    }
    text(251f, 31f, 25f, word, color, Anchor.MIDDLE, maxWidth = 122f)
    val confidence = suggestions.middle?.confidence ?: return
    score(217f, 39f, confidence, if (suggestions.willFix) C.Coral else C.Cyan, step = 7f, width = 5f)
}

/** Ten marks, as many lit as the engine is confident. */
private fun HullPen.score(x: Float, y: Float, confidence: Double, color: Color, step: Float, width: Float) {
    val lit = (confidence.coerceIn(0.0, 1.0) * 10).toInt()
    for (i in 0..9) {
        val h = if (i % 5 == 4) 5f else 3f
        box(x + i * step, y, x + i * step + width, y + h, if (i < lit) color else C.Deep)
    }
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
