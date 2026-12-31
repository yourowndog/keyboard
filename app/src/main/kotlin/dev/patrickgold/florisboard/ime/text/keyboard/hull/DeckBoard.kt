package dev.patrickgold.florisboard.ime.text.keyboard.hull

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.rememberTextMeasurer
import dev.patrickgold.florisboard.ime.keyboard.ComputingEvaluator
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.keyboard.TextKey
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyboard
import dev.patrickgold.florisboard.ime.text.keyboard.spaceStatus
import dev.patrickgold.florisboard.ime.theme.keyskin.KeySkin
import dev.patrickgold.florisboard.ime.theme.lcars.BoardLight
import dev.patrickgold.florisboard.ime.theme.lcars.BoardMotion
import kotlinx.coroutines.delay

/**
 * Draws the command deck ([dev.patrickgold.florisboard.ime.keyboard.BoardShape.DECK]) for [keyboard], whose bounds
 * [HullGeometry.applyTo] has already placed after [plan]. Like [HullBoard] it is one drawing in layers: the keys at rest
 * are kept as a texture, and the pressed ones and the space bar's readout go on top of it.
 */
@Composable
internal fun BoxWithConstraintsScope.DeckBoard(
    keyboard: TextKeyboard,
    plan: HullPlan,
    evaluator: ComputingEvaluator,
    isPreview: Boolean,
    takenHold: (TextKey) -> Int?,
    longPressDelay: Int,
    keySkin: KeySkin? = null,
) {
    val width = constraints.maxWidth.toFloat()
    val height = constraints.maxHeight.toFloat()
    val style = rememberDeckStyle()
    val measurer = rememberTextMeasurer(cacheSize = 256)
    val scale = remember(width, height, plan) { HullScale(width, height, bottom = plan.sheet.bottom) }
    val art = remember(keyboard, scale, plan, keySkin) { DeckArt(keyboard, scale, plan, keySkin?.let(::HullSkin)) }
    val state = evaluator.state
    val moment = HullMoment(
        shift = state.inputShiftState,
        isCtrl = state.isCtrlPressed || state.isCtrlLocked,
        isAlt = state.isAltPressed,
        isMod = state.isTmuxPrefixActive,
        canPaste = art.caps.any { it.id == KeyCode.CLIPBOARD_PASTE && it.key.isEnabled },
        willFix = HullLink.willFix,
        live = null,
    )
    val editorInfo = evaluator.editorInfo
    val status = spaceStatus(
        isCtrl = moment.isCtrl, isAlt = moment.isAlt, shiftState = moment.shift, packageName = editorInfo.packageName,
        type = editorInfo.inputAttributes.type, variation = editorInfo.inputAttributes.variation,
    )
    if (!isPreview) {
        // A pressed key lights up by itself: no key asks for the older coloured ripple.
        SideEffect { for (cap in art.caps) BoardLight.keyAccents.remove(cap.key) }
    }
    DrainDelete()
    // The lights run up with typing speed and go back a step at a time once typing stops.
    val rhythm = BoardMotion.rhythmBump
    LaunchedEffect(rhythm) {
        while (BoardMotion.rhythm > 0f) {
            delay(BoardMotion.RHYTHM_DECAY_STEP_MS)
            BoardMotion.decayRhythmStep()
        }
    }
    val held = heldKey(art, art.caps, moment.isCtrl, longPressDelay, art::hasHint)

    Box(Modifier.fillMaxSize().background(DeckPaint.FIELD)) {
        Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            val pen = HullPen(this, scale, measurer, style)
            with(art) {
                pen.base()
                for (cap in art.caps) if (cap.key.isVisible) pen.key(cap, moment, isPressed = false)
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val pen = HullPen(this, scale, measurer, style)
            with(art) {
                for (cap in art.caps) if (cap !== held && cap.key.isPressed && cap.key.isVisible) pen.key(cap, moment, isPressed = true)
                pen.readout(status)
            }
        }
    }
    if (held != null) {
        // Not clipped: over the top row the raised plate stands in the smart bar.
        Canvas(Modifier.fillMaxSize()) {
            with(art) { HullPen(this@Canvas, scale, measurer, style).heldKey(held, HullHold.charge, takenHold(held.key)) }
        }
    }
}
