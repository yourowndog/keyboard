/*
 * Copyright (C) 2026 The OmniBoard Contributors
 *
 * Schema-v4 word-slot aggregation. The existing v3 event stream remains intact;
 * this state machine dual-writes richer records to the same append-only JSONL.
 */
package dev.patrickgold.florisboard.ime.nlp

import dev.patrickgold.florisboard.ime.keyboard.geometry.LayoutFingerprint
import java.util.Date
import java.util.Locale

object HarvestRoute {
    const val TYPED_THROUGH = "TYPED_THROUGH"
    const val BAR_PICK = "BAR_PICK"
    const val AUTO_APPLIED = "AUTO_APPLIED"
    const val GLIDE = "GLIDE"
    const val VOICE = "VOICE"
    const val PASTE = "PASTE"
    const val ABANDONED = "ABANDONED"
}

data class HarvestTouch(
    val character: String?,
    val key: String,
    val xn: Float?,
    val yn: Float?,
    val dx: Float?,
    val dy: Float?,
    val px: Int,
    val py: Int,
    val durationMs: Long,
    val source: String,
    /**
     * The key's visible rectangle in the alpha frame as [left, top, right, bottom], for keys whose
     * size varies (space, the bottom row). Letter keys leave it null: their grid is fixed per layout.
     */
    val keyBounds: List<Float>? = null,
    /**
     * Touch-path and state fields, stored as given: x0/y0 (down point, alpha frame), mv (travel
     * from down to up in key widths), maj (contact size px), pr (pressure), roll (other fingers
     * down), shift (shift state on down), mode (keyboard mode).
     */
    val extras: Map<String, Any?> = emptyMap(),
)

private data class V4Slot(
    val openedMs: Long,
    val openedAt: String,
    val session: String,
    val slotId: String,
    val context: AppContext,
    val layout: Map<String, Any?>,
    val voice: Map<String, Any?>? = null,
    val keys: MutableList<Map<String, Any?>> = mutableListOf(),
    val offers: MutableList<Map<String, Any?>> = mutableListOf(),
    /** Predictions on the bar before the word's first key: what was shown, taken or ignored. */
    val preds: List<Map<String, Any?>> = emptyList(),
    val edits: MutableList<Map<String, Any?>> = mutableListOf(),
    var shadow: Map<String, Any?> = emptyMap(),
    val logicalText: StringBuilder = StringBuilder(),
    var previous: List<String> = emptyList(),
    var outcome: MutableMap<String, Any?>? = null,
    var attempts: Int = 1,
    var totalBackspaces: Int = 0,
    var currentBackspaceBurst: Int = 0,
    var maxBackspaceBurst: Int = 0,
    var typedAfterBackspace: Boolean = false,
    var returnEdited: Boolean = false,
    var capitulation: Boolean = false,
    var eventCount: Int = 0,
    /** Dwell frozen when the word is left, so holding the slot back does not inflate it. */
    var closedDwellMs: Long? = null,
)

/**
 * Stateful aggregator kept independent of Android so its close/reopen semantics can be unit tested.
 * Every public operation is synchronized because suggestions arrive from a coroutine while touches
 * and editor outcomes normally arrive on the IME thread.
 */
internal class HarvestV4State(
    private val emit: (AppContext, String, String, List<Pair<String, Any?>>) -> Unit,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val timestamp: (Long) -> String = { HarvestJsonl.formatTimestamp(Date(it)) },
) {
    private var context: AppContext? = null
    private var layout: Map<String, Any?> = emptyMap()
    private var session = "unattached"
    private var inputSession = 0L
    private var slotOrdinal = 0L
    private var current: V4Slot? = null
    private var pendingClosed: V4Slot? = null

    /**
     * The last corrected word, held back from the append-only log for a few more words. Backspacing
     * through the next word undoes the correction, and a slot already written cannot be marked.
     */
    private var undoable: V4Slot? = null
    private var undoHold = 0
    private var voiceMetadata: Map<String, Any?>? = null
    private var voiceSegmentIndex = 0
    private val recentRejectedTargets = linkedMapOf<String, Long>()
    private val pendingPreds = mutableListOf<PendingPrediction>()

    private class PendingPrediction(val kind: String, val cands: List<String>, val shownMs: Long)

    @Synchronized
    fun attach(appContext: AppContext, restarting: Boolean, sessionId: String) {
        flushAll(partialActive = true)
        context = appContext
        session = sessionId
        if (!restarting || inputSession == 0L) {
            inputSession++
            recentRejectedTargets.clear()
        }
        pendingPreds.clear()
    }

    @Synchronized
    fun updateLayout(fingerprint: LayoutFingerprint) {
        layout = linkedMapOf(
            "fp" to fingerprint.fp,
            "alphaW" to fingerprint.alphaW,
            "alphaH" to fingerprint.alphaH,
            "aspect" to fingerprint.aspect,
            "alphaRows" to fingerprint.alphaRows,
            "modRowsTop" to fingerprint.modRowsTop,
            "modRowsBottom" to fingerprint.modRowsBottom,
            "baseKeyH" to fingerprint.baseKeyH,
            "dpi" to fingerprint.dpi,
            "orientation" to fingerprint.orientation,
            "oneHanded" to fingerprint.oneHanded,
            "numberRowPresent" to fingerprint.numberRowPresent,
        )
    }

    @Synchronized
    fun beginVoice(audioRef: String, transcriptKind: String, asrConfidence: Float? = null) {
        voiceMetadata = linkedMapOf(
            "audioRef" to audioRef,
            "transcriptKind" to transcriptKind,
            "asrConf" to asrConfidence,
        )
        voiceSegmentIndex = 0
    }

    @Synchronized
    fun endVoice() {
        voiceMetadata = null
        voiceSegmentIndex = 0
    }

    @Synchronized
    fun touch(touch: HarvestTouch) {
        val app = context ?: return
        if (app.isHarvestBlocked) return
        val wordProducing = !touch.character.isNullOrBlank() && touch.key != "SPACE"
        val editing = touch.key == "BKSP" || touch.key == "BKSP_WORD"
        if (current == null && !wordProducing && !editing) return
        if (current == null && editing && pendingClosed != null) reopenPending()
        val slot = if (current != null) current!! else openSlot()
        slot.keys += linkedMapOf<String, Any?>(
            "t" to elapsed(slot),
            "c" to touch.character,
            "k" to touch.key,
            "xn" to touch.xn,
            "yn" to touch.yn,
            "dx" to touch.dx,
            "dy" to touch.dy,
            "px" to touch.px,
            "py" to touch.py,
            "dur" to touch.durationMs,
            "src" to touch.source,
        ).apply {
            if (touch.keyBounds != null) put("kb", touch.keyBounds)
            for ((name, value) in touch.extras) if (name !in this) put(name, value)
        }
        slot.eventCount++
        enforceBound(slot)
    }

    @Synchronized
    fun typed(text: String) {
        if (text.isEmpty() || text.all { it.isWhitespace() }) return
        val app = context ?: return
        if (app.isHarvestBlocked) return
        val slot = current ?: openSlot()
        if (slot.totalBackspaces > 0 && !slot.typedAfterBackspace) {
            slot.attempts++
            slot.typedAfterBackspace = true
        }
        slot.currentBackspaceBurst = 0
        slot.logicalText.append(text)
        slot.eventCount += text.length
        enforceBound(slot)
    }

    @Synchronized
    fun edit(operation: String, count: Int = 1, left: String? = null) {
        val app = context ?: return
        if (app.isHarvestBlocked) return
        if (current == null && pendingClosed != null) reopenPending()
        val slot = current ?: openSlot()
        val safeCount = count.coerceAtLeast(1)
        slot.edits += linkedMapOf(
            "t" to elapsed(slot),
            "op" to operation,
            "n" to safeCount,
            "left" to left,
        )
        if (operation == "BKSP" || operation == "BKSP_WORD") {
            slot.totalBackspaces += safeCount
            slot.currentBackspaceBurst += safeCount
            slot.maxBackspaceBurst = maxOf(slot.maxBackspaceBurst, slot.currentBackspaceBurst)
            slot.typedAfterBackspace = false
            repeat(safeCount.coerceAtMost(slot.logicalText.length)) {
                slot.logicalText.deleteCharAt(slot.logicalText.lastIndex)
            }
        }
        slot.eventCount += safeCount
        enforceBound(slot)
    }

    @Synchronized
    fun offer(prefix: String, candidates: List<Pair<String, Double>>, shown: Int) {
        if (prefix.isEmpty() || candidates.isEmpty()) return
        val app = context ?: return
        if (app.isHarvestBlocked) return
        val slot = current ?: openSlot()
        slot.offers += linkedMapOf(
            "t" to elapsed(slot),
            "prefix" to prefix,
            "eng" to "symspell+scorer",
            "cands" to candidates,
            "shown" to shown,
        )
        slot.eventCount++
        enforceBound(slot)
    }

    /**
     * Records predictions shown while no word is being composed (next-word bar, phrase row).
     * They attach to the next slot that opens, so a prediction model sees what it offered and
     * whether Sam took it, typed the same word anyway, or wrote something else. Results that
     * arrive after a word has started are mid-word suggestions, already covered by [offer].
     */
    @Synchronized
    fun prediction(kind: String, candidates: List<String>) {
        val app = context ?: return
        if (app.isHarvestBlocked || current != null) return
        val cands = candidates.filter { it.isNotBlank() }.take(MAX_PRED_CANDIDATES)
        if (cands.isEmpty()) return
        val last = pendingPreds.lastOrNull { it.kind == kind }
        if (last != null && last.cands == cands) return
        pendingPreds += PendingPrediction(kind, cands, clockMs())
        while (pendingPreds.size > MAX_PRED_SETS) pendingPreds.removeAt(0)
    }

    @Synchronized
    fun shadow(
        heuristicTop: String?,
        heuristicRanked: List<Pair<String, Double>>?,
        neuralTop: String,
        neuralRanked: List<Pair<String, Float>>?,
        neuralMargin: Float,
        wouldFire: Boolean,
        agrees: Boolean,
        policyBlockers: List<String>? = null,
    ) {
        val app = context ?: return
        if (app.isHarvestBlocked) return
        val slot = current ?: openSlot()
        val gate = slot.shadow["gate"]
        slot.shadow = linkedMapOf(
            "heuristicTop" to heuristicTop,
            "heuristicRanked" to heuristicRanked,
            "neuralTop" to neuralTop,
            "neuralRanked" to neuralRanked,
            "neuralMargin" to neuralMargin,
            "wouldFire" to wouldFire,
            "agrees" to agrees,
            "policyBlockers" to policyBlockers,
        )
        if (gate != null) slot.shadow = LinkedHashMap(slot.shadow).apply { put("gate", gate) }
    }

    /**
     * The correction gate's watch-only verdict for [typed], kept under shadow.gate so the slot
     * carries it next to the outcome. Suggestion passes run concurrently and can finish after the
     * word moved on, so a verdict attaches only to the open, uncommitted slot whose text is still
     * exactly [typed]: a stale prefix or a finished word's verdict is dropped, never written onto
     * the next word.
     */
    @Synchronized
    fun gate(typed: String, record: Map<String, Any?>) {
        val app = context ?: return
        if (app.isHarvestBlocked) return
        val slot = current ?: return
        if (slot.outcome != null) return
        if (!slot.logicalText.toString().equals(typed, ignoreCase = true)) return
        slot.shadow = LinkedHashMap(slot.shadow).apply { put("gate", record) }
    }

    @Synchronized
    fun currentPackageName(): String? = context?.packageName

    @Synchronized
    fun commit(
        final: String,
        route: String,
        prevWord: String? = null,
        prevPrevWord: String? = null,
        autoFrom: String? = null,
        barIndex: Int? = null,
        commitChar: String? = null,
    ) {
        if (final.isEmpty()) return
        val app = context ?: return
        if (app.isHarvestBlocked) return
        // A v3 mirror may report the same word immediately after a richer semantic outcome.
        if (current == null && pendingClosed?.outcome?.get("final") == final) return
        val slot = current ?: openSlot()
        if (slot.keys.isEmpty() && (route == HarvestRoute.GLIDE || route == HarvestRoute.PASTE)) {
            slot.keys += linkedMapOf(
                "t" to 0L, "c" to final, "k" to route,
                "xn" to null, "yn" to null, "dx" to null, "dy" to null,
                "px" to null, "py" to null, "dur" to 0L, "src" to route,
            )
        }
        if (slot.logicalText.isEmpty() && autoFrom != null) slot.logicalText.append(autoFrom)
        if (slot.logicalText.isEmpty()) slot.logicalText.append(final)
        slot.previous = listOfNotNull(prevPrevWord, prevWord).takeLast(2)
        val reach = reachability(slot, final)
        val predHit = predictionHit(slot, final)
        val now = clockMs()
        pruneRejectedTargets(now)
        if (route == HarvestRoute.AUTO_APPLIED || route == HarvestRoute.BAR_PICK) {
            val rejectedAt = recentRejectedTargets.remove(final.lowercase(Locale.ROOT))
            slot.capitulation = rejectedAt != null && now - rejectedAt <= REJECTION_HORIZON_MS
        }
        slot.shadow = LinkedHashMap(slot.shadow).apply {
            put("reachable", reach.first)
            put("reachableAt", reach.second)
        }
        val undo = undoOf(slot)
        slot.outcome = linkedMapOf(
            "final" to final,
            "route" to route,
            "barIndex" to barIndex,
            "autoFrom" to autoFrom,
            "reverted" to (undo != null),
            "revertedTo" to undo?.get("revertedTo"),
            "revertedFrom" to undo?.get("revertedFrom"),
            "returnEdited" to slot.returnEdited,
            "committedAt" to timestamp(now),
            "commitChar" to commitChar,
            "reachable" to reach.first,
            "reachableAt" to reach.second,
            "predKind" to predHit?.first,
            "predRank" to predHit?.second,
        )
        pendingClosed?.let(::retire)
        pendingClosed = slot
        current = null
    }

    @Synchronized
    fun externalText(text: String, route: String, prevWords: List<String> = emptyList()) {
        val app = context ?: return
        if (app.isHarvestBlocked) return
        var previous = prevWords.takeLast(2).toMutableList()
        for (word in text.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
            val slot = openSlot()
            if (route == HarvestRoute.GLIDE || route == HarvestRoute.PASTE) {
                slot.keys += linkedMapOf(
                    "t" to 0L, "c" to word, "k" to route,
                    "xn" to null, "yn" to null, "dx" to null, "dy" to null,
                    "px" to null, "py" to null, "dur" to 0L, "src" to route,
                )
            }
            slot.logicalText.append(word)
            commit(
                final = word,
                route = route,
                prevWord = previous.lastOrNull(),
                prevPrevWord = previous.dropLast(1).lastOrNull(),
            )
            previous += word
            previous = previous.takeLast(2).toMutableList()
        }
    }

    @Synchronized
    fun revert(typed: String, rejected: String) {
        val late = undoable
        val slot = (pendingClosed ?: current)?.takeIf { it.outcomeIs("final", rejected) }
            ?: late?.takeIf { it.outcomeIs("final", rejected) && it.outcomeIs("autoFrom", typed) }
            ?: return
        val outcome = slot.outcome ?: return
        outcome["final"] = typed
        outcome["reverted"] = true
        outcome["revertedTo"] = typed
        outcome["revertedFrom"] = rejected
        val now = clockMs()
        outcome["committedAt"] = timestamp(now)
        val reach = reachability(slot, typed)
        outcome["reachable"] = reach.first
        outcome["reachableAt"] = reach.second
        slot.shadow = LinkedHashMap(slot.shadow).apply {
            put("reachable", reach.first)
            put("reachableAt", reach.second)
        }
        recentRejectedTargets[rejected.lowercase(Locale.ROOT)] = now
        if (slot === late) {
            undoable = null
            emitSlot(slot)
            return
        }
        slot.logicalText.setLength(0)
        slot.logicalText.append(typed)
        if (current === slot) {
            current = null
            pendingClosed = slot
        }
    }

    @Synchronized
    fun returnEdit(before: String, after: String) {
        val app = context ?: return
        if (app.isHarvestBlocked) return
        if (current == null && pendingClosed != null) reopenPending()
        val slot = current ?: openSlot()
        slot.returnEdited = true
        slot.edits += linkedMapOf(
            "t" to elapsed(slot), "op" to "RETURN_EDIT", "n" to 0,
            "left" to after, "before" to before,
        )
    }

    @Synchronized
    fun finish() {
        flushAll(partialActive = true)
        pendingPreds.clear()
        context = null
        endVoice()
    }

    @Synchronized
    fun flush() {
        flushAll(partialActive = true)
    }

    @Synchronized
    fun slotForLegacy(): String? = current?.slotId ?: pendingClosed?.slotId

    private fun openSlot(): V4Slot {
        pendingClosed?.let(::retire)
        pendingClosed = null
        val app = requireNotNull(context) { "harvest slot opened before editor attachment" }
        val now = clockMs()
        slotOrdinal++
        val voice = voiceMetadata?.toMutableMap()?.also { metadata ->
            metadata["segIndex"] = voiceSegmentIndex++
        }
        val preds = pendingPreds.map { pending ->
            linkedMapOf<String, Any?>(
                "kind" to pending.kind,
                "cands" to pending.cands,
                "lead" to (now - pending.shownMs).coerceAtLeast(0L),
            )
        }
        pendingPreds.clear()
        return V4Slot(
            openedMs = now,
            openedAt = timestamp(now),
            session = session,
            slotId = "$session:$slotOrdinal",
            context = app,
            layout = layout,
            voice = voice,
            preds = preds,
        ).also { current = it }
    }

    private fun reopenPending() {
        val slot = pendingClosed ?: return
        pendingClosed = null
        slot.returnEdited = true
        current = slot
    }

    private fun elapsed(slot: V4Slot): Long = (clockMs() - slot.openedMs).coerceAtLeast(0L)

    private fun enforceBound(slot: V4Slot) {
        if (elapsed(slot) >= 60_000L || slot.eventCount >= 512) {
            closePartial(slot)
        }
    }

    private fun closePartial(slot: V4Slot) {
        if (current !== slot) return
        val undo = undoOf(slot)
        slot.outcome = linkedMapOf(
            "final" to slot.logicalText.toString(),
            "route" to HarvestRoute.ABANDONED,
            "barIndex" to null,
            "autoFrom" to null,
            "reverted" to (undo != null),
            "revertedTo" to undo?.get("revertedTo"),
            "revertedFrom" to undo?.get("revertedFrom"),
            "returnEdited" to slot.returnEdited,
            "committedAt" to timestamp(clockMs()),
            "commitChar" to null,
            "reachable" to null,
            "reachableAt" to null,
        )
        emitSlot(slot, partial = true)
        current = null
    }

    /** Writes a finished word, unless it is a correction that can still be undone. */
    private fun retire(slot: V4Slot) {
        slot.closedDwellMs = elapsed(slot)
        val outcome = slot.outcome
        val route = outcome?.get("route")
        val autoFrom = outcome?.get("autoFrom") as? String
        val canUndo = (route == HarvestRoute.AUTO_APPLIED || route == HarvestRoute.BAR_PICK) &&
            autoFrom != null && autoFrom != outcome["final"] && outcome["reverted"] != true
        if (undoable != null && (canUndo || --undoHold <= 0)) releaseUndoable()
        if (canUndo) {
            undoable = slot
            undoHold = UNDO_HOLD_SLOTS
        } else {
            emitSlot(slot)
        }
    }

    private fun releaseUndoable() {
        undoable?.let(::emitSlot)
        undoable = null
    }

    /** The undo recorded on this slot, which must survive the word being edited and committed again. */
    private fun undoOf(slot: V4Slot): Map<String, Any?>? =
        slot.outcome?.takeIf { it["reverted"] == true }

    private fun V4Slot.outcomeIs(field: String, text: String): Boolean =
        (outcome?.get(field) as? String)?.equals(text, ignoreCase = true) == true

    private fun flushAll(partialActive: Boolean) {
        releaseUndoable()
        current?.let { slot ->
            if (partialActive) closePartial(slot) else emitSlot(slot)
        }
        current = null
        pendingClosed?.let(::emitSlot)
        pendingClosed = null
    }

    private fun reachability(slot: V4Slot, final: String): Pair<Boolean?, Int?> {
        if (slot.offers.isEmpty()) return null to null
        var best: Int? = null
        for (offer in slot.offers) {
            @Suppress("UNCHECKED_CAST")
            val candidates = offer["cands"] as? List<Pair<String, Double>> ?: continue
            candidates.forEachIndexed { index, candidate ->
                if (candidate.first.equals(final, ignoreCase = true)) {
                    best = minOf(best ?: Int.MAX_VALUE, index)
                }
            }
        }
        return (best != null) to best
    }

    /**
     * The best place the committed word held among the predictions shown before it, as
     * (kind, rank). A phrase counts when its first word is the committed word.
     */
    private fun predictionHit(slot: V4Slot, final: String): Pair<String, Int>? {
        val word = final.trim()
        if (word.isEmpty()) return null
        var best: Pair<String, Int>? = null
        for (pred in slot.preds) {
            val kind = pred["kind"] as? String ?: continue
            @Suppress("UNCHECKED_CAST")
            val cands = pred["cands"] as? List<String> ?: continue
            cands.forEachIndexed { index, cand ->
                val head = cand.trim().substringBefore(' ')
                if ((cand.trim().equals(word, ignoreCase = true) || head.equals(word, ignoreCase = true)) &&
                    (best == null || index < best!!.second)
                ) {
                    best = kind to index
                }
            }
        }
        return best
    }

    private fun pruneRejectedTargets(now: Long) {
        val iterator = recentRejectedTargets.iterator()
        while (iterator.hasNext()) {
            val (_, rejectedAt) = iterator.next()
            if (now - rejectedAt > REJECTION_HORIZON_MS) iterator.remove()
        }
    }

    private fun emitSlot(slot: V4Slot, partial: Boolean = false) {
        if (slot.context.isHarvestBlocked) return
        val reach = slot.outcome?.get("reachable") as? Boolean
        val signals = linkedMapOf<String, Any?>(
            "attempts" to slot.attempts,
            "totalBksp" to slot.totalBackspaces,
            "maxBkspBurst" to slot.maxBackspaceBurst,
            "struggle" to (slot.attempts > 1 || slot.totalBackspaces >= 3),
            "capitulation" to slot.capitulation,
            "unreachable" to reach?.not(),
            "dwellMs" to (slot.closedDwellMs ?: elapsed(slot)),
            "partial" to partial,
        )
        val ctx = linkedMapOf<String, Any?>(
            "app" to slot.context.packageName,
            "fieldId" to slot.context.fieldId,
            "inputType" to slot.context.inputType,
            "inputVariation" to slot.context.inputVariation,
            "flags" to slot.context.flags,
            "imeOptions" to slot.context.imeOptions,
            "hint" to slot.context.hint,
            "label" to slot.context.label,
            "actionLabel" to slot.context.actionLabel,
            "privateImeOptions" to slot.context.privateImeOptions,
            "extrasKeys" to slot.context.extrasKeys,
            "inputSession" to inputSession,
            "register" to null,
        )
        emit(
            slot.context,
            slot.openedAt,
            slot.session,
            listOf(
                "slot" to slot.slotId,
                "prev" to slot.previous,
                "ctx" to ctx,
                "layout" to slot.layout,
                "keys" to slot.keys,
                "offers" to slot.offers,
                "preds" to slot.preds,
                "edits" to slot.edits,
                "outcome" to (slot.outcome ?: emptyMap<String, Any?>()),
                "shadow" to slot.shadow,
                "signals" to signals,
                "voice" to slot.voice,
            ),
        )
    }

    private companion object {
        const val REJECTION_HORIZON_MS = 60_000L
        const val UNDO_HOLD_SLOTS = 4
        const val MAX_PRED_CANDIDATES = 8
        const val MAX_PRED_SETS = 4
    }
}

object HarvestV4 {
    private val state = HarvestV4State(
        emit = { app, openedAt, session, fields ->
            HarvestJsonl.wordSlot(app, openedAt, session, fields)
        },
    )

    fun attach(context: AppContext, restarting: Boolean) =
        state.attach(context, restarting, HarvestJsonl.sessionFor(context))

    fun updateLayout(fingerprint: LayoutFingerprint) = state.updateLayout(fingerprint)
    fun beginVoice(audioRef: String, transcriptKind: String, asrConfidence: Float? = null) =
        state.beginVoice(audioRef, transcriptKind, asrConfidence)
    fun endVoice() = state.endVoice()
    fun touch(touch: HarvestTouch) = state.touch(touch)
    fun typed(text: String) = state.typed(text)
    fun edit(operation: String, count: Int = 1, left: String? = null) = state.edit(operation, count, left)
    fun offer(prefix: String, candidates: List<Pair<String, Double>>, shown: Int) =
        state.offer(prefix, candidates, shown)
    fun prediction(kind: String, candidates: List<String>) = state.prediction(kind, candidates)

    fun shadow(
        heuristicTop: String?,
        heuristicRanked: List<Pair<String, Double>>?,
        neuralTop: String,
        neuralRanked: List<Pair<String, Float>>?,
        neuralMargin: Float,
        wouldFire: Boolean,
        agrees: Boolean,
        policyBlockers: List<String>? = null,
    ) = state.shadow(
        heuristicTop, heuristicRanked, neuralTop, neuralRanked,
        neuralMargin, wouldFire, agrees, policyBlockers,
    )

    fun gate(typed: String, record: Map<String, Any?>) = state.gate(typed, record)
    fun currentPackageName(): String? = state.currentPackageName()

    fun commit(
        final: String,
        route: String,
        prevWord: String? = null,
        prevPrevWord: String? = null,
        autoFrom: String? = null,
        barIndex: Int? = null,
        commitChar: String? = null,
    ) = state.commit(final, route, prevWord, prevPrevWord, autoFrom, barIndex, commitChar)

    fun externalText(text: String, route: String, prevWords: List<String> = emptyList()) =
        state.externalText(text, route, prevWords)

    fun revert(typed: String, rejected: String) = state.revert(typed, rejected)
    fun returnEdit(before: String, after: String) = state.returnEdit(before, after)
    fun finish() = state.finish()
    fun flush() = state.flush()
    fun slotForLegacy(): String? = state.slotForLegacy()
}
