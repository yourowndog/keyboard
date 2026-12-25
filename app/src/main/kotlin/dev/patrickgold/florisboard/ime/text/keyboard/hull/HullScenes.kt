package dev.patrickgold.florisboard.ime.text.keyboard.hull

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullScene.Companion.noise
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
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
 * A still picture whose light moves with the phone. The pictures are darkest where the letters stand, so
 * nothing needs to be drawn round the type.
 */
internal class PictureScene(
    scale: HullScale,
    private val pictures: List<ImageBitmap>,
    /** How much of the field's colour lies over the picture behind the number pad, whose digits are elsewhere. */
    private val veil: Float,
    private val cross: Color,
    private val isBlade: Boolean = false,
) : HullScene(scale) {
    override fun HullPen.draw(now: SceneMoment) {
        box(0f, TOP, W, BOTTOM, paint.field)
        lit(pictures, now)
        if (now.isPad) box(0f, TOP, W, BOTTOM, paint.field.copy(alpha = veil))
        crosshair(now, cross, isBlade)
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

/** Black carbon, and shift lights: one thin row over the space bar that fills with the speed of the typing. */
internal class RedlineScene(scale: HullScale, private val pictures: List<ImageBitmap>) : HullScene(scale) {
    override fun HullPen.draw(now: SceneMoment) {
        box(0f, TOP, W, BOTTOM, paint.field)
        lit(pictures, now)
        val pitch = (RIGHT - LEFT) / LIGHTS
        val lit = (now.energy * LIGHTS).toInt()
        for (i in 0 until LIGHTS) {
            if (now.isPad) break
            val x = LEFT + i * pitch
            val isRed = i >= RED
            val color = if (i < lit) if (isRed) paint.live else ON else if (isRed) RED_OFF else OFF
            box(x, RULE - 3, x + pitch - 2.4f, RULE, color)
        }
        crosshair(now, paint.live)
    }

    private companion object {
        const val LEFT = 78f
        const val RIGHT = 402f
        const val LIGHTS = 38
        /** The first of the red ones. */
        const val RED = 30
        val ON = Color(0xFFD9D9D9)
        val OFF = Color(0xFF262626)
        val RED_OFF = Color(0xFF4A1310)
    }
}

/**
 * Code that rains, and the letters are part of it: a drop that falls past a letter sets it looking for its
 * shape for an instant. They also decrypt when the board opens, after a glitch, and when they were typed
 * ([drawOver]). While somebody types, the rain leaves the letters alone.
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

        /** One of them by [pick], a number between 0 and 1. */
        fun HullPen.draw(pick: Float, shade: Int, x: Float, y: Float) {
            val index = (pick * characters.length).toInt().coerceIn(0, characters.length - 1)
            source.set(index * width, shade * height, (index + 1) * width, (shade + 1) * height)
            val (left, top) = scale.x(x) - width / 2f to scale.y(y) - height / 2f
            target.set(left, top, left + width, top + height)
            canvas.nativeCanvas.drawBitmap(atlas, source, target, null)
        }
    }

    override fun HullPen.draw(now: SceneMoment) {
        box(0f, TOP, W, BOTTOM, paint.field)
        if (!now.isPad) for (column in 1..COLUMNS) strand(column, now.t)
        crosshair(now, paint.live)
    }

    /** Where the drop in [column] is, and how fast it falls, or null while there is none. */
    private fun drop(column: Int, t: Float): Pair<Float, Float>? {
        val period = 5f + 4f * noise(column, 40)
        val at = t / period + noise(column, 60)
        val round = floor(at)
        if (noise(column, 100 + round.toInt() % 977) > RAINING) return null
        val speed = 65f + 50f * noise(column, 20)
        return TOP - 10 + (at - round) * period * speed to speed
    }

    /**
     * The rows in which each column shows its characters: not where one would touch a letter or a sign, and
     * only three or more together, because a single one looks like an accent.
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
        val (head, _) = drop(column, t) ?: return
        val x = column * STEP
        val length = 8 + (noise(column, 21) * 5).toInt()
        val first = floor(head / ROW).toInt()
        for (k in 0 until length) {
            val row = first - k
            val y = row * ROW
            if (row !in open[column]) continue
            // Some characters change while they are lit.
            val pick = noise(column * 31 + row, if (noise(column, row) > 0.7f) floor(t * 5).toInt() else 3)
            val shade = if (k == 0) 0 else 1 + min(SHADES.size - 2, k * (SHADES.size - 1) / length)
            with(strands) { draw(pick, shade, x, y) }
        }
    }

    override fun HullPen.drawOver(now: SceneMoment, letters: List<HullCap>) {
        val isQuiet = now.energy < 0.2f && now.taps.isEmpty()
        for (cap in letters) {
            if (cap.key.isPressed || HullHold.tab != null) continue
            val seed = cap.row * 10 + cap.index
            val x = cap.spot.visible.centerX
            val bottom = cap.spot.touch.bottom
            val typed = now.taps.lastOrNull { it.key === cap.spot.touch && it.ageMs < AFTER_TAP_MS }?.ageMs
            val stirred = now.stir?.takeIf { it.reaches(seed) }?.ageMs
            val rained = if (isQuiet) drop((x / STEP).roundToInt(), now.t)?.let { (y, speed) -> (y - (bottom - 45)) / speed * 1000 } else null
            val age = typed ?: stirred ?: rained?.takeIf { it in 0f..FLARE_MS } ?: continue
            box(x - 18, bottom - 56, x + 18, bottom - 9, paint.field)
            val isFlare = typed == null && stirred == null
            with(ciphers) { draw(noise(seed, (age / CIPHER_MS).toInt() + 1), if (isFlare) 1 else 0, x, bottom - 33) }
        }
    }

    private companion object {
        /** Half a key: every column runs through the letters of one or two rows and between those of the others. */
        const val STEP = HullGeometry.PITCH / 2
        const val COLUMNS = 19
        const val ROW = 12.5f
        const val LAST = 270f
        /** How many of the columns have a drop in them. */
        const val RAINING = 0.72f
        const val KANA = "ｱｲｳｴｵｶｷｸｹｺｻｼｽｾｿﾀﾂﾃﾅﾇﾈﾊﾋﾎﾏﾐﾑﾒﾓﾔﾕﾗﾘﾜ"
        /** Dense ones only: nothing that looks like a sign on the keys. */
        const val CIPHERS = "ｱｵｶｷｹｻｽﾀﾅﾈﾎﾏﾑﾓﾔ"
        const val CIPHER_MS = 55f
        const val AFTER_TAP_MS = 240f
        const val FLARE_MS = 230f
        val SHADES = listOf(0xFFC9FFD6, 0xFF39E06A, 0xFF25BD52, 0xFF1C9340, 0xFF14682D, 0xFF0C421C).map { Color(it) }
        val GLOW = Color(0xFF39FF6A)
        val CIPHER = Color(0xFF1FBF4E)
        val FLARE = Color(0xFFB9FFC9)
    }
}
