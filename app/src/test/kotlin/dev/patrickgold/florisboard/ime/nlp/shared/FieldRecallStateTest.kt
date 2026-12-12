package dev.patrickgold.florisboard.ime.nlp.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FieldRecallStateTest {

    private val samsara = "com.samsara.driver"

    private fun recall(vararg lines: String) = FieldRecallState().apply { merge(lines.asSequence()) }

    private val asset = recall(
        "#app\thint\tentry\tweight",
        "$samsara\t\tdenison\t8.0",
        "$samsara\t\tvgx1002\t5.7",
        "$samsara\t\tVvm2589\t4.1",
        "$samsara\t\tVss4965\t2.5",
        "$samsara\tEnter Comment *\tNo cams\t1.1",
        "$samsara\tSearch\t124\t3.1",
        "$samsara\t*\tdenison\t12.0",
        "$samsara\t*\t124\t3.1",
        "com.Slack\t*\tOn site\t7.5",
    )

    private fun entries(app: String?, hint: String?, before: String, limit: Int = 3) =
        asset.lookup(app, hint, before, limit).map { it.entry }

    @Test
    fun emptyFieldOffersTheBestEntriesOfThatField() {
        assertEquals(listOf("denison", "vgx1002", "Vvm2589"), entries(samsara, "", ""))
        assertEquals(listOf("No cams", "denison", "124"), entries(samsara, "Enter Comment *", ""))
    }

    @Test
    fun typedStartNarrowsAndIsReplaced() {
        val m = asset.lookup(samsara, "", "vv", 3)
        assertEquals(listOf(RecallMatch("Vvm2589", 2)), m)
        assertEquals(listOf("No cams"), entries(samsara, "Enter Comment *", "No c"))
        assertEquals(listOf("denison"), entries(samsara, "", "D"), "case is ignored")
    }

    @Test
    fun fieldEntriesComeBeforeAppWideOnesWithoutDuplicates() {
        assertEquals(listOf("124", "denison"), entries(samsara, "Search", ""))
    }

    @Test
    fun aFinishedEntryIsNotOfferedAgain() {
        assertEquals(emptyList(), entries(samsara, "", "Vvm2589"))
    }

    @Test
    fun otherAppsAndUnknownAppsGetNothing() {
        assertEquals(emptyList(), entries("com.example", "", ""))
        assertEquals(emptyList(), entries(null, "", ""))
        assertEquals(listOf("On site"), entries("com.Slack", "Message #ops", "On"))
    }

    @Test
    fun onlyAtTheStartOfTheFieldOrASentence() {
        assertEquals(listOf("On site"), entries("com.Slack", "", "Heading back. On"))
        assertEquals(listOf(RecallMatch("On site", 2)), asset.lookup("com.Slack", "", "Done.\nOn", 3))
        assertEquals(emptyList(), entries("com.Slack", "", "we are On"))
    }

    @Test
    fun limitIsHonoured() {
        assertEquals(1, entries(samsara, "", "", limit = 1).size)
        assertEquals(emptyList(), entries(samsara, "", "", limit = 0))
    }

    @Test
    fun malformedLinesAreSkipped() {
        val r = recall("", "#comment", "onlyapp", "app\thint", "\thint\tentry\t1", "app\t\tok\tnotanumber")
        assertEquals(1, r.size())
        assertEquals(listOf("ok"), r.lookup("app", "", "").map { it.entry })
    }

    @Test
    fun segmentRules() {
        assertEquals("", FieldRecallState.currentSegment(""))
        assertEquals("", FieldRecallState.currentSegment("Done. "))
        assertEquals("On", FieldRecallState.currentSegment("Done. On"))
        assertNull(FieldRecallState.currentSegment("3.5"))
        assertNull(FieldRecallState.currentSegment("x".repeat(81)))
        assertTrue(FieldRecallState.currentSegment("  vv") == "vv")
    }
}
