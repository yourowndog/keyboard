/*
 * Copyright (C) 2026 The OmniBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.patrickgold.florisboard.ime.theme.keyskin

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.NinePatch
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.jetpref.datastore.model.observeAsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * One decoded slot texture. Compiled nine-patches (the `npTc` chunk Android's resource compiler
 * writes) keep their corners at a fixed physical size and stretch only the middle, so the same
 * texture fits a narrow symbol key and a wide spacebar. Plain images are stretched to the key.
 */
class KeySkinTexture(private val bitmap: Bitmap, chunk: ByteArray?, private val densityDpi: Int) {
    private val ninePatch: NinePatch? =
        chunk?.takeIf { NinePatch.isNinePatchChunk(it) }?.let { NinePatch(bitmap, it) }

    val isNinePatch: Boolean get() = ninePatch != null

    /**
     * How light the texture reads where a label sits (its middle), composited over the dark
     * keyboard chassis: 0 is black or fully transparent, 1 is white. A skin's textures are
     * painted for its own label colour, which a theme cannot know, so labels follow this instead.
     */
    val centreLuminance: Float = KeySkinLabels.centreLuminance(bitmap)

    /** Label colour that reads on this texture. */
    val labelColor: Color get() = KeySkinLabels.labelColorFor(centreLuminance)

    /**
     * The empty border painted round the art, in px of the texture. The packs leave more of it under a key than
     * over it, for the gap between their own keyboard's rows, so a label would hang off the lower edge.
     */
    private val border: Rect = KeySkinBorder.of(bitmap)

    /** Whether the nine-patch can stretch inside its art, across and down. Many packs stretch only the empty strip below. */
    private val stretches: Pair<Boolean, Boolean> = run {
        val (across, down) = chunk?.takeIf { isNinePatch }?.let(KeySkinBorder::stretchZones) ?: return@run false to false
        across.any { it.first < bitmap.width - border.right && it.last >= border.left } to
            down.any { it.first < bitmap.height - border.bottom && it.last >= border.top }
    }

    /** Draws the texture so that its art, without the empty border, fills `0,0 - width,height` of [canvas]. */
    fun drawArt(canvas: Canvas, width: Float, height: Float, targetDpi: Int, paint: Paint?) {
        val artWidth = (bitmap.width - border.left - border.right).coerceAtLeast(1)
        val artHeight = (bitmap.height - border.top - border.bottom).coerceAtLeast(1)
        val (across, down) = stretches
        // Where the art can stretch, its fixed parts keep their physical size. Where it can't, all of it is scaled.
        val kx = if (across) targetDpi.toFloat() / densityDpi else width / artWidth
        val ky = if (down) targetDpi.toFloat() / densityDpi else height / artHeight
        val right = (width / kx).roundToInt() + border.left + border.right
        val bottom = (height / ky).roundToInt() + border.top + border.bottom
        canvas.save()
        canvas.scale(kx, ky)
        canvas.translate(-border.left.toFloat(), -border.top.toFloat())
        val whole = Rect(0, 0, right, bottom)
        ninePatch?.draw(canvas, whole, paint) ?: canvas.drawBitmap(bitmap, null, whole, paint)
        canvas.restore()
    }

    /** Draws the texture filling `0,0 - width,height` of [canvas], scaled from its source density. */
    fun draw(canvas: Canvas, width: Float, height: Float, targetDpi: Int, paint: Paint?) {
        val patch = ninePatch
        if (patch != null) {
            // Scale the whole canvas so fixed regions keep their designed physical size.
            val scale = targetDpi.toFloat() / densityDpi
            canvas.save()
            canvas.scale(scale, scale)
            // NinePatch takes a Paint only with an integer Rect; a sub-pixel loss at most.
            patch.draw(canvas, Rect(0, 0, (width / scale).roundToInt(), (height / scale).roundToInt()), paint)
            canvas.restore()
        } else {
            canvas.drawBitmap(bitmap, null, RectF(0f, 0f, width, height), paint)
        }
    }
}

/** Measures the empty border of a texture. */
object KeySkinBorder {
    /** Fainter than this, out of 255, is a glow or a shadow and not the art. */
    private const val FAINT = 30

    /** A side emptier than this share of the texture is part of the drawing, not a border. */
    private const val MAX_SHARE = 0.15f

    fun of(bitmap: Bitmap): Rect {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val (l, t, r, b) = of(pixels, bitmap.width, bitmap.height)
        return Rect(l, t, r, b)
    }

    /**
     * The parts of a compiled nine-patch that stretch, across and down, in px. [chunk] is what `Bitmap.getNinePatchChunk`
     * gives: the two counts at 1 and 2, and from 32 on the start and end of every part.
     */
    fun stretchZones(chunk: ByteArray): Pair<List<IntRange>, List<IntRange>> {
        val data = ByteBuffer.wrap(chunk).order(ByteOrder.nativeOrder())
        val across = chunk[1].toInt()
        val down = chunk[2].toInt()
        fun zones(from: Int, count: Int) = List(count / 2) {
            data.getInt(32 + 4 * (from + 2 * it)) until data.getInt(32 + 4 * (from + 2 * it + 1))
        }
        return zones(0, across) to zones(across, down)
    }

    /** Left, top, right and bottom border of ARGB [pixels]; none for a texture that is all empty. Pure, so it is unit tested. */
    fun of(pixels: IntArray, width: Int, height: Int): List<Int> {
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        for (y in 0 until height) for (x in 0 until width) {
            if (pixels[y * width + x] ushr 24 < FAINT) continue
            left = minOf(left, x)
            right = maxOf(right, x)
            top = minOf(top, y)
            bottom = y
        }
        if (right < 0) return listOf(0, 0, 0, 0)
        fun border(empty: Int, whole: Int) = if (empty > whole * MAX_SHARE) 0 else empty
        return listOf(
            border(left, width), border(top, height), border(width - 1 - right, width), border(height - 1 - bottom, height),
        )
    }
}

/** Picks label colours from texture brightness. */
object KeySkinLabels {
    /** Dark ink for light textures, and a warm off-white for dark or see-through ones. */
    val DarkLabel = Color(0xFF16171D)
    val LightLabel = Color(0xFFF1ECE2)

    /** Above this centre luminance a texture gets dark labels. Pure, so it is unit tested. */
    const val LIGHT_TEXTURE_THRESHOLD = 0.5f

    fun labelColorFor(luminance: Float): Color =
        if (luminance > LIGHT_TEXTURE_THRESHOLD) DarkLabel else LightLabel

    /** Mean relative luminance of the middle 60% of [bitmap], alpha-weighted over black. */
    fun centreLuminance(bitmap: Bitmap): Float {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return 0f
        val x0 = (w * 0.2f).toInt()
        val y0 = (h * 0.2f).toInt()
        val cw = (w * 0.6f).toInt().coerceAtLeast(1)
        val ch = (h * 0.6f).toInt().coerceAtLeast(1)
        val pixels = IntArray(cw * ch)
        bitmap.getPixels(pixels, 0, cw, x0, y0, cw, ch)
        var sum = 0.0
        for (p in pixels) {
            val a = (p ushr 24 and 0xFF) / 255.0
            val r = (p shr 16 and 0xFF) / 255.0
            val g = (p shr 8 and 0xFF) / 255.0
            val b = (p and 0xFF) / 255.0
            sum += a * (0.2126 * r + 0.7152 * g + 0.0722 * b)
        }
        return (sum / pixels.size).toFloat()
    }
}

/** A loaded skin: whichever slots its pack provides. */
class KeySkin(val id: KeySkinId, private val textures: Map<KeySkinSlot, KeySkinTexture>) {
    val slots: Set<KeySkinSlot> get() = textures.keys

    operator fun get(slot: KeySkinSlot): KeySkinTexture? = textures[slot]

    /** The first slot in [candidates] this skin has, with its texture. */
    fun resolve(candidates: List<KeySkinSlot>): Pair<KeySkinSlot, KeySkinTexture>? =
        candidates.firstNotNullOfOrNull { slot -> textures[slot]?.let { slot to it } }
}

/** One row in the skin picker. */
data class KeySkinOption(val id: KeySkinId, val label: String)

/**
 * Finds and decodes skins under `assets/keyskins/`. The repository ships none: they appear only in
 * a local build made with a populated, gitignored `private-assets/keyskins/` folder.
 */
class KeySkinStore(private val context: Context) {
    fun options(): List<KeySkinOption> = buildList {
        add(KeySkinOption(KeySkinId.None, "None (theme keys)"))
        packFolders().forEach { add(KeySkinOption(KeySkinId.Pack(it), KeySkinFiles.labelFor(it))) }
        swatchNames().forEach { add(KeySkinOption(KeySkinId.Swatch(it), KeySkinFiles.labelFor(it))) }
    }

    fun packFolders(): List<String> = list(KeySkinFiles.DIR).filter { KeySkinFiles.isSafeFolder(it) }.sorted()

    fun swatchNames(): List<String> =
        list("${KeySkinFiles.DIR}/${KeySkinFiles.SWATCH_DIR}").filter { KeySkinFiles.parse(it) != null }.sorted()

    private fun list(path: String): List<String> =
        runCatching { context.assets.list(path).orEmpty().toList() }.getOrDefault(emptyList())

    /** Decodes a skin, or returns null for [KeySkinId.None] and for a pack with no usable texture. */
    fun load(id: KeySkinId): KeySkin? {
        synchronized(cache) { cache[id] }?.let { return it }
        val textures: Map<KeySkinSlot, KeySkinTexture> = when (id) {
            KeySkinId.None -> return null
            is KeySkinId.Pack -> {
                val dir = "${KeySkinFiles.DIR}/${id.folder}"
                list(dir).mapNotNull { name ->
                    val file = KeySkinFiles.parse(name) ?: return@mapNotNull null
                    val slot = KeySkinSlot.fromId(file.stem) ?: return@mapNotNull null
                    decode("$dir/$name", file)?.let { slot to it }
                }.toMap()
            }
            is KeySkinId.Swatch -> {
                val file = KeySkinFiles.parse(id.fileName) ?: return null
                decode("${KeySkinFiles.DIR}/${KeySkinFiles.SWATCH_DIR}/${id.fileName}", file)
                    ?.let { mapOf(KeySkinSlot.KEY to it) }.orEmpty()
            }
        }
        if (textures.isEmpty()) return null
        return KeySkin(id, textures).also { synchronized(cache) { cache[id] = it } }
    }

    private fun decode(path: String, file: KeySkinFile): KeySkinTexture? = runCatching {
        val options = BitmapFactory.Options().apply { inScaled = false }
        val bitmap = context.assets.open(path).use { BitmapFactory.decodeStream(it, null, options) }
            ?: return null
        KeySkinTexture(bitmap, bitmap.ninePatchChunk, file.densityDpi ?: DEFAULT_SOURCE_DPI)
    }.getOrNull()

    companion object {
        /** A texture with no `@dpi` in its name is assumed drawn for xxhdpi. */
        const val DEFAULT_SOURCE_DPI = 480

        /** Decoded skins, kept so the keyboard and the picker share one copy. Small: a pack is ~150 KB. */
        private val cache = object : LinkedHashMap<KeySkinId, KeySkin>(8, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<KeySkinId, KeySkin>?) = size > 6
        }
    }
}

/** The active skin, or null while none is chosen or it is still decoding (keys then draw as themed). */
@Composable
fun rememberActiveKeySkin(): KeySkin? {
    val prefs by FlorisPreferenceStore
    val rawId by prefs.theme.keySkinId.observeAsState()
    val id = remember(rawId) { KeySkinId.parse(rawId) }
    val context = LocalContext.current
    val store = remember(context) { KeySkinStore(context.applicationContext) }
    val skin by produceState<KeySkin?>(initialValue = null, id) {
        value = withContext(Dispatchers.IO) { store.load(id) }
    }
    return skin
}

/** Darkens a texture for the pressed or toggled-on look when the pack has no pressed variant. */
private val PressedPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
    colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setScale(0.62f, 0.62f, 0.62f, 1f) })
}
private val NormalPaint = Paint(Paint.FILTER_BITMAP_FLAG)

/**
 * Draws [texture] from the origin over [keySize] (the whole draw area by default); [darken] gives the pressed look, and
 * [trimBorder] lets the art itself fill the key, for keys that get a label.
 */
fun DrawScope.drawKeySkinTexture(
    texture: KeySkinTexture, darken: Boolean, keySize: Size = size, trimBorder: Boolean = false,
) {
    val targetDpi = (density * 160f).toInt()
    drawIntoCanvas { canvas ->
        val paint = if (darken) PressedPaint else NormalPaint
        if (trimBorder) texture.drawArt(canvas.nativeCanvas, keySize.width, keySize.height, targetDpi, paint)
        else texture.draw(canvas.nativeCanvas, keySize.width, keySize.height, targetDpi, paint)
    }
}
