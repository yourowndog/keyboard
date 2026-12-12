/*
 * Copyright (C) 2026 The OmniBoard Contributors
 *
 * Boosted-tree "should I correct, and to what?" gate. Trained on Titan from the keystroke
 * harvest (training/correction_gate/), shipped as a build-time asset, never updated on the
 * device. This file is the Kotlin half of the feature contract in
 * training/correction_gate/gate_features.py: every number here must match that file for
 * the same input, and CorrectionGateTest checks it against golden vectors written by it.
 */
package dev.patrickgold.florisboard.ime.nlp.gate

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** One letter tap: offsets in key units from the centre of the key that registered, or null. */
data class GateTap(val char: Char, val dx: Double?, val dy: Double?)

/** XGBoost trees flattened by build_gate.export_trees. Go `yes` when x < threshold (float32). */
class GateTrees(
    private val feature: Array<IntArray>,
    private val threshold: Array<FloatArray>,
    private val yes: Array<IntArray>,
    private val no: Array<IntArray>,
    private val missing: Array<IntArray>,
    private val leaf: Array<FloatArray>,
    val baseMargin: Double,
) {
    val size: Int get() = feature.size

    fun margin(x: FloatArray): Double {
        var sum = baseMargin
        for (t in feature.indices) {
            val f = feature[t]
            var n = 0
            while (f[n] >= 0) {
                val v = x[f[n]]
                n = when {
                    v.isNaN() -> missing[t][n]
                    v < threshold[t][n] -> yes[t][n]
                    else -> no[t][n]
                }
            }
            sum += leaf[t][n]
        }
        return sum
    }

    companion object {
        fun fromJson(trees: JsonArray, baseMargin: Double): GateTrees {
            val n = trees.size
            val feature = arrayOfNulls<IntArray>(n)
            val threshold = arrayOfNulls<FloatArray>(n)
            val yes = arrayOfNulls<IntArray>(n)
            val no = arrayOfNulls<IntArray>(n)
            val missing = arrayOfNulls<IntArray>(n)
            val leaf = arrayOfNulls<FloatArray>(n)
            for ((i, tree) in trees.withIndex()) {
                val nodes = tree.jsonArray
                feature[i] = IntArray(nodes.size) { nodes[it].jsonArray[0].jsonPrimitive.int }
                threshold[i] = FloatArray(nodes.size) { nodes[it].jsonArray[1].jsonPrimitive.double.toFloat() }
                yes[i] = IntArray(nodes.size) { nodes[it].jsonArray[2].jsonPrimitive.int }
                no[i] = IntArray(nodes.size) { nodes[it].jsonArray[3].jsonPrimitive.int }
                missing[i] = IntArray(nodes.size) { nodes[it].jsonArray[4].jsonPrimitive.int }
                leaf[i] = FloatArray(nodes.size) { nodes[it].jsonArray[5].jsonPrimitive.double.toFloat() }
            }
            @Suppress("UNCHECKED_CAST")
            return GateTrees(
                feature as Array<IntArray>, threshold as Array<FloatArray>, yes as Array<IntArray>,
                no as Array<IntArray>, missing as Array<IntArray>, leaf as Array<FloatArray>, baseMargin,
            )
        }
    }
}

/**
 * What the gate knows about the person's language, mirroring `gate_features.Tables`.
 * [dictionary] is the APK dictionary, lowercased (DictionaryRepository.lowercaseFrequencies).
 */
class GateTables(
    private val dictionary: Map<String, Long>,
    private val unigrams: Map<String, Int>,
    val personal: Set<String>,
    private val bigrams: Map<String, Map<String, Int>>,
    private val bias: Map<Char, Pair<Double, Double>>,
    val apps: List<String>,
    private val params: Map<String, Double>,
    private val two: Set<String>,
    val decoderTop: Int,
) {
    private val dtot: Double = dictionary.values.sumOf { it.toDouble() }.takeIf { it > 0 } ?: 1.0
    private val npers: Double = unigrams.values.sumOf { it.toDouble() }
    private val ntypes: Double = unigrams.size.toDouble()
    private val prevTotal: Map<String, Int> = bigrams.mapValues { (_, row) -> row.values.sum() }

    private val sx = p("sx"); private val sy = p("sy"); private val far = p("far")
    private val ins = p("ins"); private val insDbl = p("ins_dbl"); private val dele = p("dele")
    private val delDbl = p("del_dbl"); private val tr = p("tr"); private val apos = p("apos")
    private val alpha = p("alpha"); private val novel = p("novel"); private val beta = p("beta")

    private fun p(key: String): Double = requireNotNull(params[key]) { "gate param $key missing" }

    fun uni(w: String): Int = unigrams[w] ?: 0
    fun dict(w: String): Long = dictionary[w] ?: 0L
    fun inDictionary(w: String): Boolean = dictionary.containsKey(w)
    fun known(w: String): Boolean = inDictionary(w) || (w in personal && uni(w) > 0)

    fun lmBigram(w: String, prev: String?): Double {
        val u = uni(w)
        val pu = (u + 1.0) / (npers + ntypes)
        val pd = dict(w) / dtot
        val puni = if (u > 0 || inDictionary(w)) 0.5 * pu + 0.5 * pd else exp(novel)
        if (prev != null) {
            val pt = prevTotal[prev] ?: 0
            if (pt > 0) {
                val n = bigrams[prev]?.get(w) ?: 0
                return ln((n + beta * puni) / (pt + beta))
            }
        }
        return ln(puni)
    }

    fun tapLl(tap: GateTap, k: Char): Double {
        val c = tap.char
        val kp = KP[k]
        val cp = KP[c]
        if (kp == null || cp == null) return if (k == c) 0.0 else -far
        var dx = tap.dx
        var dy = tap.dy
        if (dx == null || dy == null) {
            val b = bias[c]
            dx = b?.first ?: 0.0
            dy = b?.second ?: 0.0
        }
        val x = cp.first + dx
        val y = cp.second + dy
        val kb = bias[k]
        val ex = x - (kp.first + (kb?.first ?: 0.0))
        val ey = y - (kp.second + (kb?.second ?: 0.0))
        return max(-(ex * ex / (2 * sx * sx) + ey * ey / (2 * sy * sy)), -far - 2.0)
    }

    fun channel(taps: List<GateTap>, word: String): Double {
        val n = taps.size
        val m = word.length
        val inf = 1e9
        val hit = DoubleArray(n) { tapLl(taps[it], taps[it].char) }
        val d = Array(n + 1) { DoubleArray(m + 1) { inf } }
        d[0][0] = 0.0
        for (i in 0..n) {
            for (j in 0..m) {
                val v = d[i][j]
                if (v >= inf) continue
                if (i < n && j < m) {
                    var c = if (taps[i].char != word[j]) hit[i] - tapLl(taps[i], word[j]) else 0.0
                    c = min(c, far)
                    if (d[i + 1][j + 1] > v + c) d[i + 1][j + 1] = v + c
                }
                if (i < n) {
                    val ci = if (i > 0 && taps[i].char == taps[i - 1].char) insDbl else ins
                    if (d[i + 1][j] > v + ci) d[i + 1][j] = v + ci
                }
                if (j < m) {
                    val cd = when {
                        word[j] == '\'' -> apos
                        j > 0 && word[j] == word[j - 1] -> delDbl
                        else -> dele
                    }
                    if (d[i][j + 1] > v + cd) d[i][j + 1] = v + cd
                }
                if (i + 1 < n && j + 1 < m && taps[i].char == word[j + 1] && taps[i + 1].char == word[j]) {
                    if (d[i + 2][j + 2] > v + tr) d[i + 2][j + 2] = v + tr
                }
            }
        }
        return d[n][m]
    }

    /** [retrieved]: lowercase words within two edits of [typed] (dictionary + personal). */
    fun decoderTop(typed: String, taps: List<GateTap>, prev: String?, retrieved: Collection<String>): List<String> {
        val scored = ArrayList<Pair<Double, String>>(retrieved.size)
        for (w in retrieved) {
            if (w == typed) continue
            if (w.length == 1 && w != "i") continue
            if (w.length == 2 && w !in two && uni(w) < 20) continue
            scored += (-channel(taps, w) + alpha * lmBigram(w, prev)) to w
        }
        scored.sortWith(compareBy<Pair<Double, String>>({ -it.first }, { it.second }))
        return scored.take(decoderTop).map { it.second }
    }

    fun candidateList(typed: String, dec: List<String>, cur: String): List<String> {
        val out = ArrayList<String>(dec.size + 2)
        out += typed
        dec.filterTo(out) { it != typed }
        if (cur !in out) out += cur
        return out
    }

    fun features(
        typed: String, taps: List<GateTap>, prev: String?, app: String?,
        cands: List<String>, cur: String, dec: List<String>,
    ): List<FloatArray> {
        val t = typed
        val bgT = lmBigram(t, prev)
        val chT = channel(taps, t)
        val knownT = known(t)
        val tInD = inDictionary(t)
        return cands.map { c ->
            val cc = c.replace("'", "")
            val bgC = lmBigram(c, prev)
            val chC = if (cc.isNotEmpty()) channel(taps, cc) else 9.0
            val decIdx = dec.indexOf(c)
            val row = DoubleArray(N_BASE + N_APPS)
            row[0] = if (c == t) 1.0 else 0.0
            row[1] = if (c == cur) 1.0 else 0.0
            row[2] = if (decIdx >= 0) decIdx + 1.0 else 0.0
            row[3] = osa(t, cc).toDouble()
            row[4] = t.length.toDouble()
            row[5] = cc.length.toDouble()
            row[6] = if ('\'' in c) 1.0 else 0.0
            row[7] = if (knownT) 1.0 else 0.0
            row[8] = if (known(cc)) 1.0 else 0.0
            row[9] = if (tInD) 1.0 else 0.0
            row[10] = lg(dict(cc).toDouble())
            row[11] = lg(dict(t).toDouble())
            row[12] = lg(uni(cc).toDouble())
            row[13] = lg(uni(t).toDouble())
            row[14] = chC
            row[15] = chC - chT
            row[16] = bgC - bgT
            row[17] = bgT
            row[18] = if (prev == null) 1.0 else 0.0
            for ((i, a) in apps.withIndex()) {
                if (i < N_APPS && a == app) row[N_BASE + i] = 1.0
            }
            FloatArray(row.size) { row[it].toFloat() }
        }
    }

    companion object {
        const val N_BASE = 19
        const val N_APPS = 12

        val KP: Map<Char, Pair<Double, Double>> = buildMap {
            val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
            val stagger = listOf(0.0, 0.5, 1.5)
            for ((r, row) in rows.withIndex()) {
                for ((i, ch) in row.withIndex()) put(ch, (i + stagger[r]) to r.toDouble())
            }
        }

        fun lg(x: Double): Double = ln(x + 1.0)

        /** Optimal-string-alignment distance, capped like gate_features.osa (returns cap + 1 beyond). */
        fun osa(a: String, b: String, cap: Int = 3): Int {
            val n = a.length
            val m = b.length
            if (kotlin.math.abs(n - m) > cap) return cap + 1
            val d = Array(n + 1) { IntArray(m + 1) }
            for (i in 0..n) d[i][0] = i
            for (j in 0..m) d[0][j] = j
            for (i in 1..n) {
                for (j in 1..m) {
                    val c = if (a[i - 1] == b[j - 1]) 0 else 1
                    var v = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + c)
                    if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                        v = min(v, d[i - 2][j - 2] + 1)
                    }
                    d[i][j] = v
                }
            }
            return d[n][m]
        }
    }
}

/** The gate's verdict on one word. [pick] is lowercase; equal to the typed word means "keep". */
data class GateDecision(
    val pick: String,
    val engine: String,
    val candidates: List<String>,
    val margins: List<Double>,
) {
    val corrects: Boolean get() = pick != candidates.first()
    val agreesWithEngine: Boolean get() = pick == engine
}

class CorrectionGate(
    val tables: GateTables,
    val trees: GateTrees,
    val literalBias: Double,
    val contract: Int,
    val built: String?,
) {
    /**
     * Decide for [typedRaw]. [enginePickRaw] is what the shipped engine would commit (the typed
     * word itself when it would not correct). [dictionaryWithinTwo] returns dictionary words within
     * two edits of the lowercase typed word.
     */
    fun decide(
        typedRaw: String,
        taps: List<GateTap>,
        prevRaw: String?,
        app: String?,
        enginePickRaw: String,
        dictionaryWithinTwo: (String) -> Collection<String>,
    ): GateDecision? {
        val typed = typedRaw.lowercase()
        if (typed.length < 2 || taps.size != typed.length) return null
        val prev = prevRaw?.lowercase()?.trim('.', ',', '!', '?', ';', ':', '"')?.takeIf { it.isNotEmpty() }
        val cur = enginePickRaw.lowercase()
        val retrieved = LinkedHashSet<String>()
        dictionaryWithinTwo(typed).mapTo(retrieved) { it.lowercase() }
        for (w in tables.personal) {
            if (kotlin.math.abs(w.length - typed.length) <= 2 && GateTables.osa(typed, w) <= 2) retrieved += w
        }
        val dec = tables.decoderTop(typed, taps, prev, retrieved)
        val cands = tables.candidateList(typed, dec, cur)
        val rows = tables.features(typed, taps, prev, app, cands, cur, dec)
        val margins = rows.map { trees.margin(it) }
        var best = 0
        var bestScore = margins[0] + literalBias
        for (i in 1 until margins.size) {
            if (margins[i] > bestScore) {
                best = i
                bestScore = margins[i]
            }
        }
        return GateDecision(pick = cands[best], engine = cur, candidates = cands, margins = margins)
    }

    companion object {
        const val CONTRACT_VERSION = 1

        /** Parse gate.json + unigrams.tsv + bigrams.tsv as written by build_gate.py. */
        fun load(
            gateJson: String,
            unigramLines: Sequence<String>,
            bigramLines: Sequence<String>,
            dictionary: Map<String, Long>,
        ): CorrectionGate {
            val root = Json.parseToJsonElement(gateJson).jsonObject
            val contract = root["contract"]!!.jsonPrimitive.int
            require(contract == CONTRACT_VERSION) { "gate contract $contract, runtime $CONTRACT_VERSION" }
            val features = root["features"]!!.jsonArray
            require(features.size == GateTables.N_BASE + GateTables.N_APPS) { "gate has ${features.size} features" }
            val unigrams = HashMap<String, Int>()
            val personal = HashSet<String>()
            for (line in unigramLines) {
                val p = line.split('\t')
                if (p.size < 3) continue
                val n = p[1].toIntOrNull() ?: continue
                unigrams[p[0]] = n
                if (p[2] == "1") personal += p[0]
            }
            val bigrams = HashMap<String, HashMap<String, Int>>()
            for (line in bigramLines) {
                val p = line.split('\t')
                if (p.size < 3) continue
                val n = p[2].toIntOrNull() ?: continue
                bigrams.getOrPut(p[0]) { HashMap() }[p[1]] = n
            }
            val bias = (root["bias"] as JsonObject).mapNotNull { (k, v) ->
                val a = v.jsonArray
                k.singleOrNull()?.let { it to (a[0].jsonPrimitive.double to a[1].jsonPrimitive.double) }
            }.toMap()
            val params = (root["params"] as JsonObject).mapValues { it.value.jsonPrimitive.double }
            val tables = GateTables(
                dictionary = dictionary,
                unigrams = unigrams,
                personal = personal,
                bigrams = bigrams,
                bias = bias,
                apps = root["apps"]!!.jsonArray.map { it.jsonPrimitive.content },
                params = params,
                two = root["two"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet(),
                decoderTop = root["decoder_top"]!!.jsonPrimitive.int,
            )
            val trees = GateTrees.fromJson(root["trees"]!!.jsonArray, root["base_margin"]!!.jsonPrimitive.double)
            return CorrectionGate(
                tables = tables,
                trees = trees,
                literalBias = root["literal_bias"]!!.jsonPrimitive.double,
                contract = contract,
                built = root["built"]?.jsonPrimitive?.content,
            )
        }
    }
}
