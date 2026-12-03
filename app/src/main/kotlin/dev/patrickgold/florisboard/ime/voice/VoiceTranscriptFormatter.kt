package dev.patrickgold.florisboard.ime.voice

import dev.patrickgold.florisboard.audio.Recorder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.TimeZone

/**
 * Pure formatting and sidecar persistence helpers for voice transcripts.
 *
 * Built with kotlinx.serialization.json rather than org.json so sidecar construction and
 * transcript fixups are directly unit-testable on the JVM without Android stubs.
 */
object VoiceTranscriptFormatter {
    const val SIDECAR_SCHEMA_VERSION = 2
    const val RELAY_VIA = "brokentooth-relay"

    private val KiriRegex = Regex("\\bKiri(s|'s)?\\b", RegexOption.IGNORE_CASE)

    private val prettyJson = Json {
        prettyPrint = true
    }

    /**
     * Corrects known mis-hearings before the text reaches the editor.
     *
     * Applied to the committed text only. The engine's own output is preserved separately in
     * the sidecar, because a corpus label that has been silently edited is not a record of what
     * was said, and there is no way to reconstruct the original once it is overwritten.
     */
    fun applyDictionaryFixups(text: String): String =
        text.replace(KiriRegex) { m ->
            val suffix = m.groupValues[1]
            val match = m.value
            val base = when {
                match.startsWith("KIRI") -> "KIRY"
                match.startsWith("Kiri") -> "Kiry"
                else -> "kiry"
            }
            base + suffix
        }

    /**
     * Builds the schema-2 sidecar JSON document that travels alongside a recorded WAV file.
     */
    fun buildSidecarJson(
        audioFile: File,
        rawText: String,
        displayText: String,
        verbatimText: String?,
        provider: String,
        model: String,
        engineResponseJson: String,
        capture: Recorder.CaptureMetadata?,
        nowMs: Long = System.currentTimeMillis(),
        utcOffsetMinutes: Int = TimeZone.getDefault().getOffset(nowMs) / 60_000,
    ): JsonObject {
        val capturedEpochMs = audioFile.nameWithoutExtension
            .substringAfter("whisper_", "")
            .toLongOrNull()
        val parsedEngineResponse: JsonElement = engineResponseJson
            .takeIf { it.isNotBlank() }
            ?.let { raw -> runCatching { Json.parseToJsonElement(raw) }.getOrNull() }
            ?: JsonObject(emptyMap())

        return buildJsonObject {
            put("schema", SIDECAR_SCHEMA_VERSION)
            put("audio", audioFile.name)
            put("bytes", audioFile.length())
            put("captured_epoch_ms", capturedEpochMs?.let(::JsonPrimitive) ?: JsonNull)
            // The archive shards by the day the words were spoken, which is the device's
            // idea of the date, not the server's.
            put("captured_utc_offset_minutes", utcOffsetMinutes)
            put("transcript_raw", rawText)
            put("transcript_display", displayText)
            put("transcript_verbatim", verbatimText?.let(::JsonPrimitive) ?: JsonNull)
            put("transcribed", rawText.isNotEmpty())
            put("capture", capture?.toJsonObject() ?: JsonNull)
            put(
                "engine",
                buildJsonObject {
                    put("provider", provider)
                    put("model", model)
                    put("via", RELAY_VIA)
                    put("response", parsedEngineResponse)
                },
            )
            put("written_at", nowMs)
        }
    }

    /**
     * Writes the metadata file that travels with the audio.
     *
     * Everything here is either unrecoverable after the fact (which microphone path the device
     * granted, whether AGC actually turned off, the engine's word timings and confidence) or
     * expensive to regenerate (a second paid transcription). Returns null if the write failed.
     */
    fun writeSidecar(
        audioFile: File,
        rawText: String,
        displayText: String,
        verbatimText: String?,
        provider: String,
        model: String,
        engineResponseJson: String,
        capture: Recorder.CaptureMetadata?,
        nowMs: Long = System.currentTimeMillis(),
        utcOffsetMinutes: Int = TimeZone.getDefault().getOffset(nowMs) / 60_000,
        onWriteError: ((Throwable) -> Unit)? = null,
    ): File? {
        val metaFile = File(audioFile.parentFile, "${audioFile.nameWithoutExtension}.json")
        return try {
            val json = buildSidecarJson(
                audioFile = audioFile,
                rawText = rawText,
                displayText = displayText,
                verbatimText = verbatimText,
                provider = provider,
                model = model,
                engineResponseJson = engineResponseJson,
                capture = capture,
                nowMs = nowMs,
                utcOffsetMinutes = utcOffsetMinutes,
            )
            metaFile.writeText(prettyJson.encodeToString(JsonObject.serializer(), json))
            metaFile
        } catch (e: Throwable) {
            onWriteError?.invoke(e)
            null
        }
    }

    private fun Recorder.CaptureMetadata.toJsonObject(): JsonObject = buildJsonObject {
        put("audio_source", audioSource)
        put("unprocessed_supported", unprocessedSupported)
        put("sample_rate", sampleRate)
        put("channels", channels)
        put("bits_per_sample", bitsPerSample)
        put("aec_disabled", aecDisabled?.let(::JsonPrimitive) ?: JsonNull)
        put("ns_disabled", nsDisabled?.let(::JsonPrimitive) ?: JsonNull)
        put("agc_disabled", agcDisabled?.let(::JsonPrimitive) ?: JsonNull)
        put("peak_amplitude", peakAmplitude)
        put("clipped_samples", clippedSamples)
        put("duration_ms", durationMs)
        captureWarning?.let { put("capture_warning", it) }
    }
}
