package dev.patrickgold.florisboard.ime.voice

import dev.patrickgold.florisboard.audio.Recorder
import dev.patrickgold.florisboard.audio.WavTools
import dev.patrickgold.florisboard.ime.ImeUiMode
import dev.patrickgold.florisboard.net.WhisperClient
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicLong

data class VoiceStoppedCapture(
    val file: File,
    val metadata: Recorder.CaptureMetadata?,
)

interface VoiceRecorderPort {
    fun start(): File
    fun pause()
    fun resume()
    fun stop(): VoiceStoppedCapture
    fun maxAmplitude(): Int
    fun capturedMs(): Long
}

data class VoiceTranscriptionResult(
    val text: String,
    val verbatimText: String?,
    val provider: String,
    val model: String,
    val engineResponseJson: String,
)

interface VoiceTranscriberPort {
    suspend fun transcribe(
        audioFile: File,
        provider: VoiceManager.TranscriptionProvider,
    ): Result<VoiceTranscriptionResult>
}

interface VoiceArchivePort {
    fun enqueue(audioFile: File, sidecarFile: File)
    suspend fun drain(): Int
}

interface VoiceEditorDeliveryPort {
    /**
     * Returns the monotonic editor session generation for the currently focused editor.
     * Defaults to `0L` until wired to `EditorInstance.currentSessionGeneration`.
     */
    val editorGenerationProvider: () -> Long
        get() = { 0L }

    /**
     * Commits [text] to the editor if [expectedGeneration] still matches. Returns true if committed.
     */
    fun deliverTranscript(
        audioFile: File,
        text: String,
        outputMode: VoiceOutputMode,
        expectedGeneration: Long,
    ): Boolean

    fun syncUiState(
        isRecording: Boolean,
        isPaused: Boolean,
        isTranscribing: Boolean,
        targetUiMode: ImeUiMode? = null,
    ) = Unit

    fun showToast(message: String, longDuration: Boolean = false) = Unit
}

interface VoiceSessionStorePort {
    val currentProvider: VoiceManager.TranscriptionProvider
    val currentOutputMode: VoiceOutputMode

    suspend fun initializeDurableStateAndRecover(): List<File>
    fun recordCaptureStarted(file: File, provider: VoiceManager.TranscriptionProvider)
    fun recordCaptureSaved(file: File, capture: Recorder.CaptureMetadata?)
    fun addPending(file: File, provider: VoiceManager.TranscriptionProvider)
    fun removePending(filePath: String)
    fun getPendingFiles(): List<VoiceManager.PendingRecording>
    suspend fun markTranscribing(file: File, provider: VoiceManager.TranscriptionProvider)
    suspend fun markReady(
        file: File,
        provider: String,
        cleaned: String,
        verbatim: String?,
        raw: String,
        durationMs: Long? = null,
    )

    suspend fun markFailed(
        file: File,
        provider: VoiceManager.TranscriptionProvider,
        error: String,
    )
}

class AndroidVoiceRecorderAdapter(
    private val recorder: Recorder,
) : VoiceRecorderPort {
    override fun start(): File = recorder.start()
    override fun pause() = recorder.pause()
    override fun resume() = recorder.resume()
    override fun stop(): VoiceStoppedCapture {
        val file = recorder.stop()
        return VoiceStoppedCapture(file = file, metadata = recorder.lastCapture)
    }

    override fun maxAmplitude(): Int = recorder.maxAmplitude()
    override fun capturedMs(): Long = recorder.capturedMs()
}

object WhisperVoiceTranscriberAdapter : VoiceTranscriberPort {
    override suspend fun transcribe(
        audioFile: File,
        provider: VoiceManager.TranscriptionProvider,
    ): Result<VoiceTranscriptionResult> = WhisperClient.transcribe(audioFile, provider).map { result ->
        VoiceTranscriptionResult(
            text = result.text,
            verbatimText = result.verbatimText,
            provider = result.provider,
            model = result.model,
            engineResponseJson = result.raw.toString(),
        )
    }
}

class ArchiveQueueVoiceArchiveAdapter(
    private val archiveQueueProvider: () -> ArchiveQueue,
) : VoiceArchivePort {
    constructor(archiveQueue: ArchiveQueue) : this({ archiveQueue })

    override fun enqueue(audioFile: File, sidecarFile: File) =
        archiveQueueProvider().enqueue(audioFile, sidecarFile)

    override suspend fun drain(): Int = archiveQueueProvider().drain()
}

class VoiceManagerStoreAdapter(
    private val voiceManagerProvider: () -> VoiceManager,
) : VoiceSessionStorePort {
    private val vm: VoiceManager get() = voiceManagerProvider()

    override val currentProvider: VoiceManager.TranscriptionProvider
        get() = vm.transcriptionProvider.value

    override val currentOutputMode: VoiceOutputMode
        get() = vm.outputMode.value

    override suspend fun initializeDurableStateAndRecover(): List<File> =
        vm.initializeDurableStateAndRecover()

    override fun recordCaptureStarted(file: File, provider: VoiceManager.TranscriptionProvider) =
        vm.recordCaptureStarted(file, provider)

    override fun recordCaptureSaved(file: File, capture: Recorder.CaptureMetadata?) =
        vm.recordCaptureSaved(file, capture)

    override fun addPending(file: File, provider: VoiceManager.TranscriptionProvider) =
        vm.addPending(file, provider)

    override fun removePending(filePath: String) = vm.removePending(filePath)

    override fun getPendingFiles(): List<VoiceManager.PendingRecording> = vm.getPendingFiles()

    override suspend fun markTranscribing(file: File, provider: VoiceManager.TranscriptionProvider) =
        vm.markTranscribing(file, provider)

    override suspend fun markReady(
        file: File,
        provider: String,
        cleaned: String,
        verbatim: String?,
        raw: String,
        durationMs: Long?,
    ) = vm.markReady(file, provider, cleaned, verbatim, raw, durationMs)

    override suspend fun markFailed(
        file: File,
        provider: VoiceManager.TranscriptionProvider,
        error: String,
    ) = vm.markFailed(file, provider, error)
}

/**
 * Owns the end-to-end voice capture, finalization, transcription, sidecar custody, durable
 * retry queue, and non-blocking corpus archive lifecycle.
 */
class VoiceSessionCoordinator(
    private val scope: CoroutineScope,
    private val recorderFactory: () -> VoiceRecorderPort,
    private val transcriber: VoiceTranscriberPort,
    private val archive: VoiceArchivePort,
    private val editorDelivery: VoiceEditorDeliveryPort,
    private val store: VoiceSessionStorePort,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val transcriptionWatchdogMillis: Long = DEFAULT_TRANSCRIPTION_WATCHDOG_MILLIS,
    private val amplitudePollIntervalMs: Long = DEFAULT_AMPLITUDE_POLL_INTERVAL_MS,
    private val durationPollIntervalMs: Long = DEFAULT_DURATION_POLL_INTERVAL_MS,
    private val maxCaptureMs: Long = WavTools.MAX_CAPTURE_MS,
    private val nearLimitLeadMs: Long = DEFAULT_NEAR_LIMIT_LEAD_MS,
    private val sidecarWriter: (
        audioFile: File,
        rawText: String,
        displayText: String,
        verbatimText: String?,
        provider: String,
        model: String,
        engineResponseJson: String,
        capture: Recorder.CaptureMetadata?,
    ) -> File? = { audioFile, rawText, displayText, verbatimText, provider, model, engineResponseJson, capture ->
        VoiceTranscriptFormatter.writeSidecar(
            audioFile = audioFile,
            rawText = rawText,
            displayText = displayText,
            verbatimText = verbatimText,
            provider = provider,
            model = model,
            engineResponseJson = engineResponseJson,
            capture = capture,
            onWriteError = { error ->
                editorDelivery.showToast(
                    "Voice: metadata write failed (${error.message?.take(60)})",
                    longDuration = true,
                )
            },
        )
    },
) {
    companion object {
        /**
         * Watchdog bounding how long a single take may hold the voice transcription mutex.
         * Failing the take at this cap keeps it recoverable from Voice Inbox while letting the
         * pending drain move past a stalled relay.
         */
        const val DEFAULT_TRANSCRIPTION_WATCHDOG_MILLIS = 10L * 60 * 1000
        const val DEFAULT_AMPLITUDE_POLL_INTERVAL_MS = 16L
        const val DEFAULT_DURATION_POLL_INTERVAL_MS = 500L
        const val DEFAULT_NEAR_LIMIT_LEAD_MS = 90_000L
    }

    private data class VoiceTranscriptionOutcome(
        val cleanedText: String,
        val verbatimText: String?,
    )

    private data class StopRequest(
        val recorder: VoiceRecorderPort,
        val provider: VoiceManager.TranscriptionProvider,
        val editorGeneration: Long,
        val deliverToEditor: Boolean,
        val foregroundToken: Long,
    )

    private val captureLock = Any()
    private val transcriptionMutex = Mutex()
    private val foregroundTokenCounter = AtomicLong(0L)

    private val _sessionState = MutableStateFlow<VoiceSessionState>(VoiceSessionState.Idle)
    val sessionState: StateFlow<VoiceSessionState> = _sessionState.asStateFlow()

    private val _whisperAmplitude = MutableStateFlow(0f)
    val whisperAmplitude: StateFlow<Float> = _whisperAmplitude.asStateFlow()

    private var activeRecorder: VoiceRecorderPort? = null
    private var activeEditorGeneration: Long = 0L

    @Volatile
    private var lastAudioFile: File? = null

    @Volatile
    private var foregroundToken: Long = 0L

    @Volatile
    private var foregroundTranscriptionFile: String? = null

    private var amplitudePollingJob: Job? = null
    private var durationMonitorJob: Job? = null
    private var pendingDrainJob: Job? = null
    private var archiveDrainJob: Job? = null
    private var activeFinalizeJob: Job? = null

    /**
     * Starts startup durable recovery and sequential drain of any previously pending takes.
     */
    fun startDurableRecoveryAndDrain(): Job {
        return retryAllPending()
    }

    /**
     * Begins a lossless voice capture session. Rejects re-entrant calls while another capture
     * or finalization is active so a live take is never replaced or orphaned.
     */
    fun startVoiceCapture(): Boolean {
        val startedRecorder: VoiceRecorderPort
        synchronized(captureLock) {
            val current = _sessionState.value
            if (current is VoiceSessionState.Capturing) {
                editorDelivery.syncUiState(
                    isRecording = true,
                    isPaused = current.isPaused,
                    isTranscribing = false,
                    targetUiMode = ImeUiMode.VOICE,
                )
                return false
            }
            if (current is VoiceSessionState.Finalizing) {
                return false
            }

            val captureRecorder = recorderFactory()
            val startedFile = runCatching { captureRecorder.start() }.getOrElse {
                _sessionState.value = VoiceSessionState.Idle
                editorDelivery.syncUiState(
                    isRecording = false,
                    isPaused = false,
                    isTranscribing = false,
                    targetUiMode = ImeUiMode.TEXT,
                )
                editorDelivery.showToast(
                    "Voice recording could not start; no active take was replaced",
                    longDuration = true,
                )
                return false
            }

            val provider = store.currentProvider
            val editorGeneration = editorDelivery.editorGenerationProvider()
            foregroundToken = 0L
            foregroundTranscriptionFile = null
            activeRecorder = captureRecorder
            activeEditorGeneration = editorGeneration
            startedRecorder = captureRecorder

            runCatching { store.recordCaptureStarted(startedFile, provider) }
            _sessionState.value = VoiceSessionState.Capturing(isPaused = false)
            editorDelivery.syncUiState(
                isRecording = true,
                isPaused = false,
                isTranscribing = false,
                targetUiMode = ImeUiMode.VOICE,
            )
        }

        startAmplitudePolling(startedRecorder)
        startDurationMonitoring(startedRecorder)
        return true
    }

    private fun startAmplitudePolling(recorder: VoiceRecorderPort) {
        amplitudePollingJob?.cancel()
        amplitudePollingJob = scope.launch(defaultDispatcher) {
            try {
                while (isActive && _sessionState.value is VoiceSessionState.Capturing) {
                    val amp = recorder.maxAmplitude()
                    _whisperAmplitude.value = (amp.toFloat() / 32768f).coerceIn(0f, 1f)
                    delay(amplitudePollIntervalMs)
                }
            } finally {
                _whisperAmplitude.value = 0f
            }
        }
    }

    private fun startDurationMonitoring(recorder: VoiceRecorderPort) {
        durationMonitorJob?.cancel()
        durationMonitorJob = scope.launch(defaultDispatcher) {
            var warnedNearLimit = false
            while (isActive && _sessionState.value is VoiceSessionState.Capturing) {
                // The transcription API caps uploads at 25 MiB. Warn near the limit, then
                // finalize and transcribe what we have so the transcript is never lost.
                val captured = recorder.capturedMs()
                if (!warnedNearLimit && captured >= maxCaptureMs - nearLimitLeadMs) {
                    warnedNearLimit = true
                    editorDelivery.showToast(
                        "Voice: about 90 seconds left before the transcription limit",
                        longDuration = true,
                    )
                }
                if (captured >= maxCaptureMs) {
                    editorDelivery.showToast(
                        "Voice: reached the ${maxCaptureMs / 60_000} minute limit — transcribing now",
                        longDuration = true,
                    )
                    submitVoiceCapture()
                    break
                }
                delay(durationPollIntervalMs)
            }
        }
    }

    fun pauseVoiceCapture() {
        synchronized(captureLock) {
            val current = _sessionState.value
            if (current !is VoiceSessionState.Capturing || current.isPaused) return
            activeRecorder?.pause()
            _sessionState.value = VoiceSessionState.Capturing(isPaused = true)
            editorDelivery.syncUiState(
                isRecording = true,
                isPaused = true,
                isTranscribing = false,
            )
        }
    }

    fun resumeVoiceCapture() {
        synchronized(captureLock) {
            val current = _sessionState.value
            if (current !is VoiceSessionState.Capturing || !current.isPaused) return
            activeRecorder?.resume()
            _sessionState.value = VoiceSessionState.Capturing(isPaused = false)
            editorDelivery.syncUiState(
                isRecording = true,
                isPaused = false,
                isTranscribing = false,
            )
        }
    }

    fun submitVoiceCapture(): Job? {
        if (_sessionState.value !is VoiceSessionState.Capturing) return null
        return stopVoiceCapture(deliverToEditor = true)
    }

    fun hasActiveVoiceSession(): Boolean = _sessionState.value.isActive

    /** Finalizes a take before its input connection/window/service disappears. */
    fun finalizeVoiceCaptureForLifecycle(): Job? {
        if (_sessionState.value !is VoiceSessionState.Capturing) return null
        return stopVoiceCapture(deliverToEditor = false, resetUiToText = false)
    }

    /** A completed foreground request may keep running, but it no longer owns an editor. */
    fun detachVoiceTranscriptionForLifecycle() {
        synchronized(captureLock) {
            foregroundToken = 0L
            foregroundTranscriptionFile = null
            if (_sessionState.value is VoiceSessionState.Finalizing ||
                _sessionState.value is VoiceSessionState.Transcribing
            ) {
                _sessionState.value = VoiceSessionState.Idle
            }
            editorDelivery.syncUiState(
                isRecording = _sessionState.value.isRecording,
                isPaused = _sessionState.value.isPaused,
                isTranscribing = false,
            )
        }
    }

    /**
     * Stops active capture immediately from the caller's perspective, transitioning UI state
     * without blocking while `recorder.stop()` flushes PCM and patches the WAV header on IO.
     */
    fun stopVoiceCapture(
        deliverToEditor: Boolean = true,
        resetUiToText: Boolean = !deliverToEditor,
    ): Job? {
        val stopRequest = synchronized(captureLock) {
            if (_sessionState.value !is VoiceSessionState.Capturing) return null
            val recorderToStop = activeRecorder ?: return null
            activeRecorder = null
            amplitudePollingJob?.cancel()
            amplitudePollingJob = null
            durationMonitorJob?.cancel()
            durationMonitorJob = null
            _whisperAmplitude.value = 0f

            // A take goes to the provider selected when it stops, not when it started: the bar shows
            // one provider and lets it change mid-take, so the take must follow what is shown.
            val provider = store.currentProvider
            val editorGeneration = activeEditorGeneration
            val token = if (deliverToEditor) {
                foregroundTokenCounter.incrementAndGet().also { foregroundToken = it }
            } else {
                foregroundToken = 0L
                foregroundTranscriptionFile = null
                0L
            }

            if (deliverToEditor) {
                _sessionState.value = VoiceSessionState.Finalizing
                editorDelivery.syncUiState(
                    isRecording = false,
                    isPaused = false,
                    isTranscribing = true,
                    targetUiMode = ImeUiMode.VOICE,
                )
            } else {
                _sessionState.value = VoiceSessionState.Idle
                editorDelivery.syncUiState(
                    isRecording = false,
                    isPaused = false,
                    isTranscribing = false,
                    targetUiMode = if (resetUiToText) ImeUiMode.TEXT else null,
                )
            }

            StopRequest(
                recorder = recorderToStop,
                provider = provider,
                editorGeneration = editorGeneration,
                deliverToEditor = deliverToEditor,
                foregroundToken = token,
            )
        }

        val job = scope.launch(ioDispatcher) {
            finalizeStoppedCapture(stopRequest)
        }
        activeFinalizeJob = job
        return job
    }

    fun retryTranscription(): Job? {
        val file = lastAudioFile ?: return null
        if (hasActiveVoiceSession()) return null
        val snapshot = VoiceCaptureSnapshot(
            audioFile = file,
            provider = store.currentProvider,
            captureMetadata = null,
            deliverToEditor = true,
            editorGeneration = editorDelivery.editorGenerationProvider(),
        )
        return performTranscription(snapshot)
    }

    /**
     * Detaches editor delivery, returns UI immediately to Idle/TEXT, and stops any active
     * capture off-main-thread without discarding recorded corpus audio.
     */
    fun cancelVoiceInput(): Job? {
        val stopRequest = synchronized(captureLock) {
            amplitudePollingJob?.cancel()
            amplitudePollingJob = null
            durationMonitorJob?.cancel()
            durationMonitorJob = null
            _whisperAmplitude.value = 0f
            foregroundToken = 0L
            foregroundTranscriptionFile = null

            val wasCapturing = _sessionState.value is VoiceSessionState.Capturing
            val recorderToStop = if (wasCapturing) activeRecorder.also { activeRecorder = null } else null
            // A take goes to the provider selected when it stops, not when it started: the bar shows
            // one provider and lets it change mid-take, so the take must follow what is shown.
            val provider = store.currentProvider
            val editorGeneration = activeEditorGeneration

            _sessionState.value = VoiceSessionState.Idle
            editorDelivery.syncUiState(
                isRecording = false,
                isPaused = false,
                isTranscribing = false,
                targetUiMode = ImeUiMode.TEXT,
            )

            if (wasCapturing && recorderToStop != null) {
                StopRequest(
                    recorder = recorderToStop,
                    provider = provider,
                    editorGeneration = editorGeneration,
                    deliverToEditor = false,
                    foregroundToken = 0L,
                )
            } else {
                null
            }
        }

        if (stopRequest == null) return null
        val job = scope.launch(ioDispatcher) {
            finalizeStoppedCapture(stopRequest)
        }
        activeFinalizeJob = job
        return job
    }

    fun retryVoiceTake(take: VoiceTake): Job? {
        val audioFile = take.audioPath?.let(::File) ?: return null
        if (!audioFile.exists()) return null
        // A manual retry is an explicit user action and follows the provider currently shown in
        // the voice UI. Automatic pending recovery remains pinned to the take's saved provider.
        val snapshot = VoiceCaptureSnapshot(
            audioFile = audioFile,
            provider = store.currentProvider,
            captureMetadata = null,
            deliverToEditor = false,
            editorGeneration = editorDelivery.editorGenerationProvider(),
        )
        return performTranscription(snapshot)
    }

    fun retryAllPending(): Job {
        pendingDrainJob?.takeIf { it.isActive }?.let { return it }
        val job = scope.launch(ioDispatcher) {
            store.initializeDurableStateAndRecover()
            drainPendingSequentially()
        }
        pendingDrainJob = job
        return job
    }

    internal suspend fun drainPendingSequentially() {
        // A take that fails for both its pinned provider and the currently-selected provider is
        // "stuck" for this pass. Leave it pending (it is not lost — it is retried on the next drain
        // trigger or startup) but move on to the remaining takes, so one unreachable or hung take
        // cannot hold the queue behind it hostage. Each take is attempted at most once per pass.
        val attemptedThisPass = mutableSetOf<String>()
        while (true) {
            val pending = store.getPendingFiles().firstOrNull { it.filePath !in attemptedThisPass } ?: return
            attemptedThisPass.add(pending.filePath)
            val audioFile = File(pending.filePath)
            if (!audioFile.exists()) {
                store.markFailed(audioFile, pending.provider, "Audio file is no longer available")
                store.removePending(pending.filePath)
                continue
            }
            if (transcribeTake(audioFile, pending.provider, capture = null) != null) continue
            // Fall back to the provider the user currently has selected before treating the take
            // as stuck this pass so an offline pinned node cannot strand newer takes.
            val current = store.currentProvider
            if (current != pending.provider) {
                transcribeTake(audioFile, current, capture = null)
            }
        }
    }

    private suspend fun finalizeStoppedCapture(request: StopRequest) {
        val stopped = try {
            request.recorder.stop()
        } catch (incomplete: Recorder.RecordingIncompleteException) {
            lastAudioFile = incomplete.file
            runCatching { store.recordCaptureSaved(incomplete.file, incomplete.metadata) }
            store.addPending(incomplete.file, request.provider)
            store.markFailed(
                incomplete.file,
                request.provider,
                incomplete.message ?: "Recording ended abnormally",
            )
            val stillForeground = request.deliverToEditor &&
                request.foregroundToken != 0L &&
                foregroundToken == request.foregroundToken
            if (stillForeground) {
                val message = "Voice: recording ended early (${incomplete.message?.take(60)}) — saved in Voice Inbox"
                synchronized(captureLock) {
                    if (foregroundToken == request.foregroundToken) {
                        foregroundToken = 0L
                        foregroundTranscriptionFile = null
                        _sessionState.value = VoiceSessionState.Error(message, incomplete.file)
                        editorDelivery.syncUiState(
                            isRecording = false,
                            isPaused = false,
                            isTranscribing = false,
                            targetUiMode = ImeUiMode.VOICE,
                        )
                    }
                }
                editorDelivery.showToast(message, longDuration = true)
            }
            return
        } catch (_: Throwable) {
            val stillForeground = request.deliverToEditor &&
                request.foregroundToken != 0L &&
                foregroundToken == request.foregroundToken
            if (stillForeground) {
                synchronized(captureLock) {
                    if (foregroundToken == request.foregroundToken) {
                        foregroundToken = 0L
                        foregroundTranscriptionFile = null
                        _sessionState.value = VoiceSessionState.Idle
                        editorDelivery.syncUiState(
                            isRecording = false,
                            isPaused = false,
                            isTranscribing = false,
                            targetUiMode = ImeUiMode.TEXT,
                        )
                    }
                }
            }
            return
        }

        lastAudioFile = stopped.file
        runCatching { store.recordCaptureSaved(stopped.file, stopped.metadata) }

        val stillForeground = request.deliverToEditor &&
            request.foregroundToken != 0L &&
            foregroundToken == request.foregroundToken
        val snapshot = VoiceCaptureSnapshot(
            audioFile = stopped.file,
            provider = request.provider,
            captureMetadata = stopped.metadata,
            deliverToEditor = stillForeground,
            editorGeneration = request.editorGeneration,
        )
        performTranscriptionSuspend(snapshot, request.foregroundToken)
    }

    private fun performTranscription(snapshot: VoiceCaptureSnapshot): Job {
        val token = if (snapshot.deliverToEditor) {
            synchronized(captureLock) {
                val next = foregroundTokenCounter.incrementAndGet()
                foregroundToken = next
                foregroundTranscriptionFile = snapshot.audioFile.absolutePath
                _sessionState.value = VoiceSessionState.Transcribing
                editorDelivery.syncUiState(
                    isRecording = false,
                    isPaused = false,
                    isTranscribing = true,
                )
                next
            }
        } else {
            0L
        }
        return scope.launch(ioDispatcher) {
            performTranscriptionSuspend(snapshot, token)
        }
    }

    private suspend fun performTranscriptionSuspend(
        snapshot: VoiceCaptureSnapshot,
        expectedForegroundToken: Long,
    ) {
        // Register the file durably before the network request so retryAllPending() can still
        // recover this already-finalized WAV if the IME/service/process goes away mid-request.
        store.addPending(snapshot.audioFile, snapshot.provider)
        if (snapshot.deliverToEditor && expectedForegroundToken != 0L) {
            synchronized(captureLock) {
                if (foregroundToken == expectedForegroundToken) {
                    foregroundTranscriptionFile = snapshot.audioFile.absolutePath
                    _sessionState.value = VoiceSessionState.Transcribing
                    editorDelivery.syncUiState(
                        isRecording = false,
                        isPaused = false,
                        isTranscribing = true,
                    )
                }
            }
        }

        val outcome = transcribeTake(snapshot.audioFile, snapshot.provider, snapshot.captureMetadata)
        val stillOwnsEditor = snapshot.deliverToEditor &&
            expectedForegroundToken != 0L &&
            foregroundToken == expectedForegroundToken &&
            foregroundTranscriptionFile == snapshot.audioFile.absolutePath &&
            _sessionState.value is VoiceSessionState.Transcribing

        if (outcome != null && stillOwnsEditor) {
            val currentGeneration = editorDelivery.editorGenerationProvider()
            if (currentGeneration == snapshot.editorGeneration) {
                val outputMode = store.currentOutputMode
                val text = outputMode.select(outcome.cleanedText, outcome.verbatimText)
                if (text.isNotBlank()) {
                    editorDelivery.deliverTranscript(
                        audioFile = snapshot.audioFile,
                        text = text,
                        outputMode = outputMode,
                        expectedGeneration = snapshot.editorGeneration,
                    )
                }
            }
            synchronized(captureLock) {
                if (foregroundToken == expectedForegroundToken) {
                    foregroundToken = 0L
                    foregroundTranscriptionFile = null
                    _sessionState.value = VoiceSessionState.Idle
                    editorDelivery.syncUiState(
                        isRecording = false,
                        isPaused = false,
                        isTranscribing = false,
                        targetUiMode = ImeUiMode.TEXT,
                    )
                }
            }
        } else if (outcome == null && stillOwnsEditor) {
            val failureMessage = "Transcription failed — saved in Voice Inbox"
            synchronized(captureLock) {
                if (foregroundToken == expectedForegroundToken) {
                    foregroundToken = 0L
                    foregroundTranscriptionFile = null
                    _sessionState.value = VoiceSessionState.Error(failureMessage, snapshot.audioFile)
                    editorDelivery.syncUiState(
                        isRecording = false,
                        isPaused = false,
                        isTranscribing = false,
                    )
                }
            }
            editorDelivery.showToast(failureMessage, longDuration = false)
        }
    }

    private suspend fun transcribeTake(
        audioFile: File,
        provider: VoiceManager.TranscriptionProvider,
        capture: Recorder.CaptureMetadata?,
    ): VoiceTranscriptionOutcome? = transcriptionMutex.withLock {
        store.markTranscribing(audioFile, provider)
        val transcribeResult = withTimeoutOrNull(transcriptionWatchdogMillis) {
            transcriber.transcribe(audioFile, provider)
        }
        val transcription = if (transcribeResult == null) {
            // The relay stalled for the whole watchdog window while holding the mutex. Mark the
            // take failed so the drain can skip it; it remains recoverable from Voice Inbox.
            store.markFailed(
                audioFile,
                provider,
                "Transcription timed out after ${transcriptionWatchdogMillis / 1000}s",
            )
            return@withLock null
        } else {
            transcribeResult.getOrElse { error ->
                store.markFailed(audioFile, provider, error.message ?: error.javaClass.simpleName)
                return@withLock null
            }
        }
        val rawText = transcription.text
        val cleanedText = VoiceTranscriptFormatter.applyDictionaryFixups(rawText)
        store.markReady(
            file = audioFile,
            provider = transcription.provider,
            cleaned = cleanedText,
            verbatim = transcription.verbatimText,
            raw = rawText,
            durationMs = capture?.durationMs,
        )
        val sidecar = sidecarWriter(
            audioFile,
            rawText,
            cleanedText,
            transcription.verbatimText,
            transcription.provider,
            transcription.model,
            transcription.engineResponseJson,
            capture,
        )
        if (sidecar == null) {
            store.markFailed(audioFile, provider, "Metadata file could not be written")
            return@withLock null
        }
        if (runCatching { archive.enqueue(audioFile, sidecar) }.isFailure) {
            store.markFailed(audioFile, provider, "Titan archive queue rejected the recording")
            return@withLock null
        }
        store.removePending(audioFile.absolutePath)
        // The corpus archive lives on Titan and is reached directly, not through the relay. It is a
        // durability concern, never part of delivering text, so it must not sit on the path that
        // returns the transcript.
        requestArchiveDrain()
        VoiceTranscriptionOutcome(cleanedText, transcription.verbatimText)
    }

    /**
     * Drains the corpus archive off the transcription path. The queue serialises itself, so the
     * only thing to prevent here is stacking one waiting job per take while Titan is unreachable.
     */
    fun requestArchiveDrain(): Job {
        archiveDrainJob?.takeIf { it.isActive }?.let { return it }
        val job = scope.launch(ioDispatcher) {
            runCatching { archive.drain() }
        }
        archiveDrainJob = job
        return job
    }
}
