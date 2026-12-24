package dev.patrickgold.florisboard.ime.text.keyboard.hull

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullScene.Companion.noise
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val W = HullGeometry.WIDTH
private const val TOP = HullGeometry.KEYS_TOP
private const val BOTTOM = HullGeometry.BOTTOM
private const val TURN = 2 * PI.toFloat()

/** Builds a path from design units, point by point: parsing text for every frame would be slow. */
private class Trace(private val scale: HullScale) {
    val path = Path()

    fun move(x: Float, y: Float) = apply { path.moveTo(scale.x(x), scale.y(y)) }
    fun line(x: Float, y: Float) = apply { path.lineTo(scale.x(x), scale.y(y)) }
    fun quad(x1: Float, y1: Float, x: Float, y: Float) = apply {
        path.quadraticTo(scale.x(x1), scale.y(y1), scale.x(x), scale.y(y))
    }

    fun cubic(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) = apply {
        path.cubicTo(scale.x(x1), scale.y(y1), scale.x(x2), scale.y(y2), scale.x(x), scale.y(y))
    }

    /** A smooth line through about all of [points], starting with a straight one to the first. */
    fun through(points: List<Offset>) = apply {
        line(points[0].x, points[0].y)
        for (i in 1 until points.size - 2) {
            val (a, b) = points[i] to points[i + 1]
            quad(a.x, a.y, (a.x + b.x) / 2, (a.y + b.y) / 2)
        }
        val turn = points[points.size - 2]
        quad(turn.x, turn.y, points.last().x, points.last().y)
    }

    fun close() = apply { path.close() }
}

/** Pieces of circles and ellipses, squeezed like everything else on the sheet. */
private fun HullScale.arc(cx: Float, cy: Float, rx: Float, ry: Float, from: Float, to: Float, isWedge: Boolean = false) = Path().apply {
    val box = androidx.compose.ui.geometry.Rect(x(cx - rx), y(cy - ry), x(cx + rx), y(cy + ry))
    if (isWedge) moveTo(x(cx), y(cy))
    if (abs(to - from) >= 360f) addOval(box) else arcTo(box, from, to - from, forceMoveTo = !isWedge)
    if (isWedge) close()
}

/** Sun, sea of lines and palms. Tapped keys leave a trail of windows, like one that hangs. */
internal class VaporScene(scale: HullScale) : HullScene(scale) {
    /** The rows between two bands of the sky, dithered as 256 colours would do it. */
    private val dither = (1..5).map { band ->
        val y = skyTop(band)
        Trace(scale).apply {
            for (row in 0..1) for (k in 0 until 60) {
                val x = k * 8f + row * 4f
                move(x, y - 3f - row * 3f).line(x + 4f, y - 3f - row * 3f).line(x + 4f, y - row * 3f).line(x, y - row * 3f).close()
            }
        }.path
    }
    private val sun = paths.svg("M${SUN_X - SUN_R} $SUN_Y" + "A$SUN_R $SUN_R 0 1 1 ${SUN_X + SUN_R} ${SUN_Y}A$SUN_R $SUN_R 0 0 1 " +
        "${SUN_X + SUN_FOOT} ${HORIZON}H${SUN_X - SUN_FOOT}A$SUN_R $SUN_R 0 0 1 ${SUN_X - SUN_R} ${SUN_Y}Z")
    private val rays = Trace(scale).apply {
        for (i in -19..13) move(SUN_X + i * 15f, HORIZON).line(SUN_X + i * 62f, 346f)
    }.path

    private fun skyTop(band: Int) = TOP + band * (HORIZON - TOP) / SKY.size

    override fun HullPen.draw(now: SceneMoment) {
        SKY.forEachIndexed { i, color -> box(0f, skyTop(i), W, skyTop(i + 1), color) }
        dither.forEachIndexed { i, path -> fill(path, SKY[i + 1]) }
        clipped(sun) {
            SUN.forEachIndexed { i, color ->
                val y = SUN_Y - SUN_R + i * 26f
                box(SUN_X - SUN_R, y, SUN_X + SUN_R, y + 26f, color)
            }
            // The slats roll down the sun and grow on their way.
            for (i in 0 until 7) {
                val p = (i + (now.t * 0.12f) % 1f) / 7
                val y = SUN_Y - 18 + p * p * 70 + p * 12
                box(SUN_X - SUN_R, y, SUN_X + SUN_R, y + 1.5f + p * 8, SKY[min(5, 3 + (p * 3).toInt())])
            }
        }
        box(0f, HORIZON, W, BOTTOM, GROUND)
        for (i in 0 until 9) {
            val z = (i + (now.t * 0.4f) % 1f) / 9
            val y = HORIZON + z.pow(2.4f) * 135
            box(0f, y, W, y + 0.7f + z * 1.3f, GRID)
        }
        stroke(rays, GRID, 1.1f)
        box(0f, HORIZON - 1, W, HORIZON + 1.5f, Color(0xFFFF71CE))
        palm(428f, 0.86f, -1f, now.t)
        palm(452f, 0.62f, 1f, now.t)
        for (tap in now.taps) if (tap.ageMs < 300) windows(tap)
    }

    private fun HullPen.palm(x: Float, size: Float, side: Float, t: Float) {
        val sway = sin(t * 0.9f + x) * 2
        fun px(v: Float) = x + v * size * side
        fun py(v: Float) = HORIZON + v * size
        val tree = Trace(scale)
        tree.move(px(-2.5f), py(0f)).cubic(px(-1f), py(-30f), px(4f), py(-52f), px(10f), py(-72f)).line(px(13f), py(-71f))
            .cubic(px(9f), py(-50f), px(4f), py(-28f), px(3.5f), py(0f)).close()
        fill(tree.path, GROUND)
        for ((endX, endY, bendX, bendY) in FRONDS) {
            val frond = Trace(scale).move(px(11f), py(-73f)).quad(px(bendX + sway), py(bendY), px(endX + sway), py(endY))
                .quad(px(bendX * 0.7f + sway), py(bendY + 13), px(11f), py(-70f)).close()
            fill(frond.path, GROUND)
        }
    }

    private fun HullPen.windows(tap: SceneTap) {
        for (k in 0 until min(3, (tap.ageMs / 50).toInt() + 1)) {
            val x = tap.x - 23 + (k - 1) * 9
            val y = tap.y - 20 + (k - 1) * 8
            box(x, y, x + 46, y + 40, Color.Black)
            box(x + 1, y + 1, x + 45, y + 39, GREY)
            box(x + 2.5f, y + 2.5f, x + 43.5f, y + 10, Color(0xFF000080))
            box(x + 37, y + 4, x + 42, y + 8.5f, GREY)
        }
    }

    private companion object {
        const val HORIZON = 214f
        const val SUN_X = 285f
        const val SUN_Y = 172f
        const val SUN_R = 104f
        /** Half the sun's width where the horizon cuts it. */
        val SUN_FOOT = sqrt(SUN_R * SUN_R - (HORIZON - SUN_Y) * (HORIZON - SUN_Y))
        val SKY = listOf(0xFF160A45, 0xFF1F0D55, 0xFF2A1066, 0xFF3A1377, 0xFF4F1784, 0xFF6A1C8C).map { Color(it) }
        val SUN = listOf(0xFFE8894F, 0xFFE5745B, 0xFFDE5F6B, 0xFFD24B7B, 0xFFC23B88, 0xFFAE2F91).map { Color(it) }
        val GROUND = Color(0xFF0D0733)
        val GRID = Color(0xFF2AA6B8)
        val GREY = Color(0xFFC0C0C0)
        /** End and bend of each frond, from the foot of the palm. */
        val FRONDS = listOf(
            listOf(-34f, -60f, -16f, -86f), listOf(-24f, -84f, -8f, -94f), listOf(6f, -98f, 10f, -92f),
            listOf(40f, -90f, 28f, -96f), listOf(52f, -66f, 36f, -90f), listOf(36f, -50f, 30f, -80f), listOf(-14f, -48f, -10f, -76f),
        )
    }
}

/**
 * Code running down the board. As in the film the characters stand still and light up as a drop passes,
 * some of them change, and they are mirrored. No figures near the keys: they would pass for hints.
 */
internal class MatrixScene(scale: HullScale) : HullScene(scale) {
    private val cellW = (CELL_W * scale.sx).toInt().coerceAtLeast(4)
    private val cellH = (CELL_H * scale.sy).toInt().coerceAtLeast(4)
    private val atlas = atlas()
    private val isBlank = BooleanArray(COLUMNS * ROWS) { i ->
        val x = (i % COLUMNS + 0.5f) * CELL_W
        val y = rowY(i / COLUMNS)
        isNearHint(x, y, 11f)
    }
    private val source = Rect()
    private val target = RectF()

    private fun rowY(row: Int) = 57f + row * CELL_H

    /** Every character in every shade, side by side in one picture. */
    private fun atlas(): Bitmap = Bitmap.createBitmap(cellW * GLYPHS.length, cellH * SHADES.size, Bitmap.Config.ARGB_8888).also { bitmap ->
        val canvas = android.graphics.Canvas(bitmap)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            textSize = 11.5f * scale.u
            textAlign = Paint.Align.CENTER
        }
        SHADES.forEachIndexed { s, shade ->
            ink.color = shade.toArgb()
            GLYPHS.forEachIndexed { g, glyph ->
                canvas.save()
                canvas.translate((g + 0.5f) * cellW, (s + 0.5f) * cellH + ink.textSize * 0.36f)
                canvas.scale(-1f, 1f)
                canvas.drawText(glyph.toString(), 0f, 0f, ink)
                canvas.restore()
            }
        }
    }

    private fun HullPen.glyph(glyph: Int, shade: Int, x: Float, y: Float, size: Float = 1f) {
        source.set(glyph * cellW, shade * cellH, (glyph + 1) * cellW, (shade + 1) * cellH)
        val (cx, cy) = scale.x(x) to scale.y(y)
        target.set(cx - cellW * size / 2, cy - cellH * size / 2, cx + cellW * size / 2, cy + cellH * size / 2)
        canvas.nativeCanvas.drawBitmap(atlas, source, target, null)
    }

    override fun HullPen.draw(now: SceneMoment) {
        box(0f, TOP, W, BOTTOM, Color.Black)
        val fresh = now.taps.filter { it.ageMs < 130 }
        val beat = floor(now.t * 7).toInt()
        for (column in 0 until COLUMNS) for (drop in 0 until DROPS) {
            val length = 9 + (noise(column, drop + 20) * 15).toInt()
            val span = ROWS + length + 6
            val head = floor(now.t * (5 + noise(column, drop + 40) * 8) + noise(column, drop + 60) * span).toInt() % span
            val isBright = noise(column, drop + 80) < 0.4f
            for (k in 0 until length) {
                val row = head - k
                if (row < 0 || row >= ROWS || !now.isPad && isBlank[row * COLUMNS + column]) continue
                val x = (column + 0.5f) * CELL_W
                val y = rowY(row)
                if (fresh.any { hypot(it.x - x, it.y - y) < 42 }) continue
                val seed = if (noise(column, row) > 0.7f) beat else 3
                val glyph = (noise(column * 31 + row, seed) * if (y < DIGITS_BELOW) KANA else GLYPHS.length).toInt()
                val strength = (1 - k / length.toFloat()) * if (row < 2) 0.45f else 1f
                glyph(glyph, if (k == 0 && isBright && row > 1) HEAD else min(3, (strength * 4).toInt()), x, y)
            }
        }
        for (tap in now.taps) burst(tap)
    }

    /** A square rings the key, then characters fly off it. */
    private fun HullPen.burst(tap: SceneTap) {
        if (tap.ageMs < 70) {
            val g = 22 + tap.ageMs * 0.12f
            stroke(
                Trace(scale).move(tap.x - g, tap.y - g).line(tap.x + g, tap.y - g).line(tap.x + g, tap.y + g).line(tap.x - g, tap.y + g).close().path,
                Color(0xFF39FF6A), 2f,
            )
            return
        }
        val p = (tap.ageMs - 70) / 280
        if (p >= 1) return
        for (i in 0 until 14) {
            val angle = i / 14f * TURN
            val x = tap.x + cos(angle) * (30 + 34 * p)
            val y = tap.y + sin(angle) * (30 + 34 * p) * 0.85f
            if (isNearLetter(x, y, 15f) || isNearHint(x, y, 11f)) continue
            glyph((noise(i, (tap.ageMs / 50).toInt()) * KANA).toInt(), if (p < 0.4f) SPARK else if (p < 0.75f) 3 else 1, x, y, 1.3f)
        }
    }

    private companion object {
        const val COLUMNS = 40
        const val ROWS = 24
        const val DROPS = 2
        const val CELL_W = W / COLUMNS
        const val CELL_H = 12.5f
        const val GLYPHS = "ｱｲｳｴｵｶｷｸｹｺｻｼｽｾｿﾀﾂﾃﾅﾆﾇﾈﾊﾋﾎﾏﾐﾑﾒﾓﾔﾕﾗﾘﾜ012345789Z:=*+<>|"
        const val KANA = 35
        /** Figures only turn up below the letters. */
        const val DIGITS_BELOW = 270f
        const val SPARK = 4
        const val HEAD = 5
        val SHADES = listOf(0xFF0A4A1C, 0xFF10702A, 0xFF17963C, 0xFF1FBF4E, 0xFF7DFF9B, 0xFFC8FFD2).map { Color(it) }
    }
}

/** One body of flame thrown back from the left, striped in gold. It stretches with speed. */
internal class HotrodScene(scale: HullScale) : HullScene(scale) {
    private val frame = paths.svg(HullFrame.FRAME)

    /** Where a tongue leaves the black teardrops beside it. */
    private fun root(i: Int) = max(VALLEYS.getOrNull(i - 1)?.x ?: 0f, VALLEYS.getOrNull(i)?.x ?: 0f) + NECK

    private fun tip(i: Int, reach: Float, now: SceneMoment) = Offset(
        root(i) + (TIPS[i].x * (0.95f + 0.08f * now.energy) + sin(now.t * 2.1f + i * 2.7f) * 7 - root(i)) * reach,
        TIPS[i].y,
    )

    /** A tongue bellies down, turns, and flicks up at its end; a slow wave runs out along it. */
    private fun bend(i: Int, x: Float, now: SceneMoment): Float {
        val start = root(i) - NECK
        val p = ((x - start) / (TIPS[i].x - start)).coerceIn(0f, 1.1f)
        val flick = if (i == SHORT) -8 * ((p - 0.75f) / 0.25f).coerceIn(0f, 1f).pow(2) else 0f
        return min(1f, p * 2.8f) * (9 * sin(p * 4.19f) + sin(p * 5 - now.t * 3 + i * 2) * 3 * p) + flick
    }

    private fun edge(i: Int, from: Offset, inset: Float, reach: Float, side: Int, now: SceneMoment): List<Offset> {
        val tip = tip(i, reach, now)
        // The first tongue drops below the numbers at once.
        val curve = if (i == 0 && side > 0) 0.55f else 1.35f
        return List(POINTS + 1) { k ->
            val p = k / POINTS.toFloat()
            val x = from.x + (tip.x - from.x) * p
            Offset(x, from.y + (tip.y - from.y) * p.pow(curve) + bend(i, x, now) + inset * side * (1 - p))
        }
    }

    private fun upper(i: Int, inset: Float, reach: Float, now: SceneMoment) = edge(
        i, if (i == 0) Offset(0f, 44f) else VALLEYS[i - 1] + Offset(NECK - inset, HALF_NECK), inset, reach, 1, now,
    )

    private fun lower(i: Int, inset: Float, reach: Float, now: SceneMoment) = edge(
        i, if (i == VALLEYS.size) Offset(40f, 356f) else VALLEYS[i] + Offset(NECK - inset, -HALF_NECK), inset, reach, -1, now,
    )

    /** The flame, [inset] units smaller than the whole one, its tongues [reach] times as long. */
    private fun body(inset: Float, reach: Float, now: SceneMoment): Path {
        val trace = Trace(scale).move(-10f, 400f).line(-10f, 40f)
        for (i in TIPS.indices) {
            trace.through(upper(i, inset, reach, now))
            trace.through(lower(i, inset, reach, now).asReversed())
            val valley = VALLEYS.getOrNull(i) ?: continue
            val r = 11 + inset
            val x = valley.x - inset
            val y = valley.y
            val above = y - HALF_NECK - inset + bend(i, x + NECK, now)
            val below = y + HALF_NECK + inset + bend(i + 1, x + NECK, now)
            // The round end, as two quarter circles.
            val k = r * 0.5523f
            trace.cubic(x + 24, above, x + 16, y - r, x, y - r)
                .cubic(x - k, y - r, x - r, y - k, x - r, y)
                .cubic(x - r, y + k, x - k, y + r, x, y + r)
                .cubic(x + 16, y + r, x + 24, below, x + NECK, below)
        }
        return trace.close().path
    }

    override fun HullPen.draw(now: SceneMoment) {
        box(0f, TOP, W, BOTTOM, paint.field)
        val whole = body(0f, 1f, now)
        fill(whole, Color(0xFF5A0010))
        stroke(whole, Color(0xFFE0A93A), 1.8f)
        fill(body(4f, 0.88f, now), Color(0xFFA8001C))
        val candy = body(9f, 0.62f, now)
        fill(candy, Color(0xFFD90A2C))
        val core = body(17f, 0.3f, now)
        fill(core, Color(0xFFF5183A))
        // The coat pools darker along the frame.
        clipped(core) { stroke(frame, Color(0xFFD90A2C), 34f) }
        for ((i, from, to) in LIGHTS) light(upper(i.toInt(), 0f, 1f, now), from, to)
        sparks(now)
        for (tap in now.taps) backfire(tap)
    }

    /** One line of light under a tongue's upper edge, thick in the middle. */
    private fun HullPen.light(edge: List<Offset>, from: Float, to: Float) {
        fun at(p: Float): Offset {
            val k = p * POINTS
            val i = min(POINTS - 1, k.toInt())
            return edge[i] + (edge[i + 1] - edge[i]) * (k - i)
        }
        val above = List(11) { at(from + (to - from) * it / 10f) + Offset(0f, 5f) }
        val below = above.mapIndexed { i, p -> p + Offset(0f, 3.6f * sin(i / 10f * PI.toFloat())) }
        fill(Trace(scale).move(above[0].x, above[0].y).through(above).through(below.asReversed()).close().path, Color(0xFFFF8A98))
    }

    private fun HullPen.sparks(now: SceneMoment) {
        for (i in 0 until 6 + (now.energy * 14).toInt()) {
            val p = (now.t * (0.35f + noise(i, 2) * 0.5f) + noise(i, 5)) % 1f
            val x = 250 + p * 225
            val y = 62 + noise(i, 8) * 270 + sin(p * 9 + i) * 8 - p * 10
            box(x, y, x + 7 * (1 - p) + 2, y + 1.8f, if (p < 0.5f) Color(0xFFFFC21A) else Color(0xFFD8202E))
        }
    }

    private fun HullPen.backfire(tap: SceneTap) {
        val p = tap.ageMs / 300
        if (p >= 1) return
        for (i in 0 until 9) {
            val angle = i / 9f * TURN
            val near = 20 + p * 16
            val far = near + 26 * (1 - p) * if (i % 2 == 1) 1f else 0.6f
            fun x(a: Float, r: Float) = tap.x + cos(a) * r
            fun y(a: Float, r: Float) = tap.y + sin(a) * r
            fill(
                Trace(scale).move(x(angle - .16f, near), y(angle - .16f, near)).line(x(angle, far), y(angle, far))
                    .line(x(angle + .16f, near), y(angle + .16f, near)).close().path,
                if (i % 2 == 1) Color(0xFFFFC21A) else Color(0xFFFF4A1C),
            )
        }
    }

    private companion object {
        val TIPS = listOf(Offset(458f, 84f), Offset(356f, 112f), Offset(470f, 163f), Offset(326f, 217f), Offset(436f, 268f), Offset(372f, 330f))
        /** The round ends of the black teardrops between the tongues. */
        val VALLEYS = listOf(Offset(206f, 94f), Offset(150f, 141f), Offset(232f, 193f), Offset(138f, 247f), Offset(192f, 301f))
        /** How far from its round end a teardrop is narrowest, and half its height there. */
        const val NECK = 40f
        const val HALF_NECK = 7f
        /** The tongue that ends early, below G. */
        const val SHORT = 3
        const val POINTS = 12
        /** Which tongues carry a line of light, and from where to where along them. */
        val LIGHTS = listOf(Triple(0f, .04f, .26f), Triple(1f, .06f, .66f), Triple(2f, .06f, .7f), Triple(4f, .06f, .7f))
    }
}

/** A plot of something in orbit, with a sweep going round. The tapped key gets a crosshair. */
internal class OpsScene(scale: HullScale) : HullScene(scale) {
    private val rings = ORBITS.map { (rx, ry) -> scale.arc(X, Y, rx, ry, 0f, 360f) }
    private val ticks = Trace(scale).apply {
        for (i in 0 until 48) {
            val a = i / 48f * TURN
            val far = if (i % 4 == 0) 196f to 108f else 188f to 103f
            move(X + cos(a) * 182, Y + sin(a) * 100).line(X + cos(a) * far.first, Y + sin(a) * far.second)
        }
    }.path

    override fun HullPen.draw(now: SceneMoment) {
        box(0f, TOP, W, BOTTOM, paint.field)
        val sweep = now.t * 0.7f
        for ((width, color) in WAKE) {
            val from = sweep - width
            fill(
                Trace(scale).move(X, Y).line(X + cos(sweep) * 250, Y + sin(sweep) * 140).line(X + cos(from) * 250, Y + sin(from) * 140).close().path,
                color,
            )
        }
        rings.forEachIndexed { i, ring -> stroke(ring, LINE, if (i % 2 == 0) 2f else 1f) }
        stroke(ticks, LINE, 1.2f)
        ORBITS.forEachIndexed { i, (rx, ry) ->
            val a = now.t * (0.5f - 0.09f * i) * (if (i % 2 == 0) 1 else -1) + i * 2
            val x = X + cos(a) * rx
            val y = Y + sin(a) * ry
            // Behind a letter or a sign it is out of sight, not half of it.
            if (!now.isPad && (isNearLetter(x, y, 18f) || isNearHint(x, y, 13f))) return@forEachIndexed
            val wasSwept = ((a - sweep) % TURN + TURN) % TURN > 5.3f
            dot(x, y, if (wasSwept) 4.5f else 3f, if (wasSwept) paint.num else Color(0xFF7FA6D8))
        }
        val tap = now.taps.lastOrNull()?.takeIf { it.ageMs < 240 } ?: return
        val near = 24 + max(0f, 14 - tap.ageMs * 0.2f)
        val far = near + 9
        box(tap.x - far, tap.y - 1.2f, tap.x - near, tap.y + 1.2f, paint.num)
        box(tap.x + near, tap.y - 1.2f, tap.x + far, tap.y + 1.2f, paint.num)
        box(tap.x - 1.2f, tap.y - far, tap.x + 1.2f, tap.y - near, paint.num)
        box(tap.x - 1.2f, tap.y + near, tap.x + 1.2f, tap.y + far, paint.num)
    }

    private companion object {
        const val X = 262f
        const val Y = 196f
        val LINE = Color(0xFF46536F)
        val ORBITS = listOf(60f to 34f, 118f to 66f, 182f to 100f, 250f to 140f)
        val WAKE = listOf(.34f to Color(0xFF141B2A), .2f to Color(0xFF1E2A42), .16f to Color(0xFF2A3A5C))
    }
}

/** A rev counter whose needle is the speed of the typing. No figures: beside the hints they read as more hints. */
internal class RedlineScene(scale: HullScale) : HullScene(scale) {
    private fun degrees(q: Float) = 180 + 157 * q
    private fun point(q: Float, r: Float): Offset {
        val a = degrees(q) * PI.toFloat() / 180
        return Offset(X + cos(a) * r, Y + sin(a) * r)
    }

    private fun arc(from: Float, to: Float, r: Float) = scale.arc(X, Y, r, r, degrees(from), degrees(to))
    private fun wedge(from: Float, to: Float) = scale.arc(X, Y, SWEPT, SWEPT, degrees(from), degrees(to), isWedge = true)

    private val band = arc(START, RED, BAND)
    private val redBand = arc(RED, 1f, BAND)
    private val inner = arc(0f, 1f, 120f)
    private fun ticks(range: IntRange, isBig: Boolean) = Trace(scale).apply {
        for (i in range) if ((i % 5 == 0) == isBig) {
            val (a, b) = point(i / 40f, 216f) to point(i / 40f, if (isBig) 225f else 221f)
            move(a.x, a.y).line(b.x, b.y)
        }
    }.path

    private val small = ticks(4..31, false)
    private val big = ticks(4..31, true)
    private val red = ticks(32..40, false) to ticks(32..40, true)

    override fun HullPen.draw(now: SceneMoment) {
        box(0f, TOP, W, BOTTOM, paint.field)
        val at = min(1f, now.energy * 0.9f + 0.05f + sin(now.t * 9) * 0.006f)
        if (!now.isPad) {
            // What the needle has swept, in steps that trail behind it.
            for ((width, color) in WAKE) {
                val from = max(0f, at - width)
                if (at > from) fill(wedge(from, at), color)
            }
            if (at > RED) fill(wedge(RED, at), Color(0xFF5A100C))
            box(68f, Y - 1, X, Y + 1, Color(0xFF3A3A3A))
        }
        stroke(inner, Color(0xFF2E2E2E), 1.5f)
        stroke(band, Color(0xFF1C1C1C), 14f)
        stroke(redBand, Color(0xFF3A0F0C), 14f)
        if (at > START) stroke(arc(START, min(at, RED), BAND), Color(0xFF5E5E5E), 14f)
        if (at > RED) stroke(arc(RED, at, BAND), Color(0xFFA81B14), 14f)
        stroke(small, Color(0xFF5A5A5A), 1.8f)
        stroke(big, Color(0xFF8C8C8C), 3.2f)
        stroke(red.first, Color(0xFFA81B14), 1.8f)
        stroke(red.second, Color(0xFFA81B14), 3.2f)
        if (!now.isPad) {
            val (tip, left, right) = Triple(point(at, 196f), point(at - .04f, 22f), point(at + .04f, 22f))
            fill(
                Trace(scale).move(tip.x, tip.y).line(left.x, left.y).line(right.x, right.y).close().path,
                if (at > RED) paint.live else Color(0xFFB8B8B8),
            )
            fill(scale.arc(X, Y, 24f, 24f, 180f, 360f, isWedge = true), Color(0xFF333333))
        }
        for (tap in now.taps) if (tap.ageMs < 220) brackets(tap)
    }

    private fun HullPen.brackets(tap: SceneTap) {
        val g = 22 + tap.ageMs * 0.1f
        val corners = Trace(scale)
        for (sx in SIDES) for (sy in SIDES) {
            val (x, y) = tap.x + sx * g to tap.y + sy * g
            if (isNearHint(x - sx * 4, y, 13f)) continue
            corners.move(x, y - sy * 8).line(x, y).line(x - sx * 8, y)
        }
        stroke(corners.path, Color.White, 2.5f)
    }

    private companion object {
        const val X = 252f
        const val Y = 292f
        const val BAND = 206f
        const val SWEPT = 184f
        /** Where Shift lets go of the dial, and where its red part begins. */
        const val START = 0.09f
        const val RED = 0.8f
        val SIDES = listOf(-1, 1)
        val WAKE = listOf(1f to Color(0xFF121212), .24f to Color(0xFF1E1E1E), .1f to Color(0xFF2E2E2E))
    }
}

/** A road map with someone on the way. The road behind the marker stays dark for a moment. */
internal class DaylightScene(scale: HullScale) : HullScene(scale) {
    private val water = paths.svg("M300 50C330 96 300 120 344 150S420 170 475 158V50Z")
    private val parks = paths.svg("M96 224L170 206L196 262L126 284ZM332 262L402 250L410 300L344 312Z")
    private val main = paths.svg("M-5 96L140 70L300 118L480 190M-5 206L188 170L338 214L480 258")
    private val side = paths.svg(
        "M56 50L82.6 140L75 345M170 50L188 170L230 345M300 118L338 214L326 280L312 345M400 50L388 158L420 345M-5 306L75 301L240 286L326 280L480 312",
    )
    private val route = paths.svg("M75 301L79 240L82.6 188.5L188 170L338 214L326 280L240 286")
    private val measure = PathMeasure().apply { setPath(route, false) }

    override fun HullPen.draw(now: SceneMoment) {
        box(0f, TOP, W, BOTTOM, paint.field)
        fill(water, Color(0xFFC6D9E2))
        fill(parks, Color(0xFFCFDDCF))
        stroke(main, EDGE, 9f)
        stroke(side, EDGE, 5.5f)
        stroke(main, ROAD, 6.5f)
        stroke(side, ROAD, 3.5f)
        stroke(route, Color(0xFF8DB4DC), 4f)
        val length = measure.length
        val at = (now.t / TRIP_S) % 1f * length
        val driven = Path().also { measure.getSegment(0f, at, it) }
        stroke(driven, Color(0xFF5B93CF), 4f)
        val trail = Path().also { measure.getSegment(max(0f, at - length / TRIP_S), at, it) }
        stroke(trail, CAR, 4f)
        dot(240f, 286f, 5f, paint.text)
        dot(240f, 286f, 2f, Color.White)
        val position = measure.getPosition(at)
        val heading = measure.getTangent(at).let { atan2(it.y, it.x) }
        val x = position.x / scale.sx
        val y = position.y / scale.sy + scale.top
        dot(x, y, 8f, Color.White)
        fun corner(ax: Float, ay: Float) =
            Offset(x + cos(heading) * ax - sin(heading) * ay, y + sin(heading) * ax + cos(heading) * ay)
        val arrow = Trace(scale)
        listOf(corner(6.5f, 0f), corner(-5f, -4.6f), corner(-2.5f, 0f), corner(-5f, 4.6f))
            .forEachIndexed { i, p -> if (i == 0) arrow.move(p.x, p.y) else arrow.line(p.x, p.y) }
        fill(arrow.close().path, CAR)
        for (tap in now.taps) {
            val r = 16 + tap.ageMs * 0.07f
            if (r < 30) stroke(scale.arc(tap.x, tap.y, r, r, 0f, 360f), CAR.copy(alpha = min(1f, (30 - r) / 6)), 3f)
        }
    }

    private companion object {
        const val TRIP_S = 14f
        val EDGE = Color(0xFFBFCAD3)
        val ROAD = Color(0xFFEEF2F5)
        val CAR = Color(0xFF0B5CB8)
    }
}
