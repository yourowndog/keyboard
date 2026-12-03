package dev.patrickgold.florisboard.ime.voice

import dev.patrickgold.florisboard.audio.Recorder
import dev.patrickgold.florisboard.ime.ImeUiMode
import dev.patrickgold.florisboard.ime.voice.visualizer.VoiceVisualizerRegistry
import dev.patrickgold.florisboard.ime.voice.visualizer.VoiceVisualizerStyle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class VoiceSessionCoordinatorTest {

    private class FakeRecorder(
        private val file: File,
        private val stopGate: CompletableDeferred<Unit>? = null,
        private val stopException: Throwable? = null,
    ) : VoiceRecorderPort {
        var started = false
        var paused = false
        var stopCount = 0
        var amplitude = 16_384
        var capturedDurationMs = 1_500L

        override fun start(): File {
            started = true
            file.writeBytes(ByteArray(128) { 7 })
            return file
        }

        override fun pause() {
            paused = true
        }

        override fun resume() {
            paused = false
        }

        override fun stop(): VoiceStoppedCapture {
            stopCount++
            stopGate?.let { gate -> runBlocking { gate.await() } }
            stopException?.let { throw it }
            return VoiceStoppedCapture(
                file = file,
                metadata = Recorder.CaptureMetadata(
                    audioSource = "UNPROCESSED",
                    unprocessedSupported = true,
                    sampleRate = 48_000,
                    channels = 1,
                    bitsPerSample = 16,
                    aecDisabled = true,
                    nsDisabled = true,
                    agcDisabled = true,
                    peakAmplitude = amplitude,
                    clippedSamples = 0L,
                    durationMs = capturedDurationMs,
                ),
            )
        }

        override fun maxAmplitude(): Int = if (paused) 0 else amplitude
        override fun capturedMs(): Long = capturedDurationMs
    }

    private class FakeTranscriber(
        private val handler: suspend (File, VoiceManager.TranscriptionProvider) -> Result<VoiceTranscriptionResult>,
    ) : VoiceTranscriberPort {
        val calls = CopyOnWriteArrayList<Pair<String, VoiceManager.TranscriptionProvider>>()

        override suspend fun transcribe(
            audioFile: File,
            provider: VoiceManager.TranscriptionProvider,
        ): Result<VoiceTranscriptionResult> {
            calls.add(audioFile.name to provider)
            return handler(audioFile, provider)
        }
    }

    private class FakeArchive(
        private val drainGate: CompletableDeferred<Unit>? = null,
    ) : VoiceArchivePort {
        val enqueued = CopyOnWriteArrayList<Pair<File, File>>()
        val drainStarted = CompletableDeferred<Unit>()
        val drainCalls = AtomicInteger(0)

        override fun enqueue(audioFile: File, sidecarFile: File) {
            enqueued.add(audioFile to sidecarFile)
        }

        override suspend fun drain(): Int {
            drainCalls.incrementAndGet()
            drainStarted.complete(Unit)
            drainGate?.await()
            return enqueued.size
        }
    }

    private data class UiSnapshot(
        val isRecording: Boolean,
        val isPaused: Boolean,
        val isTranscribing: Boolean,
        val targetUiMode: ImeUiMode?,
    )

    private class FakeEditorDelivery(
        val generation: AtomicLong = AtomicLong(1L),
    ) : VoiceEditorDeliveryPort {
        override val editorGenerationProvider: () -> Long = { generation.get() }

        val delivered = CopyOnWriteArrayList<Pair<String, Long>>()
        val toasts = CopyOnWriteArrayList<String>()
        val uiHistory = CopyOnWriteArrayList<UiSnapshot>()

        override fun deliverTranscript(
            audioFile: File,
            text: String,
            outputMode: VoiceOutputMode,
            expectedGeneration: Long,
        ): Boolean {
            delivered.add(text to expectedGeneration)
            return true
        }

        override fun syncUiState(
            isRecording: Boolean,
            isPaused: Boolean,
            isTranscribing: Boolean,
            targetUiMode: ImeUiMode?,
        ) {
            uiHistory.add(UiSnapshot(isRecording, isPaused, isTranscribing, targetUiMode))
        }

        override fun showToast(message: String, longDuration: Boolean) {
            toasts.add(message)
        }
    }

    private class FakeStore(
        var provider: VoiceManager.TranscriptionProvider = VoiceManager.TranscriptionProvider.OPENAI_CLOUD,
        var mode: VoiceOutputMode = VoiceOutputMode.CLEANED,
    ) : VoiceSessionStorePort {
        override val currentProvider: VoiceManager.TranscriptionProvider get() = provider
        override val currentOutputMode: VoiceOutputMode get() = mode

        val startedFiles = CopyOnWriteArrayList<Pair<File, VoiceManager.TranscriptionProvider>>()
        val savedFiles = CopyOnWriteArrayList<File>()
        val pending = CopyOnWriteArrayList<VoiceManager.PendingRecording>()
        val ready = CopyOnWriteArrayList<Triple<String, String, String?>>()
        val failed = CopyOnWriteArrayList<Triple<String, VoiceManager.TranscriptionProvider, String>>()

        override suspend fun initializeDurableStateAndRecover(): List<File> = emptyList()

        override fun recordCaptureStarted(file: File, provider: VoiceManager.TranscriptionProvider) {
            startedFiles.add(file to provider)
        }

        override fun recordCaptureSaved(file: File, capture: Recorder.CaptureMetadata?) {
            savedFiles.add(file)
        }

        override fun addPending(file: File, provider: VoiceManager.TranscriptionProvider) {
            pending.removeAll { it.filePath == file.absolutePath }
            pending.add(VoiceManager.PendingRecording(file.absolutePath, 1_000L, provider))
        }

        override fun removePending(filePath: String) {
            pending.removeAll { it.filePath == filePath }
        }

        override fun getPendingFiles(): List<VoiceManager.PendingRecording> = pending.toList()

        override suspend fun markTranscribing(file: File, provider: VoiceManager.TranscriptionProvider) = Unit

        override suspend fun markReady(
            file: File,
            provider: String,
            cleaned: String,
            verbatim: String?,
            raw: String,
            durationMs: Long?,
        ) {
            ready.add(Triple(file.name, cleaned, verbatim))
        }

        override suspend fun markFailed(
            file: File,
            provider: VoiceManager.TranscriptionProvider,
            error: String,
        ) {
            failed.add(Triple(file.name, provider, error))
        }
    }

    private fun successResult(
        text: String = "Kiri checked in",
        verbatim: String? = "um Kiri checked in",
        provider: String = "openai",
    ) = Result.success(
        VoiceTranscriptionResult(
            text = text,
            verbatimText = verbatim,
            provider = provider,
            model = "whisper-1",
            engineResponseJson = """{"text":"$text"}""",
        ),
    )

    @Test
    fun startPauseResumeSubmitDeliversFixedTranscriptAndPersistsSidecar() = runBlocking {
        val dir = createTempDirectory("voice-coord-happy").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val wav = File(dir, "whisper_1730000000001.wav")
            val recorder = FakeRecorder(wav)
            val transcriber = FakeTranscriber { _, _ -> successResult() }
            val archive = FakeArchive()
            val editor = FakeEditorDelivery(AtomicLong(7L))
            val store = FakeStore()

            val coordinator = VoiceSessionCoordinator(
                scope = scope,
                recorderFactory = { recorder },
                transcriber = transcriber,
                archive = archive,
                editorDelivery = editor,
                store = store,
            )

            assertTrue(coordinator.startVoiceCapture())
            assertEquals(VoiceSessionState.Capturing(isPaused = false), coordinator.sessionState.value)

            coordinator.pauseVoiceCapture()
            assertTrue(recorder.paused)
            assertEquals(VoiceSessionState.Capturing(isPaused = true), coordinator.sessionState.value)

            coordinator.resumeVoiceCapture()
            assertFalse(recorder.paused)
            assertEquals(VoiceSessionState.Capturing(isPaused = false), coordinator.sessionState.value)

            val job = coordinator.submitVoiceCapture()
            assertNotNull(job)
            job.join()

            assertEquals(VoiceSessionState.Idle, coordinator.sessionState.value)
            assertEquals(1, recorder.stopCount)
            assertEquals(listOf("Kiry checked in" to 7L), editor.delivered)
            assertEquals(1, store.savedFiles.size)
            assertEquals(1, store.ready.size)
            assertEquals("Kiry checked in", store.ready.first().second)
            assertTrue(store.getPendingFiles().isEmpty())
            assertEquals(1, archive.enqueued.size)
            assertTrue(File(dir, "whisper_1730000000001.json").isFile)
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun takeFollowsProviderChangedWhileRecording() = runBlocking {
        val dir = createTempDirectory("voice-coord-provider-switch").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val wav = File(dir, "whisper_1730000000009.wav")
            val transcriber = FakeTranscriber { _, provider -> successResult(provider = provider.wireName) }
            val store = FakeStore(provider = VoiceManager.TranscriptionProvider.OPENAI_CLOUD)
            val coordinator = VoiceSessionCoordinator(
                scope = scope,
                recorderFactory = { FakeRecorder(wav) },
                transcriber = transcriber,
                archive = FakeArchive(),
                editorDelivery = FakeEditorDelivery(),
                store = store,
            )

            assertTrue(coordinator.startVoiceCapture())
            // The bar shows the selected provider during the take; switching it must retarget the take.
            store.provider = VoiceManager.TranscriptionProvider.TITAN_LOCAL
            coordinator.submitVoiceCapture()!!.join()

            assertEquals(listOf(wav.name to VoiceManager.TranscriptionProvider.TITAN_LOCAL), transcriber.calls.toList())
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun doubleTapStartIsRejectedWithoutReplacingActiveTake() = runBlocking {
        val dir = createTempDirectory("voice-coord-double-start").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val factoryCalls = AtomicInteger(0)
            val wav = File(dir, "whisper_1730000000002.wav")
            val recorder = FakeRecorder(wav)
            val coordinator = VoiceSessionCoordinator(
                scope = scope,
                recorderFactory = {
                    factoryCalls.incrementAndGet()
                    recorder
                },
                transcriber = FakeTranscriber { _, _ -> successResult() },
                archive = FakeArchive(),
                editorDelivery = FakeEditorDelivery(),
                store = FakeStore(),
            )

            assertTrue(coordinator.startVoiceCapture())
            assertFalse(coordinator.startVoiceCapture())
            assertEquals(1, factoryCalls.get())
            assertEquals(VoiceSessionState.Capturing(isPaused = false), coordinator.sessionState.value)

            coordinator.cancelVoiceInput()?.join()
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun cancelDuringCaptureReturnsIdleImmediatelyPreservesFileAndDetachesDelivery() = runBlocking {
        val dir = createTempDirectory("voice-coord-cancel-capture").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val stopGate = CompletableDeferred<Unit>()
            val wav = File(dir, "whisper_1730000000003.wav")
            val recorder = FakeRecorder(wav, stopGate = stopGate)
            val transcriber = FakeTranscriber { _, _ -> successResult("preserved corpus audio") }
            val archive = FakeArchive()
            val editor = FakeEditorDelivery()
            val store = FakeStore()

            val coordinator = VoiceSessionCoordinator(
                scope = scope,
                recorderFactory = { recorder },
                transcriber = transcriber,
                archive = archive,
                editorDelivery = editor,
                store = store,
            )

            assertTrue(coordinator.startVoiceCapture())
            val cancelJob = coordinator.cancelVoiceInput()

            // Immediately Idle/TEXT on UI even before recorder.stop() finishes on IO
            assertEquals(VoiceSessionState.Idle, coordinator.sessionState.value)
            assertEquals(ImeUiMode.TEXT, editor.uiHistory.last().targetUiMode)
            assertFalse(editor.uiHistory.last().isRecording)

            stopGate.complete(Unit)
            assertNotNull(cancelJob)
            cancelJob.join()

            assertTrue(wav.isFile)
            assertEquals(1, recorder.stopCount)
            assertEquals(1, store.savedFiles.size)
            assertEquals(1, store.ready.size)
            assertEquals(1, archive.enqueued.size)
            assertTrue(editor.delivered.isEmpty())
            assertEquals(VoiceSessionState.Idle, coordinator.sessionState.value)
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun cancelDuringTranscribingDetachesEditorDeliveryWhileSavingCorpus() = runBlocking {
        val dir = createTempDirectory("voice-coord-cancel-transcribing").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val transcribeStarted = CompletableDeferred<Unit>()
            val transcribeGate = CompletableDeferred<Unit>()
            val wav = File(dir, "whisper_1730000000004.wav")
            val recorder = FakeRecorder(wav)
            val transcriber = FakeTranscriber { _, _ ->
                transcribeStarted.complete(Unit)
                transcribeGate.await()
                successResult("background only text")
            }
            val archive = FakeArchive()
            val editor = FakeEditorDelivery()
            val store = FakeStore()

            val coordinator = VoiceSessionCoordinator(
                scope = scope,
                recorderFactory = { recorder },
                transcriber = transcriber,
                archive = archive,
                editorDelivery = editor,
                store = store,
            )

            assertTrue(coordinator.startVoiceCapture())
            val submitJob = coordinator.submitVoiceCapture()
            transcribeStarted.await()
            assertEquals(VoiceSessionState.Transcribing, coordinator.sessionState.value)

            coordinator.cancelVoiceInput()
            assertEquals(VoiceSessionState.Idle, coordinator.sessionState.value)
            assertEquals(ImeUiMode.TEXT, editor.uiHistory.last().targetUiMode)

            transcribeGate.complete(Unit)
            assertNotNull(submitJob)
            submitJob.join()

            assertTrue(editor.delivered.isEmpty())
            assertEquals(1, store.ready.size)
            assertEquals(1, archive.enqueued.size)
            assertTrue(File(dir, "whisper_1730000000004.json").isFile)
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun watchdogTimeoutMarksFailedAndRetainsPendingTake() = runBlocking {
        val dir = createTempDirectory("voice-coord-watchdog").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val wav = File(dir, "whisper_1730000000005.wav")
            val recorder = FakeRecorder(wav)
            val transcriber = FakeTranscriber { _, _ ->
                delay(5_000L)
                successResult()
            }
            val editor = FakeEditorDelivery()
            val store = FakeStore()

            val coordinator = VoiceSessionCoordinator(
                scope = scope,
                recorderFactory = { recorder },
                transcriber = transcriber,
                archive = FakeArchive(),
                editorDelivery = editor,
                store = store,
                transcriptionWatchdogMillis = 80L,
            )

            assertTrue(coordinator.startVoiceCapture())
            coordinator.submitVoiceCapture()?.join()

            assertIs<VoiceSessionState.Error>(coordinator.sessionState.value)
            assertTrue(editor.delivered.isEmpty())
            assertEquals(1, store.failed.size)
            assertTrue(store.failed.first().third.contains("timed out", ignoreCase = true))
            assertEquals(1, store.getPendingFiles().size)
            assertTrue(editor.toasts.any { it.contains("Voice Inbox") })
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun editorGenerationMismatchDropsEditorCommitWhileSavingSidecarAndInbox() = runBlocking {
        val dir = createTempDirectory("voice-coord-gen-mismatch").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val wav = File(dir, "whisper_1730000000006.wav")
            val recorder = FakeRecorder(wav)
            val generation = AtomicLong(10L)
            val transcriber = FakeTranscriber { _, _ ->
                // Simulate editor switching while transcription is in flight
                generation.set(11L)
                successResult("do not leak into new editor")
            }
            val archive = FakeArchive()
            val editor = FakeEditorDelivery(generation)
            val store = FakeStore()

            val coordinator = VoiceSessionCoordinator(
                scope = scope,
                recorderFactory = { recorder },
                transcriber = transcriber,
                archive = archive,
                editorDelivery = editor,
                store = store,
            )

            assertTrue(coordinator.startVoiceCapture())
            coordinator.submitVoiceCapture()?.join()

            assertTrue(editor.delivered.isEmpty())
            assertEquals(1, store.ready.size)
            assertEquals(1, archive.enqueued.size)
            assertTrue(store.getPendingFiles().isEmpty())
            assertTrue(File(dir, "whisper_1730000000006.json").isFile)
            assertEquals(VoiceSessionState.Idle, coordinator.sessionState.value)
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun sidecarWriteFailureMarksFailedAndRetainsPending() = runBlocking {
        val dir = createTempDirectory("voice-coord-sidecar-fail").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val wav = File(dir, "whisper_1730000000007.wav")
            val recorder = FakeRecorder(wav)
            val archive = FakeArchive()
            val editor = FakeEditorDelivery()
            val store = FakeStore()

            val coordinator = VoiceSessionCoordinator(
                scope = scope,
                recorderFactory = { recorder },
                transcriber = FakeTranscriber { _, _ -> successResult() },
                archive = archive,
                editorDelivery = editor,
                store = store,
                sidecarWriter = { _, _, _, _, _, _, _, _ -> null },
            )

            assertTrue(coordinator.startVoiceCapture())
            coordinator.submitVoiceCapture()?.join()

            assertIs<VoiceSessionState.Error>(coordinator.sessionState.value)
            assertTrue(editor.delivered.isEmpty())
            assertTrue(archive.enqueued.isEmpty())
            assertEquals(1, store.getPendingFiles().size)
            assertEquals(1, store.failed.size)
            assertEquals("Metadata file could not be written", store.failed.first().third)
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun offlineArchiveDrainDoesNotBlockTranscriptDelivery() = runBlocking {
        val dir = createTempDirectory("voice-coord-offline-archive").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val wav = File(dir, "whisper_1730000000008.wav")
            val recorder = FakeRecorder(wav)
            val stuckDrainGate = CompletableDeferred<Unit>()
            val archive = FakeArchive(drainGate = stuckDrainGate)
            val editor = FakeEditorDelivery()
            val store = FakeStore()

            val coordinator = VoiceSessionCoordinator(
                scope = scope,
                recorderFactory = { recorder },
                transcriber = FakeTranscriber { _, _ -> successResult("fast delivery") },
                archive = archive,
                editorDelivery = editor,
                store = store,
            )

            assertTrue(coordinator.startVoiceCapture())
            val submitJob = coordinator.submitVoiceCapture()
            assertNotNull(submitJob)
            submitJob.join()

            // Transcript committed and UI returned to Idle while archive.drain() is still blocked
            assertEquals(listOf("fast delivery" to 1L), editor.delivered)
            assertEquals(VoiceSessionState.Idle, coordinator.sessionState.value)
            archive.drainStarted.await()
            assertFalse(stuckDrainGate.isCompleted)
            stuckDrainGate.complete(Unit)
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun retryAndPendingDrainPreserveOrderFallbackAndSkipStuckTakes() = runBlocking {
        val dir = createTempDirectory("voice-coord-drain").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val missingWav = File(dir, "whisper_1.wav") // intentionally not created
            val fallbackWav = File(dir, "whisper_2.wav").apply { writeBytes(ByteArray(64)) }
            val stuckWav = File(dir, "whisper_3.wav").apply { writeBytes(ByteArray(64)) }
            val healthyWav = File(dir, "whisper_4.wav").apply { writeBytes(ByteArray(64)) }

            val store = FakeStore(provider = VoiceManager.TranscriptionProvider.OPENAI_CLOUD)
            store.addPending(missingWav, VoiceManager.TranscriptionProvider.TITAN_LOCAL)
            store.addPending(fallbackWav, VoiceManager.TranscriptionProvider.TITAN_LOCAL)
            store.addPending(stuckWav, VoiceManager.TranscriptionProvider.TITAN_LOCAL)
            store.addPending(healthyWav, VoiceManager.TranscriptionProvider.OPENAI_CLOUD)

            val transcriber = FakeTranscriber { file, provider ->
                when (file.name) {
                    "whisper_2.wav" -> {
                        if (provider == VoiceManager.TranscriptionProvider.TITAN_LOCAL) {
                            Result.failure(IOException("Titan unreachable"))
                        } else {
                            successResult("fell back cleanly", provider = provider.wireName)
                        }
                    }
                    "whisper_3.wav" -> Result.failure(IOException("Permanent relay 500"))
                    "whisper_4.wav" -> successResult("fourth take", provider = provider.wireName)
                    else -> Result.failure(IOException("Unexpected"))
                }
            }
            val archive = FakeArchive()
            val editor = FakeEditorDelivery()

            val coordinator = VoiceSessionCoordinator(
                scope = scope,
                recorderFactory = { FakeRecorder(healthyWav) },
                transcriber = transcriber,
                archive = archive,
                editorDelivery = editor,
                store = store,
            )

            coordinator.retryAllPending().join()

            assertEquals(
                listOf(
                    "whisper_2.wav" to VoiceManager.TranscriptionProvider.TITAN_LOCAL,
                    "whisper_2.wav" to VoiceManager.TranscriptionProvider.OPENAI_CLOUD,
                    "whisper_3.wav" to VoiceManager.TranscriptionProvider.TITAN_LOCAL,
                    "whisper_3.wav" to VoiceManager.TranscriptionProvider.OPENAI_CLOUD,
                    "whisper_4.wav" to VoiceManager.TranscriptionProvider.OPENAI_CLOUD,
                ),
                transcriber.calls,
            )
            // Missing take removed, fallback & healthy succeeded and removed, stuck take stays pending
            assertEquals(listOf(stuckWav.absolutePath), store.getPendingFiles().map { it.filePath })
            assertEquals(listOf("whisper_2.wav", "whisper_4.wav"), store.ready.map { it.first })
            assertTrue(editor.delivered.isEmpty())

            // Manual retry of a take uses the currently selected provider without editor delivery
            store.provider = VoiceManager.TranscriptionProvider.WEAKLING_LOCAL
            val manualTake = VoiceTake(
                id = "whisper_4",
                audioPath = healthyWav.absolutePath,
                capturedAtMs = 4L,
                durationMs = 1_000L,
                state = VoiceTakeState.FAILED.name,
                provider = VoiceManager.TranscriptionProvider.TITAN_LOCAL.wireName,
                cleanedText = "",
                verbatimText = null,
                rawText = "",
                error = "earlier failure",
            )
            coordinator.retryVoiceTake(manualTake)?.join()
            assertEquals(
                "whisper_4.wav" to VoiceManager.TranscriptionProvider.WEAKLING_LOCAL,
                transcriber.calls.last(),
            )
            assertTrue(editor.delivered.isEmpty())
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun incompleteRecordingErrorIsSurfacedAndAudioCustodyPreserved() = runBlocking {
        val dir = createTempDirectory("voice-coord-incomplete").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val wav = File(dir, "whisper_1730000000009.wav")
            val metadata = Recorder.CaptureMetadata(
                audioSource = "UNPROCESSED",
                unprocessedSupported = true,
                sampleRate = 48_000,
                channels = 1,
                bitsPerSample = 16,
                aecDisabled = true,
                nsDisabled = true,
                agcDisabled = true,
                peakAmplitude = 4096,
                clippedSamples = 0L,
                durationMs = 500L,
                captureWarning = "Audio write/read failed: Disk full",
            )
            val recorder = FakeRecorder(
                file = wav,
                stopException = Recorder.RecordingIncompleteException(
                    file = wav,
                    metadata = metadata,
                    message = "Audio write/read failed: Disk full",
                ),
            )
            val editor = FakeEditorDelivery()
            val store = FakeStore()

            val coordinator = VoiceSessionCoordinator(
                scope = scope,
                recorderFactory = { recorder },
                transcriber = FakeTranscriber { _, _ -> successResult() },
                archive = FakeArchive(),
                editorDelivery = editor,
                store = store,
            )

            assertTrue(coordinator.startVoiceCapture())
            coordinator.submitVoiceCapture()?.join()

            assertIs<VoiceSessionState.Error>(coordinator.sessionState.value)
            assertTrue(editor.delivered.isEmpty())
            assertEquals(listOf(wav), store.savedFiles)
            assertEquals(listOf(wav.absolutePath), store.getPendingFiles().map { it.filePath })
            assertEquals(1, store.failed.size)
            assertTrue(store.failed.first().third.contains("Disk full"))
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun recorderFrameCadenceAndVisualizerRegistryContracts() {
        // 48kHz / 50 = 960 samples (20ms) when ring buffer is larger; clamped when smaller.
        assertEquals(960, Recorder.frameSamplesFor(bufferBytes = 32_768))
        assertEquals(512, Recorder.frameSamplesFor(bufferBytes = 1_024))

        // Visualizer style parsing, cycling, and registry coverage
        assertEquals(VoiceVisualizerStyle.MULTI_LANE, VoiceVisualizerStyle.fromWireName(null))
        assertEquals(VoiceVisualizerStyle.MULTI_LANE, VoiceVisualizerStyle.fromWireName("unknown"))
        assertEquals(VoiceVisualizerStyle.CLASSIC_WAVE, VoiceVisualizerStyle.fromWireName("classic_wave"))
        assertEquals(VoiceVisualizerStyle.LCARS_BARS, VoiceVisualizerStyle.fromWireName("lcars_bars"))
        assertEquals(VoiceVisualizerStyle.CLASSIC_WAVE, VoiceVisualizerStyle.MULTI_LANE.next())
        assertEquals(VoiceVisualizerStyle.LCARS_BARS, VoiceVisualizerStyle.CLASSIC_WAVE.next())
        assertEquals(VoiceVisualizerStyle.MULTI_LANE, VoiceVisualizerStyle.LCARS_BARS.next())
        assertEquals(3, VoiceVisualizerRegistry.availableStyles().size)
        VoiceVisualizerRegistry.availableStyles().forEach { style ->
            assertNotNull(VoiceVisualizerRegistry.rendererFor(style))
        }
    }
}
