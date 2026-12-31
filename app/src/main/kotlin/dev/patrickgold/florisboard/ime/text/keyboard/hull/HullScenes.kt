package dev.patrickgold.florisboard.ime.text.keyboard.hull

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullScene.Companion.noise
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private const val W = HullGeometry.WIDTH
private const val TOP = HullGeometry.KEYS_TOP
private const val BOTTOM = HullGeometry.SCENE_BOTTOM

/** The thin line between the letters and the space row, where a scene may say something. */
private const val RULE = 278f

/** There and back again, for light that drifts by itself. */
private const val SWAY_S = 36f

/** One place lit from the left, from above and from the right: the light follows the phone ([HullTilt]), and drifts a little. */
private fun HullPen.lit(pictures: List<ImageBitmap>, now: SceneMoment) {
    if (pictures.size < 2) return
    val light = (HullTilt.x + 0.3f * sin(now.t / SWAY_S * 2 * PI.toFloat())).coerceIn(-1f, 1f)
    val at = (light + 1) / 2 * (pictures.size - 1)
    val first = min(at.toInt(), pictures.size - 2)
    picture(pictures[first])
    val share = at - first
    if (share > 0.01f) picture(pictures[first + 1], share)
}

/**
 * A crown of black blades. The light on their edges moves with the phone, and the fire behind them burns
 * higher while somebody types.
 */
internal class BladesScene(scale: HullScale, private val pictures: List<ImageBitmap>) : HullScene(scale) {
    override fun HullPen.draw(now: SceneMoment) {
        box(0f, TOP, W, BOTTOM, paint.field)
        if (pictures.size == 4) {
            lit(pictures.take(3), now)
            val breath = 0.05f * sin(now.calm / BREATH_S * 2 * PI.toFloat())
            picture(pictures[3], LOW + breath + (1 - LOW - 0.05f) * now.energy, BlendMode.Plus)
        }
        if (now.isPad) box(0f, TOP, W, BOTTOM, paint.field.copy(alpha = 0.55f)) else {
            sheet(shade)
            embers(now)
        }
        crosshair(now, CROSS, isBlade = true)
    }

    private val shade: ImageBitmap by lazy(LazyThreadSafetyMode.NONE) { shade(letter = 0.4f, hint = 0.75f, reach = 10f) }

    /** A few sparks on their way up. They go out behind letters and signs, and glow more while somebody types. */
    private fun HullPen.embers(now: SceneMoment) {
        for (i in 0 until EMBERS) {
            val life = now.calm / (22f + 12 * noise(i, 1)) + noise(i, 2)
            val at = life - floor(life)
            val round = floor(life).toInt()
            val y = 262f - at * 206
            val x = 30 + 415 * noise(i, 10 + round % 97) + 9 * sin(now.calm * 0.35f + i * 2f)
            val isBehind = isNearLetter(x, y - 7, 21f) || isNearHint(x, y, 12f)
            val light = sin(at * PI.toFloat()) * (0.45f + 0.5f * now.energy) * if (isBehind) 0.12f else 1f
            val r = 0.55f + 0.55f * noise(i, 3)
            dot(x, y, r * 2.6f, EMBER.copy(alpha = light * 0.22f))
            dot(x, y, r, EMBER.copy(alpha = light))
        }
    }

    private companion object {
        /** The fire while nobody types. */
        const val LOW = 0.84f
        const val BREATH_S = 9f
        const val EMBERS = 16
        val EMBER = Color(0xFFFF9A52)
        val CROSS = Color(0xFFFF5A44)
    }
}

/**
 * Lacquer in upright flutes, two to a letter's width, so that every letter stands on the middle of one. A line
 * of light runs across them in a long wave, and moves along the flutes as the phone is tilted.
 */
internal class NoirScene(scale: HullScale) : HullScene(scale) {
    /** The light on one flute: a hard line at its left edge and a sheen beside it, fading out above and below. */
    private val glint = Bitmap.createBitmap(GLINT_WIDTH, GLINT_HEIGHT, Bitmap.Config.ARGB_8888).also { bitmap ->
        for (py in 0 until GLINT_HEIGHT) {
            val v = (py + 0.5f) / GLINT_HEIGHT
            val along = if (v < PEAK) smooth(v / PEAK).let { it * it } else smooth((1 - v) / (1 - PEAK))
            for (px in 0 until GLINT_WIDTH) {
                val u = (px + 0.5f) / GLINT_WIDTH
                val line = exp(-((u - 0.09f) / 0.045f).let { it * it })
                val across = max(line, 0.42f * smooth(u / 0.1f) * exp(-u / 0.24f))
                bitmap.setPixel(px, py, android.graphics.Color.argb((255 * along * across).roundToInt(), 255, 252, 246))
            }
        }
    }.asImageBitmap()

    private fun smooth(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

    override fun HullPen.draw(now: SceneMoment) {
        val sway = sin(now.calm / SWAY_S * 2 * PI.toFloat())
        val light = HullTilt.x + 0.12f * sway
        for (i in 0..FLUTES) {
            val left = (i - 0.5f) * FLUTE
            val round = Brush.horizontalGradient(
                0f to EDGE, 0.08f to DARK, 0.5f - light * 0.12f to FACE, 0.94f to DARK, 1f to EDGE,
                startX = scale.x(left), endX = scale.x(left + FLUTE),
            )
            box(left, TOP, left + FLUTE, BOTTOM, round)
            wave(i, light, middle = 192f + light * 26, height = 64f, start = 0.5f + light * 1.1f, length = 96f, strength = 0.85f)
            wave(i, light, middle = 320f - light * 20, height = 40f, start = 2.6f + light * 0.8f, length = 60f, strength = 0.2f)
        }
        if (now.isPad) box(0f, TOP, W, BOTTOM, paint.field.copy(alpha = 0.5f)) else sheet(shade)
        crosshair(now, paint.live)
    }

    /** The light never cuts through a sign. */
    private val shade: ImageBitmap by lazy(LazyThreadSafetyMode.NONE) { shade(letter = 0.88f, hint = 1f, reach = 13f) }

    private fun HullPen.wave(flute: Int, light: Float, middle: Float, height: Float, start: Float, length: Float, strength: Float) {
        val u = flute * FLUTE / W
        val y = middle + height * sin(u * WAVES + start)
        // Where the wave is steep the light is drawn out.
        val reach = length * (0.6f + 0.8f * abs(cos(u * WAVES + start))) / 2
        val near = exp(-((u - 0.5f - light * 0.3f) / 0.42f).let { it * it })
        val left = (flute - 0.5f) * FLUTE
        image(glint, left, y - reach, left + FLUTE, y + reach, strength * (0.4f + 0.6f * near))
    }

    private companion object {
        const val FLUTE = HullGeometry.PITCH / 2
        const val FLUTES = 20
        const val WAVES = 5.6f
        const val GLINT_WIDTH = 72
        const val GLINT_HEIGHT = 256
        /** Where along it a glint is brightest. */
        const val PEAK = 0.58f
        val EDGE = Color(0xFF000000)
        val DARK = Color(0xFF060607)
        val FACE = Color(0xFF161618)
    }
}

/**
 * A flooded hall under a moon far too large. The sky lies behind the hall, and the two move apart as the
 * phone is tilted, so that the screen is a window.
 */
internal class DreamScene(scale: HullScale, private val pictures: List<ImageBitmap>) : HullScene(scale) {
    override fun HullPen.draw(now: SceneMoment) {
        box(0f, TOP, W, BOTTOM, paint.field)
        if (pictures.size == 3) {
            val (sky, hall, wave) = pictures
            layer(sky, HullTilt.x * -12, HullTilt.y * 7)
            // The door stands a little to the left, clear of the hyphen.
            val (dx, dy) = HullTilt.x - 4 to HullTilt.y * -2
            layer(hall, dx, dy)
            layer(wave, dx, dy, (1 + sin(now.t / WAVE_S * 2 * PI.toFloat())) / 2)
        }
        if (now.isPad) box(0f, TOP, W, BOTTOM, paint.field.copy(alpha = 0.5f)) else glints()
        crosshair(now, CROSS)
    }

    /** Moonlight on the water. It runs against the tilt, and goes out behind letters and signs. */
    private fun HullPen.glints() {
        for (i in 0 until GLINTS) {
            val y = SHORE + (i + noise(i, 1)) * (NEAR - SHORE) / GLINTS
            val depth = (y - SHORE) / (NEAR - SHORE)
            val x = W / 2 - 4 - HullTilt.x * (6 + 22 * depth) + (noise(i, 2) - 0.5f) * (26 + 60 * depth)
            // Not on the steps of the door.
            if (y < STEPS && abs(x - W / 2 + 4) < 24) continue
            val half = 1.5f + 6 * noise(i, 3) * (0.4f + depth)
            val thick = 0.3f + 0.4f * noise(i, 4)
            val isBehind = isNearLetter(x, y, 20f) || isNearHint(x, y, 14f)
            // Each one is lit from some angles and not from others.
            val lit = (0.5f + 0.5f * sin(i * 2.4f + HullTilt.x * 9)) * (1 - depth * 0.5f)
            val light = GLINT.copy(alpha = lit * if (isBehind) 0.08f else 0.4f)
            box(x - half, y - thick / 2, x + half, y + thick / 2, light)
            box(x - half * 0.6f, y - thick, x + half * 0.6f, y + thick, light)
        }
    }

    private companion object {
        const val GLINTS = 46
        const val SHORE = 168f
        const val STEPS = 188f
        const val NEAR = 262f
        val GLINT = Color(0xFFFFD9B8)

        /** From one state of the water to the other and back. */
        const val WAVE_S = 7f
        val CROSS = Color(0xFFFFC2D8)
    }
}

/**
 * A ruler over the space bar, on which the tapped key's column lights up. Behind the letters a globe is
 * etched into the black: it shows only where the light falls, and that depends on how the phone is held.
 */
internal class OpsScene(scale: HullScale) : HullScene(scale) {
    private val etching = HullPaths(scale).svg(etching(scale))

    override fun HullPen.draw(now: SceneMoment) {
        box(0f, TOP, W, BOTTOM, paint.field)
        val x = W / 2 + HullTilt.x * 130
        stroke(
            etching,
            Brush.linearGradient(
                listOf(ETCHED, LIT, ETCHED),
                start = Offset(scale.x(x - 150), scale.y(120f)), end = Offset(scale.x(x + 150), scale.y(210f)),
            ),
            0.9f,
        )
        for (i in 0..RULED) {
            if (now.isPad) break
            val x = HullGeometry.PITCH * 1.5f + i * HullGeometry.PITCH / 5
            box(x - 0.5f, if (i % 5 == 0) RULE - 5 else RULE - 2, x + 0.5f, RULE + 1, TICK)
        }
        now.taps.lastOrNull()?.takeIf { !now.isPad }?.let { box(it.x - 9, RULE - 1.5f, it.x + 9, RULE + 1, paint.num) }
        crosshair(now, paint.num)
    }

    internal companion object {
        /** The globe as path data. */
        fun etching(scale: HullScale) = buildString {
            // The sheet is stretched to the screen: this keeps the globe round.
            val k = scale.sx / scale.sy
            fun ring(rx: Float, ry: Float) = append("M${X - rx} ${Y}A$rx ${ry * k} 0 1 0 ${X + rx} ${Y}A$rx ${ry * k} 0 1 0 ${X - rx} ${Y}Z")
            ring(R, R)
            // Meridians and parallels.
            for (i in 1..4) ring(R * sin(i * PI.toFloat() / 10), R)
            append("M$X ${Y - R * k}V${Y + R * k}")
            for (i in -4..4) {
                val a = i * PI.toFloat() / 10
                val half = R * cos(a)
                append("M${X - half} ${Y + R * k * sin(a)}H${X + half}")
            }
            // A scale around it, and the track of something in orbit.
            for (i in 0 until 120) {
                val a = i * PI.toFloat() / 60
                val far = if (i % 10 == 0) R + 16 else R + 11
                append("M${X + cos(a) * (R + 7)} ${Y + sin(a) * (R + 7) * k}L${X + cos(a) * far} ${Y + sin(a) * far * k}")
            }
            ring(R + 92, 34f)
            ring(R + 98, 37f)
        }

        private const val RULED = 35
        private const val X = W / 2
        private const val Y = 166f
        private const val R = 104f
        private val ETCHED = Color(0xFF1B2C40)
        private val LIT = Color(0xFF3E6388)
        val TICK = Color(0xFF46536F)
    }
}

/**
 * The signal of a pulsar as it is plotted: one pulse under the other, each hiding what is behind it. The light on
 * the lines moves with the phone. The red trace over the space bar is the typing's own: flat at rest, and higher
 * the faster it goes.
 */
internal class PulsarScene(scale: HullScale) : HullScene(scale) {
    private class Pulse(val line: Path, val below: Path)

    private val pulses = arrayOfNulls<Pulse>(ROWS)
    private var turn = 0

    private val shade: ImageBitmap by lazy(LazyThreadSafetyMode.NONE) { shade(letter = 0.72f, hint = 0.92f, reach = 12f) }

    private fun height(row: Int, x: Float, t: Float): Float {
        val middle = W / 2 + sin(row * 1.7f) * 16
        val near = exp(-((x - middle) / 100).let { it * it })
        var h = 0f
        for (k in PITCHES.indices) {
            val drift = if (noise(row, k + 9) > 0.5f) 1 else -1
            h += SHARES[k] * sin(x * PITCHES[k] * 2 + noise(row, k) * 40 + t * (0.12f + 0.1f * k) * drift)
        }
        // The first ones have less room above them.
        val room = min(1f, (FIRST + row * APART - TOP - 22) / 60)
        return max(0f, h * 0.7f + 0.45f) * near * 28 * room + sin(x * 0.9f + row * 3) * 0.25f
    }

    private fun trace(left: Float, right: Float, step: Float, floor: Float, y: (Float) -> Float): Pulse {
        val line = Path()
        var x = left
        while (x <= right) {
            if (x == left) line.moveTo(scale.x(x), scale.y(y(x))) else line.lineTo(scale.x(x), scale.y(y(x)))
            x += step
        }
        val below = Path().apply {
            addPath(line)
            lineTo(scale.x(x - step), scale.y(floor))
            lineTo(scale.x(left), scale.y(floor))
            close()
        }
        return Pulse(line, below)
    }

    override fun HullPen.draw(now: SceneMoment) {
        box(0f, TOP, W, BOTTOM, paint.field)
        if (now.isPad) return crosshair(now, paint.live)
        // They move slowly enough for a few of them to be worked out per frame.
        turn++
        // Never so far that the peaks go dark.
        val middle = W / 2 + HullTilt.x * 105
        fun lit(near: Color) = Brush.linearGradient(
            listOf(FAR, near, FAR),
            start = Offset(scale.x(middle - 190), scale.y(TOP)), end = Offset(scale.x(middle + 190), scale.y(TOP + 60)),
        )
        val (faint, light, bright) = listOf(lit(FAINT), lit(NEAR), lit(HERO))
        for (row in 0 until ROWS) {
            val base = FIRST + row * APART
            val pulse = pulses[row]?.takeIf { row % SHARE_OUT != turn % SHARE_OUT }
                ?: trace(-4f, W + 4, 3f, base + 14) { x -> base - height(row, x, now.calm) }.also { pulses[row] = it }
            // Nearer ones are heavier, and each has a little body under its line.
            val near = row / (ROWS - 1f)
            fill(pulse.below, Brush.verticalGradient(listOf(BODY, paint.field), startY = scale.y(base - 34), endY = scale.y(base + 2)))
            if (row in HEROES) stroke(pulse.line, bright, 1.7f)
            else stroke(pulse.line, if (row < ROWS / 3) faint else light, 0.6f + 0.7f * near)
        }
        sheet(shade)
        val typing = trace(LEFT, RIGHT, 2f, RULE + 8) { x ->
            val near = exp(-((x - W / 2) / (40 + 90 * now.energy)).let { it * it })
            val beat = abs(sin(x * 0.21f + now.calm * 2) * sin(x * 0.083f - now.calm) + 0.4f * sin(x * 0.47f + now.calm * 3))
            RULE + 3 - beat * near * (2.5f + 13 * now.energy)
        }
        fill(typing.below, paint.field)
        stroke(typing.line, TYPING, 1.5f)
        crosshair(now, paint.live)
    }

    private companion object {
        const val ROWS = 18
        const val FIRST = 77f
        const val APART = 11.4f
        /** Each pulse gets its new shape once in so many frames. */
        const val SHARE_OUT = 5
        const val LEFT = 70f
        const val RIGHT = 402f
        val PITCHES = floatArrayOf(0.021f, 0.047f, 0.083f, 0.139f, 0.23f)
        val SHARES = floatArrayOf(0.55f, 0.5f, 0.42f, 0.24f, 0.1f)
        val FAR = Color(0xFF202022)
        val FAINT = Color(0xFF58585C)
        val NEAR = Color(0xFF8E8E93)

        /** Three lines lead, the others follow. They run between the rows, not through letters or signs. */
        val HEROES = setOf(4, 11, 17)
        val HERO = Color(0xFFEDEDF2)
        val BODY = Color(0xFF141416)
        val TYPING = Color(0xFFE0251B)
    }
}

/**
 * A huge character that a machine can no longer show: cut into slabs, some of which have slipped far aside.
 * It lies still. Now and then one slab slips to another place, they follow the phone a little, and a key that
 * is pressed jolts the picture beside it. The pressed letter itself loses its shape and finds it again.
 */
internal class MatrixScene(scale: HullScale) : HullScene(scale) {
    /** The characters that stand in for a letter, side by side in one picture, a row for each shade. */
    private inner class Glyphs(val characters: String, size: Float, shades: List<Color>) {
        // Room for the glow.
        private val width = (size * 1.7f * scale.u).toInt().coerceAtLeast(4)
        private val height = (size * 1.7f * scale.u).toInt().coerceAtLeast(4)
        private val atlas = Bitmap.createBitmap(width * characters.length, height * shades.size, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = android.graphics.Canvas(bitmap)
            // Set very small and without smoothing, then built up from squares, as the board's own letters are.
            val grid = (size / DOT).toInt()
            val small = Bitmap.createBitmap(grid * 2, grid * 2, Bitmap.Config.ARGB_8888)
            val type = Paint().apply {
                typeface = Typeface.DEFAULT_BOLD
                textSize = grid.toFloat()
                textAlign = Paint.Align.CENTER
                isAntiAlias = false
            }
            val ink = Paint(Paint.ANTI_ALIAS_FLAG)
            val dot = DOT * scale.u
            characters.forEachIndexed { c, character ->
                small.eraseColor(0)
                android.graphics.Canvas(small).drawText(character.toString(), grid.toFloat(), grid * 1.36f, type)
                val shape = android.graphics.Path()
                for (y in 0 until grid * 2) for (x in 0 until grid * 2) {
                    if (small.getPixel(x, y) ushr 24 > 127) shape.addRect(x * dot, y * dot, (x + 1.04f) * dot, (y + 1.04f) * dot, android.graphics.Path.Direction.CW)
                }
                shades.forEachIndexed { s, shade ->
                    ink.color = shade.toArgb()
                    ink.setShadowLayer(size * 0.28f * scale.u, 0f, 0f, GLOW.toArgb())
                    canvas.save()
                    canvas.clipRect(c * width, s * height, (c + 1) * width, (s + 1) * height)
                    canvas.translate((c + 0.5f) * width - grid * dot, (s + 0.5f) * height - grid * dot)
                    canvas.drawPath(shape, ink)
                    canvas.restore()
                }
            }
            small.recycle()
        }
        private val source = Rect()
        private val target = RectF()
        private val glass = Paint(Paint.FILTER_BITMAP_FLAG)

        /** One of them by [pick], a number between 0 and 1, its halves pulled apart by [tear] units. */
        fun HullPen.draw(pick: Float, shade: Int, x: Float, y: Float, alpha: Float, size: Float, tear: Float) {
            val index = (pick * characters.length).toInt().coerceIn(0, characters.length - 1)
            glass.alpha = (255 * alpha).toInt()
            var from = 0
            for ((i, share) in TEARS.withIndex()) {
                val to = (height * share).toInt()
                val left = scale.x(x + if (i % 2 == 0) -tear else tear) - width * size / 2f
                val top = scale.y(y) - height * size / 2f
                source.set(index * width, shade * height + from, (index + 1) * width, shade * height + to)
                target.set(left, top + from * size, left + width * size, top + to * size)
                canvas.nativeCanvas.drawBitmap(atlas, source, target, glass)
                from = to
            }
        }
    }

    private val ciphers = Glyphs(CIPHERS, 31f, listOf(CIPHER, FLASH, NEARLY))

    private val dusk: ImageBitmap by lazy(LazyThreadSafetyMode.NONE) { shade(letter = 0.8f, hint = 0.96f, reach = 10f) }
    private val padDusk: ImageBitmap by lazy(LazyThreadSafetyMode.NONE) { shade(0.95f, 0.96f, 13f, PAD_DIGITS, PAD_SIGNS) }

    /** Dark with soft edges, to put a letter out. */
    private val mist: Bitmap = Bitmap.createBitmap(MIST_W, MIST_H, Bitmap.Config.ALPHA_8).also {
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { maskFilter = BlurMaskFilter(5f, BlurMaskFilter.Blur.NORMAL) }
        android.graphics.Canvas(it).drawRoundRect(10f, 10f, MIST_W - 10f, MIST_H - 10f, 14f, 14f, ink)
    }
    private val soft = Paint(Paint.FILTER_BITMAP_FLAG)

    private val pose = Bitmap.createBitmap(SHOWN, DOWN, Bitmap.Config.ARGB_8888)
    private val shown = IntArray(SHOWN * DOWN)
    private var posed: List<Int>? = null
    private var isPosedPad = false
    private val source = Rect()
    private val target = RectF()

    /** Not smoothed: its pixels are meant to be seen. */
    private val hard = Paint().apply { isFilterBitmap = false }

    override fun HullPen.draw(now: SceneMoment) {
        box(0f, TOP, W, BOTTOM, paint.field)
        hard.alpha = if (now.isPad) 180 else 255
        val slips = List(SLABS) { slip(it, now) }
        if (slips != posed || now.isPad != isPosedPad) pose(slips, now.isPad)
        source.set(0, 0, SHOWN, DOWN)
        target.set(0f, scale.y(TOP), scale.x(SHOWN * CELL), scale.y(TOP + DOWN * CELL))
        canvas.nativeCanvas.drawBitmap(pose, source, target, hard)
        now.taps.lastOrNull()?.let { jolt(it, now) }
        box(0f, CLEAR, W, BOTTOM, paint.field)
        picture(if (now.isPad) padDusk else dusk)
    }

    /** Puts the picture together with its slabs where they are now: only when one of them moves. */
    private fun pose(slips: List<Int>, isPad: Boolean) {
        val near = if (isPad) NEAR_PAD else NEAR_LETTERS
        for (i in 0 until SLABS) for (y in CUTS[i] until CUTS[i + 1]) for (x in 0 until SHOWN) {
            fun level(x: Int) = LEVELS[y * ACROSS + MARGIN + slips[i] + x]
            fun isFlat(x: Int) = x in 0 until SHOWN && level(x) == FLAT && !near[y * SHOWN + x]
            var level = level(x)
            if (level == FLAT) {
                // What is left of a level line has to be long: short pieces in a row would be dashes.
                var (from, to) = x to x
                while (isFlat(from - 1)) from--
                while (isFlat(to + 1)) to++
                level = if (i != 1 && isFlat(x) && to - from >= LEAST) EDGE else if (y % 2 == 0) 3 else SOFT
            }
            shown[y * SHOWN + x] = GREENS[when {
                // Beside a letter or a sign a line would be one more stroke of it.
                level == EDGE && near[y * SHOWN + x] -> if (y % 2 == 0) 3 else SOFT
                // The lines of the tube are plain only in the slabs that have slipped far.
                level == 2 && i !in FAR -> SOFT
                else -> level
            }]
        }
        pose.setPixels(shown, 0, SHOWN, 0, 0, SHOWN, DOWN)
        posed = slips
        isPosedPad = isPad
    }

    /** The part of the picture from row [top] to [bottom], between [left] and [right] units, [slip] pixels aside. */
    private fun HullPen.strip(picture: Bitmap, top: Int, bottom: Int, left: Float, right: Float, slip: Int) {
        val (first, last) = (left / CELL).toInt() to (right / CELL).toInt()
        source.set(MARGIN + slip + first, top, MARGIN + slip + last, bottom)
        target.set(scale.x(first * CELL), scale.y(TOP + top * CELL), scale.x(last * CELL), scale.y(TOP + bottom * CELL))
        canvas.nativeCanvas.drawBitmap(picture, source, target, hard)
    }

    /** How many pixels slab [i] stands aside. It never slides: it is in one place, and then in another. */
    private fun slip(i: Int, now: SceneMoment): Int {
        // The long bar behind the top row is torn along its middle.
        if (i == 2) return (slip(1, now) + 5).coerceAtMost(MARGIN)
        val turn = floor(now.calm / SLIP_S).toInt()
        val hit = (turn downTo turn - 24).firstOrNull { (noise(it, 5) * SLABS).toInt() == i } ?: 0
        val since = (now.calm - turn * SLIP_S) * 1000
        // On its way to the new place it stands in two wrong ones first.
        val step = if (hit == turn) min(2, (since / SLIP_STEP_MS).toInt()) else 2
        val pick = noise(i * 7 + step, 300 + hit)
        val far = if (i in FAR) 11 + (pick * 7).toInt() else (pick * 3).toInt()
        // Neighbours that have slipped far have done so in opposite directions.
        val side = if (i in FAR && (FAR.indexOf(i) + hit) % 2 == 0) -1 else 1
        return (far * side + HullTilt.x * (if (i % 2 == 0) TILT_CELLS else -TILT_CELLS)).roundToInt().coerceIn(-MARGIN, MARGIN)
    }

    /** The picture around a pressed key lights up in two halves that have jumped apart, and closes again. */
    private fun HullPen.jolt(tap: SceneTap, now: SceneMoment) {
        val step = (tap.ageMs / JOLT_STEP_MS).toInt()
        val apart = JOLT.getOrNull(step) ?: return
        val rows = listOf(tap.key.top, tap.y, tap.key.bottom).map { ((it - TOP) / CELL).roundToInt().coerceIn(0, DOWN) }
        for (half in 0..1) for (i in 0 until SLABS) {
            val (top, bottom) = max(rows[half], CUTS[i]) to min(rows[half + 1], CUTS[i + 1])
            if (top >= bottom) continue
            val slip = (slip(i, now) + if (half == 0) apart else -apart).coerceIn(-MARGIN, MARGIN)
            // Its ends are ragged and go out in two steps: a straight one would look like the edge of a window.
            for (row in top until bottom step JOLT_ROWS) for (isNear in listOf(false, true)) {
                val reach = (if (isNear) JOLT_NEAR else JOLT_FAR) + JOLT_RAGGED * noise(row, if (isNear) 7 else 8)
                hard.alpha = if (isNear) 255 else 110
                strip(
                    if (step < 2) LIT else WRECK, row, min(bottom, row + JOLT_ROWS),
                    (tap.x - reach).coerceAtLeast(0f), (tap.x + reach).coerceAtMost(W), slip,
                )
            }
        }
    }

    override fun HullPen.drawOver(now: SceneMoment, letters: List<HullCap>) {
        letters.forEach { cap ->
            if (cap.key.isPressed || HullHold.tab != null) return@forEach
            val id = cap.row * 10 + cap.index
            val tap = now.taps.lastOrNull { it.cap === cap }
            val x = cap.spot.visible.centerX
            val bottom = now.onScene(cap.spot.touch).bottom
            val age = tap?.ageMs ?: now.stir?.ageMs ?: return@forEach
            // A pressed letter is back at once: fading, it would look switched off.
            val strength = if (tap != null) 1f else now.stir?.strength(id) ?: 0f
            if (strength > 0f) cipher(id, age, strength, tap != null, x, bottom - 33, 1f)
        }
        if (now.isPad) for (tap in now.taps) cipher(tap.x.toInt(), tap.ageMs, 1f, true, tap.x, tap.y, 1.4f)
    }

    private fun HullPen.cipher(id: Int, age: Float, strength: Float, isTapped: Boolean, x: Float, y: Float, size: Float) {
        val (across, down) = MIST_W * size / 2 to MIST_H * size / 2
        target.set(scale.x(x - across), scale.y(y - down), scale.x(x + across), scale.y(y + down))
        canvas.nativeCanvas.drawBitmap(mist, null, target, soft.apply { alpha = (255 * strength).toInt() })
        val step = (age / if (isTapped) TAP_STEP_MS else CIPHER_MS).toInt()
        // A pressed one flashes and is torn at first.
        val shade = if (!isTapped) 0 else if (step == 0) 1 else 2
        val tear = if (isTapped && step == 0) DOT / 2 else 0f
        with(ciphers) { draw(noise(id, step + 1), shade, x, y, strength, size, tear) }
    }

    companion object {
        /** How long a pressed letter looks for its shape. */
        const val DECRYPT_MS = 625f

        /** Of few strokes, which stay apart at this size, and nothing that looks like a sign on the keys. */
        private const val CIPHERS = "アカケサスタナマムヤ"
        /** How long a letter keeps one wrong shape: when the board opens, and when its key is pressed. */
        private const val CIPHER_MS = 210f
        private const val TAP_STEP_MS = 125f

        private const val SLIP_S = 5f
        private const val SLIP_STEP_MS = 110f
        private const val TILT_CELLS = 3

        /** How far apart the picture around a pressed key stands, and how far to either side of it. */
        private val JOLT = intArrayOf(6, 3, 1)
        private const val JOLT_STEP_MS = 120f
        private const val JOLT_NEAR = 38f
        private const val JOLT_FAR = 56f
        private const val JOLT_RAGGED = 14f
        private const val JOLT_ROWS = 3
        private const val MIST_W = 58
        private const val MIST_H = 66

        private val CIPHER = Color(0xFF1FBF4E)
        private val NEARLY = Color(0xFFD8FFE2)
        private val FLASH = Color(0xFFFFFFFF)
        private val GLOW = Color(0xCC39FF6A)

        /** The side of one of their squares. */
        private const val DOT = 2.4f

        /** Where a torn character is cut, from its top. */
        private val TEARS = floatArrayOf(0.5f, 1f)

        /** One pixel of the picture in design units, the picture's size in them, and how far a slab can go. */
        private const val CELL = 2.5f
        private const val MARGIN = 26
        private const val ACROSS = (W / CELL).toInt() + 2 * MARGIN
        private const val SHOWN = (W / CELL).toInt()
        private const val DOWN = ((BOTTOM - TOP) / CELL).toInt()
        private const val SEED = 31

        /** The rows at which it is cut, most of them between the rows of keys, and the slabs that slip far. */
        private val CUTS = listOf(50f, 79f, 102.5f, 125f, 152f, 200f, 227f, 272f, 300f, 390f).map { rowAt(it) }
        private const val SLABS = 9
        private val EDGES = listOf(70f, 77.5f, 120f, 122.5f, 200f, 270f, 277.5f).map { rowAt(it) }.toSet()
        private val FAR = listOf(1, 5, 7)

        /** From here down stand small signs and the space bar, which nothing may blur. */
        private const val CLEAR = 285f

        private val PAD_DIGITS = listOf(222f, 295f, 365f).flatMap { x -> listOf(87f, 160f, 233f).map { x to it } } + (295f to 306f)
        private val PAD_SIGNS = listOf(32f, 72f, 118f, 165f, 435f).flatMap { x -> listOf(87f, 160f, 233f).map { x to it } } + (365f to 312f)

        /** The black first; then the outline, and the darker rows of a slab at rest. */
        private const val EDGE = 6
        private const val SOFT = 7
        private const val FLAT = 8

        /** The shortest level line, in pixels. */
        private const val LEAST = 12
        private val GREENS = listOf(0xFF000000, 0xFF031C0B, 0xFF063014, 0xFF0A4A22, 0xFF1C8A45, 0xFF3BFF6E, 0xFF1C8A45, 0xFF083F1C, 0xFF1C8A45).map { it.toInt() }.toIntArray()
        private val LIT_GREENS = listOf(0xFF000000, 0xFF0A4A22, 0xFF10602C, 0xFF178A42, 0xFF2FBF62, 0xFFB8FFCB, 0xFF2FBF62, 0xFF10602C, 0xFF178A42).map { it.toInt() }.toIntArray()
        private val BAYER = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)

        /** The pixels in which an outline would touch a letter or a sign. */
        private val NEAR_LETTERS by lazy { near(LETTERS.map { it.first to it.second + 3 }, 15f, 24f, HINTS, 12f) }
        private val NEAR_PAD by lazy { near(PAD_DIGITS, 21f, 32f, PAD_SIGNS, 17f) }
        private fun near(large: List<Pair<Float, Float>>, across: Float, down: Float, small: List<Pair<Float, Float>>, reach: Float) =
            BooleanArray(SHOWN * DOWN) { at ->
                val (x, y) = (at % SHOWN + 0.5f) * CELL to TOP + (at / SHOWN + 0.5f) * CELL
                // Delete has an outline of its own.
                x > 398 && y in 204f..276f || large.any { abs(it.first - x) < across && abs(it.second - y) < down } ||
                    small.any { abs(it.first - x) < reach && abs(it.second - y) < reach }
            }

        private fun rowAt(y: Float) = ((y - TOP) / CELL).toInt()
        private fun columnAt(x: Float) = (x / CELL).toInt() + MARGIN

        /** Small, and the same at every size of the board. The second is the first in brighter greens. */
        private val LEVELS: IntArray by lazy { wreckage() }
        private val WRECK: Bitmap by lazy { bitmap(GREENS) }
        private val LIT: Bitmap by lazy { bitmap(LIT_GREENS) }
        private fun bitmap(greens: IntArray) =
            Bitmap.createBitmap(IntArray(LEVELS.size) { greens[LEVELS[it]] }, ACROSS, DOWN, Bitmap.Config.ARGB_8888)

        /** The character カ, drawn by hand: its strokes are wider than those of any typeface. Each is a list of x and y. */
        private val STROKES = listOf(
            floatArrayOf(118f, 78f, 442f, 78f, 442f, 124f, 118f, 124f),
            floatArrayOf(388f, 118f, 442f, 118f, 428f, 250f, 412f, 280f, 338f, 280f, 338f, 240f, 372f, 240f),
            floatArrayOf(222f, 30f, 278f, 30f, 270f, 140f, 238f, 225f, 168f, 300f, 98f, 300f, 176f, 218f, 212f, 140f),
        )

        /** The picture before it is cut up: for every pixel, which of the greens it has. */
        private fun wreckage(): IntArray {
            fun pick(i: Int, salt: Int) = noise(i, SEED + salt)
            val mask = Bitmap.createBitmap(ACROSS, DOWN, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(mask)
            val ink = Paint().apply { color = android.graphics.Color.BLACK }
            for (stroke in STROKES) {
                val outline = android.graphics.Path()
                for (i in stroke.indices step 2) {
                    val (x, y) = stroke[i] / CELL + MARGIN to (stroke[i + 1] - TOP) / CELL
                    if (i == 0) outline.moveTo(x, y) else outline.lineTo(x, y)
                }
                canvas.drawPath(outline, ink)
            }
            val pixels = IntArray(ACROSS * DOWN)
            mask.getPixels(pixels, 0, ACROSS, 0, 0, ACROSS, DOWN)
            mask.recycle()
            fun isInk(x: Int, y: Int) = x in 0 until ACROSS && y in 0 until DOWN && pixels[y * ACROSS + x] != 0

            val light = FloatArray(ACROSS * DOWN)
            fun put(x: Int, y: Int, value: Float) {
                if (x in 0 until ACROSS && y in 0 until DOWN) light[y * ACROSS + x] = max(light[y * ACROSS + x], value)
            }
            // Here and there it runs out sideways.
            repeat(22) {
                val y = (pick(it, 10) * 110).toInt()
                val ends = (0 until ACROSS).filter { x -> isInk(x, y) && !isInk(x + 1, y) }
                val from = ends.getOrNull((pick(it, 13) * ends.size).toInt()) ?: return@repeat
                val length = (10 + pick(it, 12).pow(2) * 46).toInt()
                for (dy in 0..(pick(it, 11) * 3).toInt()) for (x in 0 until length) put(from + x, y + dy, 0.72f * (1 - x / length.toFloat()).pow(0.6f))
            }
            val levels = IntArray(ACROSS * DOWN) { at ->
                val (x, y) = at % ACROSS to at / ACROSS
                // Its outline is lit, but no line lies between two letters or signs, where it would be one more sign.
                val isBetweenRows = y in EDGES
                if (isInk(x, y) && (!isInk(x - 1, y) || !isInk(x + 1, y))) return@IntArray EDGE
                if (isInk(x, y) && isBetweenRows && (!isInk(x, y - 1) || !isInk(x, y + 1))) return@IntArray FLAT
                // Every other row a shade darker, as on a tube.
                if (isInk(x, y)) return@IntArray 3 - y % 2
                val level = (light[at] * 5 + (BAYER[y % 4 * 4 + x % 4] / 16f - 0.5f) * 0.9f).roundToInt().coerceIn(0, 3)
                if (level > 1) level - y % 2 else level
            }
            // Two smears, the only bright things, where no letter stands.
            fun smear(from: Float, to: Float, top: Float, rows: Int) {
                val (left, right) = columnAt(from) to columnAt(to)
                for (row in 0 until rows) {
                    val start = left + (noise(row, SEED + 90) * 18).toInt()
                    for (x in start until right) {
                        val at = (x - start) / (right - start).toFloat()
                        val isGone = at >= 0.5f && BAYER[row % 4 * 4 + x % 4] / 16f > 1.55f - at
                        val level = (if (at < 0.55f - 0.12f * row) 5 else if (at < 0.8f) 4 else 3) - if (isGone) 2 else 0
                        levels[(rowAt(top) + row) * ACROSS + x] = level
                    }
                }
            }
            smear(from = 250f, to = 470f, top = 122.5f, rows = 3)
            smear(from = 62f, to = 150f, top = 200f, rows = 2)
            // Wrong pixels, twice as large, over the space bar.
            repeat(62) {
                val (left, top) = columnAt(175f) + (pick(it, 22) * 31).toInt() * 2 to rowAt(270f) + (pick(it, 23) * 4).toInt() * 2
                val level = MOSAIC[(pick(it, 24) * MOSAIC.size).toInt()]
                for (y in top..top + 1) for (x in left..left + 1) levels[y * ACROSS + x] = level
            }
            return levels
        }

        private val MOSAIC = intArrayOf(0, 3, 4, 2, 3, 5)
    }
}
