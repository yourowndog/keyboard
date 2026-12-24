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
 * The hull board's looks. Each has its own paint and typeface; where things are, and what a colour
 * means, is the same in all of them.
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
            )
        }
    },
    /** Teal and chartreuse. */
    REACTOR {
        override val type by lazy {
            HullType(
                words = "ChakraPetch-SemiBold", wordScale = 0.8f, letters = "ChakraPetch-Bold", letterScale = 0.9f,
                digits = "ChakraPetch-Bold", digitScale = 0.92f, digitMiddle = 0.381f,
            )
        }
        override val paint by lazy {
            HullPaint(
                field = Color(0xFF000000), text = Color(0xFFE3F7EE), side = Color(0xFF8ED8C2),
                num = Color(0xFF4FB8F0), sign = Color(0xFF5CC2AB), live = Color(0xFFD6F23C),
                app = Color(0xFF17665D), appInk = Color(0xFFE3F7EE), edge = Color(0xFF8ED8C2),
                line = Color(0xFF0F3F3D), spine = Color(0xFF17665D), voice = Color(0xFF17665D),
                voiceInk = Color(0xFFE3F7EE), shift = Color(0xFF8ED8C2), corner = Color(0xFF17665D),
                cornerInk = Color(0xFFE3F7EE), tab = Color(0xFF0F3F3D), tabInk = Color(0xFFE3F7EE),
                space = Color(0xFF8ED8C2), stop = Color(0xFF17665D), delete = Color(0xFF2F8D80),
                cell = Color(0xFF0F3F3D), cellInk = Color(0xFF8ED8C2), word = Color(0xFFB5E6D6),
                nav = Color(0xFF17665D), navInk = Color(0xFFE3F7EE), paste = Color(0xFF8ED8C2),
                held = Color(0xFF17665D), dim = Color(0xFF2E6B62), dimHint = Color(0xFF0F3F3D),
                on = Color(0xFFFFFFFF), latch = Color(0xFF4FB8F0), listen = Color(0xFF4FB8F0),
                work = Color(0xFF8ED8C2),
            )
        }
    },
    /** Oxblood and amber. */
    FURNACE {
        override val type by lazy {
            HullType(
                words = "Teko-SemiBold", wordScale = 1.12f, letters = "Teko-SemiBold", letterScale = 1.04f, drop = -2f,
            )
        }
        override val paint by lazy {
            HullPaint(
                field = Color(0xFF000000), text = Color(0xFFFFE7D1), side = Color(0xFFE8A07E),
                num = Color(0xFFF2A0A0), sign = Color(0xFFE0714A), live = Color(0xFFFFB52E),
                app = Color(0xFF6E1F1E), appInk = Color(0xFFFFE7D1), edge = Color(0xFFC9472B),
                line = Color(0xFF4A1518), spine = Color(0xFF6E1F1E), voice = Color(0xFF6E1F1E),
                voiceInk = Color(0xFFFFE7D1), shift = Color(0xFF8C2A20), shiftInk = Color(0xFFFFE7D1),
                corner = Color(0xFF8C2A20), cornerInk = Color(0xFFFFE7D1), tab = Color(0xFF4A1518),
                tabInk = Color(0xFFFFE7D1), space = Color(0xFFC9472B), stop = Color(0xFF8C2A20),
                delete = Color(0xFFA63A26), deleteInk = Color(0xFFFFE7D1), cell = Color(0xFF4A1518),
                cellInk = Color(0xFFFFB48A), word = Color(0xFFFFCFB0), nav = Color(0xFF6E1F1E),
                navInk = Color(0xFFFFE7D1), paste = Color(0xFFE0633C), held = Color(0xFF8C2A20),
                dim = Color(0xFF85423A), dimHint = Color(0xFF4A1518), on = Color(0xFFFFFFFF),
                latch = Color(0xFFFFE7D1), listen = Color(0xFFFFB52E), work = Color(0xFFFFB48A),
            )
        }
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
            )
        }
    },
    /** Indigo, with pink and cyan. */
    DEEP {
        override val type by lazy {
            HullType(
                words = "Dosis-ExtraBold", wordScale = 0.94f, letters = "Dosis-ExtraBold", letterScale = 0.94f,
                hasDottedZero = true,
            )
        }
        override val paint by lazy {
            HullPaint(
                field = Color(0xFF0B0838), text = Color(0xFFECEBFF), side = Color(0xFFB4ABFF),
                num = Color(0xFF5CE1E6), sign = Color(0xFF9C94F0), live = Color(0xFFFF5D8F),
                app = Color(0xFF372C94), appInk = Color(0xFFECEBFF), edge = Color(0xFF5A4CD0),
                line = Color(0xFF241C66), spine = Color(0xFF372C94), voice = Color(0xFF372C94),
                voiceInk = Color(0xFFECEBFF), shift = Color(0xFF4539B0), shiftInk = Color(0xFFECEBFF),
                corner = Color(0xFF372C94), cornerInk = Color(0xFFECEBFF), tab = Color(0xFF241C66),
                tabInk = Color(0xFFECEBFF), space = Color(0xFF5CE1E6), stop = Color(0xFF5A4CD0),
                delete = Color(0xFF5A4CD0), deleteInk = Color(0xFFECEBFF), cell = Color(0xFF241C66),
                cellInk = Color(0xFFB4ABFF), word = Color(0xFFECEBFF), nav = Color(0xFF372C94),
                navInk = Color(0xFFECEBFF), paste = Color(0xFF5CE1E6), held = Color(0xFF5A4CD0),
                dim = Color(0xFF5048A0), dimHint = Color(0xFF2A2175), on = Color(0xFFFFFFFF),
                latch = Color(0xFF5CE1E6), listen = Color(0xFF5CE1E6), work = Color(0xFFFF5D8F),
            )
        }
    };

    internal abstract val type: HullType
    internal abstract val paint: HullPaint

    /** The look after this one, for stepping through them. */
    val next: HullLook get() = entries[(ordinal + 1) % entries.size]

    companion object {
        val Default = OPS
    }
}

/**
 * What a look is painted in, by what a colour is for. Flat and opaque only: nothing shines through.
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
    /** The face's zero has a dot in it and looks like an 8 on a phone: a narrowed O stands in. */
    val hasDottedZero: Boolean = false,
)

/** A look, ready to draw with. */
internal class HullStyle(val look: HullLook, assets: AssetManager) {
    val paint = look.paint
    val type = look.type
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
