/*
 * Copyright (C) 2025 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.patrickgold.florisboard.ime.text.gestures

import java.util.concurrent.atomic.AtomicLong

/**
 * Pure (Android- and native-library-free) bookkeeping for [GlideTypingManager].
 *
 * The manager decodes gestures asynchronously, and the decoder used to be fed from one shared,
 * mutable point buffer. A slow preview could land after the gesture completed, a completed
 * gesture's cleanup could wipe the points of the *next* gesture, and a result could be committed
 * into a different field than the one the gesture was drawn in. This class fixes that by making
 * the manager own an immutable-snapshot protocol:
 *
 *  - points of the in-progress gesture live in [points] and are only ever read as a copy;
 *  - [complete] hands the decoder a private snapshot and starts a fresh buffer atomically, so the
 *    next gesture can begin while the previous one is still being decoded;
 *  - every snapshot is stamped with the gesture generation, layout epoch and editor-session
 *    generation it belongs to, and the manager re-checks those before touching the editor.
 *
 * @param P point type (the manager uses `GlideTypingGesture.Detector.Position`).
 */
class GlideGestureFence<P> {
    /** Immutable view of a gesture handed to the decoder. */
    class Snapshot<P>(
        val points: List<P>,
        /** Gesture generation this snapshot belongs to. */
        val generation: Long,
        /** Layout epoch the points were captured under (a layout change invalidates them). */
        val layoutEpoch: Long,
        /** Editor session generation current when the gesture started. */
        val editorGeneration: Long,
    )

    private val lock = Any()
    private val gestureGeneration = AtomicLong(0L)
    private val layoutEpoch = AtomicLong(0L)
    private val points = ArrayList<P>()
    private var gestureEditorGeneration: Long = 0L

    fun currentGeneration(): Long = gestureGeneration.get()

    fun currentLayoutEpoch(): Long = layoutEpoch.get()

    fun pointCount(): Int = synchronized(lock) { points.size }

    /**
     * Records [point] for the in-progress gesture. The first point of a gesture pins the editor
     * session generation the gesture belongs to. Returns the gesture generation it was added to.
     */
    fun addPoint(point: P, editorGeneration: Long): Long = synchronized(lock) {
        if (points.isEmpty()) gestureEditorGeneration = editorGeneration
        points.add(point)
        gestureGeneration.get()
    }

    /** A copy of the in-progress gesture for a live preview, or null if it is too short to decode. */
    fun previewSnapshot(minPoints: Int = 2): Snapshot<P>? = synchronized(lock) {
        if (points.size < minPoints) return null
        Snapshot(ArrayList(points), gestureGeneration.get(), layoutEpoch.get(), gestureEditorGeneration)
    }

    /**
     * Finishes the in-progress gesture: returns its snapshot, empties the buffer for the next
     * gesture and advances the generation so any outstanding preview of it becomes stale.
     *
     * @param finalPoints the detector's own full point list; used if the fence somehow holds fewer
     * points (it is the authoritative record of the finished gesture).
     * @param editorGeneration used only when the gesture has no recorded start generation.
     */
    fun complete(finalPoints: List<P> = emptyList(), editorGeneration: Long = 0L): Snapshot<P> = synchronized(lock) {
        val source = if (finalPoints.size > points.size) finalPoints else points
        val snapshot = Snapshot(
            points = ArrayList(source),
            generation = gestureGeneration.get(),
            layoutEpoch = layoutEpoch.get(),
            editorGeneration = if (points.isEmpty()) editorGeneration else gestureEditorGeneration,
        )
        points.clear()
        gestureGeneration.incrementAndGet()
        snapshot
    }

    /** Abandons the in-progress gesture. Already-completed gestures are not affected. */
    fun cancel(): Long = synchronized(lock) {
        points.clear()
        gestureGeneration.incrementAndGet()
    }

    /** The keyboard layout changed: every outstanding snapshot, preview or completed, is void. */
    fun onLayoutChanged(): Long = synchronized(lock) {
        points.clear()
        layoutEpoch.incrementAndGet()
        gestureGeneration.incrementAndGet()
    }

    /** A live preview may be shown only while its gesture is still the in-progress one. */
    fun isPreviewCurrent(snapshot: Snapshot<P>, currentEditorGeneration: Long): Boolean =
        snapshot.generation == gestureGeneration.get() &&
            snapshot.layoutEpoch == layoutEpoch.get() &&
            snapshot.editorGeneration == currentEditorGeneration

    /**
     * A completed gesture may be committed while the layout it was drawn on is unchanged and the
     * editor session it was drawn in is still the live one. A newer gesture starting does not void
     * it: gestures commit in the order they were completed.
     */
    fun isCompletionCurrent(snapshot: Snapshot<P>, currentEditorGeneration: Long): Boolean =
        snapshot.layoutEpoch == layoutEpoch.get() &&
            snapshot.editorGeneration == currentEditorGeneration
}
