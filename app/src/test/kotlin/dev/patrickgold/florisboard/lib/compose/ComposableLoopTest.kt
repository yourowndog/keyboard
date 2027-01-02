package dev.patrickgold.florisboard.lib.compose

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * In a composable, a `for` loop that is a branch of an `if` or `when` needs braces of its own.
 *
 * With two such loops in one chain, the Compose compiler (Kotlin 2.2.0) gives both the same group. When the
 * chain moves from one loop to the other, the second reads what the first remembered, and the keyboard dies
 * with a ClassCastException. That is how going from selected text to the quick menu crashed the smart bar on
 * 2026-12-31 and 2027-01-01. Nothing warns about it, so this test does. `forEach` is not affected.
 */
class ComposableLoopTest {

    private companion object {
        val BARE_LOOP = Regex("""(\belse|->|\bif \(.*\)) for \(""")
        val FUNCTION = Regex("""^\s*((private|internal|public|override|inline|suspend) )*fun """)
    }

    /** The line numbers of loops without braces inside composable functions. */
    private fun bareLoops(source: String): List<Int> {
        val lines = source.lines()
        fun indent(line: String) = line.length - line.trimStart().length
        return lines.indices.filter { i ->
            if (!BARE_LOOP.containsMatchIn(lines[i].substringBefore("//"))) return@filter false
            var depth = indent(lines[i])
            // Every function around the loop, from the inside out: a composable's lambdas count as its own.
            (i downTo 0).any { j ->
                val isAround = FUNCTION.containsMatchIn(lines[j]) && (indent(lines[j]) < depth || j == i)
                if (isAround) depth = indent(lines[j])
                isAround && (
                    "@Composable" in lines[j].substringBefore("fun ") ||
                        lines.take(j).takeLastWhile { it.trimStart().startsWith("@") }.any { "@Composable" in it }
                    )
            }
        }.map { it + 1 }
    }

    @Test
    fun `no composable has a loop without braces as a branch`() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "app/src/main/kotlin").isDirectory }
        val sources = (File(root, "lib").listFiles().orEmpty().toList() + File(root, "app"))
            .map { File(it, "src/main/kotlin") }.filter { it.isDirectory }
            .flatMap { dir -> dir.walkTopDown().filter { it.extension == "kt" } }
        assertTrue(sources.size > 100, "found only ${sources.size} source files")
        val found = sources.flatMap { file -> bareLoops(file.readText()).map { "${file.relativeTo(root)}:$it" } }
        assertEquals(emptyList(), found, "put braces around these loops, or the keyboard can crash")
    }

    @Test
    fun `the loops that crashed the smart bar are found`() {
        val source = """
            @Composable
            internal fun RowScope.Bar(cells: List<String>?) {
                Row {
                    if (cells != null) for (cell in cells) {
                        Key(cell)
                    } else if (isIdle) other() else for (command in commands) {
                        Key(command)
                    }
                    when {
                        cells != null -> for (cell in cells) Key(cell)
                        else -> {
                            for (command in commands) Key(command)
                        }
                    }
                }
            }

            private fun Pen.draw() {
                if (isOn) for (half in halves) box(half)
            }
        """.trimIndent()
        assertEquals(listOf(4, 6, 10), bareLoops(source))
    }
}
