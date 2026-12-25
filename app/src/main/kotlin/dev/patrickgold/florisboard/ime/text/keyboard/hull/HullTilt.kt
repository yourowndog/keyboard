package dev.patrickgold.florisboard.ime.text.keyboard.hull

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs

/**
 * How the phone is held, for light that falls on the board. The sensor runs only while a scene does: not
 * when the keyboard is hidden, idle, or has its motion switched off. Nothing is stored or logged.
 */
internal object HullTilt {
    /** From -1, the left side down, to 1. */
    var x by mutableFloatStateOf(0f)
        private set

    /** From -1 to 1, away from how the phone has been held for the last few seconds. */
    var y by mutableFloatStateOf(0f)
        private set

    /** Set by [SceneClock]. */
    var isAwake by mutableStateOf(false)

    private var usual = Float.NaN
    private var smoothX = 0f
    private var smoothY = 0f

    suspend fun follow(context: Context) {
        val sensors = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) = update(event.values[0], event.values[1])
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        snapshotFlow { isAwake }.collectLatest { isAwake ->
            if (!isAwake) return@collectLatest
            try {
                sensors.registerListener(listener, sensor, PERIOD_US)
                awaitCancellation()
            } finally {
                sensors.unregisterListener(listener)
            }
        }
    }

    /** Gravity along the screen's width and height, in m/s². */
    fun update(across: Float, along: Float) {
        smoothX += ((-across / FULL).coerceIn(-1f, 1f) - smoothX) * EASE
        if (usual.isNaN()) usual = along
        usual += (along - usual) * SETTLE
        smoothY += (((along - usual) / FULL).coerceIn(-1f, 1f) - smoothY) * EASE
        // A phone that lies still asks for no frames.
        if (abs(smoothX - x) > STEP) x = smoothX
        if (abs(smoothY - y) > STEP) y = smoothY
    }

    /** The gravity on one side at which the light has gone all the way: about 27 degrees. */
    private const val FULL = 4.5f
    private const val PERIOD_US = 33_000
    private const val EASE = 0.22f
    private const val SETTLE = 0.012f
    private const val STEP = 0.006f
}
