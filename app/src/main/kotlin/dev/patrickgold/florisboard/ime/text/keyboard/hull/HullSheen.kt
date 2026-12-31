package dev.patrickgold.florisboard.ime.text.keyboard.hull

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.isSupported
import kotlin.math.abs

/** How a look's solid parts answer light that glides over them as the phone is tilted ([HullTilt]). */
internal sealed interface HullSheen {
    /**
     * A band of light: how strong it is at places from its middle, both 0 to 1, and how far it reaches in
     * units. It is weak enough for words to stand in. One [hasLine] has a hard line in its middle too,
     * which goes out under them.
     */
    class Band(val reach: Float, vararg val stops: Pair<Float, Float>, val hasLine: Boolean = false) : HullSheen

    /** The outlines light up, and the faces too if there is a [band]. */
    class Edge(val color: Color, val band: Band? = null) : HullSheen

    /** Glazed tiles: each catches the light or does not. */
    data object Glaze : HullSheen

    companion object {
        /** A soft shine with a hard line in it. */
        val POLISHED = Band(130f, -1f to 0f, -0.2f to 0.24f, 0.2f to 0.2f, 1f to 0f, hasLine = true)
        val SATIN = Band(62f, -1f to 0f, -0.3f to 0.32f, 0.3f to 0.32f, 1f to 0f)
        val SOFT = Band(90f, -1f to 0f, 0f to 0.26f, 1f to 0f)

        internal val LINE = Band(5f, -1f to 0f, 0f to 0.5f, 1f to 0f)

        /** Where words and signs stand in the smart bar. */
        private val BAR_LABELS = listOf(Rect(8f, 24f, 56f, 43f), Rect(417f, 24f, 473f, 43f))
        private const val SHADE_SIZE = 2f
        val barShade by lazy { shade(BAR_LABELS, HullGeometry.KEYS_TOP) }

        /** Dark under the [labels] of a sheet that ends at [bottom]: a hard line goes out there. All in design units. */
        fun shade(labels: List<Rect>, bottom: Float): ImageBitmap {
            val (width, height) = (HullGeometry.WIDTH / SHADE_SIZE).toInt() to (bottom / SHADE_SIZE).toInt().coerceAtLeast(1)
            return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
                val canvas = android.graphics.Canvas(bitmap)
                val ink = android.graphics.Paint().apply {
                    color = android.graphics.Color.BLACK
                    maskFilter = BlurMaskFilter(3f, BlurMaskFilter.Blur.NORMAL)
                }
                for (label in labels) with(label) {
                    canvas.drawRect(
                        (left - 3) / SHADE_SIZE, (top - 3) / SHADE_SIZE, (right + 3) / SHADE_SIZE, (this.bottom + 3) / SHADE_SIZE, ink,
                    )
                }
            }.asImageBitmap()
        }
    }
}

/** One part of the frame. Neighbours have different [id]s, so that the light breaks at the joint between them. */
internal class SheenPiece(
    val id: Int,
    val path: Path,
    val isTiled: Boolean = false,
    /** Whether there is room for a hard line beside its sign. */
    val takesLine: Boolean = isTiled,
) {
    companion object {
        const val APP = 0
        const val BAR = 1
        const val VOICE = 2
        const val SPINE = 3
        const val KEYS = 4
    }
}

/** Light over the solid [pieces]. It only makes paint lighter, so black seams and dark type stay as they are. */
internal fun HullPen.sheen(
    pieces: List<SheenPiece>,
    /** See [HullSheen.shade], and the sheet's end that it goes with. */
    shade: ImageBitmap = HullSheen.barShade,
    bottom: Float = HullGeometry.KEYS_TOP,
) {
    val middle = HullGeometry.WIDTH / 2 + HullTilt.x * TRAVEL
    val sheen = style.look.sheen
    if (sheen is HullSheen.Edge) {
        val lit = listOf(sheen.color.copy(alpha = 0f), sheen.color, sheen.color.copy(alpha = 0f))
        for (piece in pieces) {
            val (start, end) = ends(middle + jog(piece), EDGE_REACH)
            clipped(piece.path) { stroke(piece.path, Brush.linearGradient(lit, start, end), 2.6f) }
        }
        if (sheen.band == null) return
    }
    if (!BlendMode.ColorDodge.isSupported()) return
    val band = sheen as? HullSheen.Band ?: (sheen as? HullSheen.Edge)?.band ?: HullSheen.SOFT
    dodging {
        for (piece in pieces) {
            if (sheen is HullSheen.Glaze && piece.isTiled) clipped(piece.path) { glaze(middle) } else fill(piece.path, band(band, middle + jog(piece)))
        }
    }
    if (!band.hasLine) return
    dodging {
        for (piece in pieces) if (piece.takesLine) fill(piece.path, band(HullSheen.LINE, middle + jog(piece)))
        image(shade, 0f, 0f, HullGeometry.WIDTH, bottom, alpha = 1f)
    }
}

private inline fun HullPen.dodging(draw: () -> Unit) {
    canvas.saveLayer(Rect(0f, 0f, scale.width, scale.height), Paint().apply { blendMode = BlendMode.ColorDodge })
    draw()
    canvas.restore()
}

private fun jog(piece: SheenPiece) = (HullScene.noise(piece.id, 9) - 0.5f) * 20

private fun HullPen.ends(x: Float, reach: Float): Pair<Offset, Offset> {
    val y = LIGHT_MIDDLE
    return Offset(scale.x(x - reach), scale.y(y - reach * SLANT)) to Offset(scale.x(x + reach), scale.y(y + reach * SLANT))
}

private fun HullPen.band(band: HullSheen.Band, x: Float): Brush {
    val (start, end) = ends(x, band.reach)
    val stops = band.stops.map { (at, strength) -> (at + 1) / 2 to Color(strength, strength, strength) }.toTypedArray()
    return Brush.linearGradient(*stops, start = start, end = end)
}

private fun HullPen.glaze(middle: Float) {
    val size = HullGeometry.PITCH / 4
    for (row in 0..HullPen.TILE_ROWS) {
        val y = row * size + 2
        if (scale.y(y) > scale.height || y + size < scale.top) continue
        val light = middle - (y - LIGHT_MIDDLE) * SLANT
        for (column in 0..39) {
            val x = column * size
            val near = 1 - abs(x + size / 2 - light) / GLAZE_REACH
            val catches = HullScene.noise(column, row + 50)
            if (near <= 0 || catches < 0.3f) continue
            val strength = near * (0.08f + 0.42f * catches * catches)
            box(x + 0.7f, y + 0.7f, x + size - 0.7f, y + size - 0.7f, Color(strength, strength, strength))
        }
    }
}

/** Where the leaning light crosses its own middle, the same for the smart bar and the keys. */
private const val LIGHT_MIDDLE = 195f

/** How far the light goes to each side, how it leans, and how far along the outlines and over the tiles it reaches. */
private const val TRAVEL = 215f
private const val SLANT = 0.3f
private const val EDGE_REACH = 95f
private const val GLAZE_REACH = 95f
