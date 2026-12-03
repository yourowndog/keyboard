package dev.patrickgold.florisboard.audio

import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Environment
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Lossless voice capture for the OmniBoard corpus.
 *
 * Records uncompressed 16-bit PCM via [AudioRecord] and wraps it in a WAV container. The previous
 * implementation used MediaRecorder with AAC at 128 kbps, which is lossy and irreversible — fine for
 * playback, unusable as permanent training material for a voice model.
 *
 * Capture decisions are recorded in [lastCapture] so the caller can persist them alongside the audio.
 * Which microphone path the device actually gave us is not knowable after the fact, so it has to be
 * written down at capture time.
 */
class Recorder(private val context: Context) {

    /** What the device actually did, as opposed to what we asked for. Persist this with the audio. */
    data class CaptureMetadata(
        val audioSource: String,
        val unprocessedSupported: Boolean,
        val sampleRate: Int,
        val channels: Int,
        val bitsPerSample: Int,
        val aecDisabled: Boolean?,
        val nsDisabled: Boolean?,
        val agcDisabled: Boolean?,
        val peakAmplitude: Int,
        val clippedSamples: Long,
        val durationMs: Long,
        /** Non-null when capture ended abnormally (write error, stuck reader, failed stop). */
        val captureWarning: String? = null,
    ) {
        /**
         * Plain-Kotlin view of the metadata, so the sidecar schema can be built and asserted without
         * org.json (which is not available to JVM unit tests). `capture_warning` is only present when
         * something went wrong, so a healthy take serialises exactly as it always has.
         */
        fun toMap(): Map<String, Any?> = linkedMapOf<String, Any?>(
            "audio_source" to audioSource,
            "unprocessed_supported" to unprocessedSupported,
            "sample_rate" to sampleRate,
            "channels" to channels,
            "bits_per_sample" to bitsPerSample,
            "aec_disabled" to aecDisabled,
            "ns_disabled" to nsDisabled,
            "agc_disabled" to agcDisabled,
            "peak_amplitude" to peakAmplitude,
            "clipped_samples" to clippedSamples,
            "duration_ms" to durationMs,
        ).also { map -> captureWarning?.let { map["capture_warning"] = it } }

        fun toJson(): JSONObject = JSONObject().apply {
            toMap().forEach { (key, value) -> put(key, value ?: JSONObject.NULL) }
        }
    }

    /**
     * Raised by [stop] when the capture ended abnormally but audio did reach disk. The take is still
     * custody-worthy corpus audio, so [file] and [metadata] travel with the error: the caller can keep
     * the audio and surface the problem instead of silently shipping a truncated take.
     */
    class RecordingIncompleteException(
        val file: File,
        val metadata: CaptureMetadata,
        message: String,
    ) : IOException(message)

    companion object {
        internal const val SAMPLE_RATE = 48_000
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
        private const val BITS_PER_SAMPLE = 16
        private const val CHANNEL_COUNT = 1
        private const val WAV_HEADER_BYTES = 44
        private const val CLIP_THRESHOLD = 32_700
        private const val READER_JOIN_MS = 2_000L
        private const val BUFFER_MULTIPLIER = 8
        private const val METER_FRAMES_PER_SECOND = 50

        /**
         * Samples per read. The meter is fed from the same reads that feed the disk, so the frame
         * must be small (20 ms) for the display to feel live; it is clamped to the ring buffer so a
         * device with a tiny minimum buffer can never be asked for more than it can hold.
         */
        internal fun frameSamplesFor(bufferBytes: Int): Int =
            (SAMPLE_RATE / METER_FRAMES_PER_SECOND).coerceAtMost((bufferBytes / 2).coerceAtLeast(1))
    }

    private var audioRecord: AudioRecord? = null
    private var readerThread: Thread? = null
    private var outputFile: File? = null

    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private var agc: AutomaticGainControl? = null

    // Tri-state, recorded at capture time because the effects are released before metadata is built:
    // true = we turned it off, false = present but refused to disable, null = device has no such effect.
    private var aecResult: Boolean? = null
    private var nsResult: Boolean? = null
    private var agcResult: Boolean? = null

    @Volatile private var isRecording: Boolean = false
    @Volatile private var lastAmplitude: Int = 0
    @Volatile private var peakAmplitude: Int = 0
    @Volatile private var clippedSamples: Long = 0L
    @Volatile private var pcmBytesWritten: Long = 0L
    @Volatile private var readerFailure: Throwable? = null

    private var startedAtMs: Long = 0L
    private var chosenSource: String = "UNKNOWN"
    private var unprocessedSupported: Boolean = false

    /** Populated by [stop]. Null until a recording has completed. */
    var lastCapture: CaptureMetadata? = null
        private set

    @Volatile
    var isPaused: Boolean = false
        private set

    private fun voiceDir(): File {
        val vaultDir = File(Environment.getExternalStorageDirectory(), "Recordings/Whisper_Vault")
        if (vaultDir.exists() || vaultDir.mkdirs()) {
            return vaultDir
        }
        val fallbackDir = File(context.cacheDir, "voice_recordings")
        if (!fallbackDir.exists()) fallbackDir.mkdirs()
        return fallbackDir
    }

    /**
     * Picks the least-processed microphone path the device admits to supporting.
     *
     * UNPROCESSED may be passed on devices that do not advertise it, but the platform then makes no
     * guarantee about what processing is applied — which would silently mix processed and unprocessed
     * audio into the same corpus. So we only use it when the device says yes, and fall back to
     * VOICE_RECOGNITION, which at least skips automatic gain control.
     */
    private fun resolveAudioSource(): Int {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        unprocessedSupported = audioManager
            ?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)
            ?.equals("true", ignoreCase = true) == true

        return if (unprocessedSupported) {
            chosenSource = "UNPROCESSED"
            MediaRecorder.AudioSource.UNPROCESSED
        } else {
            chosenSource = "VOICE_RECOGNITION"
            MediaRecorder.AudioSource.VOICE_RECOGNITION
        }
    }

    /**
     * Turns off any platform DSP attached to our capture session. Automatic gain control is the one
     * that matters most here: it flattens the difference between shouting and near-whispering, and
     * that difference is signal we want to keep.
     */
    private fun disableEffects(sessionId: Int) {
        aec = runCatching {
            AcousticEchoCanceler.create(sessionId)?.apply { enabled = false }
        }.getOrNull()
        ns = runCatching {
            NoiseSuppressor.create(sessionId)?.apply { enabled = false }
        }.getOrNull()
        agc = runCatching {
            AutomaticGainControl.create(sessionId)?.apply { enabled = false }
        }.getOrNull()

        aecResult = aec?.let { !it.enabled }
        nsResult = ns?.let { !it.enabled }
        agcResult = agc?.let { !it.enabled }
    }

    private fun releaseEffects() {
        runCatching { aec?.release() }
        runCatching { ns?.release() }
        runCatching { agc?.release() }
        aec = null
        ns = null
        agc = null
    }

    @Suppress("MissingPermission")
    @Synchronized
    fun start(): File {
        if (isRecording) {
            throw IOException("Refusing to replace an active recording")
        }
        isPaused = false
        peakAmplitude = 0
        clippedSamples = 0L
        pcmBytesWritten = 0L
        lastAmplitude = 0
        readerFailure = null
        lastCapture = null

        val file = File(voiceDir(), "whisper_${System.currentTimeMillis()}.wav")
        outputFile = file

        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        if (minBuffer == AudioRecord.ERROR || minBuffer == AudioRecord.ERROR_BAD_VALUE) {
            throw IOException("Device rejected ${SAMPLE_RATE}Hz mono 16-bit capture")
        }
        // Oversized on purpose: an IME competes with whatever else is running, and a dropout in the
        // buffer is a permanent hole in the recording.
        val bufferBytes = minBuffer * BUFFER_MULTIPLIER
        val frameSamples = frameSamplesFor(bufferBytes)

        val record = AudioRecord(resolveAudioSource(), SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT, bufferBytes)
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IOException("AudioRecord failed to initialise (source=$chosenSource)")
        }
        audioRecord = record
        disableEffects(record.audioSessionId)

        val stream = try {
            BufferedOutputStream(FileOutputStream(file), bufferBytes).also {
                it.write(ByteArray(WAV_HEADER_BYTES)) // placeholder, patched in stop()
            }
        } catch (e: Exception) {
            runCatching { record.release() }
            audioRecord = null
            releaseEffects()
            outputFile = null
            throw IOException("Failed to open voice recording output file", e)
        }

        isRecording = true
        startedAtMs = System.currentTimeMillis()
        try {
            record.startRecording()
        } catch (e: Exception) {
            isRecording = false
            runCatching { stream.close() }
            runCatching { record.release() }
            audioRecord = null
            releaseEffects()
            outputFile = null
            throw IOException("AudioRecord.startRecording failed", e)
        }

        readerThread = Thread({ readLoop(record, stream, frameSamples) }, "OmniBoardRecorder").apply {
            // AudioRecord's oversized internal ring buffer protects capture from scheduling jitter.
            // Keep the reader at normal priority so disk writes never starve IME/Compose frames.
            priority = Thread.NORM_PRIORITY
            start()
        }
        return file
    }

    private fun readLoop(record: AudioRecord, stream: BufferedOutputStream, frameSamples: Int) {
        val samples = ShortArray(frameSamples)
        val bytes = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        try {
            while (isRecording) {
                val read = record.read(samples, 0, samples.size)
                if (read < 0) {
                    if (isRecording) {
                        readerFailure = IOException("AudioRecord.read failed (code=$read)")
                    }
                    break
                }
                if (read == 0) continue

                var framePeak = 0
                for (i in 0 until read) {
                    val magnitude = abs(samples[i].toInt())
                    if (magnitude > framePeak) framePeak = magnitude
                    if (magnitude >= CLIP_THRESHOLD) clippedSamples++
                }
                lastAmplitude = framePeak
                if (framePeak > peakAmplitude) peakAmplitude = framePeak

                // Paused means "stop appending", not "stop reading" — we keep draining the hardware
                // buffer so resuming does not splice in a chunk of stale audio.
                if (isPaused) continue

                bytes.clear()
                for (i in 0 until read) bytes.putShort(samples[i])
                stream.write(bytes.array(), 0, read * 2)
                pcmBytesWritten += read * 2
            }
        } catch (t: Throwable) {
            // Record the failure so stop() surfaces a real write/read error after salvaging what
            // made it to disk.
            if (readerFailure == null) {
                readerFailure = t
            }
        } finally {
            try {
                stream.flush()
            } catch (t: Throwable) {
                if (readerFailure == null) readerFailure = t
            }
            try {
                stream.close()
            } catch (t: Throwable) {
                if (readerFailure == null) readerFailure = t
            }
        }
    }

    fun pause() {
        if (isRecording) isPaused = true
    }

    fun resume() {
        if (isRecording) isPaused = false
    }

    @Synchronized
    fun stop(): File {
        val file = outputFile ?: throw IOException("Output file not set")
        outputFile = null
        val durationMs = if (startedAtMs == 0L) 0L else System.currentTimeMillis() - startedAtMs

        isRecording = false
        isPaused = false

        var stopFailure: Throwable? = null
        audioRecord?.let { record ->
            try {
                if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    record.stop()
                }
            } catch (t: Throwable) {
                stopFailure = t
            }
        }
        // Stopping AudioRecord first unblocks a native read so the writer can flush/close before
        // the WAV header is patched. This is especially important during abrupt IME teardown.
        val thread = readerThread
        readerThread = null
        var joinInterrupted = false
        if (thread != null) {
            try {
                thread.join(READER_JOIN_MS)
            } catch (_: InterruptedException) {
                joinInterrupted = true
                Thread.currentThread().interrupt()
            }
        }
        val readerHung = thread?.isAlive == true
        if (readerHung) {
            runCatching { thread?.interrupt() }
        }

        audioRecord?.let { record ->
            runCatching { record.release() }
        }
        audioRecord = null
        releaseEffects()

        var headerFailure: Throwable? = null
        if (!readerHung) {
            try {
                writeWavHeader(file, pcmBytesWritten)
            } catch (t: Throwable) {
                headerFailure = t
            }
        }

        val errors = buildList {
            stopFailure?.let { add("AudioRecord.stop failed: ${it.message ?: it.javaClass.simpleName}") }
            readerFailure?.let { add("Audio write/read failed: ${it.message ?: it.javaClass.simpleName}") }
            if (readerHung) add("Recorder reader thread did not exit within ${READER_JOIN_MS}ms")
            if (joinInterrupted) add("Recorder stop interrupted while joining reader thread")
            headerFailure?.let { add("WAV header patch failed: ${it.message ?: it.javaClass.simpleName}") }
        }
        val captureWarning = errors.takeIf { it.isNotEmpty() }?.joinToString("; ")

        val metadata = CaptureMetadata(
            audioSource = chosenSource,
            unprocessedSupported = unprocessedSupported,
            sampleRate = SAMPLE_RATE,
            channels = CHANNEL_COUNT,
            bitsPerSample = BITS_PER_SAMPLE,
            aecDisabled = aecResult,
            nsDisabled = nsResult,
            agcDisabled = agcResult,
            peakAmplitude = peakAmplitude,
            clippedSamples = clippedSamples,
            durationMs = durationMs,
            captureWarning = captureWarning,
        )
        lastCapture = metadata

        if (file.length() <= WAV_HEADER_BYTES) {
            throw IOException(captureWarning ?: "Recording contained no audio")
        }
        if (captureWarning != null) {
            throw RecordingIncompleteException(file, metadata, captureWarning)
        }
        return file
    }

    private fun writeWavHeader(file: File, pcmBytes: Long) {
        val byteRate = SAMPLE_RATE * CHANNEL_COUNT * BITS_PER_SAMPLE / 8
        val blockAlign = CHANNEL_COUNT * BITS_PER_SAMPLE / 8
        val header = ByteBuffer.allocate(WAV_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt((36 + pcmBytes).toInt())
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)                       // PCM subchunk size
        header.putShort(1)                      // format = PCM
        header.putShort(CHANNEL_COUNT.toShort())
        header.putInt(SAMPLE_RATE)
        header.putInt(byteRate)
        header.putShort(blockAlign.toShort())
        header.putShort(BITS_PER_SAMPLE.toShort())
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(pcmBytes.toInt())

        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            raf.write(header.array())
        }
    }

    /**
     * Milliseconds of audio actually committed to disk so far, which is not the same as wall
     * time since [start]: paused stretches are read from the hardware but never written, so
     * measuring elapsed time instead would cut a long paused session short.
     */
    fun capturedMs(): Long {
        val bytesPerSecond = SAMPLE_RATE * CHANNEL_COUNT * BITS_PER_SAMPLE / 8
        return pcmBytesWritten * 1000L / bytesPerSecond
    }

    /** Peak magnitude of the most recent buffer, scaled 0..32767 to match the previous contract. */
    fun maxAmplitude(): Int {
        if (isPaused) return 0
        return lastAmplitude
    }
}
