package dev.patrickgold.florisboard.ime.nlp.gate

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parity with training/correction_gate/gate_features.py. The fixture is synthetic (toy
 * dictionary, made-up counts, a model fitted to random labels) and regenerated with
 * `python training/correction_gate/make_fixture.py app/src/test/resources/correction_gate`.
 * If this fails, the phone would be feeding the trees numbers they were never trained on.
 */
class CorrectionGateTest {
    private val dir = File("src/test/resources/correction_gate")

    private val dictionary: Map<String, Long> = File(dir, "dictionary.tsv").readLines().associate { line ->
        val p = line.split('\t')
        p[0] to p[1].toLong()
    }

    private val gate: CorrectionGate = CorrectionGate.load(
        File(dir, "gate.json").readText(),
        File(dir, "unigrams.tsv").readLines().asSequence(),
        File(dir, "bigrams.tsv").readLines().asSequence(),
        dictionary,
    )

    private val cases = Json.parseToJsonElement(File(dir, "cases.json").readText()).jsonArray.map { it.jsonObject }

    private fun withinTwo(typed: String): List<String> =
        dictionary.keys.filter { GateTables.osa(typed, it) <= 2 }

    private fun JsonObject.str(key: String): String? =
        this[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content

    private fun taps(case: JsonObject): List<GateTap> = case["taps"]!!.jsonArray.map { t ->
        val a = t.jsonArray
        GateTap(a[0].jsonPrimitive.content.single(), a[1].jsonPrimitive.doubleOrNull, a[2].jsonPrimitive.doubleOrNull)
    }

    @Test
    fun channelAndLanguageModelMatchPython() {
        for (case in cases) {
            val taps = taps(case)
            val prev = case.str("prev")
            for ((w, v) in case["channel"]!!.jsonObject) {
                val got = gate.tables.channel(taps, w.replace("'", ""))
                assertTrue(abs(got - v.jsonPrimitive.double) < 1e-9, "channel ${case.str("typed")}->$w $got vs $v")
            }
            for ((w, v) in case["lm"]!!.jsonObject) {
                val got = gate.tables.lmBigram(w, prev)
                assertTrue(abs(got - v.jsonPrimitive.double) < 1e-9, "lm $prev $w $got vs $v")
            }
        }
    }

    @Test
    fun decoderCandidatesAndFeaturesMatchPython() {
        for (case in cases) {
            val typed = case.str("typed")!!
            val taps = taps(case)
            val prev = case.str("prev")
            val engine = case.str("engine")!!
            val retrieved = LinkedHashSet(withinTwo(typed))
            for (w in gate.tables.personal) if (GateTables.osa(typed, w) <= 2) retrieved += w
            val dec = gate.tables.decoderTop(typed, taps, prev, retrieved)
            assertEquals(case["dec"]!!.jsonArray.map { it.jsonPrimitive.content }, dec, "decoder for $typed")
            val cands = gate.tables.candidateList(typed, dec, engine)
            assertEquals(case["cands"]!!.jsonArray.map { it.jsonPrimitive.content }, cands, "cands for $typed")
            val rows = gate.tables.features(typed, taps, prev, case.str("app"), cands, engine, dec)
            val want = case["rows"]!!.jsonArray
            for ((r, row) in rows.withIndex()) {
                val w = want[r].jsonArray
                assertEquals(w.size, row.size)
                for (i in row.indices) {
                    val expected = w[i].jsonPrimitive.double.toFloat()
                    assertTrue(abs(row[i] - expected) <= 1e-5f * maxOf(1f, abs(expected)),
                        "$typed cand ${cands[r]} feature $i: ${row[i]} vs $expected")
                }
            }
        }
    }

    @Test
    fun marginsAndPickMatchXgboost() {
        for (case in cases) {
            val typed = case.str("typed")!!
            val d = gate.decide(
                typedRaw = typed,
                taps = taps(case),
                prevRaw = case.str("prev"),
                app = case.str("app"),
                enginePickRaw = case.str("engine")!!,
                dictionaryWithinTwo = ::withinTwo,
            )!!
            val want = case["margins"]!!.jsonArray.map { it.jsonPrimitive.double }
            assertEquals(want.size, d.margins.size)
            for (i in want.indices) {
                assertTrue(abs(d.margins[i] - want[i]) < 1e-4, "$typed margin $i: ${d.margins[i]} vs ${want[i]}")
            }
            assertEquals(case.str("pick"), d.pick, "pick for $typed")
        }
    }

    @Test
    fun declinesWhenTheTraceDoesNotDescribeTheWord() {
        val d = gate.decide("teh", listOf(GateTap('t', 0.0, 0.0)), null, null, "the") { withinTwo(it) }
        assertNull(d)
        assertNull(gate.decide("a", listOf(GateTap('a', 0.0, 0.0)), null, null, "a") { withinTwo(it) })
    }

    @Test
    fun rejectsAContractItWasNotBuiltFor() {
        val json = File(dir, "gate.json").readText().replace("\"contract\":1", "\"contract\":99")
        val failure = runCatching { CorrectionGate.load(json, emptySequence(), emptySequence(), dictionary) }
        assertTrue(failure.isFailure)
    }
}
