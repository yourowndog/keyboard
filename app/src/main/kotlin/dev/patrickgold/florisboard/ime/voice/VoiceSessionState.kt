package dev.patrickgold.florisboard.ime.voice

import dev.patrickgold.florisboard.audio.Recorder
import java.io.File

/**
 * Explicit session state machine for foreground voice capture and transcription.
 *
 * Keeps capture, off-main-thread WAV finalization, transcription, and error states distinct
 * so UI surfaces and lifecycle hooks never have to reconstruct intent from loose boolean flags.
 */
sealed interface VoiceSessionState {
    data object Idle : VoiceSessionState

    data class Capturing(val isPaused: Boolean = false) : VoiceSessionState

    data object Finalizing : VoiceSessionState

    data object Transcribing : VoiceSessionState

    data class Error(
        val message: String,
        val audioFile: File? = null,
    ) : VoiceSessionState

    val isRecording: Boolean
        get() = this is Capturing

    val isPaused: Boolean
        get() = this is Capturing && isPaused

    val isTranscribing: Boolean
        get() = this is Finalizing || this is Transcribing

    val isActive: Boolean
        get() = this is Capturing || this is Finalizing || this is Transcribing
}

/**
 * Immutable handoff snapshot created once capture starts/finalizes.
 *
 * Capturing [provider] and [editorGeneration] at capture start prevents mid-take picker changes
 * or editor switches from silently redirecting a transcript into the wrong destination.
 */
data class VoiceCaptureSnapshot(
    val audioFile: File,
    val provider: VoiceManager.TranscriptionProvider,
    val captureMetadata: Recorder.CaptureMetadata?,
    val deliverToEditor: Boolean,
    val editorGeneration: Long,
)
