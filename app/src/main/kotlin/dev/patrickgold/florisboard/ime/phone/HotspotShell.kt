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

import android.annotation.SuppressLint
import android.content.Context
import android.content.ContextWrapper
import android.os.IBinder
import android.os.Looper
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.function.Supplier
import kotlin.system.exitProcess

/**
 * Switches the phone's own Wi-Fi hotspot, with its saved name and password. This does not run inside
 * the keyboard: [HotspotController] starts it over loopback adb with `app_process`, so it runs as the
 * shell user, which holds the TETHER_PRIVILEGED permission that no ordinary app can be granted.
 *
 * Android has no shell command for this (`cmd tethering` is not implemented), hence the reflection on
 * `TetheringManager`. Hidden-API limits do not apply to `app_process`.
 *
 * Prints one line: [OK], or [ERROR] and a reason.
 */
object HotspotShell {
    const val OK = "HOTSPOT_OK"
    const val ERROR = "HOTSPOT_ERROR"

    private const val SHELL_PACKAGE = "com.android.shell"
    private const val TETHERING_WIFI = 0
    private const val START_TIMEOUT_SECONDS = 15L

    /** The shell line that runs [verb] (`on`, `off` or `check`) from the APK at [apkPath]. */
    fun command(apkPath: String, verb: String): String =
        "CLASSPATH='$apkPath' app_process / ${HotspotShell::class.java.name} $verb"

    /** Null when [output] reports success, else the reason it failed. */
    fun failureIn(output: String): String? {
        val lines = output.lines().map { it.trim() }
        if (OK in lines) return null
        return lines.firstOrNull { it.startsWith(ERROR) }?.removePrefix(ERROR)?.trim()
            ?: "no answer from the shell helper"
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val failure = try {
            run(args.firstOrNull())
        } catch (e: Throwable) {
            val cause = generateSequence(e) { it.cause }.last()
            "${cause.javaClass.simpleName}: ${cause.message}"
        }
        println(if (failure == null) OK else "$ERROR $failure")
        exitProcess(if (failure == null) 0 else 1)
    }

    private fun run(verb: String?): String? {
        val manager = tetheringManager()
        val type = manager.javaClass
        val callbackType = Class.forName("android.net.TetheringManager\$StartTetheringCallback")
        val start = type.getMethod("startTethering", Int::class.java, Executor::class.java, callbackType)
        val stop = type.getMethod("stopTethering", Int::class.java)
        return when (verb) {
            "on" -> {
                val done = CountDownLatch(1)
                var failure: String? = "Android did not answer"
                val callback = Proxy.newProxyInstance(callbackType.classLoader, arrayOf(callbackType)) { self, method, a ->
                    when (method.name) {
                        "onTetheringStarted" -> { failure = null; done.countDown(); null }
                        "onTetheringFailed" -> { failure = "tethering error ${a?.firstOrNull()}"; done.countDown(); null }
                        "hashCode" -> System.identityHashCode(self)
                        "equals" -> self === a?.firstOrNull()
                        "toString" -> "HotspotShellCallback"
                        else -> null
                    }
                }
                start.invoke(manager, TETHERING_WIFI, Executor { it.run() }, callback)
                done.await(START_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                failure
            }
            "off" -> { stop.invoke(manager, TETHERING_WIFI); null }
            // Proves the helper can load and reach the tethering service, and changes nothing.
            "check" -> null
            else -> "unknown verb $verb"
        }
    }

    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun tetheringManager(): Any {
        @Suppress("DEPRECATION")
        if (Looper.getMainLooper() == null) Looper.prepareMainLooper()
        val activityThread = Class.forName("android.app.ActivityThread")
        val thread = activityThread.getMethod("systemMain").invoke(null)
        val systemContext = activityThread.getMethod("getSystemContext").invoke(thread) as Context
        val getService = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
        val service = getService.invoke(null, "tethering") as? IBinder ?: error("no tethering service")
        return Class.forName("android.net.TetheringManager")
            .getConstructor(Context::class.java, Supplier::class.java)
            .newInstance(ShellContext(systemContext), Supplier { service })
    }

    /** The service rejects a caller whose package name does not belong to its uid. */
    private class ShellContext(base: Context) : ContextWrapper(base) {
        override fun getPackageName(): String = SHELL_PACKAGE
        override fun getOpPackageName(): String = SHELL_PACKAGE
        override fun getAttributionTag(): String? = null
        override fun getApplicationContext(): Context = this
    }
}
