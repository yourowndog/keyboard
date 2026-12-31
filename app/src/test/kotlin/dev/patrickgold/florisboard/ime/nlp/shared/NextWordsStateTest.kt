package dev.patrickgold.florisboard.ime.nlp.shared

import kotlin.test.Test
import kotlin.test.assertEquals

class NextWordsStateTest {
    private val state = NextWordsState().apply {
        merge(sequenceOf("want to\tgo see", "to\tthe go", "bad line", "empty\t"))
    }

    @Test
    fun twoWordsOfContextComeFirstThenOneThenThePackagedPairs() {
        assertEquals(listOf("go", "see", "the"), state.predict("Want", "to", 3, listOf("be")))
        assertEquals(listOf("the", "go", "be"), state.predict("back", "to", 3, listOf("be")))
    }

    @Test
    fun withoutTheAssetThePackagedPairsAreUnchanged() {
        assertEquals(listOf("know", "mean"), NextWordsState().predict("do", "you", 3, listOf("know", "mean")))
    }

    @Test
    fun noPreviousWordPredictsNothing() {
        assertEquals(emptyList(), state.predict(null, null, 3, emptyList()))
    }
}
