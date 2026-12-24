package dev.patrickgold.florisboard.ime.text.keyboard.hull

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path

/** What the solid parts of a look are made of. */
internal enum class HullDress { PLAIN, PHOSPHOR, LACQUER, WINDOWS }

/** Which solid part is being painted; some dresses treat them differently. */
internal enum class HullPart { FRAME, KEY, SPACE, CORNER, PASTE }

/** Fills [path] in [color], in the look's [HullDress]. */
internal fun HullPen.solid(path: Path, color: Color, part: HullPart = HullPart.KEY): Unit = when (dress) {
    HullDress.PLAIN -> fill(path, color)
    HullDress.PHOSPHOR -> {
        fill(path, color)
        clipped(path) {
            for (i in 0 until 98) box(0f, i * 4f, HullGeometry.WIDTH, i * 4f + 1f, SCANLINE)
            stroke(path, PHOSPHOR_EDGE, 2.4f)
        }
    }
    HullDress.LACQUER -> lacquer(path, color, part)
    HullDress.WINDOWS -> when {
        part == HullPart.FRAME -> {
            bevel(path, color, TEAL_LIGHT, TEAL_DARK)
            if (color == paint.app) clipped(path) { confetti() } else Unit
        }
        color == paint.live -> bevel(path, color, Color(0xFFFFD0F0), Color(0xFF8A1C68))
        else -> bevel(path, color, Color.White, SHADE)
    }
}

/** A raised button lit from the top left; swap [light] and [dark] to press it in. */
internal fun HullPen.bevel(path: Path, color: Color, light: Color, dark: Color, width: Float = 2f) = clipped(path) {
    fill(path, light)
    moved(width, width) {
        fill(path, dark)
        clipped(path) { moved(-2 * width, -2 * width) { fill(path, color) } }
    }
}

private fun HullPen.lacquer(path: Path, color: Color, part: HullPart) {
    val chrome = when {
        color == paint.space && part == HullPart.SPACE -> CHROME_BAR to (295f to 321f)
        color == paint.corner && part == HullPart.CORNER -> CHROME_CORNER to (281f to 390f)
        color == paint.paste && part == HullPart.PASTE -> CHROME_KEY to (339f to 390f)
        else -> null
    }
    if (chrome != null) {
        val (bands, edges) = chrome
        val (top, bottom) = edges
        clipped(path) {
            bands.forEachIndexed { i, (from, shade) ->
                val to = bands.getOrNull(i + 1)?.first ?: 1f
                box(0f, top + from * (bottom - top), HullGeometry.WIDTH, top + to * (bottom - top) + 0.3f, shade)
            }
        }
        return
    }
    val isDeep = color == paint.nav
    if (color != paint.app && !isDeep) {
        stroke(path, paint.field, 5f)
        fill(path, color)
        return
    }
    // Candy: a dark coat, a bright one over it, and a hard line of light along the upper edge.
    stroke(path, paint.field, 6f)
    clipped(path) {
        fill(path, if (isDeep) Color(0xFF5A0010) else Color(0xFF8A0016))
        moved(-5f, -5f) { fill(path, if (isDeep) Color(0xFFA8001C) else Color(0xFFD90A2C)) }
        moved(4f, 4f) { stroke(path, if (isDeep) Color(0xFFE0405A) else Color(0xFFFF8A98), 2.2f) }
    }
}

/** The pattern of a 1990s paper cup, kept clear of the words and whole in every key it is on. */
private fun HullPen.confetti() {
    for ((kind, x, y) in CONFETTI) {
        when (kind) {
            0 -> stroke(paths.around("M-8 0L-5 -5L-1 3L2 -5L6 3L8 0", x, y, 0.85f), Color(0xFFFF71CE), 2.2f)
            1 -> fill(paths.around("M-4 4L0 -4L4 4Z", x, y, 1f), Color(0xFFFFFB96))
            2 -> dot(x, y, 2.6f, Color(0xFF01CDFE))
            3 -> stroke(paths.around("M-8 1Q-5 -6 -2 1T4 1T9 0", x, y, 0.85f), Color(0xFF05FFA1), 2.2f)
            else -> stroke(paths.around("M-3.5 -3.5H3.5V3.5H-3.5Z", x, y, 1f), Color.White, 1.6f)
        }
    }
}

/** Kind and place of each piece: on the app's name, VOICE and SHIFT, whole and clear of the words. */
private val CONFETTI = listOf(
    Triple(0, 30f, 17f), Triple(1, 46f, 12f), Triple(2, 57f, 18f), Triple(3, 70f, 13f),
    Triple(0, 413f, 13f), Triple(1, 429f, 18f), Triple(2, 440f, 11f), Triple(3, 456f, 17f),
    Triple(0, 15f, 227f), Triple(1, 29f, 222f), Triple(2, 43f, 231f), Triple(3, 15f, 247f), Triple(4, 35f, 245f),
)

private val SCANLINE = Color(0x47000000)
private val PHOSPHOR_EDGE = Color(0xFF1FD655)
private val TEAL_LIGHT = Color(0xFF9FF0E8)
private val TEAL_DARK = Color(0xFF003C40)
internal val SHADE = Color(0xFF606060)

private val CHROME_BAR = listOf(
    0f to Color(0xFFF4F8FB), .16f to Color(0xFFC9D3DB), .34f to Color(0xFF9AA8B4), .46f to Color(0xFFF9FCFE),
    .52f to Color(0xFF6A737B), .6f to Color(0xFF8F9AA3), .78f to Color(0xFFC4CDD4), .92f to Color(0xFFEDF2F5),
)

/** Flat behind the words. */
private val CHROME_CORNER = listOf(
    0f to Color(0xFFF9FCFE), .06f to Color(0xFF9AA8B4), .2f to Color(0xFFC9D3DB), .42f to Color(0xFFF9FCFE),
    .5f to Color(0xFF6A737B), .57f to Color(0xFFC9D3DB), .95f to Color(0xFFF9FCFE),
)
private val CHROME_KEY = listOf(
    0f to Color(0xFFF9FCFE), .08f to Color(0xFF8F9AA3), .2f to Color(0xFFF9FCFE), .25f to Color(0xFFC9D3DB),
    .93f to Color(0xFFF9FCFE),
)
