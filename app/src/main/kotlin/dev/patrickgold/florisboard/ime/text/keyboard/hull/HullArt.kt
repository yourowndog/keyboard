package dev.patrickgold.florisboard.ime.text.keyboard.hull

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import dev.patrickgold.florisboard.ime.theme.keyskin.KeySkinTexture
import dev.patrickgold.florisboard.ime.theme.keyskin.drawKeySkinTexture
import kotlin.math.roundToInt

/** Builds px paths from design units. */
internal class HullPaths(private val scale: HullScale) {
    /** SVG path data in design units, stretched with the board. */
    fun svg(data: String): Path = PathParser().parsePathString(data).toPath().apply {
        transform(Matrix().apply {
            translate(0f, scale.offset)
            scale(scale.sx, scale.sy)
            translate(0f, -scale.top)
        })
    }

    /** SVG path data in design units that keeps its proportions, its point ([x], [y]) put at ([toX], [toY]), [size] times as large. */
    fun pinned(data: String, x: Float, y: Float, toX: Float, toY: Float, size: Float = 1f): Path = PathParser().parsePathString(data).toPath().apply {
        transform(Matrix().apply {
            translate(scale.x(toX), scale.y(toY))
            scale(scale.u * size, scale.u * size)
            translate(-x, -y)
        })
    }

    /** SVG path data drawn around its own origin, [size] times as large, with that origin at ([x], [y]). */
    fun around(data: String, x: Float, y: Float, size: Float): Path =
        PathParser().parsePathString(data).toPath().apply {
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

/** Which of the look's faces, see [HullType]. */
internal enum class Face { WORD, LETTER, DIGIT }

/** Draws type and small parts at design positions. Sizes and strokes are in design units too. */
internal class HullPen(
    private val scope: DrawScope,
    val scale: HullScale,
    private val measurer: TextMeasurer,
    val style: HullStyle,
) {
    val paint get() = style.paint
    val dress get() = style.dress
    val type get() = style.type
    val paths by lazy(LazyThreadSafetyMode.NONE) { HullPaths(scale) }

    /** The joints of the tiles a [HullDress.TILED] frame is laid in, four to a letter's width. */
    val tiles by lazy(LazyThreadSafetyMode.NONE) {
        val size = HullGeometry.PITCH / 4
        paths.svg(
            (0..40).joinToString("") { "M${it * size} 0V${TILE_ROWS * size}" } +
                (0..TILE_ROWS).joinToString("") { "M0 ${it * size + 2}H${HullGeometry.WIDTH}" },
        )
    }
    private val u get() = scale.u
    @PublishedApi
    internal val canvas get() = scope.drawContext.canvas

    fun fill(path: Path, color: Color) = scope.drawPath(path, color)

    fun fill(path: Path, brush: Brush) = scope.drawPath(path, brush)

    fun stroke(path: Path, color: Color, width: Float = 1f) =
        scope.drawPath(path, color, style = Stroke(width * u))

    fun stroke(path: Path, brush: Brush, width: Float) = scope.drawPath(path, brush, style = Stroke(width * u))

    /** [picture] over the whole sheet, the smart bar's part included. */
    fun sheet(picture: ImageBitmap, alpha: Float = 1f) = scope.drawImage(
        picture, dstOffset = IntOffset(0, scale.y(0f).roundToInt()),
        dstSize = IntSize(scale.x(HullGeometry.WIDTH).roundToInt(), (scale.y(HullGeometry.SCENE_BOTTOM) - scale.y(0f)).roundToInt()),
        alpha = alpha,
    )

    /** A [picture] that is larger than the keys' part of the sheet, in the middle of it and moved by ([dx], [dy]) units. */
    fun layer(picture: ImageBitmap, dx: Float, dy: Float, alpha: Float = 1f) {
        // As large as covers the height with some to spare, and never stretched: a moon has to be round.
        val k = scale.sy * LAYER_HEIGHT / picture.height
        val left = (scale.x(HullGeometry.WIDTH) - picture.width * k) / 2 + dx * scale.sx
        val top = scale.y((HullGeometry.KEYS_TOP + HullGeometry.SCENE_BOTTOM - LAYER_HEIGHT) / 2 + dy)
        scope.translate(left, top) { scale(k, k, pivot = Offset.Zero) { drawImage(picture, alpha = alpha) } }
    }

    /** [picture] over the keys' part of the sheet. */
    fun picture(picture: ImageBitmap, alpha: Float = 1f, blend: BlendMode = BlendMode.SrcOver) = scope.drawImage(
        picture, dstOffset = IntOffset(0, scale.y(HullGeometry.KEYS_TOP).roundToInt()),
        dstSize = IntSize(scale.x(HullGeometry.WIDTH).roundToInt(), (scale.y(HullGeometry.SCENE_BOTTOM) - scale.y(HullGeometry.KEYS_TOP)).roundToInt()),
        alpha = alpha, blendMode = blend,
    )

    /** Only what falls inside [path]. */
    inline fun clipped(path: Path, draw: () -> Unit) {
        canvas.save()
        canvas.clipPath(path)
        draw()
        canvas.restore()
    }

    fun box(l: Float, t: Float, r: Float, b: Float, color: Color) = scope.drawRect(
        color,
        topLeft = Offset(scale.x(l), scale.y(t)),
        size = Size(scale.x(r) - scale.x(l), scale.y(b) - scale.y(t)),
    )

    fun box(l: Float, t: Float, r: Float, b: Float, brush: Brush) =
        scope.drawRect(brush, Offset(scale.x(l), scale.y(t)), Size(scale.x(r) - scale.x(l), scale.y(b) - scale.y(t)))

    /** [picture] stretched between two corners. */
    fun image(picture: ImageBitmap, l: Float, t: Float, r: Float, b: Float, alpha: Float) = scope.drawImage(
        picture, dstOffset = IntOffset(scale.x(l).roundToInt(), scale.y(t).roundToInt()),
        dstSize = IntSize((scale.x(r) - scale.x(l)).roundToInt(), (scale.y(b) - scale.y(t)).roundToInt()), alpha = alpha,
    )

    /** A key skin's [texture] over [box], which is in px. */
    fun texture(texture: KeySkinTexture, box: Rect, darken: Boolean, trimBorder: Boolean) =
        scope.translate(box.left, box.top) { drawKeySkinTexture(texture, darken, box.size, trimBorder) }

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
        face: Face = Face.WORD,
    ): Float {
        if (text.isEmpty()) return 0f
        var layout = measure(text, size, face)
        if (layout.size.width > maxWidth * u) {
            val fitted = size * (maxWidth * u / layout.size.width).coerceAtLeast(MIN_FIT)
            layout = measure(text, fitted, face)
            var kept = text.length
            while (layout.size.width > maxWidth * u && kept > 1) {
                kept--
                layout = measure(text.take(kept) + "…", fitted, face)
            }
        }
        val left = scale.x(x) - when (anchor) {
            Anchor.START -> 0f
            Anchor.MIDDLE -> layout.size.width / 2f
            Anchor.END -> layout.size.width.toFloat()
        }
        val at = Offset(left, scale.y(y + style.type.drop * size / LETTER_SIZE) - layout.firstBaseline)
        scope.drawText(layout, color, at)
        return layout.size.width / u
    }

    /**
     * A digit or sign with its middle at ([x], [y]), [size] being its type size. Signs are drawn, in one
     * hand for all looks; digits, and signs without a drawing, are set in the look's face.
     */
    fun sign(sign: String, x: Float, y: Float, size: Float, color: Color) {
        val drawn = HullSigns.FINE[sign]?.takeIf { type.isFine } ?: HullSigns.DRAWN[sign]
        if (drawn == null) {
            val baseline = y + size * style.type.digitMiddle
            text(x, baseline, size, sign, color, Anchor.MIDDLE, face = Face.DIGIT)
            return
        }
        // Drawn signs grow a little slower than type, or they turn into clubs.
        val k = 1f + (size / HullSigns.BASE - 1f) * 0.7f
        val path = paths.around(drawn.path, x, y, k)
        if (dress == HullDress.PHOSPHOR) {
            // A soft glow, like the letters': wider and wider strokes that add up towards the sign.
            for (reach in 1..5) stroke(path, color.copy(alpha = color.alpha * 0.05f), (drawn.stroke ?: 0f) * k + reach * 1.7f)
        }
        if (drawn.stroke == null) fill(path, color) else stroke(path, color, drawn.stroke * k * if (type.isFine) HullSigns.FINE_STROKE else 1f)
    }

    /** [text] squeezed to [maxWidth] at its full height, and only then set smaller. */
    fun squeezed(
        x: Float,
        y: Float,
        size: Float,
        text: String,
        color: Color,
        maxWidth: Float,
        anchor: Anchor = Anchor.START,
        face: Face = Face.WORD,
    ) {
        if (text.isEmpty()) return
        val squeeze = (maxWidth * u / measure(text, size, face).size.width).coerceIn(MIN_SQUEEZE, 1f)
        scope.scale(squeeze, 1f, pivot = Offset(scale.x(x), 0f)) {
            HullPen(this, scale, measurer, style).text(x, y, size, text, color, anchor, maxWidth / squeeze + SLACK, face)
        }
    }

    /**
     * How a row of words, each with its room, is set alike: the size (at most [size]) and the squeeze
     * at which the tightest of them fits.
     */
    fun fitRow(words: List<Pair<String, Float>>, size: Float): Pair<Float, Float> {
        val fit = words.minOf { (word, room) -> room * u / measure(word, size, Face.WORD).size.width.coerceAtLeast(1) }
        return size * (fit / MIN_SQUEEZE).coerceAtMost(1f) to fit.coerceIn(MIN_SQUEEZE, 1f)
    }

    /** [word] in the middle at [x], squeezed by [squeeze], as [fitRow] found. */
    fun rowWord(x: Float, y: Float, size: Float, squeeze: Float, word: String, color: Color) =
        scope.scale(squeeze, 1f, pivot = Offset(scale.x(x), 0f)) {
            HullPen(this, scale, measurer, style).text(x, y, size, word, color, Anchor.MIDDLE)
        }

    private fun measure(text: String, size: Float, face: Face): TextLayoutResult {
        val type = style.type
        val (font: FontFamily, k) = when (face) {
            Face.WORD -> style.words to type.wordScale
            Face.LETTER -> style.letters to type.letterScale
            Face.DIGIT -> style.digits to type.digitScale
        }
        return measurer.measure(
            text = text,
            style = TextStyle(
                fontFamily = font, fontSize = textUnit(size * k),
                // Phosphor glows.
                shadow = if (dress == HullDress.PHOSPHOR && face == Face.LETTER) Shadow(paint.live.copy(alpha = 0.6f), blurRadius = 9 * u) else null,
            ),
            softWrap = false,
            maxLines = 1,
        )
    }

    /** Board type follows the board's size, not the system font scale, so it always fits its key. */
    private fun textUnit(size: Float): TextUnit = scope.run { (size * u).toSp() }

    companion object {
        /** Rows of tiles, enough for the tallest board. */
        const val TILE_ROWS = 90

        private const val MIN_FIT = 0.62f
        private const val MIN_SQUEEZE = 0.76f
        /** Text is measured in whole px: what was squeezed to fit must not count as too wide. */
        private const val SLACK = 0.5f

        /** How high a layer is, in units. The keys' part of the sheet has 340. */
        private const val LAYER_HEIGHT = 358f

        /** The type size that [HullType.drop] is given for. */
        private const val LETTER_SIZE = 42f
    }
}

/** Signs drawn by hand, around their own middle, at the size of a hint. */
internal object HullSigns {
    /** The type size the drawings below go with. */
    const val BASE = 17f

    class Drawn(val path: String, val stroke: Float? = null)

    /** Not characters, but drawn in the same hand: what the dock's Emoji and Paste show. */
    const val EMOJI = "emoji"
    const val PASTE = "paste"

    /** How much of the strokes below a fine face takes, and the solid ones redrawn for it. */
    const val FINE_STROKE = 0.68f
    val FINE = mapOf(
        ";" to Drawn("M-1.6 -3.2A1.6 1.6 0 1 0 1.6 -3.2A1.6 1.6 0 1 0 -1.6 -3.2ZM-1.4 3.2A1.6 1.6 0 0 1 1.7 3C1.7 5 .4 6.8 -1.5 7.9L-1.9 7.2C-.9 6.4 -.3 5.6 -.2 4.7A1.6 1.6 0 0 1 -1.4 3.2Z"),
        "'" to Drawn("M-1.6 -5.6A1.6 1.4 0 0 1 1.6 -5.6L.6 5H-.6Z"),
        "\"" to Drawn("M-4.6 -5.6A1.5 1.4 0 0 1 -1.6 -5.6L-2.6 5H-3.6ZM1.6 -5.6A1.5 1.4 0 0 1 4.6 -5.6L3.6 5H2.6Z"),
        "/" to Drawn("M-3.8 7L3.8 -7", 2.2f),
        "\\" to Drawn("M3.8 7L-3.8 -7", 2.2f),
        ":" to Drawn("M-1.6 -3.6A1.6 1.6 0 1 0 1.6 -3.6A1.6 1.6 0 1 0 -1.6 -3.6ZM-1.6 3.6A1.6 1.6 0 1 0 1.6 3.6A1.6 1.6 0 1 0 -1.6 3.6Z"),
    )

    val DRAWN = mapOf(
        EMOJI to Drawn("M-6.6 0A6.6 6.6 0 1 0 6.6 0A6.6 6.6 0 1 0 -6.6 0ZM-2.4 -2.9V-.8M2.4 -2.9V-.8M-3.2 1.9C-1.9 4.1 1.9 4.1 3.2 1.9", 1.7f),
        PASTE to Drawn("M-2.6 -5.2H-5.2V7H5.2V-5.2H2.6M-2.6 -7H2.6V-3.6H-2.6ZM-2.4 .6H2.4M-2.4 3.6H.8", 1.7f),
        ";" to Drawn("M-1.7 -4.5H1.7V-1.1H-1.7ZM-1.7 1.8H1.7V4.6L-.2 8H-2.4L-1.7 4.8Z"),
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
        "/" to Drawn("M-4.5 7H-.9L4.5 -7H.9Z"),
        ":" to Drawn("M-1.7 -5H1.7V-1.6H-1.7ZM-1.7 1.6H1.7V5H-1.7Z"),
        "(" to Drawn("M2.6 -7.2C-2.8 -3.2 -2.8 3.2 2.6 7.2", 2.4f),
        ")" to Drawn("M-2.6 -7.2C2.8 -3.2 2.8 3.2 -2.6 7.2", 2.4f),
        "[" to Drawn("M2.8 -6.3H-1.8V6.3H2.8", 2.4f),
        "]" to Drawn("M-2.8 -6.3H1.8V6.3H-2.8", 2.4f),
        "{" to Drawn("M3.2 -6.3H.6V-2L-2.4 0L.6 2V6.3H3.2", 2.3f),
        "}" to Drawn("M-3.2 -6.3H-.6V-2L2.4 0L-.6 2V6.3H-3.2", 2.3f),
        "#" to Drawn("M-1.6 -6L-3.1 6M3.1 -6L1.6 6M-5.6 -2.2H5.8M-5.8 2.2H5.6", 2.1f),
        "?" to Drawn("M-3.6 -3.2C-3.6 -7.2 3.8 -7.2 3.8 -3.2C3.8 -.6 0 -.4 0 2.3M0 4V6.8", 2.5f),
        "!" to Drawn("M0 -6.6V2.1M0 4V6.8", 2.8f),
        "&" to Drawn("M5.2 6L-2.3 -2.6C-4.6 -6.6 3 -7.6 2.1 -3.3C1.5 -.9 -4.3 -.3 -4.1 3.1C-3.9 6.9 3.4 6.7 4.8 .6", 2.2f),
        "@" to Drawn("M2.7 -2.9V1.3C2.7 3.7 6 3.5 6 .2V-1.2A5.5 5.9 0 0 0 .5 -6.7H-.5A5.5 5.9 0 0 0 -6 -.8V.8A5.5 5.9 0 0 0 -.5 6.7H3.2M2.7 -.2C2.7 -3.8 -2.5 -3.8 -2.5 0S2.7 3.8 2.7 .2", 1.95f),
        "\$" to Drawn("M4 -3.4C3.4 -6.3 -3.9 -6.3 -3.9 -2.9C-3.9 .5 4 -.6 4 3C4 6.3 -3.7 6.3 -4.2 3.1M0 -8V8", 2.2f),
        "%" to Drawn("M4.4 -6.5L-4.4 6.5M-6.5 -3.9A2.1 2.4 0 1 0 -2.3 -3.9A2.1 2.4 0 1 0 -6.5 -3.9M2.3 3.9A2.1 2.4 0 1 0 6.5 3.9A2.1 2.4 0 1 0 2.3 3.9", 2f),
        "\\" to Drawn("M4.5 7H0.9L-4.5 -7H-0.9Z"),
        "`" to Drawn("M-3.4 -3.6H0.6L3.4 3.6H1Z"),
        "°" to Drawn("M-3 0A3 3 0 1 0 3 0A3 3 0 1 0 -3 0Z", 2f),
        "•" to Drawn("M-3 0A3 3 0 1 0 3 0A3 3 0 1 0 -3 0Z"),
    )
}
