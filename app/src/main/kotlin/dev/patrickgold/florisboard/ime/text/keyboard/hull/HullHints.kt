package dev.patrickgold.florisboard.ime.text.keyboard.hull

import dev.patrickgold.florisboard.ime.keyboard.KeyData
import dev.patrickgold.florisboard.ime.popup.PopupMapping
import dev.patrickgold.florisboard.ime.text.keyboard.TextKey
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData

/**
 * What holding a letter or a mark of the hull types: one digit or sign per key, two for a few
 * of them, and nothing for the keys that have none. Only signs Sam really types are here. The rest are on the symbol pages.
 */
internal object HullHints : HoldSigns(
    keys = "qwertyuiop" + "asdfghjkl" + "zxcv" + ",.'-?|",
    plain = "1234567890" + "%$()-_+*&" + "=!#~" + ";?\"~!\\",
    shifted = "!@#$%^&*()" + "  []-_=| " + "<>{}" + "      ",
    second = mapOf('q' to '!', '.' to '!', '-' to '_'),
) {
    /**
     * The signs on the plates of [dev.patrickgold.florisboard.ime.keyboard.BoardShape.DECK], as in Sam's picture. The
     * digits are what sliding aside gives there, and what the plates show with Shift.
     */
    val Deck = HoldSigns(
        keys = "qwertyuiop" + "asdfghjkl" + "zxcvbnm" + ",.'-",
        plain = "!@#$%^&*()" + "'\":;-+=_~" + "?/\\|<>`" + ";?\"~",
        shifted = "1234567890" + "  []     " + "  {}   " + "    ",
        second = "qwertyuiop".zip("1234567890").toMap() + mapOf('.' to '!', '-' to '_'),
    )
}

/** Which signs holding a key types: [keys] and [plain] go together sign by sign, and so does [shifted]. */
internal open class HoldSigns(
    private val keys: String,
    private val plain: String,

    /** With Shift pressed by hand. A blank keeps the plain sign. */
    private val shifted: String,

    /**
     * A second character, for sliding aside while holding. To the left on the right half of the board and to the
     * right on the left half, so that the thumb moves inwards. On the classic board, too, the full stop had ! on its left.
     */
    private val second: Map<Char, Char>,
) {
    fun second(key: Char): Char? = second[key]

    fun plain(key: Char): Char? = plain.getOrNull(keys.indexOf(key))

    fun shifted(key: Char): Char? = shifted.getOrNull(keys.indexOf(key))?.takeIf { it != ' ' }

    fun applyTo(key: TextKey) {
        val letter = (key.data as? KeyData)?.code?.takeIf { it > 0 }?.toChar() ?: return
        key.computedSymbolHint = plain(letter)?.let(::sign)
        key.computedShiftHint = shifted(letter)?.let(::sign)
        key.computedSecondHint = second(letter)?.let(::sign)
    }

    private fun sign(c: Char) = TextKeyData(code = c.code, label = c.toString())

    /** The hull drops accents and other extras from its popups; only Enter keeps its strip. */
    fun popupsOf(mapping: PopupMapping): PopupMapping =
        mapping.mapValues { (_, popups) -> popups.filterKeys { it == ENTER } }

    private companion object {
        const val ENTER = "~enter"
    }
}
