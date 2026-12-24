package dev.patrickgold.florisboard.ime.text.keyboard.hull

import android.content.res.AssetManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.ime.ImeUiMode
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.jetpref.datastore.model.observeAsState

/**
 * The hull board's looks. Each has its own paint, typefaces, dress and moving scene; where things are,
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
                halo = Color(0xFF000000),
            )
        }
        override fun scene(scale: HullScale) = OpsScene(scale)
    },
    /** Greys, and one red that means something. */
    REDLINE {
        override val type by lazy {
            HullType(
                words = "SairaCondensed-Bold", wordScale = 0.93f, letters = "SairaCondensed-Bold", letterScale = 0.93f,
            )
        }
        override val paint by lazy {
            HullPaint(
                field = Color(0xFF000000), text = Color(0xFFFFFFFF), side = Color(0xFFA6A6A6),
                num = Color(0xFFBDBDBD), sign = Color(0xFF8C8C8C), live = Color(0xFFFF2A1F),
                app = Color(0xFF333333), appInk = Color(0xFFFFFFFF), edge = Color(0xFF8C8C8C),
                line = Color(0xFF333333), spine = Color(0xFF5E5E5E), voice = Color(0xFF5E5E5E),
                voiceInk = Color(0xFFFFFFFF), shift = Color(0xFF6E6E6E), shiftInk = Color(0xFFFFFFFF),
                corner = Color(0xFFBDBDBD), tab = Color(0xFF5E5E5E), tabInk = Color(0xFFFFFFFF),
                space = Color(0xFFF4F4F4), stop = Color(0xFF8C8C8C), delete = Color(0xFF6E6E6E),
                deleteInk = Color(0xFFFFFFFF), cell = Color(0xFF333333), cellInk = Color(0xFFFFFFFF),
                word = Color(0xFFFFFFFF), nav = Color(0xFF4A4A4A), navInk = Color(0xFFFFFFFF),
                paste = Color(0xFFF4F4F4), held = Color(0xFF5E5E5E), dim = Color(0xFF5E5E5E),
                dimHint = Color(0xFF333333), on = Color(0xFFFFFFFF), latch = Color(0xFFFFFFFF),
                listen = Color(0xFFFF2A1F), work = Color(0xFFD9D9D9),
                halo = Color(0xFF000000),
            )
        }
        override fun scene(scale: HullScale) = RedlineScene(scale)
    },
    /** A terminal in green phosphor, with the code running down behind the letters. It glitches. */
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
                latch = Color(0xFF39FF6A), listen = Color(0xFF39FF6A), work = Color(0xFF7DFF9B),
                shiftInk = Color(0xFFD8FFE0), cornerInk = Color(0xFFD8FFE0), deleteInk = Color(0xFFD8FFE0),
                pasteInk = Color(0xFFD8FFE0), halo = Color(0xFF000000),
                hasSlab = true,
            )
        }
        override val dress get() = HullDress.PHOSPHOR
        override fun scene(scale: HullScale) = MatrixScene(scale)
    },
    /** Candy apple red over black, flames, chrome and a gold pinstripe. */
    HOTROD {
        override val type by lazy {
            HullType(
                words = "RacingSansOne-Regular", wordScale = 0.92f, letters = "RacingSansOne-Regular", letterScale = 0.92f,
                signSkew = -10f,
            )
        }
        override val paint by lazy {
            HullPaint(
                field = Color(0xFF050102), text = Color(0xFFFFFFFF), side = Color(0xFFFFB3B0),
                num = Color(0xFFFFE9B0), sign = Color(0xFFFFE3DF), live = Color(0xFFFFC21A),
                app = Color(0xFFC8001E), appInk = Color(0xFFFFFFFF), edge = Color(0xFFE9EEF2),
                line = Color(0xFF8E0016), spine = Color(0xFFC8001E), voice = Color(0xFFC8001E),
                voiceInk = Color(0xFFFFFFFF), shift = Color(0xFFC8001E), corner = Color(0xFFC4CDD4),
                tab = Color(0xFF1A0005), tabInk = Color(0xFFFFFFFF), space = Color(0xFFC4CDD4),
                stop = Color(0xFFC8001E), delete = Color(0xFFC8001E), cell = Color(0xFF1A0005),
                cellInk = Color(0xFFFFFFFF), word = Color(0xFFFFFFFF), nav = Color(0xFF8E0016),
                navInk = Color(0xFFFFFFFF), paste = Color(0xFFC4CDD4), held = Color(0xFFFFFFFF),
                dim = Color(0xFF8A4A50), dimHint = Color(0xFF5A1A22), on = Color(0xFFFFFFFF),
                latch = Color(0xFFE9EEF2), listen = Color(0xFFFF3B30), work = Color(0xFFC4CDD4),
                liveInk = Color(0xFF200004), shiftInk = Color(0xFFFFFFFF), cornerInk = Color(0xFF160003),
                deleteInk = Color(0xFFFFFFFF), pasteInk = Color(0xFF160003), heldInk = Color(0xFF200004),
                halo = Color(0xFF050102),
            )
        }
        override val title get() = "HOT ROD"
        override val dress get() = HullDress.LACQUER
        override fun scene(scale: HullScale) = HotrodScene(scale)
    },
    /** Ink on a light field, set in road sign letters. */
    DAYLIGHT {
        override val type by lazy {
            HullType(
                words = "BarlowCondensed-SemiBold", wordScale = 0.98f, letters = "Overpass-ExtraBold", letterScale = 0.82f,
            )
        }
        override val paint by lazy {
            HullPaint(
                field = Color(0xFFDCE3E8), text = Color(0xFF0F1822), side = Color(0xFF465666),
                num = Color(0xFF0B5CB8), sign = Color(0xFF465666), live = Color(0xFFE5381B),
                liveInk = Color(0xFFFFFFFF), app = Color(0xFF54687B), appInk = Color(0xFFFFFFFF),
                edge = Color(0xFF1D2C3C), line = Color(0xFFA9B7C3), spine = Color(0xFF8396A7),
                voice = Color(0xFF54687B), voiceInk = Color(0xFFFFFFFF), shift = Color(0xFF1D2C3C),
                shiftInk = Color(0xFFFFFFFF), corner = Color(0xFF1D2C3C), cornerInk = Color(0xFFFFFFFF),
                tab = Color(0xFF54687B), tabInk = Color(0xFFFFFFFF), space = Color(0xFF1D2C3C),
                stop = Color(0xFF54687B), delete = Color(0xFF54687B), deleteInk = Color(0xFFFFFFFF),
                cell = Color(0xFFA9B7C3), cellInk = Color(0xFF0F1822), word = Color(0xFF0F1822),
                nav = Color(0xFF1D2C3C), navInk = Color(0xFFFFFFFF), paste = Color(0xFF1D2C3C),
                pasteInk = Color(0xFFFFFFFF), held = Color(0xFF1D2C3C), heldInk = Color(0xFFFFFFFF),
                dim = Color(0xFFA3B0BB), dimHint = Color(0xFFC2CCD4), on = Color(0xFF0B5CB8),
                onInk = Color(0xFFFFFFFF), latch = Color(0xFF0B5CB8), latchInk = Color(0xFFFFFFFF),
                listen = Color(0xFF0B5CB8), work = Color(0xFFE5381B),
                halo = Color(0xFFDCE3E8),
            )
        }
        override fun scene(scale: HullScale) = DaylightScene(scale)
    },
    /** Vaporwave on Windows 95: the sun, the grid, palms, and grey bevelled buttons. */
    VAPOR {
        override val type by lazy {
            HullType(
                words = "Jersey15-Regular", wordScale = 1.1f, letters = "Tinos-Bold", letterScale = 0.98f,
                digits = "Tinos-Bold", digitScale = 0.98f, sides = Face.LETTER,
            )
        }
        override val paint by lazy {
            HullPaint(
                field = Color(0xFF160A45), text = Color(0xFFFFFFFF), side = Color(0xFFB4ABFF),
                num = Color(0xFF01CDFE), sign = Color(0xFFFFFB96), live = Color(0xFFFF71CE),
                app = Color(0xFF008080), appInk = Color(0xFFFFFFFF), edge = Color(0xFF000080),
                line = Color(0xFF000080), spine = Color(0xFF008080), voice = Color(0xFF008080),
                voiceInk = Color(0xFFFFFFFF), shift = Color(0xFF008080), corner = Color(0xFFC0C0C0),
                tab = Color(0xFFC0C0C0), tabInk = Color(0xFF000000), space = Color(0xFFC0C0C0),
                stop = Color(0xFF808080), delete = Color(0xFFC0C0C0), cell = Color(0xFFC0C0C0),
                cellInk = Color(0xFF000000), word = Color(0xFF000000), nav = Color(0xFFC0C0C0),
                navInk = Color(0xFF000080), paste = Color(0xFFC0C0C0), held = Color(0xFFC0C0C0),
                dim = Color(0xFF8E7FC0), dimHint = Color(0xFF6A56A8), on = Color(0xFFC0C0C0),
                latch = Color(0xFF01CDFE), listen = Color(0xFF01CDFE), work = Color(0xFFFF71CE),
                liveInk = Color(0xFF1B0033), shiftInk = Color(0xFFFFFFFF), cornerInk = Color(0xFF000000),
                deleteInk = Color(0xFF000000), pasteInk = Color(0xFF000000), heldInk = Color(0xFF000000),
                onInk = Color(0xFF000000), latchInk = Color(0xFF000033), pad = Color(0xFFFFFFFF),
                pasteOff = Color(0xFF6A6A6A), halo = Color(0xFF160A45), labelHalo = Color(0xFF003C40),
            )
        }
        override val dress get() = HullDress.WINDOWS
        override fun scene(scale: HullScale) = VaporScene(scale)
    };

    /** Its name on the board. */
    internal open val title get() = name
    internal abstract val type: HullType
    internal abstract val paint: HullPaint

    /** What the solid parts are made of. */
    internal open val dress: HullDress get() = HullDress.PLAIN

    /** What moves behind the letters. */
    internal abstract fun scene(scale: HullScale): HullScene

    /** The look after this one, for stepping through them. */
    val next: HullLook get() = entries[(ordinal + 1) % entries.size]

    companion object {
        val Default = OPS

        /** The look that took the place of one with the stored [name], or null when that one still exists. */
        fun renamed(name: String): HullLook? = when (name) {
            "REACTOR" -> MATRIX
            "FURNACE" -> HOTROD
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
    /** Drawn round letters, digits and signs, so that what moves behind them never touches them. */
    val halo: Color,
    /** The same round words on the frame, for a look with a pattern there. */
    val labelHalo: Color? = null,
    /** The word that space will fix stands on a block of [live], instead of being set in it. */
    val hasSlab: Boolean = false,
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
    /** The face of the suggestions beside the middle one. */
    val sides: Face = Face.WORD,
    /** Leans the drawn signs over, in degrees, to go with slanted letters. */
    val signSkew: Float = 0f,
)

/** A look, ready to draw with. */
internal class HullStyle(val look: HullLook, assets: AssetManager) {
    val paint = look.paint
    val type = look.type
    val dress = look.dress
    val words = family(assets, type.words)
    val letters = family(assets, type.letters)
    val digits = family(assets, type.digits)

    private companion object {
        const val FONTS = "ime/theme/org.florisboard.themes/fonts"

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
