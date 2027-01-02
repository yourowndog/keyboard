package dev.patrickgold.florisboard.ime.text.keyboard.hull

import androidx.compose.ui.graphics.Color
import dev.patrickgold.florisboard.ime.keyboard.geometry.GeometryPreferences
import dev.patrickgold.florisboard.ime.nlp.SuggestionCandidate
import dev.patrickgold.florisboard.ime.nlp.WordSuggestionCandidate
import dev.patrickgold.florisboard.ime.smartbar.BarCell
import dev.patrickgold.florisboard.ime.smartbar.LayoutChoice
import dev.patrickgold.florisboard.ime.smartbar.QuickKey
import dev.patrickgold.florisboard.ime.smartbar.SelectionCommand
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
            when (key["$"]?.jsonPrimitive?.content) {
                "terminal_selector" -> Unit
                "shift_state_selector" -> return idOf(key.getValue("default").jsonObject, isTerminal)
                else -> return key["code"]!!.jsonPrimitive.int
            }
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

        /** The pages of one shape. The letters' own last row is a placeholder that the modifier's first row replaces. */
        fun pages(shape: String, hasNumbers: Boolean = false) = listOf(false, true).flatMap { isTerminal ->
            val app = if (isTerminal) " in a terminal" else ""
            val letters = page("characters/qwerty_wide", "charactersMod/qwerty_wide_mod_$shape", isTerminal)
            listOf(
                "letters$app" to if (hasNumbers) ids("numericRow/western_arabic_terminal", isTerminal) + letters else letters,
                "numbers$app" to page("symbols/western_wide_hull", "symbolsMod/western_wide_mod_$shape", isTerminal),
                "signs$app" to page("symbols2/western_wide_hull", "symbols2Mod/western_wide_mod_$shape", isTerminal),
            )
        }.toMap()

        /** The board with one row, which most of the tests below are about. */
        val PAGES = pages("hull")
        val TWO_ROWS = pages("two")
        val DECK = pages("deck")
        val SHAPES = mapOf("one row" to PAGES, "two rows" to TWO_ROWS, "band" to pages("band"), "five rows" to pages("joystick", hasNumbers = true), "deck" to DECK)

        /** The size settings on Sam's phone on 2026-12-31, on a board 1440 px wide with 3.03 px to a dp. */
        val SAMS = GeometryPreferences(
            rowBaseHeightPx = 135.6, utilityRowHeightPercent = 50, primaryActionRowHeightPercent = 55,
            keySpacingHorizontalPx = 6.06, keySpacingVerticalPx = 6.06,
            primaryActionInsetHorizontalPx = 24.2, primaryActionGapAbovePx = 18.2, primaryActionGapBelowPx = 18.2,
        )
        val SIZES = mapOf(
            "as designed" to HullSizes(),
            "Sam's" to HullSizes.of(SAMS, 1440.0),
            "smallest" to HullSizes.of(
                SAMS.copy(alphaRowHeightPercent = 10, utilityRowHeightPercent = 10, primaryActionRowHeightPercent = 10, alphaKeyWidthPercent = 10, utilityKeyWidthPercent = 10),
                1440.0,
            ),
            "smallest deck" to HullSizes.of(
                SAMS.copy(alphaRowHeightPercent = 10, utilityRowHeightPercent = 10, primaryActionRowHeightPercent = 10), 1440.0, isDeck = true,
            ),
            "largest" to HullSizes.of(
                SAMS.copy(
                    alphaRowHeightPercent = 300, utilityRowHeightPercent = 300, primaryActionRowHeightPercent = 300, alphaKeyWidthPercent = 300,
                    keySpacingHorizontalPx = 60.0, keySpacingVerticalPx = 60.0, primaryActionInsetHorizontalPx = 250.0,
                    primaryActionGapAbovePx = 250.0, utilityGapWithinPx = 250.0, utilityGapBelowPx = 250.0,
                ),
                1440.0,
            ),
        )

        fun forEveryBoard(check: (name: String, page: List<List<Int>>, plan: HullPlan) -> Unit) {
            for ((shape, pages) in SHAPES) for ((name, page) in pages) for ((size, sizes) in SIZES) {
                if (shape != "deck" && size == "smallest deck") continue
                val what = "$shape, $name, $size"
                check(what, page, assertNotNull(HullGeometry.place(page, sizes), what))
            }
        }

        fun spotOf(page: List<List<Int>>, id: Int): HullBox =
            HullGeometry.place(page)!!.spots.flatten()[page.flatten().indexOf(id)].touch

        fun word(text: String, commits: Boolean = false): SuggestionCandidate =
            WordSuggestionCandidate(text = text, isEligibleForAutoCommit = commits, sourceProvider = null)
    }

    @Test
    fun `every page of every shape fits the hull, and a board of another kind does not`() {
        forEveryBoard { _, _, _ -> }
        assertNull(HullGeometry.place(page("characters/qwerty_wide", "charactersMod/qwerty_wide_mod")))
        assertNull(HullGeometry.place(page("characters/qwerty_wide", "charactersMod/qwerty_text_mod")))
    }

    @Test
    fun `every touch on the board lands on a key`() = forEveryBoard { name, _, plan ->
        val spots = plan.spots.flatten()
        var y = HullGeometry.KEYS_TOP + 0.5f
        while (y < plan.sheet.bottom) {
            var x = 0.25f
            while (x < HullGeometry.WIDTH) {
                // A gap between two rows of the dock is nobody's only where the setting asks for one.
                assertTrue(spots.any { it.touch.contains(x, y) }, "$name: nothing at $x, $y")
                x += 7.3f
            }
            y += 4.9f
        }
    }

    @Test
    fun `the middle of every key hits that key, and nothing is drawn outside its touch box or inside out`() = forEveryBoard { name, page, plan ->
        val all = plan.spots.flatten()
        val codes = page.flatten()
        all.forEachIndexed { i, spot ->
            if (codes[i] == 0) return@forEachIndexed
            val y = (spot.visible.top + spot.visible.bottom) / 2
            val hit = all.indexOfFirst { it.touch.contains(spot.visible.centerX, y) }
            assertEquals(codes[i], codes[hit], name)
            assertTrue(spot.visible.width > 8f && spot.visible.height > 8f, "$name: ${codes[i]} is ${spot.visible}")
            assertTrue(spot.touch.left <= spot.visible.left && spot.touch.right >= spot.visible.right, "$name: ${codes[i]}")
        }
    }

    @Test
    fun `the size settings do what they say`() {
        val page = TWO_ROWS.getValue("letters")
        fun sheet(change: GeometryPreferences.() -> GeometryPreferences) = HullGeometry.place(page, HullSizes.of(SAMS.change(), 1440.0))!!.sheet
        val now = sheet { this }
        assertEquals(75f, now.letter)
        assertEquals(41.25f, now.spaceBottom - now.spaceTop, 0.01f)
        // The same height as the one-row board Sam had before, give or take a twentieth.
        assertEquals(340f, now.bottom - HullGeometry.KEYS_TOP, 17f)
        assertEquals(90f, sheet { copy(alphaRowHeightPercent = 120) }.letter)
        assertTrue(sheet { copy(utilityRowHeightPercent = 75) }.let { it.docks[1].start - it.docks[0].start } > 50f)
        assertTrue(sheet { copy(utilityGapWithinPx = 30.0) }.docks[1].start > now.docks[1].start + 10)
        assertTrue(sheet { copy(primaryActionGapAbovePx = 60.0) }.spaceTop > now.spaceTop + 10)

        fun spots(change: GeometryPreferences.() -> GeometryPreferences) = HullGeometry.place(page, HullSizes.of(SAMS.change(), 1440.0))!!.spots
        fun gap(row: Int, a: Int, spots: List<List<HullSpot>>) = spots[row][a + 1].visible.left - spots[row][a].visible.right
        for ((row, key) in listOf(0 to 3, 3 to 1, 4 to 1)) {
            assertEquals(2.5f, gap(row, key, spots { this }), 0.05f)
            assertTrue(gap(row, key, spots { copy(keySpacingHorizontalPx = 18.0) }) > 6f, "row $row")
        }
        assertTrue(spots { copy(alphaKeyWidthPercent = 90) }[0][3].visible.width < spots { this }[0][3].visible.width - 3)
        // One key made wider by itself: its neighbours make room, and the row still fills the board.
        val wide = HullGeometry.place(page, HullSizes.of(SAMS, 1440.0)) { row, index -> if (row == 5 && index == 1) 1.5f else 1f }!!.spots[5]
        assertTrue(wide[1].touch.width > spots { this }[5][1].touch.width + 10)
        assertEquals(HullGeometry.WIDTH, wide.last().touch.right, 0.01f)
    }

    @Test
    fun `every step of the height sliders does something, down to the lowest`() {
        val page = DECK.getValue("letters")
        fun sheet(change: GeometryPreferences.() -> GeometryPreferences) = HullGeometry.place(page, HullSizes.of(SAMS.change(), 1440.0, isDeck = true))!!.sheet
        fun rises(steps: IntProgression, size: (Int) -> Float) = steps.map(size).zipWithNext().forEach { (low, high) -> assertTrue(high > low) }
        rises(40..160 step 5) { sheet { copy(alphaRowHeightPercent = it) }.letter }
        rises(20..120 step 5) { sheet { copy(utilityRowHeightPercent = it) }.docks[0].run { endInclusive - start } }
        rises(20..150 step 5) { sheet { copy(primaryActionRowHeightPercent = it) }.run { spaceBottom - spaceTop } }
    }

    @Test
    fun `two rows put every sign where Sam's thumbs knew it`() {
        for (isTerminal in listOf(false, true)) {
            val page = TWO_ROWS.getValue(if (isTerminal) "letters in a terminal" else "letters")
            val plan = HullGeometry.place(page, HullSizes.of(SAMS, 1440.0))!!
            fun at(id: Int) = plan.spots.flatten()[page.flatten().indexOf(id)].touch
            // Where 5, 50 and 95 of 100 of the recorded taps end, see the test for one row; the dash and the colon by their columns.
            val taps = mapOf(
                ',' to listOf(90f, 105f, 122f), '.' to listOf(362f, 376f, 390f), '\'' to listOf(384f, 395f, 406f),
                '/' to listOf(330f, 343f, 358f), '@' to listOf(122f, 133f, 142f), '-' to listOf(330f, 344f, 358f), ':' to listOf(118f, 132f, 146f),
            )
            for ((sign, places) in taps) for (x in places) assertTrue(x >= at(sign.code).left && x < at(sign.code).right, "$sign at $x")
            // The dash is above the slash, the colon above @, the quote above Paste and under the full stop.
            for ((above, below) in listOf('-'.code to '/'.code, ':'.code to '@'.code, '\''.code to KeyCode.CLIPBOARD_PASTE)) {
                assertEquals(at(above).left, at(below).left)
                assertTrue(at(above).bottom <= at(below).top)
            }
            assertEquals(HullGeometry.WIDTH / 2, at(KeyCode.ARROW_LEFT).right)
            assertEquals(if (isTerminal) '|'.code else '?'.code, page[4].last())
            assertEquals(isTerminal, KeyCode.TMUX_PREFIX in page.flatten())
        }
    }

    @Test
    fun `the deck has every key where Sam's picture has it, under lower rows of letters`() {
        val page = DECK.getValue("letters")
        val spots = HullGeometry.place(page)!!.spots.flatten()
        fun drawn(id: Int) = spots[page.flatten().indexOf(id)].visible
        // Left, top, right and bottom, in units of the picture's width / 475; the picture ends at 440. Slim plates took 9.1
        // off each row of letters there.
        val row = 9.1f
        val picture = mapOf(
            KeyCode.SHIFT to listOf(3f, 204.6f - 2 * row, 69.8f, 278.7f - 3 * row), KeyCode.DELETE to listOf(405.2f, 204.6f - 2 * row, 472f, 278.7f - 3 * row),
            KeyCode.TAB to listOf(3f, 287f, 76.9f, 339.6f), KeyCode.ENTER to listOf(398.1f, 287f, 472f, 339.6f),
            KeyCode.VIEW_SYMBOLS to listOf(3f, 347.9f, 103.8f, 392.3f), KeyCode.CTRL to listOf(417.4f, 347.9f, 472f, 438.4f),
            KeyCode.ARROW_DOWN to listOf(214.5f, 393.1f, 260.5f, 438.4f), KeyCode.CLIPBOARD_PASTE to listOf(368.3f, 393.1f, 412.6f, 438.4f),
        )
        for ((id, edges) in picture) {
            val box = drawn(id)
            val lifted = if (id == KeyCode.SHIFT || id == KeyCode.DELETE) 0f else 3 * row
            listOf(box.left, box.top + lifted, box.right, box.bottom + lifted).zip(edges).forEach { (actual, should) -> assertEquals(should, actual, 1.5f, "$id: $box") }
        }
        for ((name, other) in DECK) assertTrue(KeyCode.TMUX_PREFIX in other.last(), name)
    }

    @Test
    fun `a tap on the upper part of a plate still types the letter above it`() {
        val page = DECK.getValue("letters")
        val plan = HullGeometry.place(page)!!
        val (e, d) = listOf('e', 'd').map { plan.spots.flatten()[page.flatten().indexOf(it.code)] }
        assertTrue(e.touch.bottom > e.visible.bottom + 5)
        assertEquals(e.touch.bottom, d.touch.top)
        assertTrue(d.touch.top < d.visible.top - 7)
    }

    @Test
    fun `most of a letter's row is the letter, at Sam's sizes too`() {
        val page = DECK.getValue("letters")
        // Key spacing 3.5 dp at a height of 75, as the board is delivered.
        for (sizes in listOf(HullSizes(), HullSizes(seamAcross = 4f, seamDown = 3.74f))) {
            val plan = HullGeometry.place(page, sizes)!!
            for (r in 0..2) {
                val face = plan.spots[r][1].visible.height
                val plate = DeckGeometry.plateBottom(plan.sheet, r) - DeckGeometry.tileTop(plan.sheet, r)
                assertTrue(face > 0.69f * plan.sheet.letter, "$r: $face of ${plan.sheet.letter}")
                assertTrue(plate in 13f..15f, "$r: $plate")
            }
        }
    }

    @Test
    fun `the deck's plates give the signs of the picture, and with Shift the digits`() {
        assertEquals("!@#$%^&*()'\":;-+=_~?/\\|<>`", "qwertyuiopasdfghjklzxcvbnm".map { HullHints.Deck.plain(it) }.joinToString(""))
        assertEquals("1234567890", "qwertyuiop".map { HullHints.Deck.shifted(it) }.joinToString(""))
        assertEquals("1234567890", "qwertyuiop".map { HullHints.Deck.second(it) }.joinToString(""))
        val held = (('a'..'z') + listOf(',', '\'', '.', '-')).flatMap { listOfNotNull(HullHints.Deck.plain(it), HullHints.Deck.shifted(it)) }
        val shown = DECK.values.flatten().flatten().filter { it > 32 }.map { it.toChar() }
        assertEquals(emptyList(), ('!'..'~').filter { !it.isLetter() } - held.toSet() - shown.toSet())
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
    fun `no shape has a key under the space bar that can delete, select or replace text`() {
        val unsafe = setOf(KeyCode.CLIPBOARD_PASTE, KeyCode.DELETE, KeyCode.CLIPBOARD_SELECT_ALL, KeyCode.CLIPBOARD_CUT, KeyCode.UNDO, KeyCode.CTRL)
        forEveryBoard { name, page, plan ->
            if ("letters" !in name) return@forEveryBoard
            val space = plan.spots.flatten()[page.flatten().indexOf(KeyCode.SPACE)].touch
            val below = plan.spots.getOrNull(plan.dockRow) ?: return@forEveryBoard
            // What a thumb hits that comes down too low; the ends of the space bar are out of its way.
            val near = below.filterIndexed { i, key -> page[plan.dockRow][i] in unsafe && key.touch.left < space.right - 12 && key.touch.right > space.left }
            assertTrue(near.isEmpty(), name)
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
            HullGeometry.place(page)!!.spots.last().forEachIndexed { i, spot ->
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
            val places = PAGES.values.map { page -> HullGeometry.place(page)!!.spots.last()[page.last().indexOf(id)].touch }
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

        val held = (('a'..'z') + listOf(',', '\'', '.', '-', '?', '|')).flatMap { listOfNotNull(HullHints.plain(it), HullHints.shifted(it)) }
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
    fun `letters find their shape by themselves when the board opens`() {
        val ids = (0..2).flatMap { row -> (0..9).map { row * 10 + it } }
        assertTrue(ids.all { SceneStir(3, ageMs = 0f).strength(it) > 0f })
        assertTrue(ids.all { SceneStir(3, SceneStir.LENGTH_MS).strength(it) == 0f })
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
    fun `the shut bar is one arm of cells a thumb wide`() {
        val keys = QuickKey.entries.map { BarCell(it.name, it.name, key = it) {} }
        val boards = LayoutChoice.All.map { BarCell("", "") {} }
        val commands = SelectionCommand.entries.map { BarCell(it.name, it.name) {} }
        for (row in listOf(keys, boards, commands)) {
            val cells = HullDock.place(row)
            assertEquals(HullDock.APP_RIGHT + HullDock.SEAM, cells.first().left, 0.01f)
            assertEquals(HullDock.VOICE_LEFT - HullDock.SEAM, cells.last().right, 0.01f)
            for ((a, b) in cells.zipWithNext()) assertEquals(HullDock.SEAM, b.left - a.right, 0.01f)
            for (cell in cells) assertTrue(cell.right - cell.left >= 51f, "${cell.cell.word}")
        }
    }

    @Test
    fun `every look can be read`() {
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
            check("the hotspot being on", 4f, p.num, p.field)
            check("a cell of the shut bar", 4f, p.inkOn(p.stop), p.stop)
            check("the choice in use", 3f, p.currentInk, p.current)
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
                text, side, num, sign, app, current, line, spine, voice, shift, corner, tab, space, stop, delete, cell, nav, paste, latch,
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
            val tears = HullGlitch.tears(seed, HullGeometry.KEYS_TOP, HullGeometry.SCENE_BOTTOM)
            assertEquals(HullGeometry.KEYS_TOP, tears.first().top)
            assertEquals(HullGeometry.SCENE_BOTTOM, tears.last().bottom)
            tears.zipWithNext { a, b -> assertEquals(a.bottom, b.top) }
            for (tear in tears) {
                val cutsText = readable.any { tear.top < it.endInclusive && tear.bottom > it.start }
                if (cutsText) assertTrue(abs(tear.dx) <= HullGlitch.READABLE, "seed $seed: ${tear.top} moves ${tear.dx}")
            }
        }
    }
}
