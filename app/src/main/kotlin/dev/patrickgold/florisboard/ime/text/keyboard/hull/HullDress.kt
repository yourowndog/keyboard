package dev.patrickgold.florisboard.ime.text.keyboard.hull

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.isSupported
import androidx.compose.ui.graphics.lerp

/** What the solid parts of a look are made of. */
internal enum class HullDress { PLAIN, PHOSPHOR, EDGED, TILED }

/** Which solid part is being painted; some dresses treat them differently. */
internal enum class HullPart { FRAME, KEY, BAR }

/** Fills [path] in [color], in the look's [HullDress]. */
internal fun HullPen.solid(path: Path, color: Color, part: HullPart = HullPart.KEY) {
    if (dress == HullDress.TILED && part == HullPart.FRAME && color == paint.app) {
        // The dusk goes on over the frame: rose on the left, night on the right.
        fill(path, Brush.horizontalGradient(DUSK, startX = 0f, endX = scale.x(HullGeometry.WIDTH)))
    } else {
        fill(path, color)
    }
    val isLit = color == paint.on || color == paint.live || color == paint.latch
    if (isLit || part == HullPart.BAR) return
    when (dress) {
        HullDress.PLAIN -> Unit
        HullDress.PHOSPHOR -> clipped(path) { stroke(path, PHOSPHOR_EDGE, 2.4f) }
        HullDress.EDGED -> clipped(path) { stroke(path, SEAM_LIGHT, 2f) }
        // The same tiles as the hall behind the letters, a tone apart.
        HullDress.TILED -> if (part == HullPart.FRAME) clipped(path) { stroke(tiles, lerp(color, GROUT, 0.16f), 1f) }
    }
}

/** Red light along the inside of the whole frame, strongest at the lower left. Goes under its parts. */
internal fun HullPen.edgeLight(frame: Path, voice: Path) {
    if (dress != HullDress.EDGED) return
    val light = Brush.horizontalGradient(listOf(EDGE_LIGHT, SEAM_LIGHT), startX = scale.x(60f), endX = scale.x(300f))
    stroke(frame, light, 2.4f)
    stroke(paths.svg(HullFrame.SHOULDERS), light, 2.4f)
    stroke(voice, light, 2.4f)
}

/**
 * Light that glides over the solid parts as the phone is tilted ([HullTilt]): a wide soft band and a
 * narrow hard one, as on brushed metal. It only makes paint lighter, so black seams and dark type stay.
 */
internal fun HullPen.sheen(path: Path) {
    if (!BlendMode.ColorDodge.isSupported()) return
    val x = 170f + HullTilt.x * 300f
    fun glow(share: Float) = lerp(Color.Black, Color.White, share * if (paint.isLight) 0.62f else 0.5f)
    val band = Brush.linearGradient(
        0f to Color.Black, 0.34f to glow(0.55f), 0.5f to glow(0.3f), 0.57f to glow(0.45f), 0.6f to glow(1f), 0.63f to glow(0.45f), 1f to Color.Black,
        start = Offset(scale.x(x - 150), scale.y(150f)), end = Offset(scale.x(x + 150), scale.y(240f)),
    )
    blend(path, band, BlendMode.ColorDodge)
}

private val DUSK = listOf(Color(0xFFD08CB4), Color(0xFF9A7CC0), Color(0xFF6E7CC8))
private val PHOSPHOR_EDGE = Color(0xFF17963C)
private val EDGE_LIGHT = Color(0xFFA8101F)
private val SEAM_LIGHT = Color(0xFF4A0E18)
private val GROUT = Color(0xFF4A3580)
