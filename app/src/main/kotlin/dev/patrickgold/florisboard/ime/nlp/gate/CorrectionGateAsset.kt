/*
 * Copyright (C) 2026 The OmniBoard Contributors
 */
package dev.patrickgold.florisboard.ime.nlp.gate

import android.content.Context
import dev.patrickgold.florisboard.ime.nlp.shared.DictionaryRepository

/**
 * Loads the correction gate from `ime/personal/gate/`. The asset is personal (it holds the
 * person's word and word-pair counts), so it lives in the gitignored private-assets/ tree and
 * a build without it simply has no gate. See docs/autocorrect/correction-gate.md.
 */
object CorrectionGateAsset {
    const val DIR = "ime/personal/gate"
    private const val TAG = "CorrectionGate"

    /** Requires DictionaryRepository to be loaded. Returns null when the asset is absent or invalid. */
    fun load(context: Context): CorrectionGate? {
        val assets = context.applicationContext.assets
        return try {
            val json = assets.open("$DIR/gate.json").bufferedReader().use { it.readText() }
            val gate = assets.open("$DIR/unigrams.tsv").bufferedReader().useLines { uni ->
                assets.open("$DIR/bigrams.tsv").bufferedReader().useLines { bi ->
                    CorrectionGate.load(json, uni, bi, DictionaryRepository.lowercaseFrequencies)
                }
            }
            android.util.Log.i(
                TAG,
                "loaded: ${gate.trees.size} trees, ${gate.tables.personal.size} personal words, built ${gate.built}",
            )
            gate
        } catch (e: java.io.FileNotFoundException) {
            android.util.Log.i(TAG, "no $DIR in this build")
            null
        } catch (e: Exception) {
            android.util.Log.e(TAG, "load failed", e)
            null
        }
    }
}
