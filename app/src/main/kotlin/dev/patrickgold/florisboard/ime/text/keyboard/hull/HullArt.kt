package dev.patrickgold.florisboard.ime.text.keyboard.hull

import android.content.res.AssetManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.TextUnit

/** The board's paint. Flat and opaque only: the shapes sit on black, and nothing shines through. */
internal object HullColors {
    val Black = Color(0xFF000000)

    // The frame's slates, light to dark.
    val Slate1 = Color(0xFFA0A5BA)
    val Slate2 = Color(0xFF70768E)
    val Slate3 = Color(0xFF535A6E)
    val Slate4 = Color(0xFF31384A)

    val Coral = Color(0xFFFF6752)
    val Peach = Color(0xFFFF9A7E)
    val Cyan = Color(0xFF38A9D6)
    val Deep = Color(0xFF2A7194)
    val Ink = Color(0xFFC9CDDB)
    val Bright = Color(0xFFF2F4F8)
}

private const val BIG_SHOULDERS = "ime/theme/org.florisboard.themes/fonts/BigShouldersDisplay-ExtraBold.ttf"

/** Big Shoulders, the board's one typeface, or the system's sans where the bundled file is missing. */
internal fun hullFont(assets: AssetManager): FontFamily = runCatching {
    assets.open(BIG_SHOULDERS).close()
    FontFamily(Font(BIG_SHOULDERS, assets))
}.getOrDefault(FontFamily.SansSerif)

/** Builds px paths from design units. */
internal class HullPaths(private val scale: HullScale) {
    /** SVG path data in design units, stretched with the board. */
    fun svg(data: String): Path = PathParser().parsePathString(data).toPath().apply {
        transform(Matrix().apply {
            scale(scale.sx, scale.sy)
            translate(0f, -scale.top)
        })
    }

    /** SVG path data in design units that keeps its proportions, pinned at ([x], [y]). */
    fun pinned(data: String, x: Float, y: Float): Path = PathParser().parsePathString(data).toPath().apply {
        transform(Matrix().apply {
            translate(scale.x(x), scale.y(y))
            scale(scale.u, scale.u)
            translate(-x, -y)
        })
    }

    /** SVG path data drawn around its own origin, [size] times as large, with that origin at ([x], [y]). */
    fun around(data: String, x: Float, y: Float, size: Float): Path = PathParser().parsePathString(data).toPath().apply {
        transform(Matrix().apply {
            translate(scale.x(x), scale.y(y))
            scale(scale.u * size, scale.u * size)
        })
    }

    /** The part of [path] between two corners given in design units. */
    fun cut(path: Path, l: Float, t: Float, r: Float, b: Float): Path = Path().apply {
        val window = Path().apply { addRect(Rect(scale.x(l), scale.y(t), scale.x(r), scale.y(b))) }
        op(path, window, PathOperation.Intersect)
    }
}

internal enum class Anchor { START, MIDDLE, END }

/** Draws type and small parts at design positions. Sizes and strokes are in design units too. */
internal class HullPen(
    private val scope: DrawScope,
    val scale: HullScale,
    private val measurer: TextMeasurer,
    private val font: FontFamily,
) {
    private val u get() = scale.u

    fun fill(path: Path, color: Color) = scope.drawPath(path, color)

    fun stroke(path: Path, color: Color, width: Float = 1f) =
        scope.drawPath(path, color, style = Stroke(width * u))

    fun box(l: Float, t: Float, r: Float, b: Float, color: Color) = scope.drawRect(
        color,
        topLeft = Offset(scale.x(l), scale.y(t)),
        size = Size(scale.x(r) - scale.x(l), scale.y(b) - scale.y(t)),
    )

    fun dot(x: Float, y: Float, r: Float, color: Color) =
        scope.drawCircle(color, r * u, Offset(scale.x(x), scale.y(y)))

    /**
     * [text] with its baseline at [y]. Wider than [maxWidth] units, it is set smaller to fit, down
     * to [MIN_FIT] of its size, and cut with an ellipsis beyond that.
     */
    fun text(
        x: Float,
        y: Float,
        size: Float,
        text: String,
        color: Color,
        anchor: Anchor = Anchor.START,
        maxWidth: Float = Float.POSITIVE_INFINITY,
    ): Float {
        if (text.isEmpty()) return 0f
        var layout = measure(text, size)
        if (layout.size.width > maxWidth * u) {
            val fitted = size * (maxWidth * u / layout.size.width).coerceAtLeast(MIN_FIT)
            layout = measure(text, fitted)
            var kept = text.length
            while (layout.size.width > maxWidth * u && kept > 1) {
                kept--
                layout = measure(text.take(kept) + "…", fitted)
            }
        }
        val left = scale.x(x) - when (anchor) {
            Anchor.START -> 0f
            Anchor.MIDDLE -> layout.size.width / 2f
            Anchor.END -> layout.size.width.toFloat()
        }
        scope.drawText(layout, color, Offset(left, scale.y(y) - layout.firstBaseline))
        return layout.size.width / u
    }

    /**
     * A digit or sign with its middle at ([x], [y]), [size] being its type size. Signs that are specks
     * in the face, or hang off the line, are drawn instead.
     */
    fun sign(sign: String, x: Float, y: Float, size: Float, color: Color) {
        val drawn = HullSigns.DRAWN[sign]
        if (drawn == null) {
            text(x, y + size * CAP_MIDDLE, size, sign, color, Anchor.MIDDLE)
            return
        }
        // Drawn signs grow a little slower than type, or they turn into clubs.
        val k = 1f + (size / HullSigns.BASE - 1f) * 0.7f
        val path = HullPaths(scale).around(drawn.path, x, y, k)
        if (drawn.stroke == null) fill(path, color) else stroke(path, color, drawn.stroke * k)
    }

    /** [text] from [x], squeezed to [maxWidth] at its full height, and only then set smaller. */
    fun squeezed(x: Float, y: Float, size: Float, text: String, color: Color, maxWidth: Float) {
        if (text.isEmpty()) return
        val squeeze = (maxWidth * u / measure(text, size).size.width).coerceIn(MIN_SQUEEZE, 1f)
        scope.scale(squeeze, 1f, pivot = Offset(scale.x(x), 0f)) {
            HullPen(this, scale, measurer, font).text(x, y, size, text, color, maxWidth = maxWidth / squeeze)
        }
    }

    private fun measure(text: String, size: Float) = measurer.measure(
        text = text,
        style = TextStyle(fontFamily = font, fontSize = textUnit(size)),
        softWrap = false,
        maxLines = 1,
    )

    /** Board type follows the board's size, not the system font scale, so it always fits its key. */
    private fun textUnit(size: Float): TextUnit = scope.run { (size * u).toSp() }

    private companion object {
        const val MIN_FIT = 0.62f
        const val MIN_SQUEEZE = 0.76f

        /** From the baseline to the middle of a capital, per unit of type size. */
        const val CAP_MIDDLE = 0.36f
    }
}

/** Signs drawn by hand, around their own middle, at the size of a hint. */
internal object HullSigns {
    /** The type size the drawings below go with. */
    const val BASE = 17f

    class Drawn(val path: String, val stroke: Float? = null)

    val DRAWN = mapOf(
        "'" to Drawn("M-2.2 -5.5H2.2L1.4 5.5H-1.4Z"),
        "\"" to Drawn("M-5.6 -5.5H-1.4L-2.1 5.5H-4.9ZM1.4 -5.5H5.6L4.9 5.5H2.1Z"),
        "*" to Drawn("M0 -5.6V5.6M-4.9 -2.8L4.9 2.8M-4.9 2.8L4.9 -2.8", 2.5f),
        "-" to Drawn("M-4.5 0H4.5", 2.6f),
        "_" to Drawn("M-6 5H6", 2.4f),
        "+" to Drawn("M-5 0H5M0 -5V5", 2.6f),
        "=" to Drawn("M-4.8 -2.6H4.8M-4.8 2.6H4.8", 2.4f),
        "~" to Drawn("M-5.5 1.6C-4 -2.8 -1.8 -2 0 0S4 2.8 5.5 -1.6", 2.5f),
        "^" to Drawn("M-4.6 2.8L0 -3.2L4.6 2.8", 2.4f),
        "<" to Drawn("M4 -5L-4 0L4 5", 2.2f),
        ">" to Drawn("M-4 -5L4 0L-4 5", 2.2f),
        "|" to Drawn("M0 -7V7", 2.4f),
        "`" to Drawn("M-3.4 -3.6H0.6L3.4 3.6H1Z"),
        "°" to Drawn("M-3 0A3 3 0 1 0 3 0A3 3 0 1 0 -3 0Z", 2f),
        "•" to Drawn("M-3 0A3 3 0 1 0 3 0A3 3 0 1 0 -3 0Z"),
    )
}
