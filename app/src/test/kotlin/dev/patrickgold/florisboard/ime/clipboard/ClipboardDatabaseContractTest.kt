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

package dev.patrickgold.florisboard.ime.clipboard

import androidx.room.migration.AutoMigrationSpec
import dev.patrickgold.florisboard.ime.clipboard.provider.ClipboardFilesDatabase
import dev.patrickgold.florisboard.ime.clipboard.provider.ClipboardHistoryDatabase
import dev.patrickgold.florisboard.ime.clipboard.provider.Converters
import dev.patrickgold.florisboard.ime.clipboard.provider.ItemType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Guards clipboard Room persistence contracts so schema changes can never silently wipe user
 * clipboard history, pinned items, or media metadata via destructive migration fallbacks.
 */
class ClipboardDatabaseContractTest {
    private val repoRoot: File by lazy {
        val workingDirectory = System.getProperty("user.dir") ?: error("Missing user.dir")
        generateSequence(File(workingDirectory).absoluteFile) { it.parentFile }
            .first { File(it, "app/src/main/kotlin").isDirectory }
    }

    private val clipboardDatabaseSource: File by lazy {
        File(
            repoRoot,
            "app/src/main/kotlin/dev/patrickgold/florisboard/ime/clipboard/provider/ClipboardDatabase.kt",
        )
    }

    private val schemasDir: File by lazy {
        File(repoRoot, "app/schemas")
    }

    @Test
    fun `clipboard databases declare expected schema versions and table names`() {
        assertEquals(4, ClipboardHistoryDatabase.SCHEMA_VERSION)
        assertEquals("clipboard_history", ClipboardHistoryDatabase.DB_FILE_NAME)

        assertEquals(2, ClipboardFilesDatabase.SCHEMA_VERSION)
        assertEquals("clipboard_files", ClipboardFilesDatabase.DB_FILE_NAME)

        assertTrue(
            AutoMigrationSpec::class.java.isAssignableFrom(
                ClipboardHistoryDatabase.MIGRATE_3_TO_4::class.java,
            ),
            "MIGRATE_3_TO_4 must implement Room AutoMigrationSpec",
        )
    }

    @Test
    fun `clipboard database builders never configure destructive migration fallback`() {
        val source = clipboardDatabaseSource.readText()
        assertFalse(
            source.contains("fallbackToDestructiveMigration"),
            "ClipboardDatabase.kt must never use fallbackToDestructiveMigration*",
        )

        // Also guard all Room databases in app/src/main/kotlin against destructive migration.
        val mainKotlinDir = File(repoRoot, "app/src/main/kotlin")
        val offenders = mainKotlinDir.walkTopDown()
            .filter { it.extension == "kt" && it.readText().contains("fallbackToDestructiveMigration") }
            .map { it.relativeTo(repoRoot).path }
            .toList()
        assertEquals(emptyList(), offenders, "No Room database may enable fallbackToDestructiveMigration")
    }

    @Test
    fun `clipboard history autoMigrations and exported Room schemas stay aligned`() {
        val source = clipboardDatabaseSource.readText()
        assertTrue(
            Regex("""AutoMigration\(\s*from\s*=\s*2\s*,\s*to\s*=\s*4\s*\)""").containsMatchIn(source),
            "ClipboardHistoryDatabase must preserve AutoMigration(from = 2, to = 4)",
        )
        assertTrue(
            Regex(
                """AutoMigration\(\s*from\s*=\s*3\s*,\s*to\s*=\s*4\s*,\s*spec\s*=\s*ClipboardHistoryDatabase\.MIGRATE_3_TO_4::class\s*\)""",
            ).containsMatchIn(source),
            "ClipboardHistoryDatabase must preserve AutoMigration(from = 3, to = 4, spec = MIGRATE_3_TO_4::class)",
        )

        val historySchemaDir = File(
            schemasDir,
            "dev.patrickgold.florisboard.ime.clipboard.provider.ClipboardHistoryDatabase",
        )
        for (version in listOf(2, 3, 4)) {
            val schemaFile = File(historySchemaDir, "$version.json")
            assertTrue(schemaFile.isFile, "Missing exported Room schema: ${schemaFile.path}")
            val json = Json.parseToJsonElement(schemaFile.readText()).jsonObject
            val dbVersion = json["database"]?.jsonObject?.get("version")?.jsonPrimitive?.intOrNull
            assertEquals(version, dbVersion, "Exported schema version mismatch in ${schemaFile.name}")
        }

        // Verify v3 -> v4 renamed columns exist in exported schema 4.json.
        val v4Json = Json.parseToJsonElement(File(historySchemaDir, "4.json").readText()).jsonObject
        val v4Columns = v4Json["database"]!!
            .jsonObject["entities"]!!
            .jsonArray.single()
            .jsonObject["fields"]!!
            .jsonArray.map { it.jsonObject["columnName"]!!.jsonPrimitive.content }
            .toSet()
        assertTrue("is_sensitive" in v4Columns, "v4 schema must include renamed is_sensitive column")
        assertTrue("is_remote_device" in v4Columns, "v4 schema must include renamed is_remote_device column")

        val filesSchemaDir = File(
            schemasDir,
            "dev.patrickgold.florisboard.ime.clipboard.provider.ClipboardFilesDatabase",
        )
        for (version in listOf(1, 2)) {
            val schemaFile = File(filesSchemaDir, "$version.json")
            assertTrue(schemaFile.isFile, "Missing exported Room schema: ${schemaFile.path}")
            val json = Json.parseToJsonElement(schemaFile.readText()).jsonObject
            val dbVersion = json["database"]?.jsonObject?.get("version")?.jsonPrimitive?.intOrNull
            assertEquals(version, dbVersion, "Exported schema version mismatch in ${schemaFile.name}")
        }
    }

    @Test
    fun `type converters round-trip item types and mime lists`() {
        val converters = Converters()
        for (type in ItemType.entries) {
            val encoded = converters.itemTypeToInt(type)
            assertEquals(type, converters.intToItemType(encoded))
        }
        val mimeTypes = listOf("image/png", "image/webp")
        assertEquals(mimeTypes, converters.stringToMimeTypes(converters.mimeTypesToString(mimeTypes)))
    }
}
