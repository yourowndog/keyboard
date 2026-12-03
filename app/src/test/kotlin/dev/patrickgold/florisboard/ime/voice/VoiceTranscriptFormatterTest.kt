package dev.patrickgold.florisboard.ime.voice

import dev.patrickgold.florisboard.audio.Recorder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceTranscriptFormatterTest {
    @Test
    fun applyDictionaryFixupsPreservesKiriCasingAndSuffixes() {
        assertEquals("Kiry is here", VoiceTranscriptFormatter.applyDictionaryFixups("Kiri is here"))
        assertEquals("Kiry's notebook", VoiceTranscriptFormatter.applyDictionaryFixups("Kiri's notebook"))
        assertEquals("two Kirys left", VoiceTranscriptFormatter.applyDictionaryFixups("two Kiris left"))
        assertEquals("kiry said hi", VoiceTranscriptFormatter.applyDictionaryFixups("kiri said hi"))
        assertEquals("kiry's pen", VoiceTranscriptFormatter.applyDictionaryFixups("kiri's pen"))
        assertEquals("two kirys", VoiceTranscriptFormatter.applyDictionaryFixups("two kiris"))
        assertEquals("KIRY", VoiceTranscriptFormatter.applyDictionaryFixups("KIRI"))
        assertEquals("KIRY'S", VoiceTranscriptFormatter.applyDictionaryFixups("KIRI'S"))
        assertEquals("KIRYS", VoiceTranscriptFormatter.applyDictionaryFixups("KIRIS"))
    }

    @Test
    fun applyDictionaryFixupsRespectsWordBoundaries() {
        assertEquals("Kiribati and shakiri stay intact", VoiceTranscriptFormatter.applyDictionaryFixups("Kiribati and shakiri stay intact"))
    }

    @Test
    fun writeSidecarProducesSchema2WithFullMetadata() {
        val dir = createTempDirectory("voice-sidecar-test").toFile()
        try {
            val audioFile = File(dir, "whisper_1730000123456.wav")
            audioFile.writeBytes(ByteArray(1024) { 1 })

            val capture = Recorder.CaptureMetadata(
                audioSource = "UNPROCESSED",
                unprocessedSupported = true,
                sampleRate = 48_000,
                channels = 1,
                bitsPerSample = 16,
                aecDisabled = true,
                nsDisabled = false,
                agcDisabled = null,
                peakAmplitude = 18_432,
                clippedSamples = 3L,
                durationMs = 4_250L,
            )

            val sidecar = VoiceTranscriptFormatter.writeSidecar(
                audioFile = audioFile,
                rawText = "Kiri said hello",
                displayText = "Kiry said hello",
                verbatimText = "um Kiri said hello",
                provider = "openai",
                model = "whisper-1",
                engineResponseJson = """{"text":"Kiri said hello","duration":4.25}""",
                capture = capture,
                nowMs = 1730000130000L,
                utcOffsetMinutes = -360,
            )

            assertNotNull(sidecar)
            assertTrue(sidecar.isFile)
            assertEquals("whisper_1730000123456.json", sidecar.name)

            val parsed = Json.parseToJsonElement(sidecar.readText()).jsonObject
            assertEquals(2, parsed["schema"]?.jsonPrimitive?.int)
            assertEquals("whisper_1730000123456.wav", parsed["audio"]?.jsonPrimitive?.content)
            assertEquals(1024L, parsed["bytes"]?.jsonPrimitive?.long)
            assertEquals(1730000123456L, parsed["captured_epoch_ms"]?.jsonPrimitive?.long)
            assertEquals(-360, parsed["captured_utc_offset_minutes"]?.jsonPrimitive?.int)
            assertEquals("Kiri said hello", parsed["transcript_raw"]?.jsonPrimitive?.content)
            assertEquals("Kiry said hello", parsed["transcript_display"]?.jsonPrimitive?.content)
            assertEquals("um Kiri said hello", parsed["transcript_verbatim"]?.jsonPrimitive?.content)
            assertEquals(true, parsed["transcribed"]?.jsonPrimitive?.boolean)
            assertEquals(1730000130000L, parsed["written_at"]?.jsonPrimitive?.long)

            val captureObj = parsed["capture"]?.jsonObject
            assertNotNull(captureObj)
            assertEquals("UNPROCESSED", captureObj["audio_source"]?.jsonPrimitive?.content)
            assertEquals(true, captureObj["unprocessed_supported"]?.jsonPrimitive?.boolean)
            assertEquals(48_000, captureObj["sample_rate"]?.jsonPrimitive?.int)
            assertEquals(1, captureObj["channels"]?.jsonPrimitive?.int)
            assertEquals(16, captureObj["bits_per_sample"]?.jsonPrimitive?.int)
            assertEquals(true, captureObj["aec_disabled"]?.jsonPrimitive?.boolean)
            assertEquals(false, captureObj["ns_disabled"]?.jsonPrimitive?.boolean)
            assertEquals(JsonNull, captureObj["agc_disabled"])
            assertEquals(18_432, captureObj["peak_amplitude"]?.jsonPrimitive?.int)
            assertEquals(3L, captureObj["clipped_samples"]?.jsonPrimitive?.long)
            assertEquals(4_250L, captureObj["duration_ms"]?.jsonPrimitive?.long)
            assertFalse(captureObj.containsKey("capture_warning"))

            val engineObj = parsed["engine"]?.jsonObject
            assertNotNull(engineObj)
            assertEquals("openai", engineObj["provider"]?.jsonPrimitive?.content)
            assertEquals("whisper-1", engineObj["model"]?.jsonPrimitive?.content)
            assertEquals("brokentooth-relay", engineObj["via"]?.jsonPrimitive?.content)
            assertEquals(
                "Kiri said hello",
                engineObj["response"]?.jsonObject?.get("text")?.jsonPrimitive?.content,
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun buildSidecarHandlesNullCaptureNullVerbatimAndEmptyRawTranscript() {
        val dir = createTempDirectory("voice-sidecar-nulls").toFile()
        try {
            val audioFile = File(dir, "custom_take.wav")
            audioFile.writeBytes(ByteArray(64))

            val json = VoiceTranscriptFormatter.buildSidecarJson(
                audioFile = audioFile,
                rawText = "",
                displayText = "",
                verbatimText = null,
                provider = "weakling",
                model = "whisper-base",
                engineResponseJson = "",
                capture = null,
                nowMs = 999L,
                utcOffsetMinutes = 0,
            )

            assertEquals(JsonNull, json["captured_epoch_ms"])
            assertEquals(JsonNull, json["transcript_verbatim"])
            assertEquals(JsonNull, json["capture"])
            assertEquals(false, json["transcribed"]?.jsonPrimitive?.boolean)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun writeSidecarReportsErrorAndReturnsNullWhenTargetCannotBeWritten() {
        val dir = createTempDirectory("voice-sidecar-err").toFile()
        try {
            val audioFile = File(dir, "whisper_42.wav")
            audioFile.writeBytes(ByteArray(64))
            // Create a directory at the sidecar path so File.writeText throws IOException
            File(dir, "whisper_42.json").mkdir()

            var errorCaptured: Throwable? = null
            val result = VoiceTranscriptFormatter.writeSidecar(
                audioFile = audioFile,
                rawText = "hello",
                displayText = "hello",
                verbatimText = null,
                provider = "openai",
                model = "whisper-1",
                engineResponseJson = "{}",
                capture = null,
                onWriteError = { errorCaptured = it },
            )

            assertNull(result)
            assertNotNull(errorCaptured)
        } finally {
            dir.deleteRecursively()
        }
    }
}
