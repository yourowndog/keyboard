/*
 * Copyright (C) 2022-2025 The FlorisBoard Contributors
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

package dev.patrickgold.florisboard.ime.editor

import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.text.TextUtils
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.inputmethod.InputConnection
import dev.patrickgold.florisboard.FlorisImeService
import dev.patrickgold.florisboard.ime.nlp.BreakIteratorGroup
import dev.patrickgold.florisboard.ime.text.composing.Composer
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.florisboard.lib.ext.ExtensionComponentName
import dev.patrickgold.florisboard.nlpManager
import dev.patrickgold.florisboard.subtypeManager
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.florisboard.lib.kotlin.guardedByLock
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min

enum class OperationUnit {
    CHARACTERS,
    WORDS;
}

enum class OperationScope {
    BEFORE_CURSOR,
    AFTER_CURSOR;
}

/**
 * Pure monotonic editor-session fence. Bumped whenever the editor session changes identity
 * (start input, non-restart start input view, finish input, reset) so asynchronous work that
 * captured an earlier value (autocorrect, glide, voice, agent actions) can detect that the field
 * it was computed for is gone and refuse to commit into whatever editor is live now.
 */
class EditorSessionFence(initial: Long = 0L) {
    private val generation = AtomicLong(initial)
    private val _flow = MutableStateFlow(initial)
    val flow: StateFlow<Long> = _flow.asStateFlow()

    fun current(): Long = generation.get()

    fun advance(): Long {
        val next = generation.incrementAndGet()
        _flow.update { current -> maxOf(current, next) }
        return next
    }

    fun matches(expectedGeneration: Long): Boolean = generation.get() == expectedGeneration

    inline fun commitIfMatches(expectedGeneration: Long, commit: () -> Boolean): Boolean {
        if (!matches(expectedGeneration)) return false
        return commit()
    }
}

@Suppress("BlockingMethodInNonBlockingContext")
abstract class AbstractEditorInstance(context: Context) {
    companion object {
        private const val NumCharsBeforeCursor: Int = 256
        private const val NumCharsAfterCursor: Int = 128

        private val NEVER_CORRECT_VARIATIONS = setOf(
            InputAttributes.Variation.PASSWORD,
            InputAttributes.Variation.VISIBLE_PASSWORD,
            InputAttributes.Variation.WEB_PASSWORD,
            InputAttributes.Variation.EMAIL_ADDRESS,
            InputAttributes.Variation.WEB_EMAIL_ADDRESS,
            InputAttributes.Variation.URI,
        )
        private const val NumCharsSafeMarginBeforeCursor: Int = 128
        //private const val NumCharsSafeMarginAfterCursor: Int = 0

        private const val CursorUpdateAll: Int =
            InputConnection.CURSOR_UPDATE_MONITOR or InputConnection.CURSOR_UPDATE_IMMEDIATE
        private const val CursorUpdateNone: Int = 0
    }

    private val keyboardManager by context.keyboardManager()
    private val subtypeManager by context.subtypeManager()
    private val nlpManager by context.nlpManager()
    private val scope = MainScope()
    protected val breakIterators = BreakIteratorGroup()

    private val sessionFence = EditorSessionFence()
    val sessionGenerationFlow: StateFlow<Long> = sessionFence.flow

    fun currentSessionGeneration(): Long = sessionFence.current()

    /** Advances the session fence and returns the new generation. */
    protected fun advanceSessionGeneration(): Long = sessionFence.advance()

    private val _activeInfoFlow = MutableStateFlow(FlorisEditorInfo.Unspecified)
    val activeInfoFlow = _activeInfoFlow.asStateFlow()
    inline var activeInfo: FlorisEditorInfo
        get() = activeInfoFlow.value
        private set(v) {
            _activeInfoFlow.value = v
        }

    private val _activeCursorCapsModeFlow = MutableStateFlow(InputAttributes.CapsMode.NONE)
    val activeCursorCapsModeFlow = _activeCursorCapsModeFlow.asStateFlow()
    inline var activeCursorCapsMode: InputAttributes.CapsMode
        get() = activeCursorCapsModeFlow.value
        private set(v) {
            _activeCursorCapsModeFlow.value = v
        }

    private val _activeContentFlow = MutableStateFlow(EditorContent.Unspecified)
    val activeContentFlow = _activeContentFlow.asStateFlow()
    inline var activeContent: EditorContent
        get() = expectedContent() ?: activeContentFlow.value
        private set(v) {
            _activeContentFlow.value = v
        }
    protected val expectedContentQueue = ExpectedContentQueue()
    private val _lastCommitPosition = LastCommitPosition()
    val lastCommitPosition
        get() = LastCommitPosition(_lastCommitPosition)
    protected var autoCorrectUndoState: AutoCorrectUndoState? = null

    /** The word the last undo put back. Autocorrect leaves it alone, see [RestoredWord]. */
    @Volatile
    var restoredWord: RestoredWord? = null
        protected set

    fun expectedContent(): EditorContent? {
        return runBlocking { expectedContentQueue.peekNewestOrNull() }
    }

    private fun currentInputConnection() = FlorisImeService.currentInputConnection()

    open fun handleStartInput(editorInfo: FlorisEditorInfo) {
        advanceSessionGeneration()
        activeInfo = editorInfo
        activeCursorCapsMode = editorInfo.initialCapsMode
        activeContent = EditorContent.Unspecified
        currentInputConnection()?.requestCursorUpdates(CursorUpdateAll)
    }

    open fun handleStartInputView(editorInfo: FlorisEditorInfo, isRestart: Boolean) {
        if (isRestart) {
            reset() // Just to make sure our state is correct after a restart (also advances the fence)
        } else {
            advanceSessionGeneration()
        }
        val ic = currentInputConnection()
        activeInfo = editorInfo
        var selection = editorInfo.initialSelection
        if (ic == null || selection.isNotValid || editorInfo.isRawInputEditor) {
            activeCursorCapsMode = InputAttributes.CapsMode.NONE
            activeContent = EditorContent.Unspecified
            keyboardManager.reevaluateInputShiftState()
            return
        }

        // Get text (ignore initial text of EditorInfo because some apps like to provide an old or invalid state)
        val textBeforeSelection = ic.getTextBeforeCursor(NumCharsBeforeCursor, 0) ?: ""
        val textAfterSelection = ic.getTextAfterCursor(NumCharsAfterCursor, 0) ?: ""
        val selectedText = ic.getSelectedText(0) ?: ""

        // Adjust initial selection issues as some apps like to do everything but provide the correct initial selection
        if (selection.length != selectedText.length) {
            selection = EditorRange(textBeforeSelection.length, textBeforeSelection.length + selectedText.length)
        } else if (selection.start > 0 || selection.end > 0) {
            if (textBeforeSelection.isEmpty() && textAfterSelection.isEmpty() && selectedText.isEmpty()) {
                selection = EditorRange(0, 0)
            }
        }

        scope.launch {
            val content = generateContent(
                editorInfo,
                selection,
                textBeforeSelection,
                textAfterSelection,
                selectedText,
            )
            activeCursorCapsMode = content.cursorCapsMode()
            activeContent = content
            keyboardManager.reevaluateInputShiftState()
            ic.setComposingRegion(content.composing)
        }
    }

    protected fun handleMassSelectionUpdate(newSelection: EditorRange, composing: EditorRange) {
        activeCursorCapsMode = InputAttributes.CapsMode.NONE
        activeContent = EditorContent.selectionOnly(newSelection)
        if (composing.isValid) {
            currentInputConnection()?.setComposingRegion(EditorRange.Unspecified)
        }
        _lastCommitPosition.handleUpdateSelection(newSelection)
    }

    open fun handleSelectionUpdate(oldSelection: EditorRange, newSelection: EditorRange, composing: EditorRange) {
        val ic = currentInputConnection()
        val editorInfo = activeInfo
        if (ic == null || newSelection.isNotValid || editorInfo.isRawInputEditor) {
            activeCursorCapsMode = InputAttributes.CapsMode.NONE
            activeContent = EditorContent.Unspecified
            keyboardManager.reevaluateInputShiftState()
            return
        }

        _lastCommitPosition.handleUpdateSelection(newSelection)
        val expected = runBlocking {
            expectedContentQueue.popUntilOrNull {
                it.selection == newSelection && it.composing == composing &&
                    it.textBeforeSelection.length >= NumCharsSafeMarginBeforeCursor.coerceAtMost(it.selection.start)
            }
        }
        if (expected != null) {
            activeCursorCapsMode = expected.cursorCapsMode()
            activeContent = expected
            keyboardManager.reevaluateInputShiftState()
            return
        }

        // Get Text
        val textBeforeSelection =
            if (newSelection.start > 0) ic.getTextBeforeCursor(NumCharsBeforeCursor, 0) ?: "" else ""
        val textAfterSelection = ic.getTextAfterCursor(NumCharsAfterCursor, 0) ?: ""
        val selectedText = if (newSelection.isSelectionMode) ic.getSelectedText(0) ?: "" else ""

        scope.launch {
            val content = generateContent(
                editorInfo,
                newSelection,
                textBeforeSelection,
                textAfterSelection,
                selectedText,
            )
            activeCursorCapsMode = content.cursorCapsMode()
            activeContent = content
            keyboardManager.reevaluateInputShiftState()
            if (content.composing != composing) {
                ic.setComposingRegion(content.composing)
            }
        }
    }

    open fun handleFinishInputView() {
        reset()
    }

    open fun handleFinishInput() {
        reset() // advances the session fence
        currentInputConnection()?.requestCursorUpdates(CursorUpdateNone)
    }

    protected open fun reset() {
        advanceSessionGeneration()
        rawResetBuffers()
        activeInfo = FlorisEditorInfo.Unspecified
        activeCursorCapsMode = InputAttributes.CapsMode.NONE
        activeContent = EditorContent.Unspecified
        runBlocking { expectedContentQueue.clear() }
        _lastCommitPosition.reset()
        autoCorrectUndoState = null
        restoredWord = null
    }

    // ---------------------------------------------------------------------------------------
    // Raw-editor (terminal) autocorrect
    //
    // Terminals -- Termux above all -- report inputType=NULL, so isRichInputEditor is false and
    // setComposingRegion is never called. The correction pipeline is fed by the composing region,
    // so it never sees a word: in 63 days of harvest, 120,141 commits in Termux produced zero
    // corrections, and 275 of the 424 surviving instances of common typos happened there.
    //
    // We cannot use a composing region here -- terminals do not handle composing text, which is
    // why they report NULL in the first place. Instead we keep our own word and line buffers,
    // drive the suggestion pipeline from them, and apply a correction with an explicit
    // deleteSurroundingText + commitText. This mirrors the raw-editor glide fix in
    // TextKeyboardLayout: terminals accept committed text fine, only composing is off-limits.
    //
    // Line-shape suppression is the safety mechanism. A shell command must never be rewritten,
    // so correction is refused on any line carrying shell syntax, on the first word of a line
    // (the command name), and on any token that is not purely alphabetic.
    // ---------------------------------------------------------------------------------------

    private val rawWord = StringBuilder()
    private val rawLine = StringBuilder()

    protected fun rawResetBuffers() {
        rawWord.setLength(0)
        rawLine.setLength(0)
        rawRevert = null
    }

    /**
     * Active composing token for auto-commit fencing: the editor's composing region in rich
     * editors, or the locally-tracked [rawWord] buffer in raw editors (which expose no composing
     * region).
     */
    fun currentComposingToken(): String =
        if (activeInfo.isRawInputEditor) rawWord.toString() else activeContent.composingText.toString()

    /** Overridden by [EditorInstance] to consult the user preference. Off by default. */
    protected open fun rawAutoCorrectEnabled(): Boolean = false

    private fun rawLineIsCorrectable(): Boolean = RawEditorCorrection.lineIsCorrectable(rawLine.toString())

    private fun rawWordIsCorrectable(): Boolean = RawEditorCorrection.wordIsCorrectable(rawWord.toString())

    /**
     * The last raw auto-correction, kept until anything else reaches the terminal, so the next
     * backspace can take it back. The terminal's text cannot be read, so the rich-editor undo
     * (which checks the text before the cursor) never fires there.
     */
    private data class RawRevert(val corrected: String, val original: String, val separator: String)
    private var rawRevert: RawRevert? = null

    /**
     * Undo the raw auto-correction that was just committed: delete "corrected + separator" and
     * put back "typed + separator". Returns false when there is nothing to undo, so the caller
     * deletes one character as usual.
     */
    protected fun rawTryRevertAutoCorrect(): Boolean {
        if (!activeInfo.isRawInputEditor) return false
        val revert = rawRevert ?: return false
        rawRevert = null
        val ic = currentInputConnection() ?: return false
        ic.beginBatchEdit()
        ic.deleteSurroundingText(revert.corrected.length + revert.separator.length, 0)
        val ok = ic.commitText(revert.original + revert.separator, 1)
        ic.endBatchEdit()
        if (ok) {
            val keep = max(0, rawLine.length - revert.corrected.length - revert.separator.length)
            rawLine.setLength(keep)
            rawLine.append(revert.original).append(revert.separator)
            rawWord.setLength(0)
            autoCorrectUndoState = null
        }
        return ok
    }

    /** Feed the suggestion pipeline from our own buffers, since there is no composing region. */
    private fun rawSuggest() {
        if (rawWord.isEmpty()) {
            nlpManager.clearSuggestions()
            return
        }
        val line = rawLine.toString()
        val composing = EditorRange(line.length - rawWord.length, line.length)
        nlpManager.suggest(
            subtypeManager.activeSubtype,
            EditorContent(
                text = line,
                offset = 0,
                localSelection = EditorRange.cursor(line.length),
                localComposing = composing,
                localCurrentWord = composing,
            ),
        )
    }

    private fun rawCommitText(ic: InputConnection, text: String): Boolean {
        if (!rawAutoCorrectEnabled()) {
            return ic.commitText(text, 1)
        }
        rawRevert = null
        val isWordSeparator = text.length == 1 && (text == " " || text == "\n" || ".,;:!?".contains(text))
        if (!isWordSeparator) {
            val committed = ic.commitText(text, 1)
            if (!committed) return false
            if (text.length == 1 && text[0].isLetter()) {
                rawWord.append(text)
            } else {
                rawWord.setLength(0)
            }
            rawLine.append(text)
            rawSuggest()
            return true
        }

        val typed = rawWord.toString()
        val corrected = if (rawWordIsCorrectable() && rawLineIsCorrectable()) {
            nlpManager.getAutoCommitCandidate()?.text?.toString()
                ?.takeIf { RawEditorCorrection.acceptsCorrection(typed, it) }
        } else {
            null
        }
        val committed = if (corrected != null && corrected != typed) {
            ic.deleteSurroundingText(typed.length, 0)
            ic.commitText(corrected + text, 1).also { ok ->
                if (ok) {
                    autoCorrectUndoState = AutoCorrectUndoState(
                        correctedText = corrected,
                        originalText = typed,
                    )
                    rawLine.setLength(max(0, rawLine.length - typed.length))
                    rawLine.append(corrected)
                    if (text != "\n") rawRevert = RawRevert(corrected, typed, text)
                }
            }
        } else {
            ic.commitText(text, 1)
        }
        if (committed) {
            rawLine.append(text)
            if (text == "\n") rawLine.setLength(0)
            rawWord.setLength(0)
            nlpManager.clearSuggestions()
        }
        return committed
    }

    /** Keep the raw buffers in step with a backspace. Called from [EditorInstance.deleteBackwards]. */
    protected fun rawHandleBackspace() {
        if (!activeInfo.isRawInputEditor) return
        rawRevert = null
        if (rawWord.isNotEmpty()) rawWord.setLength(rawWord.length - 1)
        if (rawLine.isNotEmpty()) rawLine.setLength(rawLine.length - 1)
        rawSuggest()
    }

    private suspend fun generateContent(
        editorInfo: FlorisEditorInfo,
        selection: EditorRange,
        textBeforeSelection: CharSequence,
        textAfterSelection: CharSequence,
        selectedText: CharSequence,
    ): EditorContent {
        // Calculate offset and local selection
        val offset = selection.start - textBeforeSelection.length
        val localSelection = EditorRange(
            start = textBeforeSelection.length,
            end = textBeforeSelection.length + selectedText.length,
        )

        // Check consistency and exit if necessary
        if (offset < 0 || selection.translatedBy(-offset) != localSelection) {
            return EditorContent.Unspecified
        }

        // Determine local composing word range, if any
        val localCurrentWord =
            if (shouldDetermineComposingRegion(editorInfo) && localSelection.isCursorMode && textBeforeSelection.isNotEmpty()) {
                determineLocalComposing(textBeforeSelection, _lastCommitPosition.pos - offset)
            } else {
                EditorRange.Unspecified
            }
        val localComposing = if (determineComposingEnabled()) localCurrentWord else EditorRange.Unspecified

        // Build and publish text and content
        val text = buildString {
            append(textBeforeSelection)
            append(selectedText)
            append(textAfterSelection)
        }
        return EditorContent(text, offset, localSelection, localComposing, localCurrentWord)
    }

    protected suspend fun EditorContent.generateCopy(
        editorInfo: FlorisEditorInfo = activeInfo,
        selection: EditorRange = this.selection,
        textBeforeSelection: CharSequence = this.textBeforeSelection,
        textAfterSelection: CharSequence = this.textAfterSelection,
        selectedText: CharSequence = this.selectedText,
    ): EditorContent {
        return generateContent(
            editorInfo, selection, textBeforeSelection, textAfterSelection, selectedText
        )
    }

    private fun EditorContent.cursorCapsMode(): InputAttributes.CapsMode {
        return when {
            localSelection.isNotValid -> InputAttributes.CapsMode.NONE
            else -> {
                InputAttributes.CapsMode.fromFlags(
                    TextUtils.getCapsMode(text, localSelection.start, activeInfo.inputAttributes.raw)
                )
            }
        }
    }

    abstract fun determineComposingEnabled(): Boolean

    abstract fun determineComposer(composerName: ExtensionComponentName): Composer

    protected open fun shouldDetermineComposingRegion(editorInfo: FlorisEditorInfo): Boolean {
        return editorInfo.isRichInputEditor &&
            (!editorInfo.inputAttributes.flagTextNoSuggestions || autoCorrectOverridesNoSuggestions(editorInfo))
    }

    /**
     * Some apps ask for no suggestion strip but still ask for correction (the Google search box
     * sends `noSuggestions|autoCorrect`). Honour the correction request, except in fields where
     * rewriting text is never acceptable.
     */
    protected fun autoCorrectOverridesNoSuggestions(editorInfo: FlorisEditorInfo): Boolean {
        val attrs = editorInfo.inputAttributes
        return attrs.flagTextAutoCorrect && attrs.variation !in NEVER_CORRECT_VARIATIONS
    }

    private suspend fun determineLocalComposing(
        textBeforeSelection: CharSequence, localLastCommitPosition: Int
    ): EditorRange {
        return nlpManager.determineLocalComposing(textBeforeSelection, breakIterators, localLastCommitPosition)
    }

    private fun InputConnection.setComposingRegion(composing: EditorRange) {
        if (composing.isValid) {
            this.setComposingRegion(composing.start, composing.end)
        } else {
            this.finishComposingText()
        }
    }

    protected fun setSelection(selection: EditorRange): Boolean {
        if (activeInfo.isRawInputEditor) return false
        val content = activeContent
        if (content.selection == selection) return true
        val ic = currentInputConnection() ?: return false
        ic.beginBatchEdit()
        runBlocking {
            val newContent = content
                .copy(localSelection = selection.translatedBy(-content.offset))
                .generateCopy(selection = selection)
            expectedContentQueue.push(newContent)
            ic.setSelection(selection.start, selection.end)
            ic.setComposingRegion(newContent.composing)
        }
        ic.endBatchEdit()
        return true
    }

    open fun commitChar(char: String): Boolean {
        return commitChar(
            char = char,
            deletePreviousSpace = false,
            insertSpaceBeforeChar = false,
            insertSpaceAfterChar = false,
        )
    }

    protected fun commitChar(
        char: String,
        deletePreviousSpace: Boolean,
        insertSpaceBeforeChar: Boolean,
        insertSpaceAfterChar: Boolean,
    ): Boolean {
        val content = activeContent
        val selection = content.selection
        val isSingleChar = runBlocking {
            breakIterators.measureUChars(char, 1, subtypeManager.activeSubtype.primaryLocale)
        } == char.length
        if (!isSingleChar || selection.isNotValid || selection.isSelectionMode || activeInfo.isRawInputEditor) {
            return commitTextInternal(char)
        }
        val ic = currentInputConnection() ?: return false
        val composer = determineComposer(subtypeManager.activeSubtype.composer)
        val previous = content.textBeforeSelection.takeLast(composer.toRead.coerceAtLeast(if (deletePreviousSpace) 1 else 0))
        val (tempRm, tempText) = composer.getActions(previous, char)
        val rm = if (deletePreviousSpace && previous.isNotEmpty() && previous.last() == ' ') tempRm + 1 else tempRm
        val finalText = buildString(tempText.length + 2) {
            if (insertSpaceBeforeChar) append(' ')
            append(tempText)
            if (insertSpaceAfterChar) append(' ')
        }
        if (rm <= 0) {
            commitTextInternal(finalText)
        } else runBlocking {
            ic.beginBatchEdit()
            val newSelection = EditorRange.cursor(selection.start - rm + finalText.length)
            val newContent = content.generateCopy(
                selection = newSelection,
                textBeforeSelection = buildString {
                    append(content.textBeforeSelection.dropLast(rm))
                    append(finalText)
                },
                selectedText = "",
            )
            expectedContentQueue.push(newContent)
            // Utilize composing region to replace previous chars without using delete. This avoids flickering in the
            // target editor and improves the UX
            ic.setComposingRegion(content.selection.start - rm, content.selection.start)
            ic.setComposingText(finalText, 1)
            // Now set the proper composing region we expect
            ic.setComposingRegion(newContent.composing)
            ic.endBatchEdit()
        }
        return true
    }

    open fun commitText(text: String): Boolean = commitTextInternal(text)


    private fun commitTextInternal(text: String): Boolean {
        val ic = currentInputConnection() ?: return false
        val content = activeContent
        val selection = content.selection
        ic.beginBatchEdit()
        var committed = false

        if (activeInfo.isRawInputEditor) {
            ic.finishComposingText()
            committed = rawCommitText(ic, text)
        } else runBlocking {
            // Check if we're committing a word separator AND there's a composing word to autocorrect
            val composingText = content.composingText
            val isWordSeparator = text.length == 1 && (text == " " || text == "\n" || ".,;:!?".contains(text))

            if (isWordSeparator && composingText.isNotEmpty()) {
                // UNIFIED AUTOCORRECT: Use the top suggestion from the Smartbar pipeline
                // This ensures autocorrect uses the same casing logic as suggestions
                val autoCommitCandidate = nlpManager.getAutoCommitCandidate()
                val corrected = autoCommitCandidate?.text?.toString()
                    ?: composingText // Fallback to original if no auto-commit candidate
                android.util.Log.d("Autocorrect", "Input: '$composingText' -> Candidate: '${autoCommitCandidate?.text}' -> Final: '$corrected'")

                if (corrected != composingText) {
                    // Replace the composing word with the corrected version, then add the separator
                    val composing = content.composing
                    if (composing.isValid) {
                        // Calculate new selection position
                        val newSelection = EditorRange.cursor(composing.start + corrected.length + text.length)
                        val newContent = content.generateCopy(
                            selection = newSelection,
                            textBeforeSelection = buildString {
                                append(content.textBeforeSelection.removeSuffix(composingText))
                                append(corrected)
                                append(text)
                            },
                            selectedText = "",
                        )
                        // Replace composing region with corrected word + separator
                        ic.setComposingRegion(composing.start, composing.end)
                        committed = ic.setComposingText(corrected + text, 1)
                        ic.finishComposingText()
                        if (committed) {
                            expectedContentQueue.push(newContent)
                            autoCorrectUndoState = AutoCorrectUndoState(
                                correctedText = corrected,
                                originalText = composingText,
                                correctedEnd = composing.start + corrected.length,
                            )
                            ic.setComposingRegion(newContent.composing)
                        }
                    } else {
                        // Fallback: just commit as-is
                        ic.finishComposingText()
                        committed = ic.commitText(text, 1)
                    }
                } else {
                    // No correction needed, just commit the separator
                    ic.finishComposingText()
                    val newSelection = EditorRange.cursor(selection.start + text.length)
                    val newContent = content.generateCopy(
                        selection = newSelection,
                        textBeforeSelection = buildString {
                            append(content.textBeforeSelection)
                            append(text)
                        },
                        selectedText = "",
                    )
                    committed = ic.commitText(text, 1)
                    if (committed) {
                        expectedContentQueue.push(newContent)
                        ic.setComposingRegion(newContent.composing)
                    }
                }
            } else {
                // Not a word separator or no composing word, just commit as-is
                ic.finishComposingText()
                val newSelection = EditorRange.cursor(selection.start + text.length)
                val newContent = content.generateCopy(
                    selection = newSelection,
                    textBeforeSelection = buildString {
                        append(content.textBeforeSelection)
                        append(text)
                    },
                    selectedText = "",
                )
                committed = ic.commitText(text, 1)
                if (committed) {
                    expectedContentQueue.push(newContent)
                    ic.setComposingRegion(newContent.composing)
                }
            }
        }
        ic.endBatchEdit()
        return committed
    }

    private fun lastWordBefore(text: String): String? {
        if (text.isBlank()) return null
        val trimmed = text.trimEnd()
        val match = Regex("([A-Za-z']+)[^A-Za-z']*$").find(trimmed) ?: return null
        return match.groupValues.getOrNull(1)
    }

    open fun finalizeComposingText(text: String): Boolean {
        val ic = currentInputConnection() ?: return false
        val content = activeContent
        val composing = content.composing
        // Validate before opening the batch edit; returning inside it would leak an unbalanced batch.
        if (activeInfo.isRawInputEditor || composing.isNotValid) return false
        ic.beginBatchEdit()
        var committed = false
        runBlocking {
            val newSelection = EditorRange.cursor(composing.end + (text.length - content.composingText.length))
            val newContent = content.generateCopy(
                selection = newSelection,
                textBeforeSelection = buildString {
                    append(content.textBeforeSelection.removeSuffix(content.composingText))
                    append(text)
                },
                selectedText = "",
            )
            committed = ic.setComposingText(text, 1)
            ic.finishComposingText()
            if (committed) {
                expectedContentQueue.push(newContent)
                _lastCommitPosition.handleCommit(newContent.selection)
            }
        }
        ic.endBatchEdit()
        return committed
    }

    protected suspend fun deleteAroundCursor(unit: OperationUnit, scope: OperationScope, n: Int = 0): Boolean {
        val ic = currentInputConnection()
        if (ic == null || n < 1) return false
        val content = activeContent
        // Cannot perform below check due to editors which lie about their correct selection
        //if (content.selection.isValid && content.selection.start == 0) return true
        val scopeText = when (scope) {
            OperationScope.BEFORE_CURSOR -> content.textBeforeSelection
            OperationScope.AFTER_CURSOR -> content.textAfterSelection
        }
        return (if (activeInfo.isRawInputEditor || scopeText.isEmpty()) {
            // If editor is rich and text before selection is empty we seem to have an invalid state here, so we fall
            // back to emulating a hardware backspace/forward delete.
            val keyEventCode = when (scope) {
                OperationScope.BEFORE_CURSOR -> KeyEvent.KEYCODE_DEL
                OperationScope.AFTER_CURSOR -> KeyEvent.KEYCODE_FORWARD_DEL
            }
            val metaState = when (unit) {
                OperationUnit.CHARACTERS -> meta()
                OperationUnit.WORDS -> meta(ctrl = true)
            }
            sendDownUpKeyEvent(keyEventCode, metaState, count = n)
        } else {
            val locale = subtypeManager.activeSubtype.primaryLocale
            when (scope) {
                OperationScope.BEFORE_CURSOR -> {
                    val length = when (unit) {
                        OperationUnit.CHARACTERS -> breakIterators.measureLastUChars(scopeText, n, locale)
                        OperationUnit.WORDS -> breakIterators.measureLastUWords(scopeText, n, locale)
                    }
                    val selection = content.selection
                    val newSelection = selection.translatedBy(-length)
                    val newContent = content.generateCopy(
                        selection = newSelection,
                        textBeforeSelection = scopeText.dropLast(length),
                    )
                    expectedContentQueue.push(newContent)
                    ic.beginBatchEdit()
                    ic.finishComposingText()
                    ic.deleteSurroundingText(length, 0)
                    ic.setComposingRegion(newContent.composing)
                    ic.endBatchEdit()
                }
                OperationScope.AFTER_CURSOR -> {
                    val length = when (unit) {
                        OperationUnit.CHARACTERS -> breakIterators.measureUChars(scopeText, n, locale)
                        OperationUnit.WORDS -> breakIterators.measureUWords(scopeText, n, locale)
                    }
                    val selection = content.selection
                    val newSelection = selection.translatedBy(length)
                    val newContent = content.generateCopy(
                        selection = newSelection,
                        textAfterSelection = scopeText.drop(length),
                    )
                    expectedContentQueue.push(newContent)
                    ic.beginBatchEdit()
                    ic.finishComposingText()
                    ic.deleteSurroundingText(0, length)
                    ic.setComposingRegion(newContent.composing)
                    ic.endBatchEdit()
                }
            }
            true
        }).also {
            deleteMoveLastCommitPosition()
        }
    }

    /**
     * Replaces the [length] characters before the cursor with [text] in one batch edit, leaving
     * the cursor after it. Used by recall chips, which turn a typed start ("vv") into the whole
     * entry ("Vvm2589"). Refuses a selection, or a length that reaches past the known text.
     */
    fun replaceBeforeCursor(length: Int, text: String): Boolean {
        val ic = currentInputConnection() ?: return false
        val content = activeContent
        val selection = content.selection
        if (!selection.isValid || selection.isSelectionMode) return false
        if (length < 0 || length > content.textBeforeSelection.length) return false
        if (activeInfo.isRawInputEditor) {
            ic.beginBatchEdit()
            ic.finishComposingText()
            if (length > 0) ic.deleteSurroundingText(length, 0)
            val ok = ic.commitText(text, 1)
            ic.endBatchEdit()
            rawResetBuffers()
            return ok
        }
        val newContent = runBlocking {
            content.generateCopy(
                selection = EditorRange.cursor(selection.start - length + text.length),
                textBeforeSelection = buildString {
                    append(content.textBeforeSelection.dropLast(length))
                    append(text)
                },
                selectedText = "",
            ).also { expectedContentQueue.push(it) }
        }
        ic.beginBatchEdit()
        ic.finishComposingText()
        if (length > 0) ic.deleteSurroundingText(length, 0)
        val committed = ic.commitText(text, 1)
        if (committed) ic.setComposingRegion(newContent.composing)
        ic.endBatchEdit()
        return committed
    }

    fun refreshComposing() {
        val content = activeContent
        val ic = currentInputConnection()
        if (activeInfo.isRawInputEditor || ic == null) return
        runBlocking {
            val newContent = content.generateCopy()
            if (newContent.composing != content.composing) {
                expectedContentQueue.push(newContent)
                ic.setComposingRegion(newContent.composing)
            }
        }
    }

    /**
     * Gets [n] characters before the cursor's current position. The resulting string may be any
     * length ranging from 0 to n.
     *
     * @param n The number of characters to get before the cursor. Must be greater than 0 or this
     *  method will fail. This number indicates the number of Unicode chars, so the returned string
     *  length may be greater than n, due to Java char encoding.
     *
     * @return [n] or less characters before the cursor.
     */
    fun EditorContent.getTextBeforeCursor(n: Int): String {
        if (n < 1 || text.isEmpty()) return ""
        return runBlocking {
            val text = textBeforeSelection
            val length = breakIterators.measureLastUChars(text, n, subtypeManager.activeSubtype.primaryLocale)
            text.takeLast(length)
        }
    }

    /**
     * Gets [n] characters after the cursor's current position. The resulting string may be any
     * length ranging from 0 to n.
     *
     * @param n The number of characters to get after the cursor. Must be greater than 0 or this
     *  method will fail. This number indicates the number of Unicode chars, so the returned string
     *  length may be greater than n, due to Java char encoding.
     *
     * @return [n] or less characters after the cursor.
     */
    fun EditorContent.getTextAfterCursor(n: Int): String {
        if (n < 1 || text.isEmpty()) return ""
        return runBlocking {
            val text = textAfterSelection
            val length = breakIterators.measureUChars(text, n, subtypeManager.activeSubtype.primaryLocale)
            text.take(length)
        }
    }

    /**
     * Constructs a meta state integer flag which can be used for setting the `metaState` field when sending a KeyEvent
     * to the input connection. If this method is called without a meta modifier set to true, the default value `0` is
     * returned.
     *
     * @param ctrl Set to true to enable the CTRL meta modifier. Defaults to false.
     * @param alt Set to true to enable the ALT meta modifier. Defaults to false.
     * @param shift Set to true to enable the SHIFT meta modifier. Defaults to false.
     *
     * @return An integer containing all meta flags passed and formatted for use in a [KeyEvent].
     */
    fun meta(
        ctrl: Boolean = false,
        alt: Boolean = false,
        shift: Boolean = false,
    ): Int {
        var metaState = 0
        if (ctrl || keyboardManager.activeState.isCtrlPressed) {
            metaState = metaState or KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        }
        if (alt) {
            metaState = metaState or KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
        }
        if (shift) {
            metaState = metaState or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        }
        return metaState
    }

    private fun InputConnection.sendDownKeyEvent(eventTime: Long, keyEventCode: Int, metaState: Int, repeat: Int = 0): Boolean {
        return this.sendKeyEvent(
            KeyEvent(
                eventTime,
                eventTime,
                KeyEvent.ACTION_DOWN,
                keyEventCode,
                repeat,
                metaState,
                KeyCharacterMap.VIRTUAL_KEYBOARD,
                0,
                KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE,
                InputDevice.SOURCE_KEYBOARD,
            )
        )
    }

    private fun InputConnection.sendUpKeyEvent(eventTime: Long, keyEventCode: Int, metaState: Int): Boolean {
        return this.sendKeyEvent(
            KeyEvent(
                eventTime,
                SystemClock.uptimeMillis(),
                KeyEvent.ACTION_UP,
                keyEventCode,
                0,
                metaState,
                KeyCharacterMap.VIRTUAL_KEYBOARD,
                0,
                KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE,
                InputDevice.SOURCE_KEYBOARD,
            )
        )
    }

    /**
     * Same as [InputMethodService.sendDownUpKeyEvents] but also allows to set meta state.
     *
     * @param keyEventCode The key code to send, use a key code defined in Android's [KeyEvent].
     * @param metaState Flags indicating which meta keys are currently pressed.
     * @param count How often the key is pressed while the meta keys passed are down. Must be greater than or equal to
     *  `1`, else this method will immediately return false.
     *
     * @return True on success, false if an error occurred or the input connection is invalid.
     */
    fun sendDownUpKeyEvent(keyEventCode: Int, metaState: Int = meta(), count: Int = 1): Boolean {
        if (count < 1) return false
        val ic = currentInputConnection() ?: return false
        // Enter, Tab, arrows and Ctrl chords end or move within the terminal line, so what we
        // tracked as "the line so far" no longer matches it. Start over: the next word is treated
        // as a command name again. A plain backspace keeps the buffers (rawHandleBackspace trims
        // them); Ctrl+Backspace deletes a whole word, so it resets them and any pending undo.
        val plainBackspace = keyEventCode == KeyEvent.KEYCODE_DEL && metaState == meta()
        if (activeInfo.isRawInputEditor && !plainBackspace) rawResetBuffers()
        ic.beginBatchEdit()
        val eventTime = SystemClock.uptimeMillis()
        if (metaState and KeyEvent.META_CTRL_ON != 0) {
            ic.sendDownKeyEvent(eventTime, KeyEvent.KEYCODE_CTRL_LEFT, 0)
        }
        if (metaState and KeyEvent.META_ALT_ON != 0) {
            ic.sendDownKeyEvent(eventTime, KeyEvent.KEYCODE_ALT_LEFT, 0)
        }
        if (metaState and KeyEvent.META_SHIFT_ON != 0) {
            ic.sendDownKeyEvent(eventTime, KeyEvent.KEYCODE_SHIFT_LEFT, 0)
        }
        for (n in 0 until count) {
            ic.sendDownKeyEvent(eventTime, keyEventCode, metaState, n)
        }
        ic.sendUpKeyEvent(eventTime, keyEventCode, metaState)
        if (metaState and KeyEvent.META_SHIFT_ON != 0) {
            ic.sendUpKeyEvent(eventTime, KeyEvent.KEYCODE_SHIFT_LEFT, 0)
        }
        if (metaState and KeyEvent.META_ALT_ON != 0) {
            ic.sendUpKeyEvent(eventTime, KeyEvent.KEYCODE_ALT_LEFT, 0)
        }
        if (metaState and KeyEvent.META_CTRL_ON != 0) {
            ic.sendUpKeyEvent(eventTime, KeyEvent.KEYCODE_CTRL_LEFT, 0)
        }
        ic.endBatchEdit()
        return true
    }

    protected class ExpectedContentQueue {
        private val list = guardedByLock { mutableListOf<EditorContent>() }

        suspend fun popUntilOrNull(predicate: (EditorContent) -> Boolean): EditorContent? {
            return list.withLock { list ->
                while (list.isNotEmpty()) {
                    val item = list.removeAt(0)
                    if (predicate(item)) return@withLock item
                }
                return@withLock null
            }
        }

        suspend fun push(item: EditorContent) {
            list.withLock { list ->
                list.add(item)
            }
        }

        suspend fun peekNewestOrNull(): EditorContent? {
            return list.withLock { list ->
                list.lastOrNull()
            }
        }

        suspend fun clear() {
            list.withLock { list ->
                list.clear()
            }
        }
    }

    fun updateLastCommitPosition() = _lastCommitPosition.handleCommit(activeContent.selection)
    fun deleteMoveLastCommitPosition() = _lastCommitPosition.handleDelete(activeContent.selection)

    /**
     * Class for handling history of last commit position.
     */
    data class LastCommitPosition(var pos: Int = -1) {

        constructor(other: LastCommitPosition): this(other.pos)

        fun reset() {
            pos = -1
        }



        fun handleCommit(selection: EditorRange) {
            if (selection.isValid) {
                pos = max(selection.start, selection.end)
            } else {
                reset()
            }
        }

        fun handleUpdateSelection(selection: EditorRange) {
            val start = min(selection.start, selection.end)
            if (start < pos) {
                reset()
            }
        }

        fun handleDelete(selection: EditorRange) {
            val start = min(selection.start, selection.end)
            if (start < pos) {
                pos = start
            }
        }
    }

    data class AutoCorrectUndoState(
        val correctedText: String,
        val originalText: String,
        /** Editor position right after the corrected word; -1 in raw editors, which use [rawRevert]. */
        val correctedEnd: Int = -1,
    ) {
        /**
         * How many characters before the cursor a backspace must replace to undo this correction, or
         * null when the cursor is not at the corrected word. Matching the text alone is not enough:
         * the same word typed again later, or a longer word ending in the same letters, also matches.
         */
        fun undoLength(textBeforeCursor: String, cursor: Int): Int? {
            // One character may follow the word: "win " + backspace restores "wint " with its space.
            val trailing = cursor - correctedEnd
            if (correctedEnd < 0 || trailing !in 0..1) return null
            if (textBeforeCursor.length < correctedText.length + trailing) return null
            if (!textBeforeCursor.dropLast(trailing).endsWith(correctedText)) return null
            return correctedText.length + trailing
        }

        /** Typing in front of the end of the corrected word replaces it, so there is nothing to undo. */
        fun survivesTypingAt(cursor: Int): Boolean = correctedEnd < 0 || cursor >= correctedEnd

        /** The word an undo puts back; it starts where the corrected word started. */
        fun restoredWord() = RestoredWord(originalText, start = correctedEnd - correctedText.length)
    }

    /**
     * A typed word that an undo put back, at its editor position. Backspacing to the end of it makes
     * it the composing word again, and without this the next punctuation key or space would apply
     * the correction that was just refused. It covers this one word in this one field: nothing is
     * learned, and the same letters typed elsewhere are corrected as usual.
     */
    data class RestoredWord(val text: String, val start: Int) {
        fun isAt(composingText: String, composingStart: Int): Boolean =
            composingStart == start && composingText == text
    }
}
