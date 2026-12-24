package dev.patrickgold.florisboard.ime.text.keyboard.hull

import dev.patrickgold.florisboard.ime.popup.PopupMapping
import dev.patrickgold.florisboard.ime.text.keyboard.AutoTextKeyData
import dev.patrickgold.florisboard.ime.text.keyboard.TextKey
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData

/**
 * What holding a letter of the hull types: one digit or sign per key, and nothing for the keys that
 * have none. Only signs Sam really types are here. The rest are on the symbol pages.
 */
internal object HullHints {
    private val LETTERS = "qwertyuiop" + "asdfghjkl" + "zxcv"
    private val PLAIN = "1234567890" + "'\"()-_+*&" + "?!#~"

    /** With Shift pressed by hand. A blank keeps the plain sign. */
    private val SHIFTED = "!@#$%^&*()" + "'\"[]-_=| " + "<>{}"

    fun plain(letter: Char): Char? = PLAIN.getOrNull(LETTERS.indexOf(letter))

    fun shifted(letter: Char): Char? = SHIFTED.getOrNull(LETTERS.indexOf(letter))?.takeIf { it != ' ' }

    fun applyTo(key: TextKey) {
        val letter = (key.data as? AutoTextKeyData)?.code?.toChar() ?: return
        key.computedSymbolHint = plain(letter)?.let(::sign)
        key.computedShiftHint = shifted(letter)?.let(::sign)
    }

    private fun sign(c: Char) = TextKeyData(code = c.code, label = c.toString())

    /** The hull drops accents and other extras from its popups; only Enter keeps its strip. */
    fun popupsOf(mapping: PopupMapping): PopupMapping =
        mapping.mapValues { (_, popups) -> popups.filterKeys { it == ENTER } }

    private const val ENTER = "~enter"
}
