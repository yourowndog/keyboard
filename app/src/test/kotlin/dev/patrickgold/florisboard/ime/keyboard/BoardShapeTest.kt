package dev.patrickgold.florisboard.ime.keyboard

import dev.patrickgold.florisboard.ime.keyboard.geometry.KeyboardGeometryPolicy
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.keyboard.CursorJoystick
import dev.patrickgold.florisboard.lib.ext.ExtensionComponentName
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The daily board's shapes. Sam fixed three things in every shape: Space centred, the arrow
 * cluster centred, and Tab at the left end of the space-bar row. Those are checked on the assets.
 */
class BoardShapeTest {

    private companion object {
        const val EXT = "org.florisboard.layouts"
        val LAYOUT_ROOT = File("src/main/assets/ime/keyboard/org.florisboard.layouts/layouts")
        val JSON = Json { ignoreUnknownKeys = true }

        fun ecn(id: String) = ExtensionComponentName(EXT, id)

        /** The key codes of each row of a layout asset. */
        fun codes(dir: String, id: String): List<List<Int>> =
            JSON.parseToJsonElement(File(LAYOUT_ROOT, "$dir/$id.json").readText()).jsonArray.map { row ->
                row.jsonArray.map { key -> codeOf(key.jsonObject) }
            }

        fun codeOf(key: JsonObject): Int =
            (key["code"] ?: (key["default"] ?: key["terminal"])!!.jsonObject["code"])!!.jsonPrimitive.int

        /** Width units left and right of Space in a primary action row. */
        fun sidesOfSpace(row: List<Int>): Pair<Double, Double> {
            val space = row.indexOf(KeyCode.SPACE)
            fun units(keys: List<Int>) = keys.sumOf {
                KeyboardGeometryPolicy.canonicalWidthUnits(SemanticRowRole.PRIMARY_ACTION, it)
            }
            return units(row.subList(0, space)) to units(row.subList(space + 1, row.size))
        }

        val CLUSTER = listOf(
            KeyCode.MOVE_START_OF_LINE, KeyCode.ARROW_LEFT, KeyCode.ARROW_UP,
            KeyCode.ARROW_DOWN, KeyCode.ARROW_RIGHT, KeyCode.MOVE_END_OF_LINE,
        )
    }

    @Test
    fun `classic has its own two rows`() {
        assertEquals(ecn("qwerty_wide_mod_two"), BoardShapeLayouts.modifier(BoardShape.CLASSIC, ecn("qwerty_wide_mod")))
        assertFalse(BoardShapeLayouts.usesTerminalNumberRow(BoardShape.CLASSIC, ecn("qwerty_wide")))
    }

    @Test
    fun `shapes swap only the coding modifier`() {
        assertEquals(
            ecn("qwerty_wide_mod_joystick"),
            BoardShapeLayouts.modifier(BoardShape.FIVE_ROW_JOYSTICK, ecn("qwerty_wide_mod")),
        )
        assertEquals(
            ecn("qwerty_wide_mod_band"),
            BoardShapeLayouts.modifier(BoardShape.CENTER_BAND, ecn("qwerty_wide_mod")),
        )
        for (other in listOf("qwerty_text_mod", "qwerty_wide_swipe_mod", "armenian")) {
            assertEquals(ecn(other), BoardShapeLayouts.modifier(BoardShape.FIVE_ROW_JOYSTICK, ecn(other)))
        }
    }

    @Test
    fun `every shape has its rows on the symbol pages too`() {
        assertEquals(BoardShape.CLASSIC, BoardShape.Default)
        for (shape in BoardShape.entries) {
            val letters = BoardShapeLayouts.modifier(shape, ecn("qwerty_wide_mod"))
            assertTrue(BoardShapeLayouts.isHullModifier(letters), "$shape")
            // The pages may already name the one-row modifier: that is swapped as well.
            for (stored in listOf("western_wide_mod", "western_wide_mod_hull")) {
                val symbols = BoardShapeLayouts.symbolsModifier(shape, ecn(stored))
                assertTrue(BoardShapeLayouts.isHullModifier(symbols), "$shape")
                for (dir in listOf("symbolsMod", "symbols2Mod")) {
                    val page = codes(dir, symbols.componentId)
                    val below = codes("charactersMod", letters.componentId).drop(1)
                    val pageKeys = mapOf(KeyCode.VIEW_CHARACTERS to KeyCode.VIEW_SYMBOLS)
                    assertEquals(below, page.drop(1).map { row -> row.map { pageKeys[it] ?: it } }, "$shape $dir")
                    assertTrue(KeyCode.VIEW_CHARACTERS in page.flatten(), "$shape $dir has no way back")
                }
            }
            assertEquals(ecn("western_text_mod"), BoardShapeLayouts.symbolsModifier(shape, ecn("western_text_mod")))
        }
        assertEquals(ecn("western_wide_hull"), BoardShapeLayouts.symbols(ecn("western_wide")))
        assertEquals(ecn("western_text"), BoardShapeLayouts.symbols(ecn("western_text")))
    }

    @Test
    fun `only the five row shape on the coding letters takes the terminal number row`() {
        assertTrue(BoardShapeLayouts.usesTerminalNumberRow(BoardShape.FIVE_ROW_JOYSTICK, ecn("qwerty_wide")))
        assertTrue(BoardShapeLayouts.usesTerminalNumberRow(BoardShape.FIVE_ROW_JOYSTICK, ecn("qwerty_wide_full")))
        assertFalse(BoardShapeLayouts.usesTerminalNumberRow(BoardShape.FIVE_ROW_JOYSTICK, ecn("qwerty_text")))
        assertFalse(BoardShapeLayouts.usesTerminalNumberRow(BoardShape.CENTER_BAND, ecn("qwerty_wide")))
    }

    @Test
    fun `every shape keeps Tab first and Space centred on the space bar row`() {
        for (id in listOf("qwerty_wide_mod_two", "qwerty_wide_mod_hull", "qwerty_wide_mod_joystick", "qwerty_wide_mod_band")) {
            val row = codes("charactersMod", id).first()
            assertEquals(KeyCode.TAB, row.first(), id)
            assertEquals(KeyCode.ENTER, row.last(), id)
            val (left, right) = sidesOfSpace(row)
            assertEquals(left, right, "$id: $row")
        }
    }

    @Test
    fun `five row shape is one row with MOD and the joystick beside Space`() {
        val rows = codes("charactersMod", "qwerty_wide_mod_joystick")
        assertEquals(
            listOf(listOf(KeyCode.TAB, KeyCode.TMUX_PREFIX, 44, KeyCode.SPACE, 46, KeyCode.CURSOR_JOYSTICK, KeyCode.ENTER)),
            rows,
        )
        val number = codes("numericRow", "western_arabic_terminal").single()
        assertEquals(listOf(KeyCode.ESCAPE, KeyCode.VIEW_SYMBOLS), number.take(2))
        assertEquals((49..57).toList() + 48, number.subList(2, 12))
        assertEquals(KeyCode.CTRL, number.last())
    }

    @Test
    fun `band shape folds the utility rows into one with the cluster centred`() {
        val rows = codes("charactersMod", "qwerty_wide_mod_band")
        assertEquals(codes("charactersMod", "qwerty_wide_mod").first(), rows.first())
        assertEquals(2, rows.size)
        val band = rows[1]
        val start = band.indexOf(CLUSTER.first())
        assertEquals(CLUSTER, band.subList(start, start + CLUSTER.size))
        // Equal cells, so equal key counts either side centre the cluster.
        assertEquals(start, band.size - (start + CLUSTER.size), "$band")
        for (key in listOf(KeyCode.ESCAPE, KeyCode.TMUX_PREFIX, KeyCode.CTRL, KeyCode.VIEW_SYMBOLS)) {
            assertTrue(key in band, "band lacks $key")
        }
    }

    @Test
    fun `joystick lines carry the remainder`() {
        assertEquals(0 to 2, CursorJoystick.lines(2))
        assertEquals(1 to 1, CursorJoystick.lines(4))
        assertEquals(-1 to -1, CursorJoystick.lines(-4))
        assertEquals(0 to -2, CursorJoystick.lines(-2))
    }

    @Test
    fun `a joystick tap is Home on the left half and End on the right`() {
        assertEquals(KeyCode.MOVE_START_OF_LINE, CursorJoystick.tapCode(10f, 0f, 100f))
        assertEquals(KeyCode.MOVE_END_OF_LINE, CursorJoystick.tapCode(60f, 0f, 100f))
    }
}
