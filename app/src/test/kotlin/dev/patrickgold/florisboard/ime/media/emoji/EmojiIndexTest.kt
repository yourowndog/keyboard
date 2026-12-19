package dev.patrickgold.florisboard.ime.media.emoji

import dev.patrickgold.florisboard.ime.nlp.EmojiPredictionPolicy
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EmojiIndexTest {
    /** The shipped English CLDR annotations, base emoji only (lines without a leading tab). */
    private val index: EmojiIndex by lazy {
        val file = listOf(
            File("src/main/assets/ime/media/emoji/en.txt"),
            File("app/src/main/assets/ime/media/emoji/en.txt"),
        ).first { it.exists() }
        val emojis = file.readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("[") && !it.startsWith("\t") }
            .map { it.split(";") }
            .filter { it.size == 3 }
            .map { Emoji(it[0].trim(), it[1].trim(), it[2].split("|").map(String::trim)) }
        EmojiIndex(emojis)
    }

    private fun predict(word: String) = index.predict(word, limit = 1).firstOrNull()?.value

    @Test
    fun `a word that is the emoji predicts it`() {
        assertEquals("🍕", predict("pizza"))
        assertEquals("🔥", predict("fire"))
        assertEquals("🍕", predict("Pizza"))
        assertEquals("🐱", predict("cat"))
    }

    @Test
    fun `plurals fall back to the singular`() {
        assertEquals("🍕", predict("pizzas"))
        assertEquals(predict("cat"), predict("cats"))
    }

    @Test
    fun `half words, short words and function words predict nothing`() {
        assertNull(predict("piz"))
        assertNull(predict("on"))
        assertNull(predict("up"))
        assertNull(predict("the"))
        assertNull(predict("with"))
        assertNull(predict("pizza1"))
        assertNull(predict("qwzxv"))
    }

    @Test
    fun `search finds by name prefix and keyword`() {
        assertEquals("🍕", index.search("pizza").first().value)
        assertTrue(index.search("piz").any { it.value == "🍕" })
        assertTrue(index.search("laugh").any { it.value == "😂" })
        assertTrue(index.search("thumbs up").first().value == "👍")
        assertTrue(index.search("").isEmpty())
        assertTrue(index.search("zzzzqq").isEmpty())
    }

    @Test
    fun `exact name beats a keyword hit`() {
        assertEquals("🔥", index.search("fire").first().value)
    }

    @Test
    fun `prediction word is the composing word or the word just finished`() {
        assertEquals("pizza", EmojiPredictionPolicy.wordFor("pizza", "I want pizza"))
        assertEquals("pizza", EmojiPredictionPolicy.wordFor("", "I want pizza "))
        assertNull(EmojiPredictionPolicy.wordFor("", "I want pizza  "))
        assertNull(EmojiPredictionPolicy.wordFor("", "I want pizza"))
        assertNull(EmojiPredictionPolicy.wordFor("", ""))
        assertEquals("pizza!", EmojiPredictionPolicy.wordFor("", "pizza! "))
        assertEquals("🍕", index.predict("pizza!").first().value)
    }

    @Test
    fun `prediction takes the third slot after leading recall entries`() {
        assertEquals(listOf("a", "b", "E", "c"), EmojiPredictionPolicy.insert(listOf("a", "b", "c"), "E"))
        assertEquals(listOf("a", "E"), EmojiPredictionPolicy.insert(listOf("a"), "E"))
        assertEquals(listOf("r", "a", "b", "E"), EmojiPredictionPolicy.insert(listOf("r", "a", "b"), "E", leading = 1))
    }

    @Test
    fun `search query typing`() {
        EmojiSearchState.start()
        EmojiSearchState.append(" ")
        EmojiSearchState.append("P")
        EmojiSearchState.append("i")
        EmojiSearchState.append(" ")
        EmojiSearchState.append(" ")
        assertEquals("pi ", EmojiSearchState.query.value)
        EmojiSearchState.backspace()
        EmojiSearchState.backspace()
        assertEquals("p", EmojiSearchState.query.value)
        EmojiSearchState.stop()
        EmojiSearchState.append("x")
        assertNull(EmojiSearchState.query.value)
    }
}
