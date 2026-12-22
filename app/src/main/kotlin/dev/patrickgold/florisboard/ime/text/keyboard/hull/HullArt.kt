package dev.patrickgold.florisboard.ime.text.keyboard.hull

import android.content.res.AssetManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.TextUnit
import kotlin.math.hypot

/** The hull's paint. Flat fills only: depth comes from what overlaps what and from the black seams. */
internal object HullColors {
    val Black = Color(0xFF000000)

    // Slates, light to dark. Letters use the first two, so they stay the plainest, brightest keys.
    val Light = Color(0xFF9EA4BA)
    val Mid = Color(0xFF7F86A0)
    val Key = Color(0xFF6E748C)
    val Slate = Color(0xFF52586E)
    val Deep = Color(0xFF303749)
    val Faint = Color(0xFF191E2A)

    val Coral = Color(0xFFFF6752)
    val Red = Color(0xFFE8452C)
    val Salmon = Color(0xFFFF977A)
    val Cyan = Color(0xFF4DB9E0)
    val Blue = Color(0xFF2A7194)
    val Bay = Color(0xFF14303F)
    val Ink = Color(0xFFC7CCD8)
    val Bright = Color(0xFFF2F4F8)
}

private const val ANTONIO = "ime/theme/org.florisboard.themes/fonts/Antonio-SemiBold.ttf"

/** Antonio, the board's one typeface, or the system's sans where the bundled file is missing. */
internal fun hullFont(assets: AssetManager): FontFamily = runCatching {
    assets.open(ANTONIO).close()
    FontFamily(Font(ANTONIO, assets))
}.getOrDefault(FontFamily.SansSerif)

/** A corner of an outline in design units; [cut] is how far from the corner the rounding starts. */
internal class Corner(val x: Float, val y: Float, val cut: Float = 0f)

internal fun c(x: Number, y: Number, cut: Number = 0) = Corner(x.toFloat(), y.toFloat(), cut.toFloat())

/** Builds px paths from design units. */
internal class HullPaths(private val scale: HullScale) {
    /** A closed outline through [corners], each rounded by its own amount. */
    fun outline(vararg corners: Corner): Path = Path().apply {
        val points = corners.map { Offset(scale.x(it.x), scale.y(it.y)) }
        for (i in corners.indices) {
            val p = points[i]
            val before = points[(i + points.size - 1) % points.size]
            val after = points[(i + 1) % points.size]
            val lengthIn = hypot(before.x - p.x, before.y - p.y)
            val lengthOut = hypot(after.x - p.x, after.y - p.y)
            val cut = corners[i].cut * scale.u
            if (cut <= 0f || lengthIn == 0f || lengthOut == 0f) {
                if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
                continue
            }
            val towardIn = (before - p) / lengthIn
            val towardOut = (after - p) / lengthOut
            val start = p + towardIn * cut
            val end = p + towardOut * cut
            if (i == 0) moveTo(start.x, start.y) else lineTo(start.x, start.y)
            val a = p + towardIn * (cut * ROUND)
            val b = p + towardOut * (cut * ROUND)
            cubicTo(a.x, a.y, b.x, b.y, end.x, end.y)
        }
        close()
    }

    fun box(l: Number, t: Number, r: Number, b: Number, cut: Number = 1.5f): Path =
        outline(c(l, t, cut), c(r, t, cut), c(r, b, cut), c(l, b, cut))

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

    private companion object {
        /** Where a quarter circle's control points sit, as a share of the cut, measured from the corner. */
        const val ROUND = 1f - 0.5523f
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

    fun stroke(path: Path, color: Color, width: Float = 1f, effect: PathEffect? = null) =
        scope.drawPath(path, color, style = Stroke(width * u, pathEffect = effect))

    fun box(l: Float, t: Float, r: Float, b: Float, color: Color) = scope.drawRect(
        color,
        topLeft = Offset(scale.x(l), scale.y(t)),
        size = Size(scale.x(r) - scale.x(l), scale.y(b) - scale.y(t)),
    )

    /** A small rectangle that keeps its proportions, [dx], [dy] from the pin ([x], [y]). */
    fun chip(x: Float, y: Float, dx: Float, dy: Float, w: Float, h: Float, color: Color) = scope.drawRect(
        color,
        topLeft = Offset(scale.x(x) + dx * u, scale.y(y) + dy * u),
        size = Size(w * u, h * u),
    )

    fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Color, width: Float = 1f) = scope.drawLine(
        color,
        Offset(scale.x(x1), scale.y(y1)),
        Offset(scale.x(x2), scale.y(y2)),
        strokeWidth = width * u,
    )

    fun dot(x: Float, y: Float, r: Float, color: Color, dx: Float = 0f, dy: Float = 0f) =
        scope.drawCircle(color, r * u, Offset(scale.x(x) + dx * u, scale.y(y) + dy * u))

    fun ring(x: Float, y: Float, r: Float, color: Color, width: Float = 1f, effect: PathEffect? = null) =
        scope.drawCircle(color, r * u, Offset(scale.x(x), scale.y(y)), style = Stroke(width * u, pathEffect = effect))

    fun arc(x: Float, y: Float, r: Float, start: Float, sweep: Float, color: Color, width: Float) {
        val center = Offset(scale.x(x), scale.y(y))
        val radius = r * u
        scope.drawArc(
            color, start, sweep, useCenter = false,
            topLeft = center - Offset(radius, radius),
            size = Size(radius * 2, radius * 2),
            style = Stroke(width * u),
        )
    }

    /** Diagonal black hatching over a key: the mark for "hold for more". */
    fun hatch(l: Float, t: Float, r: Float, b: Float, clip: Path) = scope.run {
        val area = Rect(scale.x(l), scale.y(t), scale.x(r), scale.y(b))
        drawContext.canvas.save()
        drawContext.canvas.clipPath(clip)
        var x = area.left - area.height
        while (x < area.right) {
            drawLine(HullColors.Black, Offset(x, area.top), Offset(x + area.height, area.bottom), 1.5f * u)
            x += 4.2f * u
        }
        drawContext.canvas.restore()
    }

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

    private fun measure(text: String, size: Float) = measurer.measure(
        // Antonio's double quote is drawn as a single stroke, so it is set as two single ones.
        text = text.replace("\"", "''"),
        style = TextStyle(fontFamily = font, fontSize = textUnit(size)),
        softWrap = false,
        maxLines = 1,
    )

    /** Board type follows the board's size, not the system font scale, so it always fits its key. */
    private fun textUnit(size: Float): TextUnit = scope.run { (size * u).toSp() }

    private companion object {
        const val MIN_FIT = 0.62f
    }
}
