package dev.patrickgold.florisboard.ime.text.keyboard.hull

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullScene.Companion.noise
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

private const val W = HullGeometry.WIDTH
private const val TOP = HullGeometry.KEYS_TOP
private const val BOTTOM = HullGeometry.BOTTOM

/** The thin line between the letters and the space row, where a scene may say something. */
private const val RULE = 278f

/**
 * A still picture whose light moves, very slowly: three renders of one place, faded into each other. The
 * pictures are darkest where the letters stand, so nothing needs to be drawn round the type.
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
        if (pictures.isNotEmpty()) {
            val at = (1 - sin(now.t / SWAY_S * 2 * PI.toFloat() + PI.toFloat() / 2)) / 2 * (pictures.size - 1)
            val first = min(at.toInt(), pictures.size - 2)
            picture(pictures[first])
            val share = at - first
            if (share > 0.01f) picture(pictures[first + 1], share)
        }
        if (now.isPad) box(0f, TOP, W, BOTTOM, paint.field.copy(alpha = veil))
        crosshair(now, cross, isBlade)
    }

    private companion object {
        /** There and back again. */
        const val SWAY_S = 36f
    }
}

/** A ruler over the space bar. The tapped key's column lights up on it. */
internal class OpsScene(scale: HullScale) : HullScene(scale) {
    override fun HullPen.draw(now: SceneMoment) {
        box(0f, TOP, W, BOTTOM, paint.field)
        for (i in 0..RULED) {
            if (now.isPad) break
            val x = HullGeometry.PITCH * 1.5f + i * HullGeometry.PITCH / 5
            box(x - 0.5f, if (i % 5 == 0) RULE - 5 else RULE - 2, x + 0.5f, RULE + 1, TICK)
        }
        now.taps.lastOrNull()?.takeIf { !now.isPad }?.let { box(it.x - 9, RULE - 1.5f, it.x + 9, RULE + 1, paint.num) }
        crosshair(now, paint.num)
    }

    private companion object {
        const val RULED = 35
        val TICK = Color(0xFF46536F)
    }
}

/** Shift lights: one thin row over the space bar that fills with the speed of the typing. */
internal class RedlineScene(scale: HullScale) : HullScene(scale) {
    override fun HullPen.draw(now: SceneMoment) {
        box(0f, TOP, W, BOTTOM, paint.field)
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
 * A few strands of code, running down between the letters. The letters themselves are the show: they
 * decrypt into place when the board opens, when it has been quiet for a while, and for an instant after
 * they were typed ([drawOver]).
 */
internal class MatrixScene(scale: HullScale) : HullScene(scale) {
    private val strands = Glyphs(KANA, 11f, SHADES, isMirrored = true)
    private val ciphers = Glyphs(CIPHERS, 27f, listOf(CIPHER), isMirrored = false)

    /** Characters in a few shades, side by side in one picture. */
    private inner class Glyphs(val characters: String, size: Float, shades: List<Color>, isMirrored: Boolean) {
        private val width = (size * 1.1f * scale.u).toInt().coerceAtLeast(4)
        private val height = (size * 1.2f * scale.u).toInt().coerceAtLeast(4)
        private val atlas = Bitmap.createBitmap(width * characters.length, height * shades.size, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = android.graphics.Canvas(bitmap)
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.DEFAULT_BOLD
                textSize = size * scale.u
                textAlign = Paint.Align.CENTER
            }
            shades.forEachIndexed { s, shade ->
                ink.color = shade.toArgb()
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
        if (!now.isPad) for (column in COLUMNS) strand(column, now.t)
        crosshair(now, paint.live)
    }

    private fun HullPen.strand(column: Int, t: Float) {
        val x = column * HullGeometry.PITCH
        val length = 7 + (noise(column, 20) * 5).toInt()
        val span = ROWS + length + 4
        val head = floor(t * (2 + noise(column, 40) * 2) + noise(column, 60) * span).toInt() % span
        for (k in 0 until length) {
            val row = head - k
            val y = 74 + row * ROW
            if (row !in 0 until ROWS || isNearHint(x, y)) continue
            // Some characters change while they are lit.
            val pick = noise(column * 31 + row, if (noise(column, row) > 0.8f) floor(t * 4).toInt() else 3)
            val shade = if (isNearLetter(x, y)) BEHIND else min(3, ((1 - k / length.toFloat()) * 4).toInt())
            with(strands) { draw(pick, shade, x, y) }
        }
    }

    override fun HullPen.drawOver(now: SceneMoment, letters: List<HullCap>) {
        if (now.taps.isEmpty() && now.stir == null) return
        for (cap in letters) {
            if (cap.key.isPressed || cap === HullHold.tab?.cap) continue
            val seed = cap.row * 10 + cap.index
            val typed = now.taps.lastOrNull { it.key === cap.spot.touch && it.ageMs < AFTER_TAP_MS }?.ageMs
            val stirred = now.stir?.takeIf { it.reaches(seed) }?.ageMs
            val age = typed ?: stirred ?: continue
            val x = cap.spot.visible.centerX
            val bottom = cap.spot.touch.bottom
            box(x - 18, bottom - 56, x + 18, bottom - 9, paint.field)
            with(ciphers) { draw(noise(seed, (age / CIPHER_MS).toInt() + 1), 0, x, bottom - 33) }
        }
    }

    private companion object {
        /** Midway between the letters of the outer rows, clear of the frame. */
        val COLUMNS = listOf(2, 3, 6, 7, 8)
        const val ROWS = 16
        const val ROW = 12.5f
        const val KANA = "ｱｲｳｴｵｶｷｸｹｺｻｼｽｾｿﾀﾂﾃﾅﾇﾈﾊﾋﾎﾏﾐﾑﾒﾓﾔﾕﾗﾘﾜ"
        /** Dense ones only: nothing that looks like a sign on the keys. */
        const val CIPHERS = "ｱｵｶｷｹｻｽﾀﾅﾈﾎﾏﾑﾓﾔ"
        const val CIPHER_MS = 55f
        const val AFTER_TAP_MS = 240f
        const val BEHIND = 4
        val SHADES = listOf(0xFF0A3516, 0xFF0E4A20, 0xFF13652C, 0xFF1C9A40, 0xFF07290F).map { Color(it) }
        val CIPHER = Color(0xFF1FBF4E)
        fun isNearLetter(x: Float, y: Float) = isNearLetter(x, y, 17f)
        fun isNearHint(x: Float, y: Float) = isNearHint(x, y, 17f)
    }
}
