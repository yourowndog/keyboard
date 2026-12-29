package dev.patrickgold.florisboard.ime.text.keyboard.hull

import android.graphics.Bitmap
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
import kotlin.math.roundToInt
import kotlin.math.sin

private const val W = HullGeometry.WIDTH
private const val TOP = HullGeometry.KEYS_TOP
private const val BOTTOM = HullGeometry.BOTTOM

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
 * Code that rains slowly, and the letters are part of it: now and then one of them has to look for its shape
 * again. They also decrypt when the board opens and after a glitch ([drawOver]). It takes its
 * time, a letter comes back softly, and nothing happens to the letters while somebody types.
 */
internal class MatrixScene(scale: HullScale) : HullScene(scale) {
    private val strands = Glyphs(KANA, 12.5f, SHADES, isMirrored = true, glows = true)
    private val ciphers = Glyphs(CIPHERS, 27f, listOf(CIPHER, FLARE), isMirrored = false)

    /** Characters in a few shades, side by side in one picture. */
    private inner class Glyphs(val characters: String, size: Float, shades: List<Color>, isMirrored: Boolean, glows: Boolean = false) {
        // Room for the glow around the first shade.
        private val width = (size * (if (glows) 2.2f else 1.1f) * scale.u).toInt().coerceAtLeast(4)
        private val height = (size * (if (glows) 2.2f else 1.2f) * scale.u).toInt().coerceAtLeast(4)
        private val atlas = Bitmap.createBitmap(width * characters.length, height * shades.size, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = android.graphics.Canvas(bitmap)
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.DEFAULT_BOLD
                textSize = size * scale.u
                textAlign = Paint.Align.CENTER
            }
            shades.forEachIndexed { s, shade ->
                ink.color = shade.toArgb()
                if (glows && s == 0) ink.setShadowLayer(size * 0.45f * scale.u, 0f, 0f, GLOW.toArgb()) else ink.clearShadowLayer()
                characters.forEachIndexed { c, character ->
                    canvas.save()
                    canvas.translate((c + 0.5f) * width, (s + 0.5f) * height + ink.textSize * 0.36f)
                    if (isMirrored) canvas.scale(-1f, 1f)
                    canvas.drawText(character.toString(), 0f, 0f, ink)
                    canvas.restore()
                }
            }
        }
        private val source = Rect()
        private val target = RectF()
        private val glass = Paint(Paint.FILTER_BITMAP_FLAG)

        /** One of them by [pick], a number between 0 and 1. */
        fun HullPen.draw(pick: Float, shade: Int, x: Float, y: Float, alpha: Float = 1f) {
            val index = (pick * characters.length).toInt().coerceIn(0, characters.length - 1)
            source.set(index * width, shade * height, (index + 1) * width, (shade + 1) * height)
            val (left, top) = scale.x(x) - width / 2f to scale.y(y) - height / 2f
            target.set(left, top, left + width, top + height)
            canvas.nativeCanvas.drawBitmap(atlas, source, target, glass.apply { this.alpha = (255 * alpha).toInt() })
        }
    }

    override fun HullPen.draw(now: SceneMoment) {
        box(0f, TOP, W, BOTTOM, paint.field)
        if (!now.isPad) for (column in 1..COLUMNS) strand(column, now.calm)
        crosshair(now, paint.live)
    }

    /** Where the drop in [column] is, or null while there is none. */
    private fun drop(column: Int, t: Float): Float? {
        val period = 9f + 6f * noise(column, 40)
        val at = t / period + noise(column, 60)
        val round = floor(at)
        if (noise(column, 100 + round.toInt() % 977) > RAINING) return null
        val speed = 34f + 20f * noise(column, 20)
        return TOP - 10 + (at - round) * period * speed
    }

    /**
     * The rows in which each column shows its characters: not where one would touch a letter or a sign, and
     * only three or more together, because a single one looks like an accent. In the other rows it is all but gone.
     */
    private val open: List<Set<Int>> = List(COLUMNS + 1) { column ->
        val x = column * STEP
        val rows = (0..(LAST / ROW).toInt()).filter { row ->
            val y = row * ROW
            y > TOP + 4 && LETTERS.none { abs(it.first - x) < 20 && abs(it.second - y) < 28 } && !isNearHint(x, y, 15f)
        }.toSet()
        rows.filter { row -> (row - 2..row).any { first -> (first..first + 2).all { it in rows } } }.toSet()
    }

    private fun HullPen.strand(column: Int, t: Float) {
        val head = drop(column, t) ?: return
        val x = column * STEP
        val length = 10 + (noise(column, 21) * 5).toInt()
        val first = floor(head / ROW).toInt()
        for (k in 0 until length) {
            val row = first - k
            val y = row * ROW
            if (y <= TOP + 4 || y > LAST) continue
            // It goes on behind letters, but hardly to be seen, and not at all beside a sign.
            val alpha = if (row in open[column]) 1f else if (isNearHint(x, y, 15f)) 0f else BEHIND
            if (alpha == 0f) continue
            // Some characters change while they are lit.
            val pick = noise(column * 31 + row, if (noise(column, row) > 0.7f) floor(t * 1.2f).toInt() else 3)
            val shade = if (k == 0) 0 else 1 + min(SHADES.size - 2, k * (SHADES.size - 1) / length)
            with(strands) { draw(pick, shade, x, y, alpha) }
        }
    }

    override fun HullPen.drawOver(now: SceneMoment, letters: List<HullCap>) {
        // At rest one letter at a time loses its shape, and only now and then. It stays faintly legible.
        val isQuiet = now.energy < 0.2f && now.taps.isEmpty() && now.stir == null
        val turn = floor(now.calm / TURN_S).toInt()
        val since = (now.calm - turn * TURN_S) * 1000
        val lost = if (isQuiet && since < TOUCH_MS) (noise(turn, 7) * letters.size).toInt() else -1
        letters.forEachIndexed { i, cap ->
            if (cap.key.isPressed || HullHold.tab != null) return@forEachIndexed
            val seed = cap.row * 10 + cap.index
            val stirred = now.stir?.strength(seed) ?: 0f
            val strength = if (i == lost) (min(since, TOUCH_MS - since) / SceneStir.FADE_MS).coerceAtMost(1f) else stirred
            if (strength == 0f) return@forEachIndexed
            val x = cap.spot.visible.centerX
            val bottom = cap.spot.touch.bottom
            val age = if (i == lost) since else now.stir!!.ageMs
            box(x - 18, bottom - 56, x + 18, bottom - 9, paint.field.copy(alpha = strength * if (i == lost) GHOST else 1f))
            with(ciphers) { draw(noise(seed, (age / CIPHER_MS).toInt() + 1), if (i == lost) 1 else 0, x, bottom - 33, strength) }
        }
    }

    private companion object {
        /** Half a key: every column runs through the letters of one or two rows and between those of the others. */
        const val STEP = HullGeometry.PITCH / 2
        const val COLUMNS = 19
        const val ROW = 12.5f
        const val LAST = 270f
        const val BEHIND = 0.2f
        /** How many of the columns have a drop in them. */
        const val RAINING = 0.72f
        const val KANA = "ｱｲｳｴｵｶｷｸｹｺｻｼｽｾｿﾀﾂﾃﾅﾇﾈﾊﾋﾎﾏﾐﾑﾒﾓﾔﾕﾗﾘﾜ"
        /** Dense ones only: nothing that looks like a sign on the keys. */
        const val CIPHERS = "ｱｵｶｷｹｻｽﾀﾅﾈﾎﾏﾑﾓﾔ"
        /** How long a letter keeps one wrong shape. */
        const val CIPHER_MS = 210f
        /** At rest: how often a letter loses its shape, for how long, and how far it is hidden meanwhile. */
        const val TURN_S = 6f
        const val TOUCH_MS = 1_300f
        const val GHOST = 0.86f
        val SHADES = listOf(0xFFC9FFD6, 0xFF39E06A, 0xFF25BD52, 0xFF1C9340, 0xFF14682D, 0xFF0C421C).map { Color(it) }
        val GLOW = Color(0xFF39FF6A)
        val CIPHER = Color(0xFF1FBF4E)
        val FLARE = Color(0xFF3CFF6E)
    }
}
