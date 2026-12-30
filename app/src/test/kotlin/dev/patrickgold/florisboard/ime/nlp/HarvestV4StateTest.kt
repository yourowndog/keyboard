package dev.patrickgold.florisboard.ime.nlp

import dev.patrickgold.florisboard.ime.keyboard.geometry.LayoutFingerprint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HarvestV4StateTest {
    private fun context(blocked: Boolean = false) = AppContext(
        packageName = "dev.test.editor",
        fieldId = 42,
        inputType = "text",
        inputVariation = "normal",
        flags = "autoCorrect",
        isHarvestBlocked = blocked,
        hint = "Message",
        extrasKeys = listOf("capability"),
    )

    private fun layout() = LayoutFingerprint(
        fp = "abc12345",
        alphaW = 1080,
        alphaH = 420,
        aspect = 2.571f,
        alphaRows = 3,
        modRowsTop = 1,
        modRowsBottom = 2,
        baseKeyH = 140,
        dpi = 420,
        orientation = "portrait",
        oneHanded = null,
        numberRowPresent = true,
    )

    @Test
    fun `backspace and retype remains one struggle slot`() {
        var now = 1_000L
        val rows = mutableListOf<Map<String, Any?>>()
        val state = HarvestV4State(
            emit = { _, _, _, fields -> rows += fields.toMap() },
            clockMs = { now },
            timestamp = { "t$it" },
        )
        state.attach(context(), restarting = false, sessionId = "sess")
        state.updateLayout(layout())
        "failed".forEach { char ->
            state.touch(HarvestTouch(char.toString(), char.toString(), .5f, .5f, 0f, 0f, 10, 20, 40, "TAP"))
            state.typed(char.toString())
            now += 100
        }
        state.commit("failed", HarvestRoute.TYPED_THROUGH, prevWord = "it")
        repeat(6) {
            state.edit("BKSP", left = "failed")
            now += 50
        }
        state.typed("fixed")
        state.commit("fixed", HarvestRoute.TYPED_THROUGH, prevWord = "it")
        state.finish()

        assertEquals(1, rows.size)
        @Suppress("UNCHECKED_CAST")
        val outcome = rows.single().getValue("outcome") as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val signals = rows.single().getValue("signals") as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val edits = rows.single().getValue("edits") as List<Map<String, Any?>>
        assertEquals("fixed", outcome["final"])
        assertEquals(6, edits.size)
        assertEquals(6, signals["totalBksp"])
        assertEquals(2, signals["attempts"])
        assertEquals(true, signals["struggle"])
    }

    @Test
    fun `gate verdict attaches only to the open slot it was computed for`() {
        val rows = mutableListOf<Map<String, Any?>>()
        val state = HarvestV4State(
            emit = { _, _, _, fields -> rows += fields.toMap() },
            clockMs = { 5_000L },
            timestamp = { "t$it" },
        )
        state.attach(context(), restarting = false, sessionId = "sess")
        state.gate("x", mapOf("pick" to "x"))   // no open slot: dropped, opens nothing
        state.typed("teh")
        state.gate("teh", mapOf("pick" to "the"))
        state.gate("te", mapOf("pick" to "te"))  // stale prefix finishing late: dropped
        state.commit("the", HarvestRoute.AUTO_APPLIED, autoFrom = "teh")
        state.gate("teh", mapOf("pick" to "late"))  // after commit: dropped
        state.typed("cat")
        state.commit("cat", HarvestRoute.TYPED_THROUGH)
        state.finish()

        assertEquals(2, rows.size)
        @Suppress("UNCHECKED_CAST")
        val first = rows[0].getValue("shadow") as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val second = rows[1].getValue("shadow") as Map<String, Any?>
        assertEquals(mapOf("pick" to "the"), first["gate"])
        assertNull(second["gate"])
    }

    @Test
    fun `bar pick records rank and reachability`() {
        val rows = mutableListOf<Map<String, Any?>>()
        val state = HarvestV4State(
            emit = { _, _, _, fields -> rows += fields.toMap() },
            clockMs = { 5_000L },
            timestamp = { "t$it" },
        )
        state.attach(context(), restarting = false, sessionId = "sess")
        state.typed("recieve")
        state.offer("recieve", listOf("receive" to 0.9, "recipe" to 0.2), shown = 2)
        state.commit("receive", HarvestRoute.BAR_PICK, barIndex = 0, autoFrom = "recieve")
        state.finish()

        @Suppress("UNCHECKED_CAST")
        val outcome = rows.single().getValue("outcome") as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val shadow = rows.single().getValue("shadow") as Map<String, Any?>
        assertEquals(HarvestRoute.BAR_PICK, outcome["route"])
        assertEquals(0, outcome["barIndex"])
        assertEquals(true, outcome["reachable"])
        assertEquals(0, outcome["reachableAt"])
        assertEquals(true, shadow["reachable"])
        assertEquals(0, shadow["reachableAt"])
    }

    @Test
    fun `predictions shown before a word ride on its slot`() {
        var now = 1_000L
        val rows = mutableListOf<Map<String, Any?>>()
        val state = HarvestV4State(
            emit = { _, _, _, fields -> rows += fields.toMap() },
            clockMs = { now },
            timestamp = { "t$it" },
        )
        state.attach(context(), restarting = false, sessionId = "sess")
        state.prediction("next", listOf("the", "a", "to"))
        state.prediction("next", listOf("the", "a", "to"))
        state.prediction("phrase", listOf("to be", "of the"))
        now += 400
        "to".forEach { char ->
            state.touch(HarvestTouch(char.toString(), char.toString(), .5f, .5f, 0f, 0f, 10, 20, 40, "TAP"))
            state.typed(char.toString())
        }
        state.prediction("next", listOf("late"))
        state.commit("to", HarvestRoute.TYPED_THROUGH)
        state.typed("go")
        state.commit("go", HarvestRoute.TYPED_THROUGH)
        state.finish()

        assertEquals(2, rows.size)
        @Suppress("UNCHECKED_CAST")
        val preds = rows[0].getValue("preds") as List<Map<String, Any?>>
        assertEquals(listOf("next", "phrase"), preds.map { it["kind"] })
        assertEquals(400L, preds[0]["lead"])
        @Suppress("UNCHECKED_CAST")
        val outcome = rows[0].getValue("outcome") as Map<String, Any?>
        // "to" is third on the next-word bar but leads the phrase "to be": the best place wins.
        assertEquals("phrase", outcome["predKind"])
        assertEquals(0, outcome["predRank"])
        assertEquals(emptyList<Any>(), rows[1].getValue("preds"))
        @Suppress("UNCHECKED_CAST")
        assertNull((rows[1].getValue("outcome") as Map<String, Any?>)["predRank"])
    }

    @Test
    fun `non-letter keys carry their bounds`() {
        val rows = mutableListOf<Map<String, Any?>>()
        val state = HarvestV4State(
            emit = { _, _, _, fields -> rows += fields.toMap() },
            clockMs = { 1_000L },
            timestamp = { "t$it" },
        )
        state.attach(context(), restarting = false, sessionId = "sess")
        state.touch(HarvestTouch("a", "a", .1f, .5f, 0f, 0f, 10, 20, 40, "TAP"))
        state.typed("a")
        state.touch(
            HarvestTouch(
                " ", "SPACE", .5f, 1.2f, .1f, 0f, 10, 20, 40, "TAP",
                keyBounds = listOf(.3f, 1.05f, .7f, 1.33f),
                extras = mapOf("x0" to .5f, "shift" to "SHIFTED_MANUAL", "kb" to "ignored"),
            ),
        )
        state.commit("a", HarvestRoute.TYPED_THROUGH)
        state.finish()

        @Suppress("UNCHECKED_CAST")
        val keys = rows.single().getValue("keys") as List<Map<String, Any?>>
        assertFalse(keys[0].containsKey("kb"))
        assertEquals("SHIFTED_MANUAL", keys[1]["shift"])
        assertEquals(0.5f, keys[1]["x0"])
        assertEquals(listOf(.3f, 1.05f, .7f, 1.33f), keys[1]["kb"])
    }

    @Test
    fun `autocorrect revert closes before the next word`() {
        val rows = mutableListOf<Map<String, Any?>>()
        val state = HarvestV4State(
            emit = { _, _, _, fields -> rows += fields.toMap() },
            clockMs = { 7_000L },
            timestamp = { "t$it" },
        )
        state.attach(context(), restarting = false, sessionId = "sess")
        state.typed("teh")
        state.commit("the", HarvestRoute.AUTO_APPLIED, autoFrom = "teh")
        state.edit("BKSP")
        state.revert("teh", "the")
        state.typed("next")
        state.commit("next", HarvestRoute.TYPED_THROUGH)
        state.finish()

        assertEquals(2, rows.size)
        @Suppress("UNCHECKED_CAST")
        val reverted = rows.first().getValue("outcome") as Map<String, Any?>
        assertEquals("teh", reverted["final"])
        assertEquals(true, reverted["reverted"])
        assertEquals("the", reverted["revertedFrom"])
        @Suppress("UNCHECKED_CAST")
        val next = rows.last().getValue("outcome") as Map<String, Any?>
        assertEquals("next", next["final"])
    }

    @Suppress("UNCHECKED_CAST")
    private fun outcomes(rows: List<Map<String, Any?>>) = rows.map { it.getValue("outcome") as Map<String, Any?> }

    @Test
    fun `an undo survives the word being edited and committed again`() {
        val rows = mutableListOf<Map<String, Any?>>()
        val state = HarvestV4State(
            emit = { _, _, _, fields -> rows += fields.toMap() },
            clockMs = { 7_000L },
            timestamp = { "t$it" },
        )
        state.attach(context(), restarting = false, sessionId = "sess")
        state.typed("tge")
        state.commit("tie", HarvestRoute.AUTO_APPLIED, autoFrom = "tge")
        state.edit("BKSP")
        state.revert("tge", "tie")
        state.edit("BKSP")
        state.typed("he")
        state.commit("the", HarvestRoute.TYPED_THROUGH)
        state.finish()

        val outcome = outcomes(rows).single()
        assertEquals("the", outcome["final"])
        assertEquals(true, outcome["reverted"])
        assertEquals("tge", outcome["revertedTo"])
        assertEquals("tie", outcome["revertedFrom"])
    }

    @Test
    fun `backspacing through the next word still marks the correction undone`() {
        var now = 1_000L
        val rows = mutableListOf<Map<String, Any?>>()
        val state = HarvestV4State(
            emit = { _, _, _, fields -> rows += fields.toMap() },
            clockMs = { now },
            timestamp = { "t$it" },
        )
        state.attach(context(), restarting = false, sessionId = "sess")
        state.typed("fso")
        state.commit("fos", HarvestRoute.AUTO_APPLIED, autoFrom = "fso")
        now = 1_500L
        state.typed("i")
        now = 9_000L
        repeat(2) { state.edit("BKSP") }
        state.revert("fso", "fos")
        state.typed("next")
        state.commit("next", HarvestRoute.TYPED_THROUGH)
        state.finish()

        val corrected = outcomes(rows).first()
        assertEquals("fso", corrected["final"])
        assertEquals(true, corrected["reverted"])
        assertEquals("fos", corrected["revertedFrom"])
        @Suppress("UNCHECKED_CAST")
        assertEquals(500L, (rows.first().getValue("signals") as Map<String, Any?>)["dwellMs"])
        assertEquals(false, outcomes(rows).last()["reverted"])
        assertEquals(2, rows.size)
    }

    @Test
    fun `a held correction is written once, unmarked, when nobody undoes it`() {
        val rows = mutableListOf<Map<String, Any?>>()
        val state = HarvestV4State(
            emit = { _, _, _, fields -> rows += fields.toMap() },
            clockMs = { 7_000L },
            timestamp = { "t$it" },
        )
        state.attach(context(), restarting = false, sessionId = "sess")
        state.typed("teh")
        state.commit("the", HarvestRoute.AUTO_APPLIED, autoFrom = "teh")
        val words = listOf("quick", "brown", "fox", "jumped", "over")
        words.forEach { word ->
            state.typed(word)
            state.commit(word, HarvestRoute.TYPED_THROUGH)
        }
        assertTrue(outcomes(rows).any { it["final"] == "the" }, "held past the limit")
        state.revert("teh", "the")
        state.finish()

        val finals = outcomes(rows).map { it["final"] }
        assertEquals((words + "the").sorted(), finals.map { it as String }.sorted())
        assertTrue(outcomes(rows).none { it["reverted"] == true })
    }

    @Test
    fun `accepting a recently rejected target records capitulation`() {
        var now = 8_000L
        val rows = mutableListOf<Map<String, Any?>>()
        val state = HarvestV4State(
            emit = { _, _, _, fields -> rows += fields.toMap() },
            clockMs = { now },
            timestamp = { "t$it" },
        )
        state.attach(context(), restarting = false, sessionId = "sess")
        state.typed("fso")
        state.commit("fos", HarvestRoute.AUTO_APPLIED, autoFrom = "fso")
        state.edit("BKSP")
        state.revert("fso", "fos")
        now += 5_000L
        state.typed("fso")
        state.commit("fos", HarvestRoute.BAR_PICK, autoFrom = "fso", barIndex = 1)
        state.finish()

        assertEquals(2, rows.size)
        @Suppress("UNCHECKED_CAST")
        val signals = rows.last().getValue("signals") as Map<String, Any?>
        assertEquals(true, signals["capitulation"])
    }

    @Test
    fun `sensitive attachment emits nothing`() {
        val rows = mutableListOf<Map<String, Any?>>()
        val state = HarvestV4State(
            emit = { _, _, _, fields -> rows += fields.toMap() },
            clockMs = { 9_000L },
            timestamp = { "t$it" },
        )
        state.attach(context(blocked = true), restarting = false, sessionId = "sess")
        state.touch(HarvestTouch("x", "x", .5f, .5f, 0f, 0f, 1, 2, 30, "TAP"))
        state.typed("x")
        state.offer("x", listOf("x" to 1.0), shown = 1)
        state.commit("x", HarvestRoute.TYPED_THROUGH)
        state.finish()
        assertTrue(rows.isEmpty())
    }

    @Test
    fun `re-attaching a field as blocked stops logging mid-field`() {
        val rows = mutableListOf<Map<String, Any?>>()
        val state = HarvestV4State(
            emit = { _, _, _, fields -> rows += fields.toMap() },
            clockMs = { 9_000L },
            timestamp = { "t$it" },
        )
        state.attach(context(), restarting = false, sessionId = "sess")
        // The incognito key re-attaches the same field as blocked.
        state.attach(context(blocked = true), restarting = false, sessionId = "sess2")
        state.touch(HarvestTouch("x", "x", .5f, .5f, 0f, 0f, 1, 2, 30, "TAP"))
        state.typed("x")
        state.commit("x", HarvestRoute.TYPED_THROUGH)
        state.finish()
        assertTrue(rows.isEmpty())
    }

    @Test
    fun `leaving a blocked terminal for a chat app logs only the chat`() {
        val rows = mutableListOf<Map<String, Any?>>()
        val state = HarvestV4State(
            emit = { _, _, _, fields -> rows += fields.toMap() },
            clockMs = { 9_000L },
            timestamp = { "t$it" },
        )
        state.attach(context(blocked = true), restarting = false, sessionId = "termux")
        state.touch(HarvestTouch("s", "s", .5f, .5f, 0f, 0f, 1, 2, 30, "TAP"))
        state.typed("s")
        state.commit("s", HarvestRoute.TYPED_THROUGH)
        state.attach(context(), restarting = false, sessionId = "chat")
        state.touch(HarvestTouch("h", "h", .5f, .5f, 0f, 0f, 1, 2, 30, "TAP"))
        state.typed("hi")
        state.commit("hi", HarvestRoute.TYPED_THROUGH)
        state.finish()
        val finals = rows.map { (it.getValue("outcome") as Map<*, *>)["final"] }
        assertEquals(listOf<Any?>("hi"), finals)
    }

    @Test
    fun `layout and editor metadata are stamped into every emitted slot`() {
        val rows = mutableListOf<Map<String, Any?>>()
        val state = HarvestV4State(
            emit = { _, _, _, fields -> rows += fields.toMap() },
            clockMs = { 11_000L },
            timestamp = { "t$it" },
        )
        state.attach(context(), restarting = false, sessionId = "sess")
        state.updateLayout(layout())
        state.typed("hello")
        state.commit("hello", HarvestRoute.TYPED_THROUGH)
        state.finish()

        @Suppress("UNCHECKED_CAST")
        val ctx = rows.single().getValue("ctx") as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val stampedLayout = rows.single().getValue("layout") as Map<String, Any?>
        assertEquals("Message", ctx["hint"])
        assertEquals(listOf("capability"), ctx["extrasKeys"])
        assertEquals(1L, ctx["inputSession"])
        assertEquals("abc12345", stampedLayout["fp"])
        assertFalse((rows.single()["slot"] as String).isBlank())
    }

    @Test
    fun `voice slots carry opaque segment metadata without invented confidence`() {
        val rows = mutableListOf<Map<String, Any?>>()
        val state = HarvestV4State(
            emit = { _, _, _, fields -> rows += fields.toMap() },
            clockMs = { 13_000L },
            timestamp = { "t$it" },
        )
        state.attach(context(), restarting = false, sessionId = "sess")
        state.beginVoice(audioRef = "segment-opaque-id", transcriptKind = "APPEND")
        state.externalText("hello world", HarvestRoute.VOICE)
        state.endVoice()
        state.typed("typed")
        state.commit("typed", HarvestRoute.TYPED_THROUGH)
        state.finish()

        assertEquals(3, rows.size)
        @Suppress("UNCHECKED_CAST")
        val firstVoice = rows[0].getValue("voice") as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val secondVoice = rows[1].getValue("voice") as Map<String, Any?>
        assertEquals("segment-opaque-id", firstVoice["audioRef"])
        assertEquals("APPEND", firstVoice["transcriptKind"])
        assertEquals(0, firstVoice["segIndex"])
        assertNull(firstVoice["asrConf"])
        assertEquals(1, secondVoice["segIndex"])
        assertNull(rows[2]["voice"])
    }
}
