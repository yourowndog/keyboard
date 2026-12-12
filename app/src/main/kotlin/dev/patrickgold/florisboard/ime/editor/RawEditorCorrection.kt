package dev.patrickgold.florisboard.ime.editor

/**
 * Rules for autocorrect in raw input editors (terminals such as Termux, inputType=NULL).
 *
 * A terminal line is a command or a prompt to a CLI tool, not prose. The suggestion engine ranks
 * proper nouns and acronyms from the dictionary ("adb" -> "ADB", "cli" -> "CLI", "artemis" ->
 * "Artemis"), which is right in a chat app and wrong in a shell, where case is meaning. The
 * keyboard also cannot read the terminal's text back, so the user cannot see a correction coming
 * and (before the raw undo below) could not take one back with backspace.
 *
 * Pure functions so the policy is unit tested without an InputConnection.
 */
object RawEditorCorrection {
    private val shellChars = "/\\|&;<>$`*~=%{}[]()'\"".toSet()

    /** An apostrophe between letters is prose (`it's`, `don't`), not shell quoting. */
    private val inWordApostrophe = Regex("""(?<=\p{L})['’](?=\p{L})""")
    private val flag = Regex("""(^|\s)-{1,2}\S""")
    private val relativePath = Regex("""(^|\s)\.{1,2}\S""")
    private val digit = Regex("""\d""")

    /**
     * True only when [line] (what has been typed since the last Enter) is ordinary prose. Any hint
     * of shell syntax, a leading flag or path, or a line still on its first word disqualifies it.
     */
    fun lineIsCorrectable(line: String): Boolean {
        val prose = line.replace(inWordApostrophe, "")
        if (prose.isBlank()) return false
        // Still typing the first word of the line: that is the command name.
        if (prose.trimStart().none { it == ' ' }) return false
        if (prose.any { it in shellChars }) return false
        if (flag.containsMatchIn(prose)) return false
        if (relativePath.containsMatchIn(prose)) return false
        if (digit.containsMatchIn(prose)) return false
        return true
    }

    fun wordIsCorrectable(word: String): Boolean = word.length >= 2 && word.all { it.isLetter() }

    /**
     * Whether the engine's [corrected] form may replace what the user [typed]. A terminal never
     * gets a capital the user did not type, and never a change that is only a change of case.
     */
    fun acceptsCorrection(typed: String, corrected: String): Boolean {
        if (corrected.isEmpty() || corrected == typed) return false
        if (corrected.equals(typed, ignoreCase = true)) return false
        val typedCapitals = typed.count { it.isUpperCase() }
        val correctedCapitals = corrected.count { it.isUpperCase() }
        if (correctedCapitals > typedCapitals) return false
        return true
    }
}
