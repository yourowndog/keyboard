/*
 * Copyright (C) 2022-2025 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import java.io.ByteArrayOutputStream
import java.util.Properties

plugins {
    alias(libs.plugins.agp.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.plugin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.mikepenz.aboutlibraries)
}

val projectMinSdk: String by project
val projectTargetSdk: String by project
val projectCompileSdk: String by project
val projectVersionCode: String by project
val projectVersionName: String by project
val projectVersionNameSuffix = projectVersionName.substringAfter("-", "").let { suffix ->
    if (suffix.isNotEmpty()) {
        "-$suffix"
    } else {
        suffix
    }
}

val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

fun getLocalOrEnv(key: String, default: String? = null): String {
    return localProperties.getProperty(key) ?: System.getenv(key) ?: default ?: ""
}

android {
    namespace = "dev.patrickgold.florisboard"
    compileSdk = projectCompileSdk.toInt()
    buildToolsVersion = tools.versions.buildTools.get()
    ndkVersion = tools.versions.ndk.get()

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlinOptions {
        jvmTarget = "11"
        freeCompilerArgs = listOf(
            "-opt-in=kotlin.contracts.ExperimentalContracts",
            "-Xjvm-default=all-compatibility",
            "-Xwhen-guards",
        )
    }

    defaultConfig {
        applicationId = "dev.patrickgold.florisboard"
        minSdk = projectMinSdk.toInt()
        targetSdk = projectTargetSdk.toInt()
        versionCode = projectVersionCode.toInt()
        versionName = projectVersionName.substringBefore("-")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "BUILD_COMMIT_HASH", "\"${getGitCommitHash()}\"")
        buildConfigField("String", "FLADDONS_API_VERSION", "\"v~draft2\"")
        buildConfigField("String", "FLADDONS_STORE_URL", "\"beta.addons.florisboard.org\"")
        buildConfigField(
            "String",
            "WHISPER_RELAY_URL",
            "\"${getLocalOrEnv("WHISPER_RELAY_URL", "https://weakling.chronicle-procyon.ts.net/v1/whisper/transcriptions")}\"",
        )
        buildConfigField("String", "WHISPER_RELAY_TOKEN", "\"${getLocalOrEnv("WHISPER_RELAY_TOKEN")}\"")

        // Corpus archive on Titan. Talks straight to the machine over Tailscale rather than
        // through the relay: the relay's job is holding a paid API key, and there is no key here.
        buildConfigField(
            "String",
            "ARCHIVE_URL",
            "\"${getLocalOrEnv("ARCHIVE_URL", "http://100.104.232.94:8790/v1/archive")}\"",
        )
        buildConfigField("String", "ARCHIVE_TOKEN", "\"${getLocalOrEnv("ARCHIVE_TOKEN")}\"")
        // Keylog archive on Titan (tools/keylog_archive/receiver.py). Shares ARCHIVE_TOKEN.
        buildConfigField(
            "String",
            "KEYLOG_ARCHIVE_URL",
            "\"${getLocalOrEnv("KEYLOG_ARCHIVE_URL", "http://100.104.232.94:8791/v1/keylog")}\"",
        )
        // Attention broker on sleeper (wrist-attention.service): agents waiting for an answer. Without
        // the token the keyboard never asks it anything.
        buildConfigField(
            "String",
            "ATTENTION_URL",
            "\"${getLocalOrEnv("ATTENTION_URL", "http://100.66.224.88:8662")}\"",
        )
        buildConfigField("String", "ATTENTION_TOKEN", "\"${getLocalOrEnv("ATTENTION_TOKEN")}\"")
        if (getLocalOrEnv("ARCHIVE_TOKEN").isBlank()) {
            // Titan rejects every upload without it. From 2026-10-05 to 2026-11-13 every
            // APK built on sisyphus shipped without a token and voice archiving silently
            // failed 111k times. Device builds need ARCHIVE_TOKEN in local.properties.
            logger.warn(
                "w: ARCHIVE_TOKEN is not set: this APK cannot upload voice or keylogs to Titan. " +
                    "Add ARCHIVE_TOKEN to local.properties for device builds.",
            )
        }

        // A debug APK packages native libraries for every ABI, which is about
        // 120 MB of the ~143 MB total. A 64-bit phone can execute exactly one
        // of them: the other three (x86, x86_64, armeabi-v7a) are ~91 MB of
        // payload it will never run. That matters because installs to icarion
        // go over the tailnet, often via a relay, where 143 MB does not
        // reliably complete.
        //
        // Pass -PdeviceAbi=arm64-v8a to package only what the target device
        // needs. Omit it and every ABI is packaged exactly as before, so
        // emulators and CI are unaffected.
        val deviceAbi = (project.findProperty("deviceAbi") as String?)?.trim()
        if (!deviceAbi.isNullOrEmpty()) {
            ndk {
                abiFilters.clear()
                abiFilters.addAll(
                    deviceAbi.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                )
            }
        }

        ksp {
            arg("room.schemaLocation", "$projectDir/schemas")
            arg("room.incremental", "true")
            arg("room.expandProjection", "true")
        }

        sourceSets {
            maybeCreate("main").apply {
            maybeCreate("test").apply {
                java {
                    srcDirs("src/test/kotlin")
                }
            }
                assets {
                    // private-assets/ is gitignored: Sam's licensed LCARS material is packed into
                    // local builds from there and never committed. See docs/theming/lcars-assets.md.
                    srcDirs("src/main/assets", rootProject.file("private-assets"))
                }
                java {
                }
            }
        }
    }

    bundle {
        language {
            // We disable language split because FlorisBoard does not use
            // runtime Google Play Service APIs and thus cannot dynamically
            // request to download the language resources for a specific locale.
            enableSplit = false
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    buildTypes {
        named("debug") {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug+${getGitCommitHash(short = true)}"

            isDebuggable = true
            isJniDebuggable = false

            // Debug builds only ever land on one arm64 phone, over a wireless ADB link that
            // drops on long transfers. The other three ABIs are ~86 MB of native libs that
            // device can never execute; excluding them roughly halves the APK. Release builds
            // are untouched and still ship every ABI.
            ndk {
                abiFilters += listOf("arm64-v8a")
            }

            resValue("mipmap", "floris_app_icon", "@mipmap/omni_icon")
            resValue("mipmap", "floris_app_icon_round", "@mipmap/omni_icon")
            resValue("drawable", "floris_app_icon_foreground", "@drawable/omni_icon")
            resValue("string", "floris_app_name", "OmniBoard")
            resValue("string", "floris_ime_label", "OmniBoard Keys")
        }

        create("beta") {
            applicationIdSuffix = ".beta"
            versionNameSuffix = projectVersionNameSuffix

            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            isMinifyEnabled = true
            isShrinkResources = true

            resValue("mipmap", "floris_app_icon", "@mipmap/omni_icon")
            resValue("mipmap", "floris_app_icon_round", "@mipmap/omni_icon")
            resValue("drawable", "floris_app_icon_foreground", "@drawable/omni_icon")
            resValue("string", "floris_app_name", "OmniBoard")
            resValue("string", "floris_ime_label", "OmniBoard Keys")
        }

        named("release") {
            versionNameSuffix = projectVersionNameSuffix

            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            isMinifyEnabled = true
            isShrinkResources = true

            resValue("mipmap", "floris_app_icon", "@mipmap/omni_icon")
            resValue("mipmap", "floris_app_icon_round", "@mipmap/omni_icon")
            resValue("drawable", "floris_app_icon_foreground", "@drawable/omni_icon")
            resValue("string", "floris_app_name", "OmniBoard")
            resValue("string", "floris_ime_label", "OmniBoard Keys")
        }

        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    aboutLibraries {
        collect {
            configPath = file("src/main/config")
        }
    }

    lint {
        baseline = file("lint.xml")
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
        unitTests.all {
            it.useJUnitPlatform()
        }
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
}

dependencies {
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    // testImplementation(composeBom)
    // androidTestImplementation(composeBom)

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.autofill)
    implementation(libs.androidx.collection.ktx)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.runtime.livedata)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.emoji2)
    implementation(libs.androidx.emoji2.views)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.profileinstaller)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.room.runtime)
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.26.0")
    // FUTO's swipe engine, built from gitlab.futo.org/keyboard/swipe-library. The AAR
    // statically links its own ExecuTorch (v1.2.0), so the separate org.pytorch
    // executorch-android artifact is no longer needed -- and keeping both would put two
    // different ExecuTorch runtimes in one process.
    implementation(files("libs/futo-swipe-release.aar"))

    implementation(libs.cache4k)
    implementation(libs.kotlin.reflect)
    implementation(libs.kotlinx.coroutines)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.mikepenz.aboutlibraries.core)
    implementation(libs.mikepenz.aboutlibraries.compose)
    implementation(libs.patrickgold.compose.tooltip)
    implementation(libs.patrickgold.jetpref.datastore.model)
    ksp(libs.patrickgold.jetpref.datastore.model.processor)
    implementation(libs.patrickgold.jetpref.datastore.ui)
    implementation(libs.patrickgold.jetpref.material.ui)
    implementation(libs.okhttp)
    // adb client for the phone's own loopback port: the hotspot key (ime/phone/PhoneShell.kt).
    implementation(libs.dadb)

    implementation(project(":lib:android"))
    implementation(project(":lib:color"))
    implementation(project(":lib:compose"))
    implementation(project(":lib:kotlin"))
    implementation(project(":lib:native"))
    implementation(project(":lib:snygg"))
    // Keyboard backdrops load through Coil directly (snygg keeps its Coil dependency private).
    implementation(libs.coil.compose)
    implementation(libs.coil.gif)

    testImplementation(libs.kotlin.test.junit5)
    androidTestImplementation(libs.androidx.test.ext)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.mockwebserver)
}

fun getGitCommitHash(short: Boolean = false): String {
    if (!File(".git").exists()) {
        return "null"
    }

    val stdout = ByteArrayOutputStream()
    exec {
        if (short) {
            commandLine("git", "rev-parse", "--short", "HEAD")
        } else {
            commandLine("git", "rev-parse", "HEAD")
        }
        standardOutput = stdout
    }
    return stdout.toString().trim()
}
