package dev.patrickgold.florisboard.ime.text.keyboard.hull

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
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
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The hull board: every shipped page fits it, every touch lands on a key, and its readouts are honest. */
class HullTest {
    private companion object {
        val ROOT = File("src/main/assets/ime/keyboard/org.florisboard.layouts/layouts")

        fun ids(path: String, isTerminal: Boolean): List<List<Int>> =
            Json.parseToJsonElement(File(ROOT, "$path.json").readText()).jsonArray.map { row ->
                row.jsonArray.map { idOf(it.jsonObject, isTerminal) }
            }

        fun idOf(key: JsonObject, isTerminal: Boolean): Int {
            if (key["$"]?.jsonPrimitive?.content != "terminal_selector") return key["code"]!!.jsonPrimitive.int
            val picked = key[if (isTerminal) "terminal" else "default"] ?: return 0
            return idOf(picked.jsonObject, isTerminal)
        }

        /** Splices the modifier under the main layout the way `LayoutManager.mergeLayouts` does. */
        fun page(main: String, modifier: String, isTerminal: Boolean = false): List<List<Int>> {
            val rows = ids(main, isTerminal)
            val mod = ids(modifier, isTerminal)
            val merged = mod.first().flatMap { if (it == 0) rows.last() else listOf(it) }
            return rows.dropLast(1) + listOf(merged) + mod.drop(1)
        }

        /** The letters' own last row is a placeholder that the modifier's first row replaces. */
        val PAGES = listOf(false, true).flatMap { isTerminal ->
            val app = if (isTerminal) " in a terminal" else ""
            listOf(
                "letters$app" to page("characters/qwerty_wide", "charactersMod/qwerty_wide_mod_hull", isTerminal),
                "numbers$app" to page("symbols/western_wide_hull", "symbolsMod/western_wide_mod_hull", isTerminal),
                "signs$app" to page("symbols2/western_wide_hull", "symbols2Mod/western_wide_mod_hull", isTerminal),
            )
        }.toMap()

        fun spotOf(page: List<List<Int>>, id: Int): HullBox =
            HullGeometry.place(page)!!.flatten()[page.flatten().indexOf(id)].touch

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
                if (codes[i] == 0) return@forEachIndexed
                val y = (spot.visible.top + spot.visible.bottom) / 2
                val hit = all.indexOfFirst { it.touch.contains(spot.visible.centerX, y) }
                assertEquals(codes[i], codes[hit], name)
            }
        }
    }

    @Test
    fun `the arrows stay centred, space covers where thumbs land, and retired keys are gone`() {
        val page = PAGES.getValue("letters")
        val middle = HullGeometry.WIDTH / 2
        // Of 849 recorded presses of space, all but 2 were between 210 and 350.
        val space = spotOf(page, KeyCode.SPACE)
        assertTrue(space.left < 210f && space.right > 350f)
        assertEquals(middle, (spotOf(page, KeyCode.ARROW_LEFT).left + spotOf(page, KeyCode.ARROW_RIGHT).right) / 2, 0.5f)
        assertEquals(0f, spotOf(page, KeyCode.TAB).left)
        for (gone in listOf(KeyCode.MOVE_START_OF_LINE, KeyCode.MOVE_END_OF_LINE, '|'.code, KeyCode.VOICE_INPUT)) {
            assertFalse(gone in page.flatten())
        }
    }

    @Test
    fun `nothing under the space bar can delete, select or replace text`() {
        val safe = setOf(
            '/'.code, '@'.code, ':'.code, '-'.code, KeyCode.VIEW_SYMBOLS, KeyCode.VIEW_CHARACTERS, KeyCode.ARROW_LEFT,
            KeyCode.ARROW_RIGHT, KeyCode.IME_UI_MODE_MEDIA, KeyCode.ESCAPE,
        )
        for ((name, page) in PAGES) {
            // The number pad shortens the space bar, but a thumb still aims for where it was.
            val space = spotOf(PAGES.getValue("letters"), KeyCode.SPACE)
            HullGeometry.place(page)!!.last().forEachIndexed { i, spot ->
                val isUnder = spot.touch.left < space.right && spot.touch.right > space.left
                if (page.last()[i] != 0 && isUnder) assertTrue(page.last()[i] in safe, "$name: ${page.last()[i]}")
            }
        }
    }

    @Test
    fun `only a terminal has MOD and ESC, and every app has CTRL`() {
        val special = setOf(KeyCode.TMUX_PREFIX, KeyCode.ESCAPE)
        for ((name, page) in PAGES) {
            val expected = if ("terminal" in name) special else emptySet()
            assertEquals(expected, page.last().toSet() intersect special, name)
            assertTrue(KeyCode.CTRL in page.last(), name)
            assertEquals("terminal" !in name, KeyCode.IME_UI_MODE_MEDIA in page.last(), name)
        }
    }

    @Test
    fun `the dock's signs, paste and CTRL stay where they are on every page`() {
        val fixed = "/@:-'".map { it.code } + listOf(KeyCode.CLIPBOARD_PASTE, KeyCode.CTRL, KeyCode.ARROW_LEFT)
        for (id in fixed) {
            val places = PAGES.values.map { page -> HullGeometry.place(page)!!.last()[page.last().indexOf(id)].touch }
            assertEquals(1, places.toSet().size, "$id moves")
        }
    }

    @Test
    fun `signs are where they were on the classic board`() {
        val page = PAGES.getValue("letters")
        // Across: the middle of Sam's recorded taps on each key from September to December 2026, and where 5 and 95
        // of 100 of them end, on the hull's sheet. The dash stood above the slash there, so only one of the two can match.
        val taps = mapOf(
            ',' to listOf(90f, 105f, 122f), '.' to listOf(362f, 376f, 390f), '\'' to listOf(384f, 395f, 406f),
            '/' to listOf(330f, 343f, 358f), '@' to listOf(122f, 133f, 142f),
        )
        for ((sign, places) in taps) {
            val key = spotOf(page, sign.code)
            for (x in places) assertTrue(x >= key.left && x < key.right, "$sign at $x")
        }
        val space = spotOf(page, KeyCode.SPACE)
        assertEquals(spotOf(page, ','.code).right, space.left)
        assertEquals(spotOf(page, '.'.code).left, space.right)
        // Under the full stop; and Emoji is on the left.
        assertEquals(spotOf(page, '.'.code).bottom, spotOf(page, '\''.code).top)
        assertTrue(spotOf(page, KeyCode.IME_UI_MODE_MEDIA).right < spotOf(page, '@'.code).right)
    }

    @Test
    fun `marks have their hints, and a few have a second one to slide to`() {
        assertEquals(listOf(';', '?', '"', '~'), ",.'-".map { HullHints.plain(it) })
        assertEquals('%', HullHints.plain('a'))
        assertEquals(listOf('!', '!', '_'), "q.-".map { HullHints.second(it) })
        assertNull(HullHints.second('w'))
    }

    @Test
    fun `digits make a dial pad with keys larger than a letter's`() {
        val page = PAGES.getValue("numbers")
        fun digit(c: Char) = spotOf(page, c.code)
        for (row in listOf("123", "456", "789")) {
            assertEquals(1, row.map { digit(it).top }.toSet().size, row)
            assertEquals(row.toList(), row.toList().sortedBy { digit(it).left })
        }
        for (c in '0'..'9') assertTrue(digit(c).width > HullGeometry.PITCH * 1.4f, "$c")
        assertEquals(digit('8').left, digit('0').left)
    }

    @Test
    fun `holding a letter gives a digit or a sign, and the second page has the rest`() {
        assertEquals("1234567890", "qwertyuiop".map { HullHints.plain(it) }.joinToString(""))
        assertEquals("!@#$%^&*()", "qwertyuiop".map { HullHints.shifted(it) }.joinToString(""))
        assertNull(HullHints.plain('b'))
        assertNull(HullHints.shifted('l'))

        val held = (('a'..'z') + listOf(',', '\'', '.', '-')).flatMap { listOfNotNull(HullHints.plain(it), HullHints.shifted(it)) }
        val shown = PAGES.values.flatten().flatten().filter { it > 32 }.map { it.toChar() }
        val ascii = ('!'..'~').filter { !it.isLetter() }
        assertEquals(emptyList(), ascii - held.toSet() - shown.toSet())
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
    fun `delete's bars fill as it repeats`() {
        fun lit(repeats: Int, isPressed: Boolean = true) = HullBoardArt.barsLit(repeats, isPressed, swipe = 0)
        assertEquals(listOf(0, 1, 2, 3, 3), listOf(lit(0, isPressed = false), lit(0), lit(3), lit(6), lit(40)))
    }

    @Test
    fun `every look has its typefaces`() {
        val fonts = File("src/main/assets/ime/theme/org.florisboard.themes/fonts")
        for (look in HullLook.entries) {
            for (face in with(look.type) { listOf(words, letters, digits) }) {
                assertTrue(File(fonts, "$face.ttf").isFile, "$look: $face")
            }
        }
    }

    @Test
    fun `every look has its pictures, and no picture is left over`() {
        val folder = File("src/main/assets/ime/theme/org.florisboard.themes/looks")
        val wanted = HullLook.entries.flatMap { it.pictures }.map { "$it.webp" }
        assertEquals(wanted.sorted(), folder.list()!!.sorted())
    }

    @Test
    fun `letters find their shape by themselves, and at a time only some of them have to`() {
        val ids = (0..2).flatMap { row -> (0..9).map { row * 10 + it } }
        fun unsettled(share: Float, age: Float) = ids.count { SceneStir(3, share, age).reaches(it) }
        assertEquals(ids.size, unsettled(share = 1f, age = 0f))
        assertEquals(0, unsettled(share = 1f, age = SceneStir.LENGTH_MS))
        assertTrue(unsettled(share = 0.2f, age = 0f) in 1..12)
    }

    @Test
    fun `the light follows the phone, and a phone that lies still asks for no frames`() {
        fun hold(across: Float) = repeat(60) { HullTilt.update(across, along = 8f) }
        hold(across = 0f)
        assertEquals(0f, HullTilt.x, 0.02f)
        hold(across = -9f)
        assertEquals(1f, HullTilt.x, 0.02f)
        val still = HullTilt.x to HullTilt.y
        HullTilt.update(-9.01f, along = 8.01f)
        assertEquals(still, HullTilt.x to HullTilt.y)
        hold(across = 0f)
    }

    @Test
    fun `a board without any size can still be drawn`() {
        for ((width, height) in listOf(1440f to 0f, 0f to 1000f, 0f to 0f)) {
            val scale = HullScale(width, height)
            assertTrue(scale.sx > 0f && scale.sy > 0f)
            val data = OpsScene.etching(scale)
            assertFalse("Infinity" in data || "NaN" in data, "$width x $height")
        }
    }

    @Test
    fun `every look can be read`() {
        fun contrast(a: Color, b: Color): Float {
            val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
            return (light + 0.05f) / (dark + 0.05f)
        }
        for (look in HullLook.entries) {
            val p = look.paint
            fun check(what: String, atLeast: Float, ink: Color, ground: Color) =
                assertTrue(contrast(ink, ground) >= atLeast, "$look: $what is ${contrast(ink, ground)}")
            check("letters", 10f, p.text, p.field)
            check("numbers", 4.5f, p.num, p.field)
            check("signs", 4.5f, p.sign, p.field)
            check("large digits", 4.5f, p.pad, p.field)
            check("suggestions", 4.5f, p.side, p.field)
            check("held letter", 4f, p.heldInk, p.held)
            check("app name", 4f, p.appInk, p.app)
            check("VOICE", 4f, p.voiceInk, p.voice)
            check("SHIFT", 4f, p.shiftInk, p.shift)
            check("latched SHIFT", 4f, p.latchInk, p.latch)
            check("TAB", 4f, p.tabInk, p.tab)
            check("123", 4f, p.cornerInk, p.corner)
            check("PASTE", 4f, p.pasteInk, p.paste)
            check("PASTE with nothing to paste", 2.8f, p.pasteOff, p.cell)
            check("EMOJI", 4f, p.word, p.cell)
            check("signs in the dock", 4f, p.cellInk, p.cell)
            check("hints in the dock", 3f, p.sign, p.cell)
            check("Enter", 4f, p.liveInk, p.live)
            check("a pressed key", 4f, p.onInk, p.on)
            check("listening", 4f, p.liveInk, p.listen)
            check("working", 4f, p.liveInk, p.work)
        }
    }

    @Test
    fun `nothing at rest has the colour that says space will change the word`() {
        for (look in HullLook.entries) with(look.paint) {
            val rest = listOf(
                text, side, num, sign, app, edge, line, spine, voice, shift, corner, tab, space, stop, delete, cell, nav, paste, latch,
            )
            assertFalse(live in rest, "$look")
        }
    }

    @Test
    fun `a stored look keeps its place when it was renamed`() {
        assertEquals(HullLook.MATRIX, HullLook.renamed("REACTOR"))
        assertEquals(HullLook.PULSAR, HullLook.renamed("REDLINE"))
        for (name in listOf("FURNACE", "HOTROD", "CRIMSON")) assertEquals(HullLook.BRIMSTONE, HullLook.renamed(name))
        for (name in listOf("DAYLIGHT", "GENEVA")) assertEquals(HullLook.NOIR, HullLook.renamed(name))
        assertEquals(HullLook.VAPOR, HullLook.renamed("DEEP"))
        for (look in HullLook.entries) assertNull(HullLook.renamed(look.name))
    }

    @Test
    fun `typing fills a scene's energy and stopping empties it`() {
        var energy = 0f
        repeat(120) { energy = SceneClock.energyAfter(energy, dt = 0.05f, keys = if (it % 3 == 0) 1 else 0) }
        assertTrue(energy > 0.8f, "$energy")
        repeat(120) { energy = SceneClock.energyAfter(energy, dt = 0.05f, keys = 0) }
        assertTrue(energy < 0.01f, "$energy")
    }

    @Test
    fun `a glitch covers the board and leaves letters, digits and signs readable`() {
        val readable = listOf(54f..68f, 72f..118f, 133f..146f, 148f..193f, 208f..221f, 223f..264f, 284f..333f)
        for (seed in 1..20) {
            val tears = HullGlitch.tears(seed, HullGeometry.KEYS_TOP, HullGeometry.BOTTOM)
            assertEquals(HullGeometry.KEYS_TOP, tears.first().top)
            assertEquals(HullGeometry.BOTTOM, tears.last().bottom)
            tears.zipWithNext { a, b -> assertEquals(a.bottom, b.top) }
            for (tear in tears) {
                val cutsText = readable.any { tear.top < it.endInclusive && tear.bottom > it.start }
                if (cutsText) assertTrue(abs(tear.dx) <= HullGlitch.READABLE, "seed $seed: ${tear.top} moves ${tear.dx}")
            }
        }
    }
}
