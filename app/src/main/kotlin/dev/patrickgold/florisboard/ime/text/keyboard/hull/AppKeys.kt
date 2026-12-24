package dev.patrickgold.florisboard.ime.text.keyboard.hull

import dev.patrickgold.florisboard.ime.editor.FlorisEditorInfo
import dev.patrickgold.florisboard.ime.keyboard.AbstractKeyData
import dev.patrickgold.florisboard.ime.keyboard.ComputingEvaluator
import dev.patrickgold.florisboard.ime.keyboard.KeyData
import dev.patrickgold.florisboard.ime.nlp.shared.FieldRecall
import dev.patrickgold.florisboard.ime.nlp.shared.FieldRecallState
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.key.KeyType
import dev.patrickgold.florisboard.ime.text.keyboard.MultiTextKeyData
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One of the hull's three app keys: what it says and what it sends. */
internal data class AppKey(val label: String, val data: KeyData)

/**
 * What the hull's three app keys do in each app. An app without a set of its own gets the editing
 * keys, which work in any text field.
 *
 * Slot 0 sits right below the space bar, where a tap meant for space can land. Whatever goes there
 * must not be able to delete or select text.
 */
internal object AppKeys {
    const val SLOTS = 3

    private fun command(code: Int, label: String) =
        AppKey(label, TextKeyData(type = KeyType.SYSTEM_GUI, code = code, label = label))

    private val EDITING = listOf(
        AppKey("SPACE", TextKeyData.SPACE),
        AppKey("UNDO", TextKeyData.UNDO),
        AppKey("PASTE", TextKeyData.CLIPBOARD_PASTE),
    )

    private val TERMINAL = listOf(
        AppKey("~/", MultiTextKeyData(codePoints = intArrayOf('~'.code, '/'.code), label = "~/")),
        command(KeyCode.TERMINAL_HISTORY, "CTRL R"),
        command(KeyCode.TERMINAL_INTERRUPT, "CTRL C"),
    )

    private val SAMSARA = listOf(
        command(KeyCode.INSERT_LAST_PLATE, "LAST PLATE"),
        command(KeyCode.INSERT_DATE, "TODAY"),
        AppKey("CAPS", TextKeyData.CAPS_LOCK),
    )

    fun forPackage(packageName: String?): List<AppKey> {
        val name = packageName?.lowercase() ?: return EDITING
        return when {
            name.startsWith("com.termux") -> TERMINAL
            LastPlate.isSamsara(name) -> SAMSARA
            else -> EDITING
        }
    }
}

/**
 * A key whose meaning follows the focused app, by its [slot] in [AppKeys]. In a layout file:
 * `{ "$": "app_key", "slot": 0 }`.
 */
@Serializable
@SerialName("app_key")
internal data class AppKeyData(val slot: Int) : AbstractKeyData {
    override fun compute(evaluator: ComputingEvaluator): KeyData? =
        AppKeys.forPackage(evaluator.editorInfo.packageName).getOrNull(slot)?.data?.compute(evaluator)

    override fun asString(isForDisplay: Boolean): String = ""
}

/**
 * The last vehicle plate typed in Samsara, for its LAST PLATE key. Kept in memory only; until one
 * has been typed, the plate Sam enters most (from the build's field recall list) stands in.
 */
internal object LastPlate {
    /** Samsara plates: three letters and four digits, e.g. VVM2589. */
    private val PLATE = Regex("""\b[A-Za-z]{3}\d{4}\b""")

    @Volatile
    private var last: String? = null

    fun isSamsara(packageName: String?): Boolean = packageName?.lowercase()?.contains("samsara") == true

    /** The last plate written out in [text], in capitals, or null. */
    fun lastIn(text: CharSequence): String? = PLATE.findAll(text).lastOrNull()?.value?.uppercase()

    fun observe(packageName: String?, text: CharSequence) {
        if (isSamsara(packageName)) lastIn(text)?.let { last = it }
    }

    fun recall(packageName: String?): String? =
        last ?: FieldRecall.lookup(packageName, FieldRecallState.ALL_FIELDS, "", limit = RECALL_DEPTH)
            .firstNotNullOfOrNull { lastIn(it.entry) }

    private const val RECALL_DEPTH = 50
}

/** Whether the app takes raw keys, as Termux does. The hull's dock then has MOD, ESC and CTRL. */
internal val FlorisEditorInfo.isTerminal: Boolean
    get() = isRawInputEditor || packageName?.startsWith("com.termux") == true

/**
 * A key that is one thing in a terminal and another, or nothing at all, everywhere else. In a layout
 * file: `{ "$": "terminal_selector", "terminal": { … }, "default": { … } }`.
 */
@Serializable
@SerialName("terminal_selector")
internal data class TerminalSelector(
    val terminal: AbstractKeyData? = null,
    val default: AbstractKeyData? = null,
) : AbstractKeyData {
    fun pick(isTerminal: Boolean): AbstractKeyData? = if (isTerminal) terminal else default

    override fun compute(evaluator: ComputingEvaluator): KeyData? =
        pick(evaluator.editorInfo.isTerminal)?.compute(evaluator)

    override fun asString(isForDisplay: Boolean): String = ""
}
