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

package dev.patrickgold.florisboard.ime.text.keyboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.patrickgold.florisboard.ime.editor.InputAttributes
import dev.patrickgold.florisboard.ime.input.InputShiftState
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import kotlin.math.min

/**
 * Line art drawn inside a key's cap: the shift dial, the delete grille, the spacebar dot run and the
 * Enter corner. This is the artwork Snygg cannot express.
 *
 * A theme opts in per key by giving the `key-ornament` element a foreground for that key code. The
 * foreground is the accent (coral, cyan) and the background is the structure colour (recessed grey),
 * both read from the resolved Snygg style, so ornaments re-theme with the stylesheet and no hex lives
 * in Kotlin. Ornaments never change a key's bounds or touch behavior.
 */
internal enum class KeyOrnament(
    val code: Int,
    /** True when the ornament stands in for the key's own label or icon. */
    val replacesGlyph: Boolean,
    /** Where the key's own glyph moves so the art has room, when it keeps one. */
    val glyphAlignment: Alignment,
) {
    SHIFT_DIAL(KeyCode.SHIFT, replacesGlyph = true, glyphAlignment = Alignment.Center),
    DELETE_GRILLE(KeyCode.DELETE, replacesGlyph = false, glyphAlignment = BiasAlignment(0.55f, 0.55f)),
    SPACE_DOT_RUN(KeyCode.SPACE, replacesGlyph = true, glyphAlignment = Alignment.Center),
    ENTER_CORNER(KeyCode.ENTER, replacesGlyph = false, glyphAlignment = BiasAlignment(0.75f, -0.6f));

    companion object {
        private val byCode = entries.associateBy { it.code }

        fun forCode(code: Int): KeyOrnament? = byCode[code]
    }
}

/** Colours and state an ornament draws with. */
internal data class KeyOrnamentPaint(
    val accent: Color,
    val structure: Color,
    val isPressed: Boolean,
    val shiftState: InputShiftState,
    /** Ctrl is latched: the shift dial shows a caret instead of its core. */
    val isCtrlLatched: Boolean = false,
    /** Alt is latched from the dial: a chevron pointing right, the way the finger slid. */
    val isAltLatched: Boolean = false,
    /** How far a delete swipe has reached, in units of [deleteSwipeLitDots]. Spacebar only. */
    val deleteSwipeLevel: Int = 0,
    /** The colour a delete swipe lights the spacebar dots in: the delete key's own accent. */
    val deleteAccent: Color = Color.Unspecified,
    /** The delete swipe removes text after the cursor (from Shift), so the gauge fills from the left. */
    val deleteSwipeForward: Boolean = false,
    /** Signed characters a spacebar cursor slide has travelled; 0 when no slide is in progress. */
    val cursorTravel: Int = 0,
    /** What the spacebar's readout says: a held modifier, the field type, or the app. Spacebar only. */
    val status: SpaceStatus? = null,
    /** Grille cells lit by delete's auto-repeat, 0 to 16. Delete only. */
    val grilleLit: Int = 0,
    /** Typing rhythm, 0 to 8 dots of the run. Spacebar only. */
    val rhythmDots: Float = 0f,
)

/** Grille cells lit: the repeat count, or the first cell while delete is simply held down. */
internal fun grilleLitCells(grilleLit: Int, isPressed: Boolean): Int =
    if (isPressed) grilleLit.coerceAtLeast(1) else grilleLit

/** Dots the typing rhythm lights, rounded the way the run reads: half a dot or more counts. */
internal fun rhythmLitDots(rhythm: Float): Int = (rhythm + 0.5f).toInt().coerceIn(0, SPACE_DOT_COUNT)

/**
 * The spacebar's readout. The spacebar is the board's status display: it names the latched modifier
 * when one is on, otherwise what kind of field this is when that matters (EMAIL, URL, SECURE), otherwise
 * the app. [tone] picks the paint: a modifier gets a flat lit block behind its name, context is quiet.
 */
internal data class SpaceStatus(val label: String, val tone: Tone) {
    enum class Tone { CONTEXT, MODIFIER, CAPS }
}

/** Short names for the apps Sam types in most. Anything else shows no app name. */
private val APP_NAMES = listOf(
    "com.termux" to "TERMUX",
    "com.slack" to "SLACK",
    "samsara" to "SAMSARA",
    "com.facebook.orca" to "MESSENGER",
    "com.google.android.apps.messaging" to "SMS",
    "com.samsung.android.messaging" to "SMS",
    "com.google.android.gm" to "GMAIL",
    "com.android.chrome" to "WEB",
    "com.sec.android.app.sbrowser" to "WEB",
    "com.anthropic.claude" to "CLAUDE",
    "com.openai.chatgpt" to "CHATGPT",
)

/** The short name of the app [packageName], if it is one of [APP_NAMES]. */
internal fun appShortName(packageName: String?): String? {
    val pkg = packageName?.lowercase() ?: return null
    return APP_NAMES.firstOrNull { (prefix, _) ->
        pkg.startsWith(prefix) || (!prefix.contains('.') && pkg.contains(prefix))
    }?.second
}

internal fun spaceStatus(
    isCtrl: Boolean,
    isAlt: Boolean,
    shiftState: InputShiftState,
    packageName: String?,
    type: InputAttributes.Type,
    variation: InputAttributes.Variation,
): SpaceStatus? {
    when {
        isCtrl && isAlt -> return SpaceStatus("CTRL ALT", SpaceStatus.Tone.MODIFIER)
        isCtrl -> return SpaceStatus("CTRL", SpaceStatus.Tone.MODIFIER)
        isAlt -> return SpaceStatus("ALT", SpaceStatus.Tone.MODIFIER)
        shiftState == InputShiftState.CAPS_LOCK -> return SpaceStatus("CAPS", SpaceStatus.Tone.CAPS)
    }
    val field = when {
        type == InputAttributes.Type.NUMBER || type == InputAttributes.Type.PHONE -> "NUMBER"
        type != InputAttributes.Type.TEXT -> null
        variation == InputAttributes.Variation.EMAIL_ADDRESS ||
            variation == InputAttributes.Variation.WEB_EMAIL_ADDRESS -> "EMAIL"
        variation == InputAttributes.Variation.URI -> "URL"
        variation == InputAttributes.Variation.PASSWORD ||
            variation == InputAttributes.Variation.WEB_PASSWORD ||
            variation == InputAttributes.Variation.VISIBLE_PASSWORD -> "SECURE"
        else -> null
    }
    if (field != null) return SpaceStatus(field, SpaceStatus.Tone.CONTEXT)
    return appShortName(packageName)?.let { SpaceStatus(it, SpaceStatus.Tone.CONTEXT) }
}

/** Number of indicator dots in the spacebar run. */
internal const val SPACE_DOT_COUNT = 8

/**
 * Live readout of a delete swipe, shared from the touch controller to the spacebar ornament. The level
 * is how many characters (or words) the swipe currently has selected for deletion; 0 means no delete
 * swipe is in progress. Only the spacebar reads it, so only the spacebar recomposes as it changes.
 */
internal object DeleteSwipeReadout {
    var level by mutableIntStateOf(0)

    /** The swipe deletes forward (a drag right from Shift) rather than back from Delete. */
    var isForward by mutableStateOf(false)

    /**
     * Signed distance, in cursor steps, of the spacebar slide in progress: negative is left. The dot run
     * shows it as a travelling cyan light, the same gauge a delete swipe fills in coral.
     */
    var cursorTravel by mutableIntStateOf(0)
}

/** Which dot of the run is lit for a cursor slide of [travel] steps: the light walks with the cursor. */
internal fun cursorTravelDot(travel: Int): Int = Math.floorMod(SPACE_DOT_COUNT / 2 - 1 + travel, SPACE_DOT_COUNT)

/** How many spacebar dots a delete swipe of [level] lights, filling the run at [SPACE_DOT_COUNT]. */
internal fun deleteSwipeLitDots(level: Int): Int = level.coerceIn(0, SPACE_DOT_COUNT)

@Composable
internal fun BoxScope.KeyOrnamentArt(ornament: KeyOrnament, paint: KeyOrnamentPaint) {
    val measurer = rememberTextMeasurer()
    Canvas(modifier = Modifier.matchParentSize()) {
        when (ornament) {
            KeyOrnament.SHIFT_DIAL -> drawShiftDial(paint)
            KeyOrnament.DELETE_GRILLE -> drawDeleteGrille(paint)
            KeyOrnament.SPACE_DOT_RUN -> drawSpaceDotRun(paint, measurer)
            KeyOrnament.ENTER_CORNER -> drawEnterCorner(paint)
        }
    }
}

/** How much of the dial is lit for a shift state: off, one capital, caps lock. */
internal fun shiftDialFill(state: InputShiftState): Float = when (state) {
    InputShiftState.UNSHIFTED -> 0f
    InputShiftState.CAPS_LOCK -> 1f
    else -> 0.5f
}

private fun Color.structureOr(fallback: Color): Color = if (this.isSpecifiedColor()) this else fallback

private fun Color.isSpecifiedColor(): Boolean = this != Color.Unspecified

/** An empty ring when off, a half arc for one capital, a full ring and solid core for caps lock. */
private fun DrawScope.drawShiftDial(paint: KeyOrnamentPaint) {
    val fill = shiftDialFill(paint.shiftState)
    val radius = min(size.width, size.height) * 0.30f
    val stroke = radius * 0.16f
    val center = this.center
    val ringAlpha = if (fill == 0f) 0.5f else 0.9f
    drawCircle(paint.accent.copy(alpha = ringAlpha), radius, center, style = Stroke(stroke))
    if (fill > 0f) {
        drawArc(
            color = paint.accent,
            startAngle = -90f,
            sweepAngle = 360f * fill,
            useCenter = false,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2f, radius * 2f),
            style = Stroke(stroke * 1.6f, cap = StrokeCap.Round),
        )
    }
    if (paint.isCtrlLatched) {
        // The dial has turned to Ctrl: a caret, the terminal's own spelling of Ctrl, replaces the core.
        val caret = Path().apply {
            moveTo(center.x - radius * 0.5f, center.y + radius * 0.25f)
            lineTo(center.x, center.y - radius * 0.35f)
            lineTo(center.x + radius * 0.5f, center.y + radius * 0.25f)
        }
        drawPath(caret, paint.accent, style = Stroke(stroke * 1.4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        return
    }
    if (paint.isAltLatched) {
        // The dial slid right to Alt: the same stroke turned to point the way the finger went.
        val chevron = Path().apply {
            moveTo(center.x - radius * 0.25f, center.y - radius * 0.5f)
            lineTo(center.x + radius * 0.35f, center.y)
            lineTo(center.x - radius * 0.25f, center.y + radius * 0.5f)
        }
        drawPath(chevron, paint.accent, style = Stroke(stroke * 1.4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        return
    }
    val coreAlpha = when {
        paint.isPressed -> 1f
        fill == 0f -> 0.35f
        fill < 1f -> 0.75f
        else -> 1f
    }
    drawCircle(paint.accent.copy(alpha = coreAlpha), radius * 0.6f, center)
}

/** A coral rule over a recessed grille, in the band where letter keys carry their plates. */
private fun DrawScope.drawDeleteGrille(paint: KeyOrnamentPaint) {
    val inset = size.width * 0.08f
    val ruleHeight = 2.dp.toPx()
    val top = size.height * 0.08f
    drawRoundRect(
        color = paint.accent.copy(alpha = if (paint.isPressed) 1f else 0.75f),
        topLeft = Offset(inset, top),
        size = Size(size.width - inset * 2f, ruleHeight),
        cornerRadius = CornerRadius(ruleHeight / 2f),
    )
    val grille = Rect(
        left = inset,
        top = top + ruleHeight * 2.5f,
        right = size.width - inset,
        bottom = size.height * 0.40f,
    )
    if (grille.height <= 0f) return
    drawRoundRect(
        color = paint.structure.structureOr(Color.Black.copy(alpha = 0.3f)),
        topLeft = grille.topLeft,
        size = grille.size,
        cornerRadius = CornerRadius(2.dp.toPx()),
    )
    val cols = 8
    val rows = 2
    val cell = min(grille.width / (cols * 2f), grille.height / (rows * 2.2f))
    val stepX = grille.width / cols
    val stepY = grille.height / rows
    // The cells fill one per auto-repeat, reading order, so a long hold reads as a meter running up.
    val lit = grilleLitCells(paint.grilleLit, paint.isPressed)
    val dim = paint.accent.copy(alpha = 0.22f)
    for (r in 0 until rows) {
        for (c in 0 until cols) {
            val cx = grille.left + stepX * (c + 0.5f)
            val cy = grille.top + stepY * (r + 0.5f)
            val color = if (r * cols + c < lit) paint.accent else dim
            drawRect(color, Offset(cx - cell / 2f, cy - cell / 2f), Size(cell, cell))
        }
    }
}

/**
 * Machinery line art with a run of eight indicator dots. While a delete swipe is in progress the run
 * becomes a deletion gauge: dots light in the delete key's accent from the right end toward the left,
 * following the finger, one per character selected. Past a full run the bar and slab light as well.
 */
private fun DrawScope.drawSpaceDotRun(paint: KeyOrnamentPaint, measurer: TextMeasurer) {
    val w = size.width
    val h = size.height
    val idleStructure = paint.structure.structureOr(paint.accent.copy(alpha = 0.3f))
    val deleteAccent = paint.deleteAccent.structureOr(paint.accent)
    val litDots = deleteSwipeLitDots(paint.deleteSwipeLevel)
    val isSwiping = litDots > 0
    val isOverflow = paint.deleteSwipeLevel > SPACE_DOT_COUNT
    val structure = if (isOverflow) deleteAccent.copy(alpha = 0.55f) else idleStructure
    val line = 1.dp.toPx()
    // Upper bar; it gives way to the readout when there is one.
    val status = paint.status
    val barWidth = if (status != null) w * 0.30f else w * 0.62f
    drawRect(structure, Offset(w * 0.04f, h * 0.20f), Size(barWidth, h * 0.14f))
    if (status != null) drawSpaceStatus(status, paint, idleStructure, deleteAccent, measurer)
    // Lower slab, open on the left.
    val slab = Path().apply {
        moveTo(w * 0.04f, h * 0.50f)
        lineTo(w * 0.62f, h * 0.50f)
        quadraticTo(w * 0.66f, h * 0.50f, w * 0.66f, h * 0.58f)
        lineTo(w * 0.66f, h * 0.78f)
        quadraticTo(w * 0.66f, h * 0.86f, w * 0.62f, h * 0.86f)
        lineTo(w * 0.04f, h * 0.86f)
    }
    drawPath(slab, structure, style = Stroke(line))
    // Posts on the right.
    val postW = w * 0.035f
    drawRect(idleStructure, Offset(w * 0.86f, h * 0.16f), Size(postW, h * 0.68f))
    drawRect(idleStructure, Offset(w * 0.86f + postW * 1.6f, h * 0.16f), Size(postW, h * 0.68f))
    // Dot run inside the slab.
    val r = min(h * 0.08f, w * 0.012f)
    val idleAlpha = if (paint.isPressed) 1f else 0.6f
    for (i in 0 until SPACE_DOT_COUNT) {
        val center = Offset(w * 0.10f + i * r * 3.2f, h * 0.68f)
        if (!isSwiping && paint.cursorTravel != 0) {
            if (i == cursorTravelDot(paint.cursorTravel)) {
                drawCircle(paint.accent.copy(alpha = 0.3f), r * 2.1f, center)
                drawCircle(paint.accent, r * 1.15f, center)
            } else {
                drawCircle(paint.accent.copy(alpha = 0.22f), r, center)
            }
            continue
        }
        if (!isSwiping) {
            // Typing rhythm: quick bursts light more of the run from the left; idle, the run sits at rest.
            val rhythmLit = rhythmLitDots(paint.rhythmDots)
            when {
                rhythmLit == 0 -> drawCircle(paint.accent.copy(alpha = idleAlpha), r, center)
                i < rhythmLit -> drawCircle(paint.accent, r * 1.15f, center)
                else -> drawCircle(paint.accent.copy(alpha = 0.3f), r, center)
            }
            continue
        }
        // A delete swipe lights from the end nearest the text it eats: the right end for Delete (text
        // before the cursor), the left end for Shift's forward delete (text after it).
        val isLit = if (paint.deleteSwipeForward) i < litDots else i >= SPACE_DOT_COUNT - litDots
        if (isLit) {
            drawCircle(deleteAccent.copy(alpha = 0.28f), r * 2.1f, center)
            drawCircle(deleteAccent, r * 1.15f, center)
        } else {
            drawCircle(deleteAccent.copy(alpha = 0.18f), r, center)
        }
    }
}

/** An inner line with one oversized rounded corner, echoing the reference's Enter key. */
private fun DrawScope.drawEnterCorner(paint: KeyOrnamentPaint) {
    val w = size.width
    val h = size.height
    val left = w * 0.16f
    val top = h * 0.46f
    val right = w * 0.90f
    val radius = min(w, h) * 0.22f
    val path = Path().apply {
        moveTo(left, h * 0.90f)
        lineTo(left, top + radius)
        quadraticTo(left, top, left + radius, top)
        lineTo(right, top)
    }
    val color = if (paint.isPressed) paint.accent else paint.accent.copy(alpha = 0.7f)
    drawPath(path, color, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
}

/**
 * The spacebar readout, right-set against the posts like an LCARS label. A modifier or caps lock is a
 * flat lit block (cyan, coral) with the name knocked out in the structure colour; context is plain text.
 */
private fun DrawScope.drawSpaceStatus(
    status: SpaceStatus,
    paint: KeyOrnamentPaint,
    structure: Color,
    caps: Color,
    measurer: TextMeasurer,
) {
    val w = size.width
    val h = size.height
    val style = TextStyle(
        fontSize = (h * 0.24f).toSp(),
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.5.sp,
    )
    val layout = measurer.measure(status.label, style)
    val right = w * 0.82f
    val top = h * 0.27f - layout.size.height / 2f
    val left = right - layout.size.width
    val block = when (status.tone) {
        SpaceStatus.Tone.MODIFIER -> paint.accent
        SpaceStatus.Tone.CAPS -> caps
        SpaceStatus.Tone.CONTEXT -> null
    }
    if (block != null) {
        val pad = h * 0.08f
        drawRect(block, Offset(left - pad * 2f, h * 0.10f), Size(right - left + pad * 3f, h * 0.34f))
    }
    drawText(layout, color = structure, topLeft = Offset(left, top))
}
