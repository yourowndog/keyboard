/*
 * Copyright (C) 2026 The OmniBoard Contributors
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

package dev.patrickgold.florisboard.app

import dev.patrickgold.florisboard.VOICE_RECORDINGS_CACHE_DIR
import dev.patrickgold.florisboard.cleanDisposableCache
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StartupCacheCleanupTest {

    @Test
    fun `cleanDisposableCache preserves voice_recordings directory and nested files while deleting disposable entries`() {
        val cacheRoot = Files.createTempDirectory("floris-startup-cache-test").toFile()
        try {
            val voiceDir = File(cacheRoot, VOICE_RECORDINGS_CACHE_DIR).apply { mkdirs() }
            val wavFile = File(voiceDir, "take_20261203_010203.wav").apply {
                writeBytes(byteArrayOf(0x52, 0x49, 0x46, 0x46))
            }
            val sidecarFile = File(voiceDir, "take_20261203_010203.json").apply {
                writeText("""{"schema":2,"status":"pending"}""")
            }
            val nestedTakeDir = File(voiceDir, "chunks").apply { mkdirs() }
            val nestedChunk = File(nestedTakeDir, "chunk_00.pcm").apply {
                writeBytes(byteArrayOf(1, 2, 3, 4))
            }

            // Disposable cache directories & files that should be wiped on startup
            val loadedThemeDir = File(cacheRoot, "loaded/uuid-1234").apply { mkdirs() }
            File(loadedThemeDir, "stylesheet.json").writeText("{}")
            val importerDir = File(cacheRoot, "importer/uuid-5678/input").apply { mkdirs() }
            File(importerDir, "pack.flex").writeText("archive")
            val staleTempFile = File(cacheRoot, "temp_9999.tmp").apply { writeText("scratch") }

            cleanDisposableCache(cacheRoot)

            // Root & voice_recordings hierarchy remain intact
            assertTrue(cacheRoot.isDirectory, "cacheDir root itself must remain a directory")
            assertTrue(voiceDir.isDirectory, "voice_recordings directory must be preserved")
            assertTrue(wavFile.isFile, "fallback WAV recording must be preserved")
            assertEquals(4, wavFile.readBytes().size)
            assertTrue(sidecarFile.isFile, "voice sidecar JSON must be preserved")
            assertTrue(nestedChunk.isFile, "nested files inside voice_recordings must be preserved")

            // Disposable cache entries are removed
            assertFalse(File(cacheRoot, "loaded").exists(), "loaded/ cache workspace must be removed")
            assertFalse(File(cacheRoot, "importer").exists(), "importer/ cache workspace must be removed")
            assertFalse(staleTempFile.exists(), "top-level temp file must be removed")
        } finally {
            cacheRoot.deleteRecursively()
        }
    }

    @Test
    fun `cleanDisposableCache handles null, nonexistent, and empty cache directories safely`() {
        cleanDisposableCache(null)

        val tempParent = Files.createTempDirectory("floris-startup-cache-missing").toFile()
        try {
            val missingDir = File(tempParent, "does_not_exist")
            cleanDisposableCache(missingDir)
            assertFalse(missingDir.exists())

            val emptyDir = File(tempParent, "empty_cache").apply { mkdirs() }
            cleanDisposableCache(emptyDir)
            assertTrue(emptyDir.isDirectory)
            assertEquals(emptyList(), emptyDir.listFiles()?.toList().orEmpty())
        } finally {
            tempParent.deleteRecursively()
        }
    }
}
