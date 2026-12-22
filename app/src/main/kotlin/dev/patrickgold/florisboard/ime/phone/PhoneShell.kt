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

import android.content.Context
import dadb.AdbKeyPair
import dadb.Dadb
import java.io.File
import java.net.ConnectException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface PhoneShellResult {
    data class Finished(val output: String) : PhoneShellResult

    /** Nothing listens on the adb port. It is always closed after a reboot until `adbw2` reopens it. */
    data object LoopbackOff : PhoneShellResult

    /** The port is open, but the phone has not (yet) allowed the keyboard's own adb key. */
    data object NotAuthorized : PhoneShellResult

    data class Failed(val reason: String) : PhoneShellResult
}

/**
 * Runs shell commands on this phone through its own adb port (`adb tcpip 5555`), as the shell user.
 *
 * The keyboard has its own adb key, kept out of backups. The first use raises Android's "Allow USB
 * debugging?" prompt. The address is fixed to loopback, so this can only ever reach the phone it runs on.
 */
class PhoneShell(context: Context) {
    companion object {
        private const val HOST = "127.0.0.1"
        private const val PORT = 5555
        private const val CONNECT_TIMEOUT_MS = 2_000
        /** Also how long the phone's authorization prompt may stay unanswered. */
        private const val READ_TIMEOUT_MS = 45_000

        internal fun classifyConnectFailure(error: Throwable): PhoneShellResult {
            val causes = generateSequence(error) { it.cause }
            return if (causes.any { it is ConnectException }) {
                PhoneShellResult.LoopbackOff
            } else {
                PhoneShellResult.NotAuthorized
            }
        }
    }

    private val keyDir = File(context.noBackupFilesDir, "adb")
    private val mutex = Mutex()

    /** [onConnected] runs once the phone has accepted the key, before [command] starts. */
    suspend fun run(command: String, onConnected: () -> Unit = {}): PhoneShellResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            val key = try {
                keyPair()
            } catch (e: Exception) {
                return@withLock PhoneShellResult.Failed("adb key: ${e.message}")
            }
            Dadb.create(HOST, PORT, key, CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS).use { adb ->
                try {
                    // The handshake happens on first use.
                    adb.supportsFeature("shell_v2")
                } catch (e: Exception) {
                    return@use classifyConnectFailure(e)
                }
                onConnected()
                try {
                    PhoneShellResult.Finished(adb.shell(command).allOutput)
                } catch (e: Exception) {
                    PhoneShellResult.Failed(e.message ?: e.javaClass.simpleName)
                }
            }
        }
    }

    private fun keyPair(): AdbKeyPair {
        val private = File(keyDir, "adbkey")
        val public = File(keyDir, "adbkey.pub")
        if (!private.exists() || !public.exists()) {
            AdbKeyPair.generate(private, public)
            // The name the authorization is listed under, instead of dadb's unknown@unknown.
            public.writeText(public.readText().substringBefore(' ') + " omniboard@phone")
        }
        return AdbKeyPair.read(private, public)
    }
}
