/*
 * Copyright (C) 2021-2025 The FlorisBoard Contributors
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

package dev.patrickgold.florisboard.ime.keyboard

import android.content.Context
import android.provider.Settings
import android.os.Build
import dev.patrickgold.florisboard.agentAttentionController
import dev.patrickgold.florisboard.app.layoutbuilder.LayoutPackRepository
import dev.patrickgold.florisboard.ime.keyboard.pack.ActiveLayoutPack
import dev.patrickgold.florisboard.ime.keyboard.pack.LayoutPackDocument
import dev.patrickgold.florisboard.ime.keyboard.pack.LayoutPackSchema
import dev.patrickgold.florisboard.ime.keyboard.pack.LayoutPackStore
import dev.patrickgold.florisboard.ime.keyboard.pack.LayoutPackValidation
import dev.patrickgold.florisboard.audio.Recorder
import org.florisboard.lib.android.showShortToast
import org.florisboard.lib.android.showLongToast


import android.icu.lang.UCharacter
import android.view.KeyEvent
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.MutableLiveData
import dev.patrickgold.florisboard.FlorisImeService
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.appContext
import dev.patrickgold.florisboard.clipboardManager
import dev.patrickgold.florisboard.editorInstance
import dev.patrickgold.florisboard.extensionManager
import dev.patrickgold.florisboard.hotspotController
import dev.patrickgold.florisboard.ime.ImeUiMode
import dev.patrickgold.florisboard.ime.agent.AgentActionId
import dev.patrickgold.florisboard.ime.agent.AgentActionRegistry
import dev.patrickgold.florisboard.ime.agent.AgentActionRequest
import dev.patrickgold.florisboard.ime.agent.AgentActionResult
import dev.patrickgold.florisboard.ime.agent.AgentContextScope
import dev.patrickgold.florisboard.ime.agent.GemmaAgentActionAdapter
import dev.patrickgold.florisboard.ime.agent.asAgentCommitPort
import dev.patrickgold.florisboard.ime.core.DisplayLanguageNamesIn
import dev.patrickgold.florisboard.ime.core.Subtype
import dev.patrickgold.florisboard.ime.core.SubtypePreset
import dev.patrickgold.florisboard.ime.editor.EditorContent
import dev.patrickgold.florisboard.ime.editor.FlorisEditorInfo
import dev.patrickgold.florisboard.ime.keyboard.geometry.KeyboardFrameGroup
import dev.patrickgold.florisboard.ime.keyboard.geometry.frameGroup
import dev.patrickgold.florisboard.ime.editor.ImeOptions
import dev.patrickgold.florisboard.ime.editor.InputAttributes
import dev.patrickgold.florisboard.ime.editor.OperationUnit
import dev.patrickgold.florisboard.ime.input.CapitalizationBehavior
import dev.patrickgold.florisboard.ime.input.InputEventDispatcher
import dev.patrickgold.florisboard.ime.input.InputKeyEventReceiver
import dev.patrickgold.florisboard.ime.input.InputShiftState
import dev.patrickgold.florisboard.ime.media.emoji.EmojiHistoryHelper
import dev.patrickgold.florisboard.ime.media.emoji.EmojiSearchState
import dev.patrickgold.florisboard.ime.nlp.ClipboardSuggestionCandidate
import dev.patrickgold.florisboard.ime.nlp.PunctuationRule
import dev.patrickgold.florisboard.ime.nlp.AddressChipCandidate
import dev.patrickgold.florisboard.ime.nlp.EmojiPredictionCandidate
import dev.patrickgold.florisboard.ime.nlp.RecallCandidate
import dev.patrickgold.florisboard.ime.nlp.SuggestionCandidate
import dev.patrickgold.florisboard.ime.nlp.HarvestRoute
import dev.patrickgold.florisboard.ime.onehanded.OneHandedMode
import dev.patrickgold.florisboard.ime.popup.PopupMappingComponent
import dev.patrickgold.florisboard.ime.text.composing.Composer
import dev.patrickgold.florisboard.ime.text.gestures.SwipeAction
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.key.KeyRole
import dev.patrickgold.florisboard.ime.theme.lcars.BoardMotion
import dev.patrickgold.florisboard.ime.text.key.KeyType
import dev.patrickgold.florisboard.ime.text.key.UtilityKeyAction
import dev.patrickgold.florisboard.ime.text.keyboard.ShiftDial
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import dev.patrickgold.florisboard.ime.text.keyboard.hull.LastPlate
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyboard
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyboardCache
import dev.patrickgold.florisboard.ime.voice.AndroidVoiceRecorderAdapter
import dev.patrickgold.florisboard.ime.voice.ArchiveQueue
import dev.patrickgold.florisboard.ime.voice.ArchiveQueueVoiceArchiveAdapter
import dev.patrickgold.florisboard.ime.voice.VoiceEditorDeliveryPort
import dev.patrickgold.florisboard.ime.voice.VoiceManager
import dev.patrickgold.florisboard.ime.voice.VoiceManagerStoreAdapter
import dev.patrickgold.florisboard.ime.voice.VoiceOutputMode
import dev.patrickgold.florisboard.ime.voice.VoiceSessionCoordinator
import dev.patrickgold.florisboard.ime.voice.VoiceTake
import dev.patrickgold.florisboard.ime.voice.WhisperVoiceTranscriberAdapter
import dev.patrickgold.florisboard.lib.devtools.LogTopic
import dev.patrickgold.florisboard.lib.devtools.flogInfo
import dev.patrickgold.florisboard.lib.devtools.flogError
import dev.patrickgold.florisboard.lib.devtools.flogWarning
import dev.patrickgold.florisboard.lib.ext.ExtensionComponentName
import dev.patrickgold.florisboard.lib.titlecase
import dev.patrickgold.florisboard.lib.uppercase
import dev.patrickgold.florisboard.lib.util.InputMethodUtils
import dev.patrickgold.florisboard.nlpManager
import dev.patrickgold.florisboard.subtypeManager
import dev.patrickgold.florisboard.voiceManager
import java.io.File
import java.lang.ref.WeakReference
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.florisboard.lib.android.AndroidKeyguardManager
import org.florisboard.lib.android.showLongToastSync
import org.florisboard.lib.android.showShortToastSync
import org.florisboard.lib.android.systemService
import org.florisboard.lib.kotlin.collectIn
import org.florisboard.lib.kotlin.collectLatestIn
import java.util.concurrent.atomic.AtomicInteger


/** How the TODAY app key writes the date, e.g. 12/22/2026. */
private val DATE_KEY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM/dd/yyyy")

private val DoubleSpacePeriodMatcher = """([^.!?‽\s]\s)""".toRegex()

internal fun shouldClearTmuxPrefixVisualState(isActive: Boolean, nextKeyCode: Int): Boolean {
    return isActive && nextKeyCode != KeyCode.TMUX_PREFIX
}

/**
 * Returns true for virtual/injected key events (such as `adb shell input text`
 * which emits `KeyCharacterMap.VIRTUAL_KEYBOARD` = -1, or synthesized deviceId 0)
 * so OmniBoard passes them straight through without intercepting Shift/Space/Enter
 * or running SymSpell/NLP autocorrect.
 */
internal fun isVirtualKeyDevice(deviceId: Int): Boolean = deviceId <= 0

internal fun buildAiGenerateRequest(
    selectedText: String,
    prefixText: String,
    clipboardText: String?,
    editorGeneration: Long,
): AgentActionRequest {
    return when {
        selectedText.isNotBlank() -> AgentActionRequest(
            actionId = AgentActionId.REWRITE,
            editorSessionGeneration = editorGeneration,
            contextScope = AgentContextScope.SELECTION_ONLY,
            selectionText = selectedText,
        )
        prefixText.isBlank() -> {
            val clip = clipboardText?.takeIf { it.isNotBlank() }
            if (clip != null) {
                AgentActionRequest(
                    actionId = AgentActionId.REPLY,
                    editorSessionGeneration = editorGeneration,
                    contextScope = AgentContextScope.EXPLICIT_CLIPBOARD,
                    explicitClipboardText = clip,
                )
            } else {
                AgentActionRequest(
                    actionId = AgentActionId.CONTINUE,
                    editorSessionGeneration = editorGeneration,
                    contextScope = AgentContextScope.NONE,
                    prefixText = "Hello",
                )
            }
        }
        else -> AgentActionRequest(
            actionId = AgentActionId.CONTINUE,
            editorSessionGeneration = editorGeneration,
            contextScope = AgentContextScope.NONE,
            prefixText = prefixText,
        )
    }
}

class KeyboardManager(
    context: Context,
    private val layoutPackRepository: LayoutPackRepository,
) : InputKeyEventReceiver {
    private val prefs by FlorisPreferenceStore
    private val appContext by context.appContext()
    private val clipboardManager by context.clipboardManager()
    private val editorInstance by context.editorInstance()
    private val extensionManager by context.extensionManager()
    private val nlpManager by context.nlpManager()
    private val subtypeManager by context.subtypeManager()

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    /**
     * The layout pack composing the Characters keyboard right now.
     *
     * Starts at [ActiveLayoutPack.None] and is replaced by [restoreSelectedLayoutPack], which reads
     * the persisted selection off disk. It is not initialised from the store directly because this
     * constructor runs on whichever thread first touches `KeyboardManager` — reading and decoding a
     * pack there would be file I/O on the main thread, and would read the preference store before it
     * has finished loading.
     */
    val layoutFlow = MutableStateFlow(ActiveLayoutPack.None)
    val layoutManager = LayoutManager(context)
    private val keyboardCache = TextKeyboardCache()

    val resources = KeyboardManagerResources()
    val activeState = ObservableKeyboardState.new()
    var smartbarVisibleDynamicActionsCount by mutableIntStateOf(0)
    private var lastToastReference = WeakReference<Toast>(null)





    private val archiveQueue by lazy {
        ArchiveQueue(appContext)
    }

    internal val voiceSessionCoordinator = VoiceSessionCoordinator(
        scope = scope,
        recorderFactory = { AndroidVoiceRecorderAdapter(Recorder(appContext)) },
        transcriber = WhisperVoiceTranscriberAdapter,
        archive = ArchiveQueueVoiceArchiveAdapter { archiveQueue },
        editorDelivery = object : VoiceEditorDeliveryPort {
            override val editorGenerationProvider: () -> Long = editorInstance::currentSessionGeneration

            override fun deliverTranscript(
                audioFile: File,
                text: String,
                outputMode: VoiceOutputMode,
                expectedGeneration: Long,
            ): Boolean {
                dev.patrickgold.florisboard.ime.nlp.HarvestManager.setSessionSource("VOICE")
                dev.patrickgold.florisboard.ime.nlp.HarvestManager.beginVoice(
                    audioRef = audioFile.nameWithoutExtension,
                    transcriptKind = outputMode.name,
                )
                return try {
                    val committed = editorInstance.commitTextIfSessionMatches(
                        expectedGeneration = expectedGeneration,
                        text = text,
                        route = HarvestRoute.VOICE,
                    )
                    if (committed) {
                        dev.patrickgold.florisboard.ime.nlp.HarvestManager.flushSession()
                    }
                    committed
                } finally {
                    dev.patrickgold.florisboard.ime.nlp.HarvestManager.endVoice()
                    dev.patrickgold.florisboard.ime.nlp.HarvestManager.setSessionSource("TYPING")
                }
            }

            override fun syncUiState(
                isRecording: Boolean,
                isPaused: Boolean,
                isTranscribing: Boolean,
                targetUiMode: ImeUiMode?,
            ) {
                activeState.batchEdit {
                    it.isRecording = isRecording
                    it.isPaused = isPaused
                    it.isTranscribing = isTranscribing
                    if (targetUiMode != null) {
                        it.imeUiMode = targetUiMode
                    }
                }
            }

            override fun showToast(message: String, longDuration: Boolean) {
                scope.launch {
                    if (longDuration) {
                        appContext.showLongToast(message)
                    } else {
                        appContext.showShortToast(message)
                    }
                }
            }
        },
        store = VoiceManagerStoreAdapter { appContext.voiceManager().value },
    )

    val whisperAmplitude = voiceSessionCoordinator.whisperAmplitude
    private val agentActionRegistry = AgentActionRegistry().apply {
        register(GemmaAgentActionAdapter())
    }
    private var layoutRestorationJob: Job? = null

    init {
        voiceSessionCoordinator.startDurableRecoveryAndDrain()
        layoutRestorationJob = scope.launch(Dispatchers.IO) {
            restoreSelectedLayoutPack()
        }
    }

    /**
     * Restores the layout pack the user last applied.
     *
     * This replaces the empty sentinel `loadInitialLayout()` returned, which existed to keep the
     * then-experimental pack path away from startup and meant an applied pack silently reverted to
     * the bundled composition on every process restart.
     *
     * Restoration is gated on the persisted selection, not on the presence of a file. An install
     * that has never applied a pack composes from the bundled extension layouts exactly as before,
     * and a pre-existing legacy user file is brought forward to the current schema but *not*
     * activated — importing a file the user saved once is not the same as them choosing it, and
     * silently swapping someone's keyboard on upgrade is the worse of the two mistakes.
     *
     * Every way of failing to honour a selection ends at [ActiveLayoutPack.None] with a specific log
     * line, so a corrupt pack costs the user their customisation rather than their keyboard.
     */
    private fun restoreSelectedLayoutPack() {
        when (val import = layoutPackRepository.importLegacyUserFile()) {
            is LayoutPackStore.LegacyImport.Imported -> flogInfo(LogTopic.LAYOUT_MANAGER) {
                "imported the legacy layout pack '${import.packId}' at the current schema; " +
                    "it is available but not activated. " +
                    import.diagnostics.joinToString { "${it.path}: ${it.detail}" }
            }
            is LayoutPackStore.LegacyImport.Failed -> flogWarning(LogTopic.LAYOUT_MANAGER) {
                "the legacy layout pack could not be migrated and was left untouched: " +
                    import.problems.joinToString { it.describe() }
            }
            is LayoutPackStore.LegacyImport.AlreadyImported,
            LayoutPackStore.LegacyImport.NothingToImport -> Unit
        }

        val selectedId = prefs.keyboard.selectedLayoutPackId.get()
        when (val restoration = layoutPackRepository.restore(selectedId)) {
            LayoutPackStore.Restoration.NoSelection -> Unit
            is LayoutPackStore.Restoration.Restored -> {
                applyLayoutPack(restoration.pack)
                flogInfo(LogTopic.LAYOUT_MANAGER) {
                    "restored layout pack '$selectedId' (${restoration.outcome.describe()})"
                }
            }
            is LayoutPackStore.Restoration.FellBack -> flogWarning(LogTopic.LAYOUT_MANAGER) {
                "layout pack '$selectedId' could not be restored (${restoration.reason}); " +
                    "falling back to the bundled layouts. " +
                    restoration.problems.joinToString { it.describe() }
            }
        }
    }

    /** Makes [pack] the active layout and recomputes every cached keyboard against it. */
    private fun applyLayoutPack(pack: ActiveLayoutPack) {
        layoutFlow.value = pack
        updateActiveEvaluators {
            keyboardCache.clear()
        }
    }

    /**
     * Validates, persists and activates [document].
     *
     * The selection is persisted alongside the file, because a pack that is written but not selected
     * is exactly the state the old sentinel left every user in. Persisting the id is also what makes
     * the choice survive a process restart.
     */
    suspend fun setLayout(document: LayoutPackDocument): Result<Unit> {
        val problems = LayoutPackValidation.validate(document)
        if (problems.isNotEmpty()) {
            return Result.failure(
                IllegalArgumentException(problems.joinToString(separator = "\n") { it.describe() })
            )
        }
        return when (val saved = layoutPackRepository.save(document)) {
            is LayoutPackStore.SaveResult.Written -> runCatching {
                val persisted = document.copy(schemaVersion = LayoutPackSchema.CURRENT_VERSION)
                prefs.keyboard.selectedLayoutPackId.set(persisted.id)
                // A pack written at the current schema declares its roles, so no inference is
                // carried alongside it.
                applyLayoutPack(ActiveLayoutPack(persisted))
            }
            is LayoutPackStore.SaveResult.Rejected -> Result.failure(
                IllegalArgumentException(saved.problems.joinToString(separator = "\n") { it.describe() })
            )
            is LayoutPackStore.SaveResult.Failed -> Result.failure(IllegalStateException(saved.message))
        }
    }

    /**
     * Deselects the active pack, returning the keyboard to the bundled composition.
     *
     * The pack's file is left alone: deselecting is not deleting, and a user who turns a pack off
     * must be able to turn it back on.
     */
    suspend fun clearLayout() {
        prefs.keyboard.selectedLayoutPackId.set("")
        applyLayoutPack(ActiveLayoutPack.None)
    }

    private fun requestAudioPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (appContext.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                scope.launch {
                    appContext.showLongToast("Please grant microphone permission to use voice input.")
                }
            }
        }
    }

    /**
     * The mic key's behaviour: idle starts a capture, recording stops it and starts transcription,
     * transcribing is left alone, and an idle voice screen is dismissed. Shared by the key and by
     * [toggleVoiceFromExternal] so both take exactly one path. Main thread only.
     */
    fun toggleVoiceInput() {
        requestAudioPermission()
        if (activeState.imeUiMode == ImeUiMode.VOICE) {
            if (activeState.isRecording) {
                stopVoiceCapture(appContext)
            } else if (!activeState.isTranscribing) {
                activeState.imeUiMode = ImeUiMode.TEXT
            }
        } else {
            activeState.imeUiMode = ImeUiMode.VOICE
            startVoiceCapture(appContext)
        }
    }

    /** Current voice state as seen by the mic key: "recording", "transcribing" or "idle". */
    fun voiceStateName(): String = voiceStateName(activeState.isRecording, activeState.isTranscribing)

    /**
     * Watch-initiated toggle. Same code path as the mic key; the only difference is that an idle
     * voice screen left open is closed first so one press always starts a recording. Returns the
     * state after the toggle. Main thread only.
     */
    fun toggleVoiceFromExternal(): String {
        if (activeState.imeUiMode == ImeUiMode.VOICE && !activeState.isRecording && !activeState.isTranscribing) {
            activeState.imeUiMode = ImeUiMode.TEXT
        }
        toggleVoiceInput()
        return voiceStateName()
    }

    private fun startVoiceCapture(context: Context) {
        voiceSessionCoordinator.startVoiceCapture()
    }

    fun pauseVoiceCapture() {
        voiceSessionCoordinator.pauseVoiceCapture()
    }

    fun resumeVoiceCapture() {
        voiceSessionCoordinator.resumeVoiceCapture()
    }

    fun submitVoiceCapture() {
        voiceSessionCoordinator.submitVoiceCapture()
    }

    fun hasActiveVoiceSession(): Boolean =
        voiceSessionCoordinator.hasActiveVoiceSession() ||
            activeState.isRecording ||
            activeState.isTranscribing

    /** Finalizes a take before its input connection/window/service disappears. */
    fun finalizeVoiceCaptureForLifecycle() {
        voiceSessionCoordinator.finalizeVoiceCaptureForLifecycle()
    }

    /** A completed foreground request may keep running, but it no longer owns an editor. */
    fun detachVoiceTranscriptionForLifecycle() {
        voiceSessionCoordinator.detachVoiceTranscriptionForLifecycle()
    }

    private fun stopVoiceCapture(context: Context, deliverToEditor: Boolean = true) {
        voiceSessionCoordinator.stopVoiceCapture(deliverToEditor = deliverToEditor)
    }

    fun retryTranscription() {
        voiceSessionCoordinator.retryTranscription()
    }

    fun cancelVoiceInput() {
        voiceSessionCoordinator.cancelVoiceInput()
    }

    fun retryVoiceTake(take: VoiceTake) {
        voiceSessionCoordinator.retryVoiceTake(take)
    }

    fun retryAllPending() {
        voiceSessionCoordinator.retryAllPending()
    }






    private val activeEvaluatorGuard = Mutex(locked = false)
    private var activeEvaluatorVersion = AtomicInteger(0)
    private val _activeEvaluator = MutableStateFlow<ComputingEvaluator>(DefaultComputingEvaluator)
    val activeEvaluator get() = _activeEvaluator.asStateFlow()
    private val _activeSmartbarEvaluator = MutableStateFlow<ComputingEvaluator>(DefaultComputingEvaluator)
    val activeSmartbarEvaluator get() = _activeSmartbarEvaluator.asStateFlow()
    /**
     * The keyboard whose rows decide the window height for the surface being drawn.
     *
     * For a [KeyboardFrameGroup.OWN_ROWS] mode this is the active keyboard itself. For the
     * [KeyboardFrameGroup.TEXT_ENTRY] group it is the Characters keyboard for the *current* subtype
     * and profile, so tapping `?123` does not resize the window under a moving thumb.
     *
     * This replaces a `lastCharactersEvaluator` that held whichever Characters keyboard had most
     * recently been computed. That was wrong in three reachable ways: it was a four-row placeholder
     * until the user had visited Characters at least once, it kept the previous language's row count
     * after a subtype switch made from the Symbols layer, and it kept the previous row count after
     * the number, developer or utility rows were toggled from anywhere but Characters. The value
     * here is derived from what Characters *is* right now rather than from where the user has been.
     *
     * Null only before the first evaluator update, when there is no keyboard of any kind yet.
     */
    private val _frameReferenceKeyboard = MutableStateFlow<TextKeyboard?>(null)
    val frameReferenceKeyboard get() = _frameReferenceKeyboard.asStateFlow()

    val inputEventDispatcher = InputEventDispatcher.new(
        repeatableKeyCodes = intArrayOf(
            KeyCode.ARROW_DOWN,
            KeyCode.ARROW_LEFT,
            KeyCode.ARROW_RIGHT,
            KeyCode.ARROW_UP,
            KeyCode.DELETE,
            KeyCode.FORWARD_DELETE,
            KeyCode.UNDO,
            KeyCode.REDO,
        )
    ).also { it.keyEventReceiver = this }

    init {
        scope.launch(Dispatchers.Main.immediate) {
            resources.anyChanged.observeForever {
                updateActiveEvaluators {
                    keyboardCache.clear()
                }
            }
            // Row visibility became profile-scoped in Stage 04, so the cache must also be dropped
            // when the active profile changes and not only when a row inside it is toggled —
            // otherwise switching profiles would keep serving the previous profile's arrangement.
            //
            // Both profiles are observed rather than re-subscribing to whichever is active. The
            // action is an idempotent cache clear, so a write to the inactive profile costs one
            // wasted invalidation from the settings screen, which is cheaper than a flatMapLatest
            // that has to tear down and rebuild subscriptions on every profile switch.
            val rowVisibilityFlows = KeyboardProfile.entries.flatMap { profile ->
                val profilePrefs = prefs.keyboard.profile(profile)
                listOf(
                    profilePrefs.numberRow.asFlow(),
                    profilePrefs.devRow.asFlow(),
                    profilePrefs.modRowsVisible.asFlow(),
                )
            }
            merge(
                prefs.keyboard.activeProfileId.asFlow(),
                prefs.keyboard.boardShape.asFlow(),
                *rowVisibilityFlows.toTypedArray(),
            )
                .collectIn(scope) {
                    updateActiveEvaluators {
                        // Every mode, not just Characters. `modRowsVisible` is read in `mergeLayouts`
                        // and applies to whatever mode is being merged, `numberRow` is read by the
                        // SYMBOLS branch as well as the CHARACTERS one, and SYMBOLS2 carries a modifier
                        // layout of its own. Clearing only Characters left `?123` showing a keyboard
                        // with the row the user had just toggled away.
                        //
                        // A declared list of affected modes would drift back into that bug the next time
                        // someone reads a preference from a new mode branch. A full clear cannot: the
                        // cost is one lazy recompute of whichever mode is asked for next, and
                        // `updateActiveEvaluators` only recomputes the active one.
                        keyboardCache.clear()
                    }
                }
            prefs.keyboard.hintedNumberRowEnabled.asFlow().collectLatestIn(scope) {
                updateActiveEvaluators()
            }
            prefs.keyboard.hintedSymbolsEnabled.asFlow().collectLatestIn(scope) {
                updateActiveEvaluators()
            }
            prefs.keyboard.utilityKeyEnabled.asFlow().collectLatestIn(scope) {
                updateActiveEvaluators()
            }
            prefs.keyboard.utilityKeyAction.asFlow().collectLatestIn(scope) {
                updateActiveEvaluators()
            }
            activeState.collectLatestIn(scope) {
                updateActiveEvaluators()
            }
            subtypeManager.subtypesFlow.collectLatestIn(scope) {
                updateActiveEvaluators()
            }
            subtypeManager.activeSubtypeFlow.collectLatestIn(scope) {
                reevaluateInputShiftState()
                updateActiveEvaluators()
                editorInstance.refreshComposing()
                resetSuggestions(editorInstance.activeContent)
            }
            clipboardManager.primaryClipFlow.collectLatestIn(scope) {
                updateActiveEvaluators()
            }
            // Moving to another app changes what its keys are (a terminal's dock, the app's name) even when
            // nothing in the keyboard's own state changed.
            editorInstance.activeInfoFlow.collectLatestIn(scope) {
                updateActiveEvaluators()
            }
            editorInstance.activeContentFlow.collectIn(scope) { content ->
                LastPlate.observe(editorInstance.activeInfo.packageName, content.text)
                resetSuggestions(content)
            }
            prefs.devtools.enabled.asFlow().collectLatestIn(scope) {
                reevaluateDebugFlags()
            }
            prefs.devtools.showDragAndDropHelpers.asFlow().collectLatestIn(scope) {
                reevaluateDebugFlags()
            }
        }
    }

    /**
     * Computes the Characters keyboard for [subtype], preferring the active layout pack.
     *
     * Extracted in Stage 05 because two callers need it: the surface being drawn, and the frame
     * reference for the rest of the text-entry group. Returns the keyboard and whether it came from
     * a layout pack, which the caller needs in order to honour authored key widths.
     */
    private suspend fun computeCharactersKeyboard(
        subtype: Subtype,
        editorInfo: FlorisEditorInfo,
        state: KeyboardState,
    ): Pair<TextKeyboard, Boolean> {
        val mode = KeyboardMode.CHARACTERS
        val pack = layoutFlow.value
        // No pack selected is the normal state, not a failure. Before Stage 06 this path produced a
        // warning on every single recompute, because the startup sentinel was an empty pack and an
        // empty pack was indistinguishable from a broken one.
        if (pack.document.isEmpty) {
            return keyboardCache.getOrElseAsync(mode, subtype) {
                layoutManager.computeKeyboardAsync(
                    keyboardMode = mode,
                    subtype = subtype,
                ).await()
            } to false
        }
        val layoutPackResult = runCatching {
            layoutManager.computeKeyboardFromLayoutPack(
                pack,
                mode,
                subtype,
                editorInfo,
                state,
            )
        }
        val layoutPackKeyboard = layoutPackResult.getOrNull()
        if (layoutPackKeyboard != null && layoutPackKeyboard.arrangement.isNotEmpty()) {
            return layoutPackKeyboard to true
        }
        val error = layoutPackResult.exceptionOrNull()
        if (error != null) {
            flogWarning(LogTopic.LAYOUT_MANAGER) {
                "Falling back to extension layout for characters: ${error.message}"
            }
        } else {
            flogWarning(LogTopic.LAYOUT_MANAGER) {
                "Layout pack '${pack.document.id}' contributed no rows under the current " +
                    "preferences, falling back to extension layout"
            }
        }
        return keyboardCache.getOrElseAsync(mode, subtype) {
            layoutManager.computeKeyboardAsync(
                keyboardMode = mode,
                subtype = subtype,
            ).await()
        } to false
    }

    private fun updateActiveEvaluators(action: () -> Unit = { }) = scope.launch {
        activeEvaluatorGuard.withLock {
            action()
            val editorInfo = editorInstance.activeInfo
            val state = activeState.snapshot()
            val subtype = subtypeManager.activeSubtype
            val mode = state.keyboardMode
            // We need to reset the snapshot input shift state for non-character layouts, because the shift mechanic
            // only makes sense for the character layouts.
            if (mode != KeyboardMode.CHARACTERS) {
                state.inputShiftState = InputShiftState.UNSHIFTED
            }
            val (computedKeyboard, usesLayoutPack) = if (mode == KeyboardMode.CHARACTERS) {
                computeCharactersKeyboard(subtype, editorInfo, state)
            } else {
                keyboardCache.getOrElseAsync(mode, subtype) {
                    layoutManager.computeKeyboardAsync(
                        keyboardMode = mode,
                        subtype = subtype,
                    ).await()
                } to false
            }
            val computingEvaluator = ComputingEvaluatorImpl(
                version = activeEvaluatorVersion.getAndAdd(1),
                keyboard = computedKeyboard,
                editorInfo = editorInfo,
                state = state,
                subtype = subtype,
            )
            for (key in computedKeyboard.keys()) {
                key.compute(computingEvaluator)
                if (usesLayoutPack) {
                    val layoutPackData = key.data as? LayoutPackKeyData
                    if (layoutPackData != null) {
                        // An authored unit is preserved exactly. The geometry policy supplies a
                        // canonical width only where the pack author did not state one, so a pack's
                        // deliberate asymmetry survives normalization.
                        key.authoredWidthUnits = layoutPackData.widthUnits.coerceAtLeast(0f)
                        if (layoutPackData.isSpacer) {
                            key.isEnabled = false
                            key.applyVisibility(false)
                            key.isStructuralSpacer = true
                        }
                    }
                }
                key.computeLabelsAndDrawables(computingEvaluator)
            }
            _activeEvaluator.value = computingEvaluator
            _activeSmartbarEvaluator.value = computingEvaluator.asSmartbarQuickActionsEvaluator()
            // The frame reference is recomputed rather than remembered. Only its row structure is
            // read, so the keys are deliberately not computed for labels or drawables — that work is
            // for the surface actually being drawn.
            _frameReferenceKeyboard.value = when (computedKeyboard.mode.frameGroup()) {
                KeyboardFrameGroup.OWN_ROWS -> computedKeyboard
                KeyboardFrameGroup.TEXT_ENTRY -> if (computedKeyboard.mode == KeyboardMode.CHARACTERS) {
                    computedKeyboard
                } else {
                    computeCharactersKeyboard(subtype, editorInfo, state).first
                }
            }
        }
    }

    fun reevaluateInputShiftState() {
        if (activeState.inputShiftState != InputShiftState.CAPS_LOCK && !inputEventDispatcher.isPressed(KeyCode.SHIFT)) {
            val shift = prefs.correction.autoCapitalization.get()
                && subtypeManager.activeSubtype.primaryLocale.supportsCapitalization
                && editorInstance.activeCursorCapsMode != InputAttributes.CapsMode.NONE
            activeState.inputShiftState = when {
                shift -> InputShiftState.SHIFTED_AUTOMATIC
                else -> InputShiftState.UNSHIFTED
            }
        }
    }

    fun resetSuggestions(content: EditorContent) {
        if (!(activeState.isComposingEnabled || nlpManager.isSuggestionOn())) {
            nlpManager.clearSuggestions()
            return
        }
        nlpManager.suggest(subtypeManager.activeSubtype, content)
    }

    /**
     * @return If the language switch should be shown.
     */
    fun shouldShowLanguageSwitch(): Boolean {
        return subtypeManager.subtypes.size > 1
    }

    suspend fun toggleOneHandedMode() {
        prefs.keyboard.oneHandedModeEnabled.set(!prefs.keyboard.oneHandedModeEnabled.get())
    }

    fun executeSwipeAction(swipeAction: SwipeAction) {
        val keyData = when (swipeAction) {
            SwipeAction.CYCLE_TO_PREVIOUS_KEYBOARD_MODE -> when (activeState.keyboardMode) {
                KeyboardMode.CHARACTERS -> TextKeyData.VIEW_NUMERIC_ADVANCED
                KeyboardMode.NUMERIC_ADVANCED -> TextKeyData.VIEW_SYMBOLS2
                KeyboardMode.SYMBOLS2 -> TextKeyData.VIEW_SYMBOLS
                else -> TextKeyData.VIEW_CHARACTERS
            }
            SwipeAction.CYCLE_TO_NEXT_KEYBOARD_MODE -> when (activeState.keyboardMode) {
                KeyboardMode.CHARACTERS -> TextKeyData.VIEW_SYMBOLS
                KeyboardMode.SYMBOLS -> TextKeyData.VIEW_SYMBOLS2
                KeyboardMode.SYMBOLS2 -> TextKeyData.VIEW_NUMERIC_ADVANCED
                else -> TextKeyData.VIEW_CHARACTERS
            }
            SwipeAction.DELETE_WORD -> TextKeyData.DELETE_WORD
            SwipeAction.HIDE_KEYBOARD -> TextKeyData.IME_HIDE_UI
            SwipeAction.INSERT_SPACE -> TextKeyData.SPACE
            SwipeAction.MOVE_CURSOR_DOWN -> TextKeyData.ARROW_DOWN
            SwipeAction.MOVE_CURSOR_UP -> TextKeyData.ARROW_UP
            SwipeAction.MOVE_CURSOR_LEFT -> TextKeyData.ARROW_LEFT
            SwipeAction.MOVE_CURSOR_RIGHT -> TextKeyData.ARROW_RIGHT
            SwipeAction.MOVE_CURSOR_START_OF_LINE -> TextKeyData.MOVE_START_OF_LINE
            SwipeAction.MOVE_CURSOR_END_OF_LINE -> TextKeyData.MOVE_END_OF_LINE
            SwipeAction.MOVE_CURSOR_START_OF_PAGE -> TextKeyData.MOVE_START_OF_PAGE
            SwipeAction.MOVE_CURSOR_END_OF_PAGE -> TextKeyData.MOVE_END_OF_PAGE
            SwipeAction.SHIFT -> TextKeyData.SHIFT
            SwipeAction.REDO -> TextKeyData.REDO
            SwipeAction.UNDO -> TextKeyData.UNDO
            SwipeAction.SHOW_INPUT_METHOD_PICKER -> TextKeyData.SYSTEM_INPUT_METHOD_PICKER
            SwipeAction.SHOW_SUBTYPE_PICKER -> TextKeyData.SHOW_SUBTYPE_PICKER
            SwipeAction.SWITCH_TO_CLIPBOARD_CONTEXT -> TextKeyData.IME_UI_MODE_CLIPBOARD
            SwipeAction.SWITCH_TO_PREV_SUBTYPE -> TextKeyData.IME_PREV_SUBTYPE
            SwipeAction.SWITCH_TO_NEXT_SUBTYPE -> TextKeyData.IME_NEXT_SUBTYPE
            SwipeAction.SWITCH_TO_PREV_KEYBOARD -> TextKeyData.SYSTEM_PREV_INPUT_METHOD
            SwipeAction.TOGGLE_SMARTBAR_VISIBILITY -> TextKeyData.TOGGLE_SMARTBAR_VISIBILITY
            else -> null
        }
        if (keyData != null) {
            inputEventDispatcher.sendDownUp(keyData)
        }
    }

    fun commitCandidate(
        candidate: SuggestionCandidate,
        harvestRoute: String = HarvestRoute.AUTO_APPLIED,
        appendSpace: Boolean = true,
    ) {
        val committed = when (candidate) {
            is ClipboardSuggestionCandidate -> editorInstance.commitClipboardItem(candidate.clipboardItem)
            is AddressChipCandidate -> editorInstance.commitAddressChip(candidate.insert)
            is RecallCandidate -> editorInstance.commitRecall(candidate.text.toString(), candidate.replaceLength)
            is EmojiPredictionCandidate -> editorInstance.commitEmojiPrediction(candidate.emoji.value).also {
                if (it && prefs.emoji.historyEnabled.get()) {
                    scope.launch { EmojiHistoryHelper.markEmojiUsed(prefs, candidate.emoji) }
                }
            }
            else -> editorInstance.commitCompletion(
                candidate,
                harvestRoute = harvestRoute,
                barIndex = if (harvestRoute == HarvestRoute.BAR_PICK) {
                    nlpManager.activeCandidates.indexOf(candidate).takeIf { it >= 0 }
                } else {
                    null
                },
                appendSpace = appendSpace,
            )
        }
        if (committed) {
            scope.launch {
                candidate.sourceProvider?.notifySuggestionAccepted(subtypeManager.activeSubtype, candidate)
            }
        }
    }

    fun commitGesture(word: String) {
        // Auto-commit word with trailing space for swipe typing only if the gesture itself committed.
        val textBefore = editorInstance.activeContent.textBeforeSelection.toString()
        val smartCased = dev.patrickgold.florisboard.ime.nlp.SymSpellManager.applyPredictedCasing(word, word, textBefore)
        if (editorInstance.commitGesture(fixCase(smartCased))) {
            editorInstance.commitText(" ") // Auto-insert space after swipe word
        }
    }

    /**
     * Changes a word to the current case.
     * eg if [KeyboardState.isUppercase] is true, abc -> ABC
     *    if [caps]     is true, abc -> Abc
     *    otherwise            , abc -> abc
     */
    fun fixCase(word: String): String {
        return when(activeState.inputShiftState) {
            InputShiftState.CAPS_LOCK -> {
                word.uppercase(subtypeManager.activeSubtype.primaryLocale)
            }
            InputShiftState.SHIFTED_MANUAL, InputShiftState.SHIFTED_AUTOMATIC -> {
                word.titlecase(subtypeManager.activeSubtype.primaryLocale)
            }
            else -> word
        }
    }

    /**
     * Handles [KeyCode] arrow and move events, behaves differently depending on text selection.
     */
    fun handleArrow(code: Int, count: Int = 1) = editorInstance.apply {
        val isShiftPressed = activeState.isManualSelectionMode || inputEventDispatcher.isPressed(KeyCode.SHIFT)
        val isCtrlPressed = activeState.isCtrlPressed || inputEventDispatcher.isPressed(KeyCode.CTRL)
        val content = activeContent
        val selection = content.selection
        when (code) {
            KeyCode.ARROW_LEFT -> {
                if (!selection.isSelectionMode && activeState.isManualSelectionMode) {
                    activeState.isManualSelectionModeStart = true
                    activeState.isManualSelectionModeEnd = false
                }
                sendDownUpKeyEvent(KeyEvent.KEYCODE_DPAD_LEFT, meta(shift = isShiftPressed, ctrl = isCtrlPressed), count)
            }
            KeyCode.ARROW_RIGHT -> {
                if (!selection.isSelectionMode && activeState.isManualSelectionMode) {
                    activeState.isManualSelectionModeStart = false
                    activeState.isManualSelectionModeEnd = true
                }
                sendDownUpKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT, meta(shift = isShiftPressed, ctrl = isCtrlPressed), count)
            }
            KeyCode.ARROW_UP -> {
                if (!selection.isSelectionMode && activeState.isManualSelectionMode) {
                    activeState.isManualSelectionModeStart = true
                    activeState.isManualSelectionModeEnd = false
                }
                sendDownUpKeyEvent(KeyEvent.KEYCODE_DPAD_UP, meta(shift = isShiftPressed, ctrl = isCtrlPressed), count)
            }
            KeyCode.ARROW_DOWN -> {
                if (!selection.isSelectionMode && activeState.isManualSelectionMode) {
                    activeState.isManualSelectionModeStart = false
                    activeState.isManualSelectionModeEnd = true
                }
                sendDownUpKeyEvent(KeyEvent.KEYCODE_DPAD_DOWN, meta(shift = isShiftPressed, ctrl = isCtrlPressed), count)
            }
            KeyCode.MOVE_START_OF_PAGE -> {
                if (!selection.isSelectionMode && activeState.isManualSelectionMode) {
                    activeState.isManualSelectionModeStart = true
                    activeState.isManualSelectionModeEnd = false
                }
                sendDownUpKeyEvent(KeyEvent.KEYCODE_DPAD_UP, meta(alt = true, shift = isShiftPressed, ctrl = isCtrlPressed), count)
            }
            KeyCode.MOVE_END_OF_PAGE -> {
                if (!selection.isSelectionMode && activeState.isManualSelectionMode) {
                    activeState.isManualSelectionModeStart = false
                    activeState.isManualSelectionModeEnd = true
                }
                sendDownUpKeyEvent(KeyEvent.KEYCODE_DPAD_DOWN, meta(alt = true, shift = isShiftPressed, ctrl = isCtrlPressed), count)
            }
            KeyCode.MOVE_START_OF_LINE -> {
                if (!selection.isSelectionMode && activeState.isManualSelectionMode) {
                    activeState.isManualSelectionModeStart = true
                    activeState.isManualSelectionModeEnd = false
                }
                sendDownUpKeyEvent(KeyEvent.KEYCODE_MOVE_HOME, meta(ctrl = LineJump.addsCtrl(activeInfo.isRawInputEditor), shift = isShiftPressed), count)
            }
            KeyCode.MOVE_END_OF_LINE -> {
                if (!selection.isSelectionMode && activeState.isManualSelectionMode) {
                    activeState.isManualSelectionModeStart = false
                    activeState.isManualSelectionModeEnd = true
                }
                sendDownUpKeyEvent(KeyEvent.KEYCODE_MOVE_END, meta(ctrl = LineJump.addsCtrl(activeInfo.isRawInputEditor), shift = isShiftPressed), count)
            }
        }
    }

    /**
     * Handles a [KeyCode.CLIPBOARD_SELECT] event.
     */
    private fun handleClipboardSelect() {
        val activeSelection = editorInstance.activeContent.selection
        activeState.isManualSelectionMode = if (activeSelection.isSelectionMode) {
            if (activeState.isManualSelectionMode && activeState.isManualSelectionModeStart) {
                editorInstance.setSelection(activeSelection.start, activeSelection.start)
            } else {
                editorInstance.setSelection(activeSelection.end, activeSelection.end)
            }
            false
        } else {
            !activeState.isManualSelectionMode
        }
    }

    private fun revertPreviouslyAcceptedCandidate() {
        editorInstance.phantomSpace.candidateForRevert?.let { candidateForRevert ->
            candidateForRevert.sourceProvider?.let { sourceProvider ->
                scope.launch {
                    sourceProvider.notifySuggestionReverted(
                        subtype = subtypeManager.activeSubtype,
                        candidate = candidateForRevert,
                    )
                }
            }
        }
    }

    /**
     * Handles a [KeyCode.DELETE] event.
     */
    private fun handleBackwardDelete(unit: OperationUnit) {
        if (inputEventDispatcher.isPressed(KeyCode.SHIFT)) {
            return handleForwardDelete(unit)
        }
        activeState.batchEdit {
            it.isManualSelectionMode = false
            it.isManualSelectionModeStart = false
            it.isManualSelectionModeEnd = false
        }
        revertPreviouslyAcceptedCandidate()
        editorInstance.deleteBackwards(unit)
    }

    /**
     * Handles a [KeyCode.FORWARD_DELETE] event.
     */
    private fun handleForwardDelete(unit: OperationUnit) {
        activeState.batchEdit {
            it.isManualSelectionMode = false
            it.isManualSelectionModeStart = false
            it.isManualSelectionModeEnd = false
        }
        revertPreviouslyAcceptedCandidate()
        editorInstance.deleteForwards(unit)
    }

    /**
     * Handles a [KeyCode.ENTER] event.
     */
    private fun handleEnter() {
        val info = editorInstance.activeInfo
        val isShiftPressed = inputEventDispatcher.isPressed(KeyCode.SHIFT)
        if (editorInstance.tryPerformEnterCommitRaw()) {
            return
        }
        if (info.imeOptions.flagNoEnterAction || info.inputAttributes.flagTextMultiLine && isShiftPressed) {
            editorInstance.performEnter()
        } else {
            when (val action = info.imeOptions.action) {
                ImeOptions.Action.DONE,
                ImeOptions.Action.GO,
                ImeOptions.Action.NEXT,
                ImeOptions.Action.PREVIOUS,
                ImeOptions.Action.SEARCH,
                ImeOptions.Action.SEND -> {
                    editorInstance.performEnterAction(action)
                }
                else -> editorInstance.performEnter()
            }
        }
    }

    /**
     * Handles a [KeyCode.LANGUAGE_SWITCH] event. Also handles if the language switch should cycle
     * FlorisBoard internal or system-wide.
     */
    private fun handleLanguageSwitch() {
        when (prefs.keyboard.utilityKeyAction.get()) {
            UtilityKeyAction.DYNAMIC_SWITCH_LANGUAGE_EMOJIS,
            UtilityKeyAction.SWITCH_LANGUAGE -> subtypeManager.switchToNextSubtype()
            else -> FlorisImeService.switchToNextInputMethod()
        }
    }

    /**
     * Handles a [KeyCode.SHIFT] down event.
     */
    private fun handleShiftDown(data: KeyData) {
        val prefs = prefs.keyboard.capitalizationBehavior
        when (prefs.get()) {
            CapitalizationBehavior.CAPSLOCK_BY_DOUBLE_TAP -> {
                if (inputEventDispatcher.isConsecutiveDown(data)) {
                    activeState.inputShiftState = InputShiftState.CAPS_LOCK
                } else {
                    if (activeState.inputShiftState == InputShiftState.UNSHIFTED) {
                        activeState.inputShiftState = InputShiftState.SHIFTED_MANUAL
                    } else {
                        activeState.inputShiftState = InputShiftState.UNSHIFTED
                    }
                }
            }
            CapitalizationBehavior.CAPSLOCK_BY_CYCLE -> {
                activeState.inputShiftState = when (activeState.inputShiftState) {
                    InputShiftState.UNSHIFTED -> InputShiftState.SHIFTED_MANUAL
                    InputShiftState.SHIFTED_MANUAL -> InputShiftState.CAPS_LOCK
                    InputShiftState.SHIFTED_AUTOMATIC -> InputShiftState.UNSHIFTED
                    InputShiftState.CAPS_LOCK -> InputShiftState.UNSHIFTED
                }
            }
        }
    }

    /**
     * Handles a [KeyCode.SHIFT] up event.
     */
    private fun handleShiftUp(data: KeyData) {
        if (activeState.inputShiftState != InputShiftState.CAPS_LOCK && !inputEventDispatcher.isAnyPressed() &&
            !inputEventDispatcher.isUninterruptedEventSequence(data)) {
            activeState.inputShiftState = InputShiftState.UNSHIFTED
        }
    }

    /**
     * Handles a [KeyCode.CAPS_LOCK] event.
     */
    private fun handleCapsLock() {
        activeState.inputShiftState = InputShiftState.CAPS_LOCK
    }

    /**
     * Handles a [KeyCode.SHIFT] cancel event.
     */
    private fun handleShiftCancel() {
        activeState.inputShiftState = InputShiftState.UNSHIFTED
    }

    private fun currentModifierChordState(): ModifierChordState = ModifierChordState(
        isCtrlPressed = activeState.isCtrlPressed,
        isCtrlLocked = activeState.isCtrlLocked,
        isAltPressed = activeState.isAltPressed,
    )

    private fun updateModifierChordState(transition: (ModifierChordState) -> ModifierChordState) {
        val next = transition(currentModifierChordState())
        activeState.batchEdit {
            it.isCtrlPressed = next.isCtrlPressed
            it.isCtrlLocked = next.isCtrlLocked
            it.isAltPressed = next.isAltPressed
        }
    }

    /**
     * Handles a [KeyCode.CTRL] down event: a tap latches, a double tap locks, a tap while locked releases.
     */
    private fun handleCtrlDown(data: KeyData) {
        val isDoubleTap = inputEventDispatcher.isConsecutiveDown(data)
        updateModifierChordState { ModifierChordPolicy.onCtrlKey(it, isDoubleTap) }
    }

    /**
     * Handles a [KeyCode.CTRL] cancel event.
     */
    private fun handleCtrlCancel() {
        updateModifierChordState(ModifierChordPolicy::onCtrlCancel)
    }

    /** Holding Shift: the dial latches Ctrl, or drops whichever modifier it latched before. */
    fun onShiftDialHold() {
        updateModifierChordState(ModifierChordPolicy::onShiftHold)
    }

    /** Sliding the held Shift dial: Alt instead of Ctrl, or one Escape. */
    internal fun onShiftDialSlide(choice: ShiftDial.Choice) {
        updateModifierChordState { ModifierChordPolicy.onDialSlide(it, choice) }
        if (choice == ShiftDial.Choice.ESC) inputEventDispatcher.sendDownUp(TextKeyData.ESCAPE)
    }

    private fun meta(
        ctrl: Boolean = false,
        alt: Boolean = false,
        shift: Boolean = false,
    ): Int = editorInstance.meta(ctrl = ctrl, alt = alt, shift = shift)

    /**
     * Maps a character to a hardware [KeyEvent] code for chord dispatch.
     */
    private fun keyEventCodeForChar(char: Char): Int? {
        val upper = char.uppercaseChar()
        val keyName = when {
            upper.isLetter() -> "KEYCODE_$upper"
            upper.isDigit() -> "KEYCODE_$upper"
            upper == ' ' -> "KEYCODE_SPACE"
            upper == '\n' -> "KEYCODE_ENTER"
            else -> return null
        }
        return KeyEvent.keyCodeFromString(keyName).takeIf { it != KeyEvent.KEYCODE_UNKNOWN }
    }

    /**
     * Sends a ctrl+key chord for character keys and returns true if handled.
     */
    private fun sendCtrlChordIfNeeded(data: KeyData): Boolean {
        val chordState = currentModifierChordState()
        if (!chordState.isCtrlActive && !chordState.isAltPressed) return false
        if (!ModifierChordPolicy.consumesLatches(data.code)) return false
        if (data.code !in KeyCode.Spec.CHARACTERS) return false
        val keyEventCode = keyEventCodeForChar(data.code.toChar()) ?: return false
        val shiftPressed = inputEventDispatcher.isPressed(KeyCode.SHIFT)
        val metaState = meta(ctrl = chordState.isCtrlActive, alt = chordState.isAltPressed, shift = shiftPressed)
        return editorInstance.sendDownUpKeyEvent(keyEventCode, metaState)
    }

    /**
     * Handles a hardware [KeyEvent.KEYCODE_SPACE] event. Same as [handleSpace],
     * but skips handling changing to characters keyboard and double space periods.
     */
    fun handleHardwareKeyboardSpace() {
        val candidate = nlpManager.getAutoCommitCandidate()
        candidate?.let { commitCandidate(it) }
        // Skip handling changing to characters keyboard and double space periods
        // TODO: this is whether we commit space after selecting candidate. Should be determined by SuggestionProvider
        if (!subtypeManager.activeSubtype.primaryLocale.supportsAutoSpace &&
                candidate != null) { /* Do nothing */ } else {
            editorInstance.commitText(KeyCode.SPACE.toChar().toString())
        }
    }

    /**
     * Handles a [KeyCode.SPACE] event. Also handles the auto-correction of two space taps if
     * enabled by the user.
     */
    fun handleSpaceLongPress() {
        val modRowsVisible = prefs.keyboard.activeProfilePrefs().modRowsVisible
        android.util.Log.i("FlorisBoard_Debug", "Space long press detected! Current modRowsVisible: ${modRowsVisible.get()}")
        scope.launch {
            modRowsVisible.let { it.set(!it.get()) }
            android.util.Log.i("FlorisBoard_Debug", "New modRowsVisible: ${modRowsVisible.get()}")
            updateActiveEvaluators {
                // Full clear for the same reason as the row-visibility subscription above: the
                // modifier rows this toggles are merged into Symbols and Symbols2 too.
                keyboardCache.clear()
            }
        }
    }

    private fun handleSpace(data: KeyData) {
        // DISABLED: NLP auto-commit - we now use SymSpell autocorrect in commitTextInternal instead
        // val candidate = nlpManager.getAutoCommitCandidate()
        // candidate?.let { commitCandidate(it) }
        
        if (prefs.keyboard.spaceBarSwitchesToCharacters.get()) {
            when (activeState.keyboardMode) {
                KeyboardMode.NUMERIC_ADVANCED,
                KeyboardMode.SYMBOLS,
                KeyboardMode.SYMBOLS2 -> {
                    activeState.keyboardMode = KeyboardMode.CHARACTERS
                }
                else -> { /* Do nothing */ }
            }
        }
        if (prefs.correction.doubleSpacePeriod.get() && !editorInstance.isLiteralInput()) {
            if (inputEventDispatcher.isConsecutiveUp(data)) {
                val text = editorInstance.run { activeContent.getTextBeforeCursor(2) }
                if (text.length == 2 && DoubleSpacePeriodMatcher.matches(text)) {
                    editorInstance.deleteBackwards(OperationUnit.CHARACTERS)
                    editorInstance.commitText(". ")
                    return
                }
            }
        }
        // Always commit space - autocorrect happens in commitTextInternal
        editorInstance.commitText(KeyCode.SPACE.toChar().toString())
    }

    /**
     * Handles a [KeyCode.TOGGLE_INCOGNITO_MODE] event.
     */
    private suspend fun handleToggleIncognitoMode() {
        prefs.suggestion.forceIncognitoModeFromDynamic.set(!prefs.suggestion.forceIncognitoModeFromDynamic.get())
        val newState = !activeState.isIncognitoMode
        activeState.isIncognitoMode = newState
        editorInstance.refreshHarvestPrivacy(incognito = newState)
        lastToastReference.get()?.cancel()
        lastToastReference = WeakReference(
            if (newState) {
                appContext.showLongToast(
                    R.string.incognito_mode__toast_after_enabled,
                    "app_name" to appContext.getString(R.string.floris_app_name),
                )
            } else {
                appContext.showLongToast(
                    R.string.incognito_mode__toast_after_disabled,
                    "app_name" to appContext.getString(R.string.floris_app_name),
                )
            }
        )
    }

    /**
     * Handles a [KeyCode.TOGGLE_AUTOCORRECT] event.
     */
    private fun handleToggleAutocorrect() {
        val enabled = !prefs.correction.autoCorrect.get()
        scope.launch { prefs.correction.autoCorrect.set(enabled) }
        lastToastReference.get()?.cancel()
        lastToastReference = WeakReference(
            appContext.showLongToastSync(
                if (enabled) R.string.autocorrect__toast_on else R.string.autocorrect__toast_off,
            )
        )
    }

    /**
     * Handles a [KeyCode.KANA_SWITCHER] event
     */
    private fun handleKanaSwitch() {
        activeState.batchEdit {
            it.isKanaKata = !it.isKanaKata
            it.isCharHalfWidth = false
        }
    }

    /**
     * Handles a [KeyCode.KANA_HIRA] event
     */
    private fun handleKanaHira() {
        activeState.batchEdit {
            it.isKanaKata = false
            it.isCharHalfWidth = false
        }
    }

    /**
     * Handles a [KeyCode.KANA_KATA] event
     */
    private fun handleKanaKata() {
        activeState.batchEdit {
            it.isKanaKata = true
            it.isCharHalfWidth = false
        }
    }

    /**
     * Handles a [KeyCode.KANA_HALF_KATA] event
     */
    private fun handleKanaHalfKata() {
        activeState.batchEdit {
            it.isKanaKata = true
            it.isCharHalfWidth = true
        }
    }

    /**
     * Handles a [KeyCode.CHAR_WIDTH_SWITCHER] event
     */
    private fun handleCharWidthSwitch() {
        activeState.isCharHalfWidth = !activeState.isCharHalfWidth
    }

    /**
     * Handles a [KeyCode.CHAR_WIDTH_SWITCHER] event
     */
    private fun handleCharWidthFull() {
        activeState.isCharHalfWidth = false
    }

    /**
     * Handles a [KeyCode.CHAR_WIDTH_SWITCHER] event
     */
    private fun handleCharWidthHalf() {
        activeState.isCharHalfWidth = true
    }

    override fun onInputKeyDown(data: KeyData) {
        when (data.code) {
            KeyCode.ARROW_DOWN,
            KeyCode.ARROW_LEFT,
            KeyCode.ARROW_RIGHT,
            KeyCode.ARROW_UP,
            KeyCode.MOVE_START_OF_PAGE,
            KeyCode.MOVE_END_OF_PAGE,
            KeyCode.MOVE_START_OF_LINE,
            KeyCode.MOVE_END_OF_LINE -> {
                editorInstance.massSelection.begin()
            }
            KeyCode.SHIFT -> handleShiftDown(data)
            KeyCode.CTRL -> handleCtrlDown(data)
        }
    }

    override fun onInputKeyUp(data: KeyData) = activeState.batchEdit {
        dev.patrickgold.florisboard.ime.theme.lcars.BoardLight.onActivity()
        when (KeyRole.forKey(data)) {
            KeyRole.ALPHA, KeyRole.NUMBER, KeyRole.SYMBOL -> BoardMotion.onCharacterTyped()
            else -> {}
        }
        if (shouldClearTmuxPrefixVisualState(activeState.isTmuxPrefixActive, data.code)) {
            activeState.isTmuxPrefixActive = false
        }
        if (handleEmojiSearchKey(data)) {
            return@batchEdit
        }
        if (sendCtrlChordIfNeeded(data)) {
            updateModifierChordState { ModifierChordPolicy.afterKeyUp(it, data.code) }
            return@batchEdit
        }
        when (data.code) {
            KeyCode.ARROW_DOWN,
            KeyCode.ARROW_LEFT,
            KeyCode.ARROW_RIGHT,
            KeyCode.ARROW_UP,
            KeyCode.MOVE_START_OF_PAGE,
            KeyCode.MOVE_END_OF_PAGE,
            KeyCode.MOVE_START_OF_LINE,
            KeyCode.MOVE_END_OF_LINE -> {
                editorInstance.massSelection.end()
                handleArrow(data.code)
            }
            KeyCode.CAPS_LOCK -> handleCapsLock()
            KeyCode.CHAR_WIDTH_SWITCHER -> handleCharWidthSwitch()
            KeyCode.CHAR_WIDTH_FULL -> handleCharWidthFull()
            KeyCode.CHAR_WIDTH_HALF -> handleCharWidthHalf()
            KeyCode.CLIPBOARD_CUT -> editorInstance.performClipboardCut()
            KeyCode.CLIPBOARD_COPY -> editorInstance.performClipboardCopy()
            KeyCode.CLIPBOARD_PASTE -> editorInstance.performClipboardPaste()
            KeyCode.CLIPBOARD_SELECT -> handleClipboardSelect()
            KeyCode.CLIPBOARD_SELECT_ALL -> editorInstance.performClipboardSelectAll()
            KeyCode.CLIPBOARD_CLEAR_HISTORY -> clipboardManager.clearHistory()
            KeyCode.CLIPBOARD_CLEAR_FULL_HISTORY -> clipboardManager.clearFullHistory()
            KeyCode.CLIPBOARD_CLEAR_PRIMARY_CLIP -> {
                if (prefs.clipboard.clearPrimaryClipAffectsHistoryIfUnpinned.get()) {
                    clipboardManager.primaryClip?.let { clipboardManager.deleteClip(it, onlyIfUnpinned = true) }
                }
                clipboardManager.updatePrimaryClip(null)
                appContext.showShortToastSync(R.string.clipboard__cleared_primary_clip)
            }
            KeyCode.TOGGLE_COMPACT_LAYOUT -> scope.launch { toggleOneHandedMode() }
            KeyCode.COMPACT_LAYOUT_TO_LEFT -> scope.launch {
                prefs.keyboard.oneHandedMode.set(OneHandedMode.START)
                toggleOneHandedMode()
            }
            KeyCode.COMPACT_LAYOUT_TO_RIGHT -> scope.launch {
                prefs.keyboard.oneHandedMode.set(OneHandedMode.END)
                toggleOneHandedMode()
            }
            KeyCode.DELETE -> handleBackwardDelete(OperationUnit.CHARACTERS)
            KeyCode.DELETE_WORD -> handleBackwardDelete(OperationUnit.WORDS)
            KeyCode.ENTER -> handleEnter()
            KeyCode.FORWARD_DELETE -> handleForwardDelete(OperationUnit.CHARACTERS)
            KeyCode.FORWARD_DELETE_WORD -> handleForwardDelete(OperationUnit.WORDS)
            KeyCode.IME_SHOW_UI -> FlorisImeService.showUi()
            KeyCode.IME_HIDE_UI -> FlorisImeService.hideUi()
            KeyCode.CURSOR_JOYSTICK -> { /* Gestures only; handled in TextKeyboardLayout. */ }
            KeyCode.TMUX_PREFIX -> {
                activeState.isTmuxPrefixActive =
                    editorInstance.sendDownUpKeyEvent(KeyEvent.KEYCODE_B, KeyEvent.META_CTRL_ON)
            }
            KeyCode.TERMINAL_INTERRUPT ->
                editorInstance.sendDownUpKeyEvent(KeyEvent.KEYCODE_C, KeyEvent.META_CTRL_ON)
            KeyCode.TERMINAL_HISTORY ->
                editorInstance.sendDownUpKeyEvent(KeyEvent.KEYCODE_R, KeyEvent.META_CTRL_ON)
            KeyCode.INSERT_DATE -> editorInstance.commitText(LocalDate.now().format(DATE_KEY_FORMAT))
            KeyCode.INSERT_LAST_PLATE -> {
                val plate = LastPlate.recall(editorInstance.activeInfo.packageName)
                if (plate != null) editorInstance.commitText(plate)
                else appContext.showShortToastSync(R.string.app_key__no_plate)
            }
            KeyCode.IME_PREV_SUBTYPE -> subtypeManager.switchToPrevSubtype()
            KeyCode.IME_NEXT_SUBTYPE -> subtypeManager.switchToNextSubtype()
            KeyCode.AI_GENERATE -> {
                val editorGeneration = editorInstance.currentSessionGeneration()
                val activeContent = editorInstance.activeContent
                val selection = activeContent.selection
                val text = activeContent.text
                val selectedText = if (selection.isValid && selection.length > 0) {
                    text.substring(selection.start, selection.end)
                } else {
                    ""
                }
                val prefixText = activeContent.textBeforeSelection.toString()
                val explicitClipboard = if (selectedText.isBlank() && prefixText.isBlank()) {
                    clipboardManager.primaryClip?.text?.toString()
                } else {
                    null
                }
                val request = buildAiGenerateRequest(
                    selectedText = selectedText,
                    prefixText = prefixText,
                    clipboardText = explicitClipboard,
                    editorGeneration = editorGeneration,
                )
                scope.launch(Dispatchers.IO) {
                    appContext.showShortToastSync("Thinking...")
                    val outcome = agentActionRegistry.execute(request)
                    withContext(Dispatchers.Main) {
                        when (outcome) {
                            is AgentActionResult.Success -> {
                                editorInstance.asAgentCommitPort().commitTextIfSessionMatches(
                                    expectedGeneration = request.editorSessionGeneration,
                                    text = outcome.text,
                                )
                            }
                            is AgentActionResult.Error -> {
                                Toast.makeText(appContext, "AI Error: Check server", Toast.LENGTH_SHORT).show()
                            }
                            AgentActionResult.Cancelled -> Unit
                        }
                    }
                }
            }
            KeyCode.IME_UI_MODE_TEXT -> activeState.imeUiMode = ImeUiMode.TEXT
            KeyCode.IME_UI_MODE_MEDIA -> {
                EmojiSearchState.stop()
                activeState.imeUiMode = ImeUiMode.MEDIA
            }
            KeyCode.IME_UI_MODE_CLIPBOARD -> activeState.imeUiMode = ImeUiMode.CLIPBOARD
            KeyCode.VOICE_INPUT -> toggleVoiceInput()
            KeyCode.KANA_SWITCHER -> handleKanaSwitch()
            KeyCode.KANA_HIRA -> handleKanaHira()
            KeyCode.KANA_KATA -> handleKanaKata()
            KeyCode.KANA_HALF_KATA -> handleKanaHalfKata()
            KeyCode.LANGUAGE_SWITCH -> handleLanguageSwitch()
            KeyCode.REDO -> editorInstance.performRedo()
            KeyCode.SETTINGS -> FlorisImeService.launchSettings()
            KeyCode.TOGGLE_HOTSPOT -> appContext.hotspotController().value.toggle()
            KeyCode.TOGGLE_AGENT_PANEL -> {
                activeState.isActionsOverflowVisible = false
                activeState.imeUiMode = ImeUiMode.TEXT
                appContext.agentAttentionController().value.togglePanel()
            }
            KeyCode.DEV_SETTINGS -> FlorisImeService.launchSystemSettings(
                Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,
                Settings.ACTION_SETTINGS,
            )
            KeyCode.SHIFT -> handleShiftUp(data)
            KeyCode.SPACE -> handleSpace(data)
            KeyCode.SYSTEM_INPUT_METHOD_PICKER -> InputMethodUtils.showImePicker(appContext)
            KeyCode.SHOW_SUBTYPE_PICKER -> {
                appContext.keyboardManager.value.activeState.isSubtypeSelectionVisible = true
            }
            KeyCode.SYSTEM_PREV_INPUT_METHOD -> FlorisImeService.switchToPrevInputMethod()
            KeyCode.SYSTEM_NEXT_INPUT_METHOD -> FlorisImeService.switchToNextInputMethod()
            KeyCode.TAB -> editorInstance.sendDownUpKeyEvent(KeyEvent.KEYCODE_TAB, 0)
            KeyCode.NEWLINE -> editorInstance.performEnter()
            KeyCode.ESCAPE -> {
                editorInstance.sendDownUpKeyEvent(KeyEvent.KEYCODE_ESCAPE, 0)
            }
            KeyCode.TOGGLE_SMARTBAR_VISIBILITY -> scope.launch {
                prefs.smartbar.enabled.let { it.set(!it.get()) }
            }
            // The number row is retired (Shift puts the digits on the plates), so its toggle does
            // nothing rather than bring back a row that the next launch would reset away.
            KeyCode.TOGGLE_NUMBER_ROW -> Unit
            KeyCode.TOGGLE_DEV_ROW -> scope.launch {
                prefs.keyboard.activeProfilePrefs().devRow.let { it.set(!it.get()) }
            }
            KeyCode.TOGGLE_KEYBOARD_PROFILE -> {
                // Land on letters: a symbol page from one profile has no meaning in the other.
                // The keyboard cache is dropped by the activeProfileId observer in init.
                activeState.keyboardMode = KeyboardMode.CHARACTERS
                scope.launch {
                    prefs.keyboard.activeProfileId.set(prefs.keyboard.activeProfile().toggled().id)
                    // The plates change over left to right, like a departure board.
                    BoardMotion.startSweep(BoardMotion.Sweep.PROFILE)
                }
            }
            KeyCode.TOGGLE_ACTIONS_OVERFLOW -> {
                appContext.agentAttentionController().value.closePanel()
                activeState.isActionsOverflowVisible = !activeState.isActionsOverflowVisible
            }
            KeyCode.TOGGLE_ACTIONS_EDITOR -> {
                activeState.isActionsEditorVisible = !activeState.isActionsEditorVisible
            }
            KeyCode.TOGGLE_INCOGNITO_MODE -> scope.launch { handleToggleIncognitoMode() }
            KeyCode.TOGGLE_AUTOCORRECT -> handleToggleAutocorrect()
            KeyCode.UNDO -> editorInstance.performUndo()
            KeyCode.VIEW_CHARACTERS -> activeState.keyboardMode = KeyboardMode.CHARACTERS
            KeyCode.VIEW_NUMERIC -> activeState.keyboardMode = KeyboardMode.NUMERIC
            KeyCode.VIEW_NUMERIC_ADVANCED -> activeState.keyboardMode = KeyboardMode.NUMERIC_ADVANCED
            KeyCode.VIEW_PHONE -> activeState.keyboardMode = KeyboardMode.PHONE
            KeyCode.VIEW_PHONE2 -> activeState.keyboardMode = KeyboardMode.PHONE2
            KeyCode.VIEW_SYMBOLS -> activeState.keyboardMode = KeyboardMode.SYMBOLS
            KeyCode.VIEW_SYMBOLS2 -> activeState.keyboardMode = KeyboardMode.SYMBOLS2
            else -> {
                if (activeState.imeUiMode == ImeUiMode.MEDIA) {
                    // An emoji goes in right after the word as typed. Committing the auto-commit
                    // candidate first replaced that word with the top suggestion and added a space
                    // ("hello" then an emoji became "Hello " and the emoji).
                    editorInstance.commitEmoji(data.asString(isForDisplay = false))
                    updateModifierChordState { ModifierChordPolicy.afterKeyUp(it, data.code) }
                    return@batchEdit
                }
                when (activeState.keyboardMode) {
                    KeyboardMode.NUMERIC,
                    KeyboardMode.NUMERIC_ADVANCED,
                    KeyboardMode.PHONE,
                    KeyboardMode.PHONE2 -> when (data.type) {
                        KeyType.CHARACTER,
                        KeyType.NUMERIC -> {
                            val text = data.asString(isForDisplay = false)
                            editorInstance.commitText(text)
                        }
                        else -> when (data.code) {
                            KeyCode.PHONE_PAUSE,
                            KeyCode.PHONE_WAIT -> {
                                val text = data.asString(isForDisplay = false)
                                editorInstance.commitText(text)
                            }
                        }
                    }
                    else -> when (data.type) {
                        KeyType.CHARACTER, KeyType.NUMERIC ->{
                            val text = data.asString(isForDisplay = false)
                            if (isOperatorText(data, text)) {
                                // A coding operator such as `!=` or `::` is typed as one unit.
                                // commitChar would judge it by its first character and eat the
                                // space before `!=` as if it were a `!`.
                                nlpManager.getAutoCommitCandidate()?.let { commitCandidate(it) }
                                editorInstance.commitText(text)
                            } else {
                                val isNumber = text.isNotEmpty() && text.all { it.isDigit() }
                                if (!UCharacter.isUAlphabetic(UCharacter.codePointAt(text, 0)) && !isNumber) {
                                    // The symbol goes right after the word, as it was typed.
                                    nlpManager.getAutoCommitCandidate()?.let {
                                        commitCandidate(it, appendSpace = false)
                                    }
                                }
                                editorInstance.commitChar(text)
                            }
                        }
                        else -> {
                            flogError(LogTopic.KEY_EVENTS) { "Received unknown key: $data" }
                        }
                    }
                }
                if (activeState.inputShiftState != InputShiftState.CAPS_LOCK && !inputEventDispatcher.isPressed(KeyCode.SHIFT)) {
                    activeState.inputShiftState = InputShiftState.UNSHIFTED
                }
            }
        }
        updateModifierChordState { ModifierChordPolicy.afterKeyUp(it, data.code) }
    }

    /**
     * While emoji search is open (see [EmojiSearchState]) the letter board types into the search
     * query, not the app. Letters, digits, space and Delete are taken; Enter goes back to the
     * emoji screen. Every other key (Shift, 123, the emoji key) behaves as usual.
     */
    private fun handleEmojiSearchKey(data: KeyData): Boolean {
        if (!EmojiSearchState.isActive || activeState.imeUiMode != ImeUiMode.TEXT) return false
        when (data.code) {
            KeyCode.DELETE -> EmojiSearchState.backspace()
            KeyCode.DELETE_WORD -> EmojiSearchState.clear()
            KeyCode.SPACE, KeyCode.CJK_SPACE -> EmojiSearchState.append(" ")
            KeyCode.ENTER, KeyCode.NEWLINE -> {
                EmojiSearchState.stop()
                activeState.imeUiMode = ImeUiMode.MEDIA
            }
            else -> {
                if (data.type != KeyType.CHARACTER && data.type != KeyType.NUMERIC) return false
                if (data.code <= 0 && data.code != KeyCode.MULTIPLE_CODE_POINTS) return false
                val text = data.asString(isForDisplay = false)
                if (text.isEmpty()) return false
                EmojiSearchState.append(text)
                if (activeState.inputShiftState != InputShiftState.CAPS_LOCK &&
                    !inputEventDispatcher.isPressed(KeyCode.SHIFT)
                ) {
                    activeState.inputShiftState = InputShiftState.UNSHIFTED
                }
            }
        }
        updateModifierChordState { ModifierChordPolicy.afterKeyUp(it, data.code) }
        return true
    }

    /** A multi-character key that is not a letter cluster: the coding symbol layer's operators. */
    private fun isOperatorText(data: KeyData, text: String): Boolean =
        data.code == KeyCode.MULTIPLE_CODE_POINTS && text.length > 1 &&
            text.none { Character.isLetterOrDigit(it) }

    override fun onInputKeyCancel(data: KeyData) {
        when (data.code) {
            KeyCode.ARROW_DOWN,
            KeyCode.ARROW_LEFT,
            KeyCode.ARROW_RIGHT,
            KeyCode.ARROW_UP,
            KeyCode.MOVE_START_OF_PAGE,
            KeyCode.MOVE_END_OF_PAGE,
            KeyCode.MOVE_START_OF_LINE,
            KeyCode.MOVE_END_OF_LINE -> {
                editorInstance.massSelection.end()
            }
            KeyCode.SHIFT -> handleShiftCancel()
            KeyCode.CTRL -> handleCtrlCancel()
        }
    }

    override fun onInputKeyRepeat(data: KeyData) {
        FlorisImeService.inputFeedbackController()?.keyRepeatedAction(data)
        if (data.code == KeyCode.DELETE || data.code == KeyCode.DELETE_WORD) {
            BoardMotion.onDeleteRepeat()
            // A light tick from the finger on every repeat, in step with the haptic tick above.
            dev.patrickgold.florisboard.ime.theme.lcars.BoardLight.onRepeatTick()
        }
        when (data.code) {
            KeyCode.ARROW_DOWN,
            KeyCode.ARROW_LEFT,
            KeyCode.ARROW_RIGHT,
            KeyCode.ARROW_UP,
            KeyCode.MOVE_START_OF_PAGE,
            KeyCode.MOVE_END_OF_PAGE,
            KeyCode.MOVE_START_OF_LINE,
            KeyCode.MOVE_END_OF_LINE -> handleArrow(data.code)
            else -> onInputKeyUp(data)
        }
    }

    private fun reevaluateDebugFlags() {
        val devtoolsEnabled = prefs.devtools.enabled.get()
        activeState.batchEdit {
            activeState.debugShowDragAndDropHelpers = devtoolsEnabled && prefs.devtools.showDragAndDropHelpers.get()
        }
    }

    fun onHardwareKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (event != null && isVirtualKeyDevice(event.deviceId)) {
            return false
        }
        when (keyCode) {
            KeyEvent.KEYCODE_SPACE -> {
                handleHardwareKeyboardSpace()
                return true
            }
            KeyEvent.KEYCODE_ENTER -> {
                handleEnter()
                return true
            }
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> {
                inputEventDispatcher.sendDown(TextKeyData.SHIFT)
                return true
            }
            else -> return false
        }
    }

    fun onHardwareKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (event != null && isVirtualKeyDevice(event.deviceId)) {
            return false
        }
        when (keyCode) {
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> {
                inputEventDispatcher.sendUp(TextKeyData.SHIFT)
                return true
            }
            else -> return false
        }
    }

    inner class KeyboardManagerResources {
        val composers = MutableLiveData<Map<ExtensionComponentName, Composer>>(emptyMap())
        val currencySets = MutableLiveData<Map<ExtensionComponentName, CurrencySet>>(emptyMap())
        val layouts = MutableLiveData<Map<LayoutType, Map<ExtensionComponentName, LayoutArrangementComponent>>>(emptyMap())
        val popupMappings = MutableLiveData<Map<ExtensionComponentName, PopupMappingComponent>>(emptyMap())
        val punctuationRules = MutableLiveData<Map<ExtensionComponentName, PunctuationRule>>(emptyMap())
        val subtypePresets = MutableLiveData<List<SubtypePreset>>(emptyList())

        private val anyChangedGuard = Mutex(locked = false)
        val anyChanged = MutableLiveData(Unit)

        init {
            scope.launch(Dispatchers.Main.immediate) {
                extensionManager.keyboardExtensions.observeForever { keyboardExtensions ->
                    scope.launch {
                        anyChangedGuard.withLock {
                            parseKeyboardExtensions(keyboardExtensions)
                        }
                    }
                }
            }
        }

        private fun parseKeyboardExtensions(keyboardExtensions: List<KeyboardExtension>) {
            val localComposers = mutableMapOf<ExtensionComponentName, Composer>()
            val localCurrencySets = mutableMapOf<ExtensionComponentName, CurrencySet>()
            val localLayouts = mutableMapOf<LayoutType, MutableMap<ExtensionComponentName, LayoutArrangementComponent>>()
            val localPopupMappings = mutableMapOf<ExtensionComponentName, PopupMappingComponent>()
            val localPunctuationRules = mutableMapOf<ExtensionComponentName, PunctuationRule>()
            val localSubtypePresets = mutableListOf<SubtypePreset>()
            for (layoutType in LayoutType.entries) {
                localLayouts[layoutType] = mutableMapOf()
            }
            for (keyboardExtension in keyboardExtensions) {
                keyboardExtension.composers.forEach { composer ->
                    localComposers[ExtensionComponentName(keyboardExtension.meta.id, composer.id)] = composer
                }
                keyboardExtension.currencySets.forEach { currencySet ->
                    localCurrencySets[ExtensionComponentName(keyboardExtension.meta.id, currencySet.id)] = currencySet
                }
                keyboardExtension.layouts.forEach { (type, layoutComponents) ->
                    for (layoutComponent in layoutComponents) {
                        localLayouts[LayoutType.entries.first { it.id == type }]!![ExtensionComponentName(keyboardExtension.meta.id, layoutComponent.id)] = layoutComponent
                    }
                }
                keyboardExtension.popupMappings.forEach { popupMapping ->
                    localPopupMappings[ExtensionComponentName(keyboardExtension.meta.id, popupMapping.id)] = popupMapping
                }
                keyboardExtension.punctuationRules.forEach { punctuationRule ->
                    localPunctuationRules[ExtensionComponentName(keyboardExtension.meta.id, punctuationRule.id)] = punctuationRule
                }
                localSubtypePresets.addAll(keyboardExtension.subtypePresets)
            }
            localSubtypePresets.sortBy { it.locale.displayName() }
            for (languageCode in listOf("en-CA", "en-AU", "en-UK", "en-US")) {
                val index: Int = localSubtypePresets.indexOfFirst { it.locale.languageTag() == languageCode }
                if (index > 0) {
                    localSubtypePresets.add(0, localSubtypePresets.removeAt(index))
                }
            }
            subtypePresets.postValue(localSubtypePresets)
            composers.postValue(localComposers)
            currencySets.postValue(localCurrencySets)
            layouts.postValue(localLayouts)
            popupMappings.postValue(localPopupMappings)
            punctuationRules.postValue(localPunctuationRules)
            anyChanged.postValue(Unit)
        }
    }

    private inner class ComputingEvaluatorImpl(
        override val version: Int,
        override val keyboard: Keyboard,
        override val editorInfo: FlorisEditorInfo,
        override val state: KeyboardState,
        override val subtype: Subtype,
    ) : ComputingEvaluator {

        override fun context(): Context = appContext

        val androidKeyguardManager = context().systemService(AndroidKeyguardManager::class)

        override fun displayLanguageNamesIn(): DisplayLanguageNamesIn {
            return prefs.localization.displayLanguageNamesIn.get()
        }

        override fun evaluateEnabled(data: KeyData): Boolean {
            return when (data.code) {
                KeyCode.CLIPBOARD_COPY,
                KeyCode.CLIPBOARD_CUT -> {
                    state.isSelectionMode && editorInfo.isRichInputEditor
                }
                KeyCode.CLIPBOARD_PASTE -> {
                    !androidKeyguardManager.let { it.isDeviceLocked || it.isKeyguardLocked }
                        && clipboardManager.canBePasted(clipboardManager.primaryClip)
                }
                KeyCode.CLIPBOARD_CLEAR_PRIMARY_CLIP -> {
                    clipboardManager.canBePasted(clipboardManager.primaryClip)
                }
                KeyCode.CLIPBOARD_SELECT_ALL -> {
                    editorInfo.isRichInputEditor
                }
                KeyCode.TOGGLE_INCOGNITO_MODE -> when (prefs.suggestion.incognitoMode.get()) {
                    IncognitoMode.FORCE_OFF, IncognitoMode.FORCE_ON -> false
                    IncognitoMode.DYNAMIC_ON_OFF -> !editorInfo.imeOptions.flagNoPersonalizedLearning
                }
                KeyCode.LANGUAGE_SWITCH -> {
                    subtypeManager.subtypes.size > 1
                }
                else -> true
            }
        }

        override fun evaluateVisible(data: KeyData): Boolean {
            return when (data.code) {
                KeyCode.IME_UI_MODE_TEXT,
                KeyCode.IME_UI_MODE_MEDIA -> {
                    val tempUtilityKeyAction = when {
                        prefs.keyboard.utilityKeyEnabled.get() -> prefs.keyboard.utilityKeyAction.get()
                        else -> UtilityKeyAction.DISABLED
                    }
                    when (tempUtilityKeyAction) {
                        UtilityKeyAction.DISABLED,
                        UtilityKeyAction.SWITCH_LANGUAGE,
                        UtilityKeyAction.SWITCH_KEYBOARD_APP -> false
                        UtilityKeyAction.SWITCH_TO_EMOJIS -> true
                        UtilityKeyAction.DYNAMIC_SWITCH_LANGUAGE_EMOJIS -> !shouldShowLanguageSwitch()
                    }
                }
                KeyCode.LANGUAGE_SWITCH -> {
                    val tempUtilityKeyAction = when {
                        prefs.keyboard.utilityKeyEnabled.get() -> prefs.keyboard.utilityKeyAction.get()
                        else -> UtilityKeyAction.DISABLED
                    }
                    when (tempUtilityKeyAction) {
                        UtilityKeyAction.DISABLED,
                        UtilityKeyAction.SWITCH_TO_EMOJIS -> false
                        UtilityKeyAction.SWITCH_LANGUAGE,
                        UtilityKeyAction.SWITCH_KEYBOARD_APP -> true
                        UtilityKeyAction.DYNAMIC_SWITCH_LANGUAGE_EMOJIS -> shouldShowLanguageSwitch()
                    }
                }
                else -> true
            }
        }

        override fun isSlot(data: KeyData): Boolean {
            return CurrencySet.isCurrencySlot(data.code)
        }

        override fun slotData(data: KeyData): KeyData? {
            return subtypeManager.getCurrencySet(subtype).getSlot(data.code)
        }

        fun asSmartbarQuickActionsEvaluator(): ComputingEvaluatorImpl {
            return ComputingEvaluatorImpl(
                version = version,
                keyboard = SmartbarQuickActionsKeyboard,
                editorInfo = editorInfo,
                state = state,
                subtype = Subtype.DEFAULT,
            )
        }
    }
}

/** Pure mapping of the keyboard's voice flags to the state name reported to the watch. */
internal fun voiceStateName(isRecording: Boolean, isTranscribing: Boolean): String = when {
    isRecording -> "recording"
    isTranscribing -> "transcribing"
    else -> "idle"
}
