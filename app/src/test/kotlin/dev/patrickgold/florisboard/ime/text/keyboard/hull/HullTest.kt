package dev.patrickgold.florisboard.ime.text.keyboard.hull

import dev.patrickgold.florisboard.ime.nlp.SuggestionCandidate
import dev.patrickgold.florisboard.ime.nlp.WordSuggestionCandidate
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The hull board: every shipped page fits it, every touch lands on a key, and its readouts are honest. */
class HullTest {
    private companion object {
        val ROOT = File("src/main/assets/ime/keyboard/org.florisboard.layouts/layouts")

        fun ids(path: String): List<List<Int>> =
            Json.parseToJsonElement(File(ROOT, "$path.json").readText()).jsonArray.map { row ->
                row.jsonArray.map { idOf(it.jsonObject) }
            }

        fun idOf(key: JsonObject): Int =
            key["slot"]?.let { HullGeometry.appSlot(it.jsonPrimitive.int) } ?: key["code"]!!.jsonPrimitive.int

        /** Splices the modifier under the main layout the way `LayoutManager.mergeLayouts` does. */
        fun page(main: String, modifier: String): List<List<Int>> {
            val rows = ids(main)
            val mod = ids(modifier)
            val merged = mod.first().flatMap { if (it == 0) rows.last() else listOf(it) }
            return rows.dropLast(1) + listOf(merged) + mod.drop(1)
        }

        /** The letters' own last row is a placeholder that the modifier's first row replaces. */
        val PAGES = mapOf(
            "letters" to page("characters/qwerty_wide", "charactersMod/qwerty_wide_mod_hull"),
            "symbols" to page("symbols/western_wide", "symbolsMod/western_wide_mod_hull"),
            "symbols 2" to page("symbols2/western_wide", "symbols2Mod/western_wide_mod_hull"),
        )

        fun word(text: String, commits: Boolean = false): SuggestionCandidate =
            WordSuggestionCandidate(text = text, isEligibleForAutoCommit = commits, sourceProvider = null)
    }

    @Test
    fun `every page fits the hull and the classic board does not`() {
        for ((name, page) in PAGES) assertNotNull(HullGeometry.place(page), name)
        assertNull(HullGeometry.place(page("characters/qwerty_wide", "charactersMod/qwerty_wide_mod")))
    }

    @Test
    fun `every touch on the board lands on a key`() {
        for ((name, page) in PAGES) {
            val spots = HullGeometry.place(page)!!.flatten()
            var y = HullGeometry.KEYS_TOP + 7
            while (y < HullGeometry.BOTTOM) {
                var x = 0.25f
                while (x < HullGeometry.WIDTH) {
                    assertTrue(spots.any { it.touch.contains(x, y) }, "$name: nothing at $x, $y")
                    x += 2.5f
                }
                y += 2.5f
            }
        }
    }

    @Test
    fun `the middle of every key hits that key`() {
        for ((name, page) in PAGES) {
            val rows = HullGeometry.place(page)!!
            val all = rows.flatten()
            val codes = page.flatten()
            all.forEachIndexed { i, spot ->
                val y = (spot.visible.top + spot.visible.bottom) / 2
                val hit = all.indexOfFirst { it.touch.contains(spot.visible.centerX, y) }
                assertEquals(codes[i], codes[hit], name)
            }
        }
    }

    @Test
    fun `space and the arrows stay centred, and Home, End and the pipe key are gone`() {
        val page = PAGES.getValue("letters")
        val spots = HullGeometry.place(page)!!
        fun spot(id: Int) = spots.flatten()[page.flatten().indexOf(id)].visible
        val middle = HullGeometry.WIDTH / 2
        assertEquals(middle, spot(KeyCode.SPACE).centerX, 0.5f)
        assertEquals(middle, spot(KeyCode.ARROW_UP).centerX, 0.5f)
        assertEquals(middle, (spot(KeyCode.ARROW_LEFT).left + spot(KeyCode.ARROW_RIGHT).right) / 2, 0.5f)
        assertEquals(0f, spot(KeyCode.TAB).left)
        for (gone in listOf(KeyCode.MOVE_START_OF_LINE, KeyCode.MOVE_END_OF_LINE, '|'.code)) {
            assertFalse(gone in page.flatten())
        }
    }

    @Test
    fun `the middle suggestion is what space commits`() {
        val fix = HullSuggestions.of(listOf(word("teh"), word("the", commits = true), word("tech")), "teh")
        assertEquals("the", fix.commits)
        assertTrue(fix.willFix)
        assertEquals(listOf("teh", "the", "tech"), listOf(fix.left, fix.middle, fix.right).map { it?.text.toString() })

        val kept = HullSuggestions.of(listOf(word("the"), word("then"), word("there")), "the")
        assertEquals("the", kept.commits)
        assertFalse(kept.willFix)
        assertEquals(listOf("then", "the", "there"), listOf(kept.left, kept.middle, kept.right).map { it?.text.toString() })
    }

    @Test
    fun `nothing is committed before a word is typed, or when the typed word is not offered`() {
        val next = HullSuggestions.of(listOf(word("a"), word("b"), word("c")), "")
        assertEquals("", next.commits)
        assertEquals("a", next.middle?.text.toString())
        val unknown = HullSuggestions.of(listOf(word("zebra")), "zeb")
        assertNull(unknown.middle)
        assertEquals("zeb", unknown.commits)
    }

    @Test
    fun `app keys follow the app and always fill three slots`() {
        fun labels(app: String?) = AppKeys.forPackage(app).map { it.label }
        assertEquals(listOf("~/", "CTRL R", "CTRL C"), labels("com.termux"))
        assertEquals(listOf("LAST PLATE", "TODAY", "CAPS"), labels("com.samsara.driver"))
        assertEquals(listOf("SPACE", "UNDO", "PASTE"), labels("com.slack"))
        for (app in listOf(null, "com.termux", "com.samsara.driver", "x")) assertEquals(AppKeys.SLOTS, labels(app).size)
    }

    @Test
    fun `the key under the space bar cannot delete or select text`() {
        assertEquals(TextKeyData.SPACE, AppKeys.forPackage("com.slack")[0].data)
        val unsafe = setOf("SEL ALL", "UNDO", "PASTE", "CTRL C", "CUT")
        for (app in listOf(null, "com.termux", "com.samsara.driver", "x")) {
            assertFalse(AppKeys.forPackage(app)[0].label in unsafe)
        }
    }

    @Test
    fun `the last plate is the last one written out`() {
        assertEquals("VVM2601", LastPlate.lastIn("vvm2589 then VVM2601 ok"))
        assertNull(LastPlate.lastIn("VVM258 and 2589"))
    }

    @Test
    fun `speed needs a few taps and rhythm follows the gaps`() {
        assertNull(HullReadout.wordsPerMinute(listOf(0, 100, 200)))
        assertEquals(60, HullReadout.wordsPerMinute((0..10L).map { it * 200 }))
        assertTrue(HullReadout.beatFor(80) > HullReadout.beatFor(400))
        assertEquals(1, HullReadout.beatFor(5_000))
    }
}
