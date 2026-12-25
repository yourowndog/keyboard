package dev.patrickgold.florisboard.ime.text.keyboard.hull

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.ime.ImeUiMode
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.jetpref.datastore.model.observeAsState

/**
 * The hull board's looks. Each has its own paint, typefaces, dress and scene; where things are,
 * and what a colour means, is the same in all of them.
 */
enum class HullLook {
    /** The launcher: slate, coral, cyan. */
    OPS {
        override val type by lazy {
            HullType(
                words = "BigShouldersDisplay-ExtraBold", wordScale = 1f, letters = "BigShouldersDisplay-ExtraBold", letterScale = 0.92f,
            )
        }
        override val paint by lazy {
            HullPaint(
                field = Color(0xFF000000), text = Color(0xFFE4E7F0), side = Color(0xFFA0A5BA),
                num = Color(0xFF38A9D6), sign = Color(0xFFA0A5BA), live = Color(0xFFF04A2C),
                app = Color(0xFF535A6E), appInk = Color(0xFFE4E7F0), edge = Color(0xFFA0A5BA),
                line = Color(0xFF31384A), spine = Color(0xFF535A6E), voice = Color(0xFF535A6E),
                voiceInk = Color(0xFFE4E7F0), shift = Color(0xFFA0A5BA), corner = Color(0xFFA0A5BA),
                tab = Color(0xFF535A6E), tabInk = Color(0xFFE4E7F0), space = Color(0xFFA0A5BA),
                stop = Color(0xFF70768E), delete = Color(0xFF70768E), cell = Color(0xFF31384A),
                cellInk = Color(0xFFFF9A7E), word = Color(0xFFC9CDDB), nav = Color(0xFF535A6E),
                navInk = Color(0xFFE4E7F0), paste = Color(0xFFA0A5BA), held = Color(0xFF535A6E),
                dim = Color(0xFF535A6E), dimHint = Color(0xFF31384A), on = Color(0xFFFFFFFF),
                latch = Color(0xFF38A9D6), listen = Color(0xFF38A9D6), work = Color(0xFFFF9A7E),
            )
        }
        override fun scene(scale: HullScale, pictures: List<ImageBitmap>) = OpsScene(scale)
    },
    /** Greys on black carbon, and one red that means something: Enter, a fix, and the last shift lights. */
    REDLINE {
        override val type by lazy {
            HullType(
                words = "SairaCondensed-Bold", wordScale = 0.93f, letters = "SairaCondensed-Bold", letterScale = 0.93f,
            )
        }
        override val paint by lazy {
            HullPaint(
                field = Color(0xFF000000), text = Color(0xFFFFFFFF), side = Color(0xFFA6A6A6),
                num = Color(0xFFBDBDBD), pad = Color(0xFFFFFFFF), sign = Color(0xFFB0B0B0), live = Color(0xFFFF2A1F),
                app = Color(0xFF333333), appInk = Color(0xFFFFFFFF), edge = Color(0xFF8C8C8C),
                line = Color(0xFF333333), spine = Color(0xFF4A4A4C), voice = Color(0xFF4A4A4C),
                voiceInk = Color(0xFFFFFFFF), shift = Color(0xFF4A4A4C), shiftInk = Color(0xFFFFFFFF),
                corner = Color(0xFFBDBDBD), tab = Color(0xFF3E3E40), tabInk = Color(0xFFFFFFFF),
                space = Color(0xFFF4F4F4), stop = Color(0xFF8C8C8C), delete = Color(0xFF4A4A4C),
                deleteInk = Color(0xFFFFFFFF), cell = Color(0xFF333333), cellInk = Color(0xFFFFFFFF),
                word = Color(0xFFFFFFFF), nav = Color(0xFF4A4A4A), navInk = Color(0xFFFFFFFF),
                paste = Color(0xFFF4F4F4), held = Color(0xFF5E5E5E), dim = Color(0xFF5E5E5E),
                dimHint = Color(0xFF333333), on = Color(0xFFFFFFFF), latch = Color(0xFFFFFFFF),
                listen = Color(0xFFFF2A1F), work = Color(0xFFD9D9D9),
            )
        }
        override val sheen get() = HullSheen.SATIN
        override val pictures get() = List(3) { "carbon$it" }
        override fun scene(scale: HullScale, pictures: List<ImageBitmap>) = RedlineScene(scale, pictures)
    },
    /** A terminal in green phosphor. Its letters decrypt into place, and a little code runs between them. */
    MATRIX {
        override val type by lazy {
            HullType(
                words = "VT323-Regular", wordScale = 1.22f, letters = "VT323-Regular", letterScale = 1.3f,
            )
        }
        override val paint by lazy {
            HullPaint(
                field = Color(0xFF000000), text = Color(0xFFD8FFE0), side = Color(0xFF4FE07A),
                num = Color(0xFFFFFFFF), sign = Color(0xFF7DFF9B), live = Color(0xFF39FF6A),
                app = Color(0xFF052B11), appInk = Color(0xFF7DFF9B), edge = Color(0xFF128034),
                line = Color(0xFF0A4A1B), spine = Color(0xFF052B11), voice = Color(0xFF052B11),
                voiceInk = Color(0xFF7DFF9B), shift = Color(0xFF0A4A1B), corner = Color(0xFF0A4A1B),
                tab = Color(0xFF052B11), tabInk = Color(0xFF7DFF9B), space = Color(0xFF0A4A1B),
                stop = Color(0xFF063315), delete = Color(0xFF0A4A1B), cell = Color(0xFF031A0A),
                cellInk = Color(0xFF7DFF9B), word = Color(0xFF7DFF9B), nav = Color(0xFF0A4A1B),
                navInk = Color(0xFFD8FFE0), paste = Color(0xFF0F6B28), held = Color(0xFF0F6B28),
                dim = Color(0xFF1C7A38), dimHint = Color(0xFF0F4A20), on = Color(0xFFD8FFE0),
                latch = Color(0xFF1FA84A), listen = Color(0xFF1FA84A), work = Color(0xFF7DFF9B),
                shiftInk = Color(0xFFD8FFE0), cornerInk = Color(0xFFD8FFE0), deleteInk = Color(0xFFD8FFE0),
                pasteInk = Color(0xFFD8FFE0),
            )
        }
        override val dress get() = HullDress.PHOSPHOR
        override val sheen get() = HullSheen.Edge(Color(0xFFA8FFC0))
        override fun scene(scale: HullScale, pictures: List<ImageBitmap>) = MatrixScene(scale)
    },
    /** Black silk under one red light. */
    CRIMSON {
        override val type by lazy {
            HullType(
                words = "ChakraPetch-Bold", wordScale = 0.82f, letters = "ChakraPetch-Bold", letterScale = 0.86f,
            )
        }
        override val paint by lazy {
            HullPaint(
                field = Color(0xFF050102), text = Color(0xFFFFF1F0), side = Color(0xFFC79C9C),
                num = Color(0xFFFF6A6A), sign = Color(0xFFD59A9A), live = Color(0xFFE3061B),
                app = Color(0xFF1E0A0E), appInk = Color(0xFFF3D9D9), edge = Color(0xFF7A0A16),
                line = Color(0xFF4A0A12), spine = Color(0xFF1E0A0E), voice = Color(0xFF1E0A0E),
                voiceInk = Color(0xFFF3D9D9), shift = Color(0xFF1E0A0E), corner = Color(0xFF1E0A0E),
                tab = Color(0xFF12060A), tabInk = Color(0xFFD59A9A), space = Color(0xFF6A1624),
                stop = Color(0xFFA02234), delete = Color(0xFF3A0F18), cell = Color(0xFF12060A),
                cellInk = Color(0xFFF3D9D9), word = Color(0xFFD59A9A), nav = Color(0xFF1E0A0E),
                navInk = Color(0xFFF3D9D9), paste = Color(0xFF4A0E1A), held = Color(0xFF6B1522),
                dim = Color(0xFF6E4A4C), dimHint = Color(0xFF4A2A2D), on = Color(0xFFFFF1F0),
                latch = Color(0xFFB80A1C), listen = Color(0xFFB80A1C), work = Color(0xFF8C1626),
                liveInk = Color(0xFFFFFFFF), shiftInk = Color(0xFFF3D9D9), cornerInk = Color(0xFFF3D9D9),
                deleteInk = Color(0xFFF3D9D9), pasteInk = Color(0xFFFFF1F0), heldInk = Color(0xFFFFFFFF),
                onInk = Color(0xFF200004), latchInk = Color(0xFFFFFFFF), pad = Color(0xFFFFF1F0),
                wave = Color(0xFFFF4A56),
            )
        }
        override val dress get() = HullDress.EDGED
        override val sheen get() = HullSheen.Edge(Color(0xFFFF2A3C))
        override val pictures get() = List(3) { "silk$it" }
        override fun scene(scale: HullScale, pictures: List<ImageBitmap>) =
            PictureScene(scale, pictures, veil = 0.5f, cross = Color(0xFFFF4A56), isBlade = true)
    },
    /** A silver watch dial: engine turned inside its ring, brushed outside, with a blued steel frame. */
    GENEVA {
        override val type by lazy {
            HullType(
                words = "Jost-SemiBold", wordScale = 0.8f, letters = "Jost-SemiBold", letterScale = 0.9f, capitalScale = 0.92f,
            )
        }
        override val paint by lazy {
            HullPaint(
                field = Color(0xFFD0D6DC), text = Color(0xFF0E1A30), side = Color(0xFF3C4960),
                num = Color(0xFF1A469C), sign = Color(0xFF3C4960), live = Color(0xFFC4321C),
                app = Color(0xFF1B2A47), appInk = Color(0xFFEEF2F7), edge = Color(0xFF8FA0B8),
                line = Color(0xFF1B2A47), spine = Color(0xFF1B2A47), voice = Color(0xFF1B2A47),
                voiceInk = Color(0xFFEEF2F7), shift = Color(0xFF1B2A47), corner = Color(0xFF1B2A47),
                tab = Color(0xFF33456A), tabInk = Color(0xFFEEF2F7), space = Color(0xFF1B2A47),
                stop = Color(0xFF56698C), delete = Color(0xFF33456A), cell = Color(0xFFA9B4C4),
                cellInk = Color(0xFF0E1A30), word = Color(0xFF0E1A30), nav = Color(0xFF1B2A47),
                navInk = Color(0xFFEEF2F7), paste = Color(0xFF1B2A47), held = Color(0xFF1B2A47),
                dim = Color(0xFF8C98A9), dimHint = Color(0xFFA9B4C4), on = Color(0xFF1A469C),
                latch = Color(0xFF1A469C), listen = Color(0xFF1A469C), work = Color(0xFFC4321C),
                liveInk = Color(0xFFFFFFFF), shiftInk = Color(0xFFEEF2F7), cornerInk = Color(0xFFEEF2F7),
                deleteInk = Color(0xFFFFFFFF), pasteInk = Color(0xFFEEF2F7), heldInk = Color(0xFFFFFFFF),
                onInk = Color(0xFFFFFFFF), latchInk = Color(0xFFFFFFFF),
            )
        }
        override val sheen get() = HullSheen.BRUSHED
        override val pictures get() = List(5) { "dial$it" }
        override fun scene(scale: HullScale, pictures: List<ImageBitmap>) =
            PictureScene(scale, pictures, veil = 0.35f, cross = Color(0xFFC4321C))
    },
    /** A flooded hall in a dream, with a door that stands alone before a moon far too large. The frame is laid in its tiles. */
    VAPOR {
        override val type by lazy {
            HullType(
                words = "Jost-SemiBold", wordScale = 0.84f, letters = "Jost-SemiBold", letterScale = 0.9f, capitalScale = 0.92f,
            )
        }
        override val paint by lazy {
            HullPaint(
                field = Color(0xFF1E1746), text = Color(0xFFFFFFFF), side = Color(0xFFD9C8F2),
                num = Color(0xFFD6F6FF), sign = Color(0xFFFFD9C2), live = Color(0xFFF08DB4),
                app = Color(0xFF8F78B8), appInk = Color(0xFF140A30), edge = Color(0xFFFFD0B0),
                line = Color(0xFF6E57A6), spine = Color(0xFF8F78B8), voice = Color(0xFF8F78B8),
                voiceInk = Color(0xFF140A30), shift = Color(0xFF8F78B8), corner = Color(0xFF8F78B8),
                tab = Color(0xFF6E58A0), tabInk = Color(0xFFFFF3EA), space = Color(0xFFC9B2E4),
                stop = Color(0xFF6E58A0), delete = Color(0xFF6E58A0), cell = Color(0xFF4A3A82),
                cellInk = Color(0xFFFFD9C2), word = Color(0xFFEADDF8), nav = Color(0xFF6E58A0),
                navInk = Color(0xFFFFF3EA), paste = Color(0xFF8F78B8), held = Color(0xFF5A4796),
                dim = Color(0xFF8D86BC), dimHint = Color(0xFF6E66A4), on = Color(0xFFFFF3EA),
                latch = Color(0xFF6A9BCE), listen = Color(0xFF6A9BCE), work = Color(0xFFFFC7A6),
                liveInk = Color(0xFF0E1238), shiftInk = Color(0xFF140A30), cornerInk = Color(0xFF140A30),
                deleteInk = Color(0xFFFFF3EA), pasteInk = Color(0xFF140A30), heldInk = Color(0xFFFFFFFF),
                onInk = Color(0xFF1E1240), latchInk = Color(0xFF0E1238), pasteOff = Color(0xFFB7A6DC),
                wave = Color(0xFFA8E6FF),
            )
        }
        override val dress get() = HullDress.TILED
        override val sheen get() = HullSheen.Glaze
        override val pictures get() = listOf("sky", "hall0", "hall1")
        override fun scene(scale: HullScale, pictures: List<ImageBitmap>) =
            DreamScene(scale, pictures)
    };

    internal abstract val type: HullType
    internal abstract val paint: HullPaint

    /** What the solid parts are made of. */
    internal open val dress: HullDress get() = HullDress.PLAIN

    /** How the solid parts answer the light. */
    internal open val sheen: HullSheen get() = HullSheen.POLISHED

    /** The names of the pictures it stands on, in the theme's `looks` folder, if any. */
    internal open val pictures: List<String> get() = emptyList()

    /** What is behind the letters, with the [pictures] if it has any. */
    internal abstract fun scene(scale: HullScale, pictures: List<ImageBitmap>): HullScene

    /** The look after this one, for stepping through them. */
    val next: HullLook get() = entries[(ordinal + 1) % entries.size]

    companion object {
        val Default = OPS

        /** The look that took the place of one with the stored [name], or null when that one still exists. */
        fun renamed(name: String): HullLook? = when (name) {
            "REACTOR" -> MATRIX
            "FURNACE", "HOTROD" -> CRIMSON
            "DAYLIGHT" -> GENEVA
            "DEEP" -> VAPOR
            else -> null
        }
    }
}

/**
 * What a look is painted in, by what a colour is for. Opaque only: nothing shines through.
 * An `Ink` is what stands on the paint of the same name.
 */
internal class HullPaint(
    /** What the letters stand on. */
    val field: Color,
    val text: Color,
    /** The suggestions beside the middle one. */
    val side: Color,
    val num: Color,
    val sign: Color,
    /** Enter, and everything that says space will change the word. Nothing else may look like it. */
    val live: Color,
    // The frame, from the app's name round to the corner, and the voice cap.
    val app: Color,
    val appInk: Color,
    val edge: Color,
    val line: Color,
    val spine: Color,
    val voice: Color,
    val voiceInk: Color,
    val shift: Color,
    val corner: Color,
    val tab: Color,
    val tabInk: Color,
    val space: Color,
    val stop: Color,
    val delete: Color,
    // The dock: cells with signs or words, the arrows' cell, and Paste with something to paste.
    val cell: Color,
    val cellInk: Color,
    val word: Color,
    val nav: Color,
    val navInk: Color,
    val paste: Color,
    // Holding a letter: its cap, and the other letters and hints that step back.
    val held: Color,
    val dim: Color,
    val dimHint: Color,
    /** Under a finger. */
    val on: Color,
    /** Shift, Ctrl and MOD while they are latched. */
    val latch: Color,
    /** The frame while voice listens, and while it works. */
    val listen: Color,
    val work: Color,
    val liveInk: Color = field,
    val shiftInk: Color = field,
    val cornerInk: Color = field,
    val deleteInk: Color = field,
    val pasteInk: Color = field,
    val heldInk: Color = text,
    val onInk: Color = field,
    val latchInk: Color = field,
    /** The large digits of the pad. */
    val pad: Color = num,
    /** PASTE with nothing to paste. */
    val pasteOff: Color = side,
    /** The low bars of the wave while voice listens. */
    val wave: Color = listen,
) {
    val isLight = field.luminance() > 0.5f
}

/**
 * A look's type. Faces differ in how large they look, so each has a scale to the board's sizes.
 * [letters] sets the letters and the middle suggestion, [words] everything else.
 */
internal class HullType(
    val words: String,
    val wordScale: Float,
    val letters: String,
    val letterScale: Float,
    val digits: String = words,
    val digitScale: Float = wordScale,
    /** From the baseline to the middle of a digit, per unit of the board's type size. */
    val digitMiddle: Float = 0.36f,
    /** How far type of a letter's size moves down, in design units. */
    val drop: Float = 0f,
    /** The size of capitals, for a face whose capitals are too wide for the keys. */
    val capitalScale: Float = 1f,
)

/** A look, ready to draw with. */
internal class HullStyle(val look: HullLook, assets: AssetManager) {
    val paint = look.paint
    val type = look.type
    val dress = look.dress
    val words = family(assets, type.words)
    val letters = family(assets, type.letters)
    val digits = family(assets, type.digits)

    /** The look's pictures, or none. Read when the scene is made: only the board needs them. */
    val pictures: List<ImageBitmap> by lazy {
        // A missing picture leaves the plain field.
        runCatching {
            look.pictures.map { name ->
                assets.open("$LOOKS/$name.webp").use { BitmapFactory.decodeStream(it) }.asImageBitmap()
            }
        }.getOrDefault(emptyList())
    }

    private companion object {
        const val FONTS = "ime/theme/org.florisboard.themes/fonts"
        const val LOOKS = "ime/theme/org.florisboard.themes/looks"

        /** The bundled face, or the system's sans where its file is missing. */
        fun family(assets: AssetManager, name: String): FontFamily = runCatching {
            val path = "$FONTS/$name.ttf"
            assets.open(path).close()
            FontFamily(Font(path, assets))
        }.getOrDefault(FontFamily.SansSerif)
    }
}

/** The chosen look. */
@Composable
internal fun rememberHullStyle(): HullStyle {
    val prefs by FlorisPreferenceStore
    val context = LocalContext.current
    val look by prefs.keyboard.hullLook.observeAsState()
    return remember(look) { HullStyle(look, context.assets) }
}

/**
 * What the keyboard's window is painted in below the board, behind the system's own bar, or null
 * where the theme decides: under other boards and under panels.
 */
@Composable
internal fun rememberHullField(): Color? {
    val prefs by FlorisPreferenceStore
    val keyboardManager by LocalContext.current.keyboardManager()
    val state by keyboardManager.activeState.collectAsState()
    val look by prefs.keyboard.hullLook.observeAsState()
    val isBoard = (state.imeUiMode == ImeUiMode.TEXT || state.imeUiMode == ImeUiMode.VOICE) &&
        !state.isActionsOverflowVisible
    return if (rememberIsHull() && isBoard) look.paint.field else null
}
