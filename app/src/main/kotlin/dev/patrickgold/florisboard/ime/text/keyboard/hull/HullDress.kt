package dev.patrickgold.florisboard.ime.text.keyboard.hull

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path

/** What the solid parts of a look are made of. */
internal enum class HullDress { PLAIN, PHOSPHOR, EDGED, LACQUER, TILED }

/** Which solid part is being painted; some dresses treat them differently. */
internal enum class HullPart { FRAME, KEY, BAR }

/** Fills [path] in [color], in the look's [HullDress]. */
internal fun HullPen.solid(path: Path, color: Color, part: HullPart = HullPart.KEY) {
    if (dress == HullDress.TILED && part == HullPart.FRAME && color == paint.app) {
        // The dusk goes on over the frame: rose on the left, night on the right.
        fill(path, Brush.horizontalGradient(DUSK, startX = 0f, endX = scale.x(HullGeometry.WIDTH)))
    } else if (dress == HullDress.LACQUER && color == paint.live) {
        fill(path, metal(path))
        clipped(path) { stroke(path, METAL_EDGE, 1.2f) }
    } else if (dress == HullDress.EDGED && color == paint.space) {
        fill(path, path.getBounds().let { Brush.verticalGradient(EMBER, startY = it.top, endY = it.bottom) })
        clipped(path) { stroke(path, EMBER_EDGE, 1.2f) }
    } else if (dress == HullDress.LACQUER && color == paint.space) {
        fill(path, path.getBounds().let { Brush.verticalGradient(POLISH, startY = it.top, endY = it.bottom) })
        clipped(path) { stroke(path, LACQUER_EDGE, 1.6f) }
    } else {
        fill(path, color)
        if (dress == HullDress.EDGED && color == paint.delete) clipped(path) { stroke(path, DELETE_EDGE, 1.5f) }
    }
    val isLit = color == paint.on || color == paint.live || color == paint.latch
    if (isLit || part == HullPart.BAR) return
    when (dress) {
        HullDress.PLAIN -> Unit
        HullDress.PHOSPHOR -> clipped(path) { stroke(path, PHOSPHOR_EDGE, 2.4f) }
        HullDress.EDGED -> clipped(path) { stroke(path, SEAM_LIGHT, 2f) }
        HullDress.LACQUER -> clipped(path) { stroke(path, LACQUER_EDGE, 1.6f) }
        // The same tiles as the hall behind the letters, a tone apart.
        HullDress.TILED -> if (part == HullPart.FRAME) clipped(path) { stroke(tiles, GROUT.copy(alpha = 0.14f), 1f) }
    }
}

/** Brushed champagne: light from above on the left, and a second, weaker shine further down. */
private fun HullPen.metal(path: Path): Brush {
    // The frame's corner is drawn in two halves, by the smart bar and by the board: both take the light from the sheet.
    val corner = Rect(0f, scale.y(0f), scale.x(HullFrame.APP_RIGHT), scale.y(HullFrame.APP_BOTTOM))
    val on = path.getBounds().let { if (it.right <= corner.right + 1 && it.bottom <= corner.bottom + 1) corner else it }
    return Brush.linearGradient(
        0f to Color(0xFFF8EACB), 0.3f to Color(0xFFE2C795), 0.62f to Color(0xFFB99868), 0.78f to Color(0xFFD9BD8A), 1f to Color(0xFFA08052),
        start = on.topLeft, end = Offset(if (on == corner) on.left else on.left + on.width * 0.55f, on.bottom),
    )
}

/** Fills a strip of the frame in [color], or in metal where that is what the colour stands for. */
internal fun HullPen.strip(path: Path, color: Color) =
    if (dress == HullDress.LACQUER && color == paint.live) fill(path, metal(path)) else fill(path, color)

/** Red light along the inside of the whole frame, strongest at the lower left. Goes under its parts. */
internal fun HullPen.edgeLight(frame: Path, voice: Path, shoulders: Path? = null) {
    if (dress != HullDress.EDGED) return
    val light = Brush.horizontalGradient(listOf(EDGE_LIGHT, SEAM_LIGHT), startX = scale.x(60f), endX = scale.x(300f))
    stroke(frame, light, 2.4f)
    shoulders?.let { stroke(it, light, 2.4f) }
    stroke(voice, light, 2.4f)
}

private val DUSK = listOf(Color(0xFFB07AA6), Color(0xFF8B74B4), Color(0xFF6A78BC))
private val PHOSPHOR_EDGE = Color(0xFF17963C)
private val EDGE_LIGHT = Color(0xFFC21A10)
private val SEAM_LIGHT = Color(0xFF7A1612)
private val LACQUER_EDGE = Color(0xFF3E3E42)
private val METAL_EDGE = Brush.verticalGradient(listOf(Color(0xFFFFF4DA), Color(0xFF8A6C42)))
private val POLISH = listOf(Color(0xFF2B2B2F), Color(0xFF101012), Color(0xFF08080A), Color(0xFF19191C))
private val EMBER = listOf(Color(0xFFA01712), Color(0xFF4E0909))
private val EMBER_EDGE = Color(0xFFC2301F)
private val DELETE_EDGE = Color(0xFF9A2018)
private val GROUT = Color(0xFF4A3580)
