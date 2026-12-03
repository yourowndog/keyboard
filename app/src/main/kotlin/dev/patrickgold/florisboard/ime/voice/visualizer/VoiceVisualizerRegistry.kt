package dev.patrickgold.florisboard.ime.voice.visualizer

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import java.util.concurrent.ConcurrentHashMap

enum class VoiceVisualizerStyle(
    val wireName: String,
    val label: String,
) {
    MULTI_LANE("multi_lane", "Multi-Lane"),
    CLASSIC_WAVE("classic_wave", "Classic Wave"),
    LCARS_BARS("lcars_bars", "LCARS Bars"),
    ;

    fun next(): VoiceVisualizerStyle {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    companion object {
        val DEFAULT: VoiceVisualizerStyle = MULTI_LANE

        fun fromWireName(wireName: String?): VoiceVisualizerStyle {
            if (wireName.isNullOrBlank()) return DEFAULT
            return entries.firstOrNull {
                it.wireName.equals(wireName, ignoreCase = true) ||
                    it.name.equals(wireName, ignoreCase = true)
            } ?: DEFAULT
        }
    }
}

interface VoiceVisualizerRenderer {
    @Composable
    fun Render(
        amplitude: Float,
        isTranscribing: Boolean,
        modifier: Modifier,
    )
}

/**
 * Registry mapping [VoiceVisualizerStyle] values to Compose renderers.
 *
 * Centralizes visualizer dispatch so Smartbar mounts one unified canvas while themes or
 * future extensions can register additional or overridden renderers cleanly.
 */
object VoiceVisualizerRegistry {
    private val renderers = ConcurrentHashMap<VoiceVisualizerStyle, VoiceVisualizerRenderer>().apply {
        put(VoiceVisualizerStyle.MULTI_LANE, MultiLaneVoiceVisualizerRenderer)
        put(VoiceVisualizerStyle.CLASSIC_WAVE, ClassicWaveVoiceVisualizerRenderer)
        put(VoiceVisualizerStyle.LCARS_BARS, LcarsBarsVoiceVisualizerRenderer)
    }

    fun register(style: VoiceVisualizerStyle, renderer: VoiceVisualizerRenderer) {
        renderers[style] = renderer
    }

    fun rendererFor(style: VoiceVisualizerStyle): VoiceVisualizerRenderer {
        return renderers[style] ?: MultiLaneVoiceVisualizerRenderer
    }

    fun availableStyles(): List<VoiceVisualizerStyle> = VoiceVisualizerStyle.entries

    @Composable
    fun Render(
        style: VoiceVisualizerStyle,
        amplitude: Float,
        isTranscribing: Boolean,
        modifier: Modifier = Modifier,
    ) {
        rendererFor(style).Render(
            amplitude = amplitude,
            isTranscribing = isTranscribing,
            modifier = modifier,
        )
    }
}
