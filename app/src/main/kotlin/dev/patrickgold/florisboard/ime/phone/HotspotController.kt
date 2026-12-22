/*
 * Copyright (C) 2026 The OmniBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.patrickgold.florisboard.ime.phone

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import androidx.core.content.ContextCompat
import dev.patrickgold.florisboard.FlorisImeService
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.lib.devtools.flogError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.florisboard.lib.android.showLongToast

enum class HotspotState {
    /** Android has not reported yet. */
    UNKNOWN,
    OFF,
    TURNING_ON,
    ON,
    TURNING_OFF;

    val isSwitching get() = this == TURNING_ON || this == TURNING_OFF
}

/**
 * Whether [interfaces], the phone's currently shared network interfaces, include a Wi-Fi hotspot.
 * USB (`rndis0`, `ncm0`), Bluetooth (`bt-pan`) and Wi-Fi Direct (`p2p-…`) sharing use the same list.
 */
internal fun hasWifiHotspot(interfaces: Collection<String>): Boolean =
    interfaces.any { WIFI_AP_INTERFACE.matches(it) }

/** The `tetherableWifiRegexs` of Sam's phone; Samsung's access point is `swlan0`. */
private val WIFI_AP_INTERFACE = Regex("""(ap_br_)?(wlan|swlan|softap)\d+""")

/**
 * The hotspot key's action and live state.
 *
 * [state] shows ON or OFF only from Android's own tethering broadcast, so it is also right when the
 * hotspot is switched from quick settings. A press shows TURNING_ON or TURNING_OFF until that
 * broadcast confirms it. Switching needs loopback adb ([PhoneShell]); without it the key opens the
 * hotspot settings page instead.
 */
class HotspotController(private val context: Context) {
    companion object {
        private const val ACTION_TETHER_STATE_CHANGED = "android.net.conn.TETHER_STATE_CHANGED"
        private const val EXTRA_ACTIVE_TETHER = "tetherArray"
        private const val ACTION_HOTSPOT_SETTINGS = "com.android.settings.WIFI_TETHER_SETTINGS"
        private const val CONFIRM_TIMEOUT_MS = 10_000L
        /** A known key connects in milliseconds, so a longer wait means the prompt is showing. */
        private const val APPROVAL_HINT_DELAY_MS = 1_500L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val shell = PhoneShell(context)

    /** What Android last reported; null before the first report. */
    private val reported = MutableStateFlow<Boolean?>(null)
    /** The state a press is heading for while it is still in progress. */
    private val target = MutableStateFlow<Boolean?>(null)

    val state: StateFlow<HotspotState> = combine(reported, target, ::hotspotStateOf)
        .stateIn(scope, SharingStarted.Eagerly, HotspotState.UNKNOWN)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val active = intent?.getStringArrayListExtra(EXTRA_ACTIVE_TETHER) ?: return
            reported.value = hasWifiHotspot(active)
        }
    }

    init {
        // Sticky, so the current state arrives right away. Only the system may send this action, and
        // it comes from the network stack's uid, which a NOT_EXPORTED receiver would not hear.
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(ACTION_TETHER_STATE_CHANGED),
            ContextCompat.RECEIVER_EXPORTED,
        )
    }

    /** Presses while a switch is in progress are ignored. */
    fun toggle() {
        if (target.value != null) return
        val turnOn = reported.value != true
        target.value = turnOn
        scope.launch {
            try {
                switchTo(turnOn)
            } finally {
                target.value = null
            }
        }
    }

    private suspend fun switchTo(turnOn: Boolean) {
        val approvalHint = scope.launch {
            delay(APPROVAL_HINT_DELAY_MS)
            context.showLongToast(context.getString(R.string.hotspot__approve_adb))
        }
        val command = HotspotShell.command(context.packageCodePath, if (turnOn) "on" else "off")
        val result = shell.run(command, onConnected = { approvalHint.cancel() })
        approvalHint.cancel()
        when (result) {
            is PhoneShellResult.Finished -> {
                val failure = HotspotShell.failureIn(result.output)
                val confirmed = failure == null && withTimeoutOrNull(CONFIRM_TIMEOUT_MS) {
                    reported.first { (it == true) == turnOn }
                } != null
                if (!confirmed) fail(failure ?: "not confirmed by Android")
            }
            is PhoneShellResult.Failed -> fail(result.reason)
            PhoneShellResult.LoopbackOff -> openSettings(R.string.hotspot__loopback_off)
            PhoneShellResult.NotAuthorized -> openSettings(R.string.hotspot__not_authorized)
        }
    }

    private suspend fun fail(reason: String) {
        flogError { "Hotspot: $reason" }
        context.showLongToast(context.getString(R.string.hotspot__failed, reason))
    }

    private suspend fun openSettings(messageRes: Int) {
        context.showLongToast(context.getString(messageRes))
        FlorisImeService.launchSystemSettings(ACTION_HOTSPOT_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS)
    }
}

internal fun hotspotStateOf(reported: Boolean?, target: Boolean?): HotspotState = when {
    target == true -> HotspotState.TURNING_ON
    target == false -> HotspotState.TURNING_OFF
    reported == null -> HotspotState.UNKNOWN
    reported -> HotspotState.ON
    else -> HotspotState.OFF
}
