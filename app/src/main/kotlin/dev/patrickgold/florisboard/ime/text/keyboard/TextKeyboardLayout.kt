
/*
 * Copyright (C) 2021-2025 The FlorisBoard Contributors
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

package dev.patrickgold.florisboard.ime.text.keyboard

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.animation.AccelerateInterpolator
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import dev.patrickgold.florisboard.FlorisImeService
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.editorInstance
import dev.patrickgold.florisboard.glideTypingManager
import dev.patrickgold.florisboard.ime.editor.OperationScope
import dev.patrickgold.florisboard.ime.editor.OperationUnit
import dev.patrickgold.florisboard.ime.input.InputEventDispatcher
import dev.patrickgold.florisboard.ime.ImeUiMode
import dev.patrickgold.florisboard.ime.keyboard.ComputingEvaluator
import dev.patrickgold.florisboard.ime.keyboard.FlorisImeSizing
import dev.patrickgold.florisboard.ime.keyboard.KeyCustomizationManager
import dev.patrickgold.florisboard.ime.keyboard.KeyboardMode
import dev.patrickgold.florisboard.ime.keyboard.KeyboardProfile
import dev.patrickgold.florisboard.ime.keyboard.SpaceBarMode
import dev.patrickgold.florisboard.ime.keyboard.geometry.FramePolicy
import dev.patrickgold.florisboard.ime.keyboard.geometry.GeometryOrientation
import dev.patrickgold.florisboard.ime.keyboard.geometry.LayoutFingerprint
import dev.patrickgold.florisboard.ime.keyboard.geometry.OneHandedGeometry
import dev.patrickgold.florisboard.ime.keyboard.geometry.SpatialCoordinateFrame
import dev.patrickgold.florisboard.ime.keyboard.geometry.TextKeyboardGeometryBridge
import dev.patrickgold.florisboard.ime.keyboard.geometry.rememberGeometryPreferences
import dev.patrickgold.florisboard.ime.onehanded.OneHandedMode
import dev.patrickgold.florisboard.ime.popup.ExceptionsForKeyCodes
import dev.patrickgold.florisboard.ime.popup.PopupUiController
import dev.patrickgold.florisboard.ime.popup.PopupGeometry
import dev.patrickgold.florisboard.ime.popup.rememberPopupUiController
import dev.patrickgold.florisboard.ime.nlp.HarvestManager
import dev.patrickgold.florisboard.ime.nlp.HarvestTouch
import dev.patrickgold.florisboard.ime.nlp.shared.ComposingTouchTrace
import dev.patrickgold.florisboard.ime.text.gestures.GlideTypingGesture
import dev.patrickgold.florisboard.ime.text.gestures.SwipeAction
import dev.patrickgold.florisboard.ime.text.gestures.SwipeGesture
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.key.KeyRole
import dev.patrickgold.florisboard.ime.input.InputShiftState
import dev.patrickgold.florisboard.ime.text.key.KeyType
import dev.patrickgold.florisboard.ime.text.key.KeyVariation
import dev.patrickgold.florisboard.ime.theme.FlorisImeUi
import dev.patrickgold.florisboard.ime.text.keyboard.hull.DeckBoard
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullBoard
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullGeometry
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullSizes
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullHold
import dev.patrickgold.florisboard.ime.text.keyboard.hull.isTerminal
import dev.patrickgold.florisboard.ime.theme.lcars.BoardLight
import dev.patrickgold.florisboard.ime.theme.lcars.BoardMotion
import dev.patrickgold.florisboard.ime.theme.lcars.boardLight
import dev.patrickgold.florisboard.ime.theme.lcars.rememberSweepPhase
import dev.patrickgold.florisboard.ime.text.gestures.GlideTrailShape
import dev.patrickgold.florisboard.hotspotController
import dev.patrickgold.florisboard.ime.phone.HotspotState
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.florisboard.lib.FlorisRect
import dev.patrickgold.florisboard.lib.Pointer
import dev.patrickgold.florisboard.lib.PointerMap
import dev.patrickgold.florisboard.lib.devtools.LogTopic
import dev.patrickgold.florisboard.lib.devtools.flogDebug
import dev.patrickgold.florisboard.lib.devtools.flogError
import dev.patrickgold.florisboard.lib.observeAsTransformingState
import dev.patrickgold.florisboard.lib.toIntOffset
import dev.patrickgold.jetpref.datastore.model.observeAsState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.onFailure
import kotlinx.coroutines.isActive
import org.florisboard.lib.android.isOrientationLandscape
import org.florisboard.lib.compose.DisposableLifecycleEffect
import org.florisboard.lib.snygg.SnyggSelector
import org.florisboard.lib.snygg.ui.SnyggBox
import org.florisboard.lib.snygg.ui.SnyggIcon
import org.florisboard.lib.snygg.ui.SnyggText
import org.florisboard.lib.snygg.ui.rememberSnyggThemeQuery
import dev.patrickgold.florisboard.ime.theme.keyskin.KeySkin
import dev.patrickgold.florisboard.ime.theme.keyskin.KeySkinSlot
import dev.patrickgold.florisboard.ime.theme.keyskin.drawKeySkinTexture
import dev.patrickgold.florisboard.ime.theme.keyskin.rememberActiveKeySkin
import kotlin.math.abs
import kotlin.math.sqrt

internal fun isTextKeyToggleActive(
    code: Int,
    isCtrlPressed: Boolean,
    isCtrlLocked: Boolean,
    isTmuxPrefixActive: Boolean,
    isNumberRowEnabled: Boolean,
    isDevRowEnabled: Boolean,
    isHotspotLit: Boolean,
): Boolean {
    return when (code) {
        KeyCode.CTRL -> isCtrlPressed || isCtrlLocked
        KeyCode.TMUX_PREFIX -> isTmuxPrefixActive
        KeyCode.TOGGLE_NUMBER_ROW -> isNumberRowEnabled
        KeyCode.TOGGLE_DEV_ROW -> isDevRowEnabled
        KeyCode.TOGGLE_HOTSPOT -> isHotspotLit
        else -> false
    }
}

/** Whether the key with [code] is the hotspot key and the hotspot is on. Other keys never observe it. */
@Composable
internal fun rememberHotspotLit(code: Int): Boolean {
    if (code != KeyCode.TOGGLE_HOTSPOT) return false
    val hotspotController by LocalContext.current.hotspotController()
    val hotspotState by hotspotController.state.collectAsState()
    return hotspotState == HotspotState.ON
}

@SuppressLint("UnusedBoxWithConstraintsScope")
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TextKeyboardLayout(
    modifier: Modifier = Modifier,
    evaluator: ComputingEvaluator,
    isPreview: Boolean = false,
): Unit = with(LocalDensity.current) {
    val prefs by FlorisPreferenceStore
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val glideTypingManager by context.glideTypingManager()
    val oneHandedMode by prefs.keyboard.oneHandedMode.observeAsState()
    val oneHandedModeEnabled by prefs.keyboard.oneHandedModeEnabled.observeAsState()
    val oneHandedModeScaleFactor by prefs.keyboard.oneHandedModeScaleFactor.observeAsState()

    val keyboard = evaluator.keyboard as TextKeyboard
    val glideEnabledInternal by prefs.glide.enabled.observeAsState()
    // Raw input editors are deliberately included. A terminal -- Termux above all -- reports
    // inputType=NULL, which isRichInputEditor reads as "not a real text field", and gliding was
    // switched off there entirely. Terminals do accept committed text; the check only ever bought
    // us a dead zone where swiping did nothing. Password fields stay excluded.
    val glideEnabled = glideEnabledInternal &&
        evaluator.state.keyVariation != KeyVariation.PASSWORD
    val glideShowTrail by prefs.glide.showTrail.observeAsState()
    val glideTrailColorPref by prefs.glide.trailColor.observeAsState()
    val glideTrailWidth by prefs.glide.trailWidth.observeAsState()
    val glideTrailShape by prefs.glide.trailShape.observeAsState()
    val glideTrailStyle = rememberSnyggThemeQuery(FlorisImeUi.GlideTrail.elementName)
    val glideTrailColor = glideTrailStyle.foreground(default = Color.Green)

    val controller = remember { TextKeyboardLayoutController(context) }.also {
        it.keyboard = keyboard
    }
    val touchEventChannel = remember { Channel<MotionEvent>(64) }

    fun resetAllKeys() {
        try {
            val event = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            controller.onTouchEventInternal(event)
            controller.popupUiController.hide()
            event.recycle()
        } catch (_: Throwable) {
            // Ignore
        }
    }

    DisposableEffect(Unit) {
        controller.glideTypingDetector.registerListener(controller)
        controller.glideTypingDetector.registerListener(glideTypingManager)
        onDispose {
            controller.glideTypingDetector.unregisterListener(controller)
            controller.glideTypingDetector.unregisterListener(glideTypingManager)
            resetAllKeys()
        }
    }

    DisposableLifecycleEffect(
        onResume = { /* Do nothing */ },
        onPause = { resetAllKeys() },
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(FlorisImeSizing.keyboardUiHeight())
            .onGloballyPositioned { coords ->
                controller.size = coords.size.toSize()
            }
            .pointerInteropFilter { event ->
                if (isPreview) return@pointerInteropFilter false
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN,
                    MotionEvent.ACTION_POINTER_DOWN,
                    MotionEvent.ACTION_MOVE,
                    MotionEvent.ACTION_POINTER_UP,
                    MotionEvent.ACTION_UP,
                    MotionEvent.ACTION_CANCEL,
                        -> {
                        val clonedEvent = MotionEvent.obtain(event)
                        touchEventChannel
                            .trySend(clonedEvent)
                            .onFailure {
                                // Make sure to prevent MotionEvent memory leakage
                                // in case the input channel is full
                                clonedEvent.recycle()
                            }
                        return@pointerInteropFilter true
                    }
                }
                return@pointerInteropFilter false
            }
            .drawWithContent {
                drawContent()
                if (glideEnabled && glideShowTrail) {
                    val targetDist = 3.0f
                    val radius = glideTrailWidth.toFloat()

                    val radiusReductionFactor = 0.99f
                    if (controller.fadingGlideRadius > 0) {
                        controller.drawGlideTrail(
                            this,
                            controller.fadingGlide,
                            targetDist,
                            controller.fadingGlideRadius,
                            radiusReductionFactor,
                            glideTrailColorPref,
                            glideTrailShape,
                        )
                    }
                    if (controller.isGliding && controller.glideDataForDrawing.isNotEmpty()) {
                        controller.drawGlideTrail(
                            this, controller.glideDataForDrawing, targetDist, radius,
                            radiusReductionFactor, glideTrailColorPref,
                            glideTrailShape,
                        )
                    }
                }
            },
    ) {
        val keyboardWidth = constraints.maxWidth.toFloat()
        val keyboardHeight = constraints.maxHeight.toFloat()
        val activeProfileId by prefs.keyboard.activeProfileId.observeAsState()
        val keyCustomizationsJson by prefs.keyboard
            .profile(KeyboardProfile.fromId(activeProfileId))
            .keyCustomizations.observeAsState()
        val rowBaseHeight = FlorisImeSizing.keyboardRowBaseHeight
        val geometryPrefs = rememberGeometryPreferences(
            rowBaseHeight = rowBaseHeight.toPx().toDouble(),
            convertLength = { it.dp.toPx().toDouble() },
        )
        val geometryOrientation = if (configuration.isOrientationLandscape()) {
            GeometryOrientation.LANDSCAPE
        } else {
            GeometryOrientation.PORTRAIT
        }
        val oneHandedGeometry = if (oneHandedModeEnabled && geometryOrientation == GeometryOrientation.PORTRAIT) {
            val scaleFactor = oneHandedModeScaleFactor / 100f
            OneHandedGeometry(
                side = oneHandedMode.name,
                scaleFactor = scaleFactor,
                offsetPx = if (oneHandedMode == OneHandedMode.END && scaleFactor > 0f) {
                    keyboardWidth * (1f - scaleFactor) / scaleFactor
                } else {
                    0f
                },
            )
        } else {
            null
        }

        // The hull's dock has other keys in a terminal.
        val isTerminal = evaluator.editorInfo.isTerminal

        // The whole geometry of this keyboard, solved once and written onto its keys.
        //
        // Every input the placement depends on is a key of this `remember`, and nothing else is: a
        // preference change produces a different `geometryPrefs` value and recomputes exactly once,
        // and a change geometry does not depend on recomputes nothing. There is no post-layout
        // structural mutation after this block — what the solver decided is what the keys carry.
        val (desiredKey, plan) = remember(
            keyboard, keyboardWidth, keyboardHeight, geometryPrefs, geometryOrientation,
            activeProfileId, keyCustomizationsJson, density, isTerminal,
        ) {
            val reference = TextKey(data = TextKeyData.UNSPECIFIED)
            val customizationDoc = KeyCustomizationManager.parseDocument(keyCustomizationsJson)
            val geometryOverrides = TextKeyboardGeometryBridge.buildOverrides(
                keyboard = keyboard,
                customizationDoc = customizationDoc,
                profileId = activeProfileId,
            )
            val result = TextKeyboardGeometryBridge.solve(
                keyboard = keyboard,
                prefs = geometryPrefs,
                availableWidth = keyboardWidth.toDouble(),
                // The frame height was already decided by FlorisImeSizing. For a mode in the
                // OWN_ROWS frame group it was measured from this very keyboard, so the solve below
                // reproduces it. For the TEXT_ENTRY group it was measured from the group's
                // reference surface — the Characters keyboard — and this keyboard is a different
                // shape that has to fit inside it. That is the point of the group: Symbols keeps
                // the window Characters established rather than resizing it under a moving thumb.
                // Either way the height is an input here, never re-derived.
                framePolicy = FramePolicy.FitToHeight(keyboardHeight.toDouble()),
                orientation = geometryOrientation,
                overrides = geometryOverrides,
            )
            for (diagnostic in result.diagnostics) {
                flogError(LogTopic.TEXT_KEYBOARD_VIEW) { "geometry: $diagnostic" }
            }
            val geometry = when (result) {
                is TextKeyboardGeometryBridge.Result.Solved -> result.geometry
                is TextKeyboardGeometryBridge.Result.Fallback -> result.geometry
                // Unsatisfiable even at the canonical baseline: nothing is written, so the keys keep
                // whatever coherent bounds they last had rather than being left half-placed.
                is TextKeyboardGeometryBridge.Result.Unavailable -> null
            }
            // The hull places its own keys inside the height the frame chose, by the same settings.
            val hull = HullGeometry.planOf(
                keyboard, isTerminal, HullSizes.of(geometryPrefs, keyboardWidth.toDouble(), HullGeometry.barPerRow(keyboard)),
                widthOf = { row, index -> TextKeyboardGeometryBridge.widthMultiplier(keyboard, geometryOverrides, row, index) },
            )
            if (geometry != null) {
                TextKeyboardGeometryBridge.applyTo(
                    keyboard = keyboard,
                    geometry = geometry,
                    extendTouchBoundariesDownwards = true,
                    customizationDoc = customizationDoc,
                    profileId = activeProfileId,
                    density = density,
                )
                TextKeyboardGeometryBridge.referenceCell(geometry, reference.visibleBounds)
                reference.touchBounds.applyFrom(reference.visibleBounds)
            }
            if (hull != null) {
                HullGeometry.applyTo(keyboard, hull, keyboardWidth, keyboardHeight)
                TextKeyboardGeometryBridge.applyCustomizations(keyboard, customizationDoc, activeProfileId, density = density)
            }
            reference to hull
        }

        // Bounds are mutable and are stamped inside the geometry block above. Configure glide in
        // a post-commit side effect so it cannot observe the previous composition's rectangles (or
        // the all-zero construction defaults on first composition). This also runs after each
        // committed geometry-preference change; classifiers reject an unchanged spatial frame by
        // its geometry signature.
        SideEffect {
            if (glideEnabled && !isPreview && keyboard.mode == KeyboardMode.CHARACTERS) {
                glideTypingManager.setLayout(keyboard.keys().asSequence().toList())
            }
            if (!isPreview && keyboard.mode == KeyboardMode.CHARACTERS) {
                SpatialCoordinateFrame.from(keyboard.keys().asSequence().asIterable())?.let { frame ->
                    controller.spatialFrame = frame
                    HarvestManager.updateLayout(
                        LayoutFingerprint.create(
                            keyboard = keyboard,
                            preferences = geometryPrefs,
                            frame = frame,
                            densityDpi = configuration.densityDpi,
                            orientation = geometryOrientation,
                            oneHanded = oneHandedGeometry,
                        ),
                    )
                }
            }
        }

        // Popups may rise over the smartbar, which is inside the IME window; above that they clip.
        val popupHeadroomPx = FlorisImeSizing.smartbarUiHeight().toPx()
        val popupGapPx = POPUP_GAP.toPx()
        val popupUiController = rememberPopupUiController(
            key1 = keyboard,
            key2 = desiredKey,
            boundsProvider = { key ->
                PopupGeometry.previewPill(
                    key = key.visibleBounds,
                    desiredKey = desiredKey.visibleBounds,
                    layoutWidth = controller.size.width,
                    headroom = controller.popupUiController.headroomPx,
                    gap = popupGapPx,
                )
            },
            isSuitableForBasicPopup = { key ->
                if (key is TextKey) {
                    val keyCode = key.computedData.code
                    val keyType = key.computedData.type
                    val numeric = keyboard.mode == KeyboardMode.NUMERIC ||
                        keyboard.mode == KeyboardMode.PHONE || keyboard.mode == KeyboardMode.PHONE2 ||
                        keyboard.mode == KeyboardMode.NUMERIC_ADVANCED && keyType == KeyType.NUMERIC
                    keyCode > KeyCode.SPACE && keyCode != KeyCode.CJK_SPACE && !numeric
                } else {
                    true
                }
            },
            isSuitableForExtendedPopup = { key ->
                if (key is TextKey) {
                    val keyCode = key.computedData.code
                    keyCode > KeyCode.SPACE && keyCode != KeyCode.CJK_SPACE || ExceptionsForKeyCodes.contains(keyCode)
                } else {
                    true
                }
            },
        )
        popupUiController.evaluator = evaluator
        popupUiController.headroomPx = popupHeadroomPx
        popupUiController.keyHintConfiguration = prefs.keyboard.keyHintConfiguration()
        controller.popupUiController = popupUiController
        val debugShowTouchBoundaries by prefs.devtools.showKeyTouchBoundaries.observeAsState()
        // Previews (theme editor thumbnails) keep the theme's own keys.
        val keySkin = if (isPreview) null else rememberActiveKeySkin()
        val rowEdges = remember(keyboard) { rowEdges(keyboard) }
        // Board light (BoardLight): the opening glint and the idle pulse. One clock for every key.
        if (!isPreview) {
            BoardLight.boardWidthPx = keyboardWidth
            BoardLight.boardHeightPx = keyboardHeight
            BoardLight.density = density
            LaunchedEffect(Unit) { BoardLight.drive() }
        }
        val isHull = plan != null
        if (plan != null) {
            // One drawing instead of a composable per key; the theme doesn't apply to it, a key skin does.
            val longPressDelay by prefs.keyboard.longPressDelay.observeAsState()
            val takenHold = { key: TextKey ->
                key.takeIf { popupUiController.isShowingExtendedPopup }?.let(popupUiController::getActiveKeyData)?.code
            }
            if (plan.isDeck) DeckBoard(keyboard, plan, evaluator, isPreview, takenHold, longPressDelay, keySkin)
            else HullBoard(keyboard, plan, evaluator, isPreview, takenHold, longPressDelay, keySkin)
            if (debugShowTouchBoundaries) {
                for (textKey in keyboard.keys()) TouchBoundary(textKey)
            }
        } else {
            for (textKey in keyboard.keys()) {
                TextKeyButton(
                    textKey, evaluator, desiredKey,
                    debugShowTouchBoundaries,
                    keySkin,
                    rowEdge = rowEdges[textKey] ?: ROW_EDGE_NONE,
                    isLightable = !isPreview,
                )
            }
        }

        // The hull draws its letters' popups itself; only Enter's strip is the ordinary one.
        if (!isHull || keyboard.keys().asSequence().any { it.isPressed && it.computedData.code == KeyCode.ENTER }) {
            popupUiController.RenderPopups()
        }
    }

    LaunchedEffect(Unit) {
        for (event in touchEventChannel) {
            if (!isActive) break
            controller.onTouchEventInternal(event)
            event.recycle()
        }
    }
}

@Composable
private fun TextKeyButton(
    key: TextKey,
    evaluator: ComputingEvaluator,
    desiredKey: TextKey,
    debugShowTouchBoundaries: Boolean,
    keySkin: KeySkin?,
    rowEdge: String,
    isLightable: Boolean,
) = with(LocalDensity.current) {
    val prefs by FlorisPreferenceStore
    val activeProfileId by prefs.keyboard.activeProfileId.observeAsState()
    val profile = prefs.keyboard.profile(KeyboardProfile.fromId(activeProfileId))
    val numberRowEnabled by profile.numberRow.observeAsState()
    val devRowEnabled by profile.devRow.observeAsState()
    val attributes = mapOf(
        FlorisImeUi.Attr.Code to key.computedData.code,
        FlorisImeUi.Attr.Mode to evaluator.keyboard.mode.toString(),
        FlorisImeUi.Attr.ShiftState to evaluator.state.inputShiftState.toString(),
        FlorisImeUi.Attr.CtrlState to when {
            evaluator.state.isCtrlLocked -> "locked"
            evaluator.state.isCtrlPressed -> "active"
            // An Alt latch from the dial lights Shift the way Ctrl does; the plates stay as they are.
            evaluator.state.isAltPressed && key.computedData.code == KeyCode.SHIFT -> "active"
            else -> "none"
        },
        FlorisImeUi.Attr.TmuxState to if (evaluator.state.isTmuxPrefixActive) "active" else "none",
        FlorisImeUi.Attr.NumberRowState to if (numberRowEnabled) "active" else "none",
        FlorisImeUi.Attr.DevRowState to if (devRowEnabled) "active" else "none",
        FlorisImeUi.Attr.Role to KeyRole.forKey(key.computedData).id,
        FlorisImeUi.Attr.Edge to rowEdge,
    )

    val isToggleActive = isTextKeyToggleActive(
        code = key.computedData.code,
        isCtrlPressed = evaluator.state.isCtrlPressed,
        isCtrlLocked = evaluator.state.isCtrlLocked,
        isTmuxPrefixActive = evaluator.state.isTmuxPrefixActive,
        isNumberRowEnabled = numberRowEnabled,
        isDevRowEnabled = devRowEnabled,
        isHotspotLit = rememberHotspotLit(key.computedData.code),
    )

    val selector = when {
        !key.isEnabled -> SnyggSelector.DISABLED
        key.isPressed || isToggleActive -> SnyggSelector.PRESSED
        else -> SnyggSelector.NONE
    }
    val size = remember(key, desiredKey) {
        key.visibleBounds.size.toDpSize()
    }
    // Board motion (BoardMotion): the opening sweep lights every key in turn, and the Text/Code
    // switch changes the plates over left to right. Both are flat colour steps on the theme's own
    // pressed colours.
    val keyXDp = key.visibleBounds.left / density
    val keyYDp = key.visibleBounds.top / density
    val openPhase = rememberSweepPhase(BoardMotion.Sweep.OPEN, keyXDp, keyYDp)
    val sweepAlpha = if (openPhase == BoardMotion.Phase.DARK) 0f else 1f
    val isOpenLit = openPhase == BoardMotion.Phase.LIT
    val lightModifier = if (isLightable) {
        Modifier.boardLight { key.visibleBounds.topLeft }
    } else {
        Modifier
    }
    // A key skin replaces the key surface with a texture for the key's slot. Character labels are
    // still drawn by us; special-key textures carry their own art (docs/theming/key-skins.md).
    val skinTexture = keySkin?.let { skin ->
        skin.resolve(
            KeySkinSlot.candidatesFor(
                code = key.computedData.code,
                role = KeyRole.forKey(key.computedData),
                isShiftOn = evaluator.state.inputShiftState != InputShiftState.UNSHIFTED,
                isPressed = selector == SnyggSelector.PRESSED,
                coversSpecialKeys = skin.id.coversSpecialKeys,
            ),
        )
    }
    val suppressGlyph = skinTexture?.first?.carriesOwnGlyph == true
    val skinLabelColor = skinTexture?.second?.labelColor ?: Color.Unspecified
    val skinBackground: (DrawScope.() -> Unit)? = skinTexture?.let { (slot, texture) ->
        // Only the ordinary key has its own pressed texture; every other slot darkens instead.
        val darken = selector == SnyggSelector.PRESSED && slot != KeySkinSlot.KEY_PRESSED
        val draw: DrawScope.() -> Unit = { drawKeySkinTexture(texture, darken, trimBorder = !slot.carriesOwnGlyph) }
        draw
    }
    // Stacked hint plates (LCARS Jefferies). Render-only: the key's touch bounds are untouched, so a
    // tap anywhere on plate or cap still types the letter and a long press still types the hint.
    val plateStyle = rememberSnyggThemeQuery(FlorisImeUi.KeyPlate.elementName, attributes, selector)
    // A skinned key is one surface, so the LCARS plate split gives way to the corner hint.
    val isPlated = skinBackground == null && plateStyle.background().isSpecified && isPlateCandidate(key, evaluator)
    if (isPlated) {
        val profilePhase = rememberSweepPhase(BoardMotion.Sweep.PROFILE, keyXDp, keyYDp)
        Column(
            modifier = Modifier
                .requiredSize(size)
                .absoluteOffset { key.visibleBounds.topLeft.toIntOffset() }
                .alpha(sweepAlpha)
                .then(lightModifier),
        ) {
            val isCtrlRevealed = evaluator.state.isCtrlPressed
            val plateLabel = if (isCtrlRevealed) CtrlReveal.plateLabel(key.computedData.code) else key.hintedLabel
            // LCARS panel chatter: when Ctrl reveals the chords, each chord plate blinks lit for a beat,
            // in order from left to right, then settles on the theme's Ctrl colour. Flat on/off, no fade.
            var isChattering by remember { mutableStateOf(false) }
            val isChord = isCtrlRevealed && plateLabel != null
            val chatterDelayMs = (key.visibleBounds.left / density * CHATTER_MS_PER_DP).toLong()
            LaunchedEffect(isChord) {
                if (isChord) {
                    delay(chatterDelayMs)
                    isChattering = true
                    delay(CHATTER_BLINK_MS)
                }
                isChattering = false
            }
            SnyggBox(
                FlorisImeUi.KeyPlate.elementName,
                attributes = attributes,
                selector = when {
                    isChattering || isOpenLit || profilePhase == BoardMotion.Phase.LIT -> SnyggSelector.PRESSED
                    else -> selector
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(KEY_PLATE_WEIGHT)
                    // While Ctrl is latched, plates without a named chord recede so the named ones read.
                    .alpha(if (isCtrlRevealed && plateLabel == null) CtrlReveal.BLANK_PLATE_ALPHA else 1f),
                supportsBackgroundImage = true,
            ) {
                plateLabel?.takeIf { profilePhase != BoardMotion.Phase.DARK }?.let { hintedLabel ->
                    // LCARS sets a label at the right end of its block.
                    SnyggText(
                        modifier = Modifier
                            .wrapContentSize()
                            .align(Alignment.CenterEnd)
                            .padding(end = PLATE_LABEL_INSET),
                        text = hintedLabel,
                    )
                }
            }
            val capSelector = if (isOpenLit) SnyggSelector.PRESSED else selector
            SnyggBox(
                FlorisImeUi.Key.elementName,
                attributes = attributes,
                selector = capSelector,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(KEY_CAP_WEIGHT),
                supportsBackgroundImage = true,
            ) {
                TextKeyContent(key, evaluator, attributes, capSelector, showCornerHint = false)
            }
        }
    } else {
        val ornament = KeyOrnament.forCode(key.computedData.code)
        // While a drag right from Shift is deleting forward, Shift wears the Delete key's pressed surface:
        // coral means remove, whichever key is doing it. Only Shift reads the readout, so only it recomposes.
        val isForwardDeleting = key.computedData.code == KeyCode.SHIFT &&
            DeleteSwipeReadout.isForward && DeleteSwipeReadout.level > 0
        val surfaceAttributes = if (isForwardDeleting) {
            attributes + (FlorisImeUi.Attr.Code to KeyCode.DELETE)
        } else {
            attributes
        }
        val surfaceSelector = if (isForwardDeleting || isOpenLit) SnyggSelector.PRESSED else selector
        // The colour this key ripples in when tapped (BoardLight), from its resting style.
        if (isLightable) {
            val restingStyle = rememberSnyggThemeQuery(FlorisImeUi.Key.elementName, attributes, SnyggSelector.NONE)
            val accent = BoardLight.rippleAccent(restingStyle.background(), restingStyle.foreground())
            SideEffect {
                if (accent != null && skinBackground == null) BoardLight.keyAccents[key] = accent
                else BoardLight.keyAccents.remove(key)
            }
        }
        val ornamentStyle = rememberSnyggThemeQuery(FlorisImeUi.KeyOrnament.elementName, attributes, selector)
        val ornamentAccent = if (isForwardDeleting) {
            rememberSnyggThemeQuery(FlorisImeUi.Key.elementName, surfaceAttributes, surfaceSelector).foreground()
        } else {
            ornamentStyle.foreground()
        }
        // Ornaments are drawn for the theme's own surfaces; on a texture they would clash with it.
        val activeOrnament = ornament?.takeIf { ornamentAccent.isSpecified && skinBackground == null }
        // The spacebar's delete-swipe gauge borrows the delete key's ornament accent.
        val deleteAccent = if (activeOrnament == KeyOrnament.SPACE_DOT_RUN) {
            rememberSnyggThemeQuery(
                FlorisImeUi.KeyOrnament.elementName,
                attributes + (FlorisImeUi.Attr.Code to KeyCode.DELETE),
                SnyggSelector.NONE,
            ).foreground()
        } else {
            Color.Unspecified
        }
        val isSpaceRun = activeOrnament == KeyOrnament.SPACE_DOT_RUN
        val deleteSwipeLevel = if (isSpaceRun) DeleteSwipeReadout.level else 0
        // Delete's grille fills while delete repeats and drains once the repeats stop.
        val isGrille = activeOrnament == KeyOrnament.DELETE_GRILLE
        if (isGrille) {
            val bump = BoardMotion.grilleBump
            LaunchedEffect(bump) {
                delay(BoardMotion.GRILLE_HOLD_MS)
                while (BoardMotion.grilleLit > 0) {
                    BoardMotion.drainGrilleStep()
                    delay(BoardMotion.GRILLE_DRAIN_STEP_MS)
                }
            }
        }
        // The dot run lights with typing speed and empties a dot at a time once typing stops.
        if (isSpaceRun) {
            val bump = BoardMotion.rhythmBump
            LaunchedEffect(bump) {
                while (BoardMotion.rhythm > 0f) {
                    delay(BoardMotion.RHYTHM_DECAY_STEP_MS)
                    BoardMotion.decayRhythmStep()
                }
            }
        }
        SnyggBox(
            FlorisImeUi.Key.elementName,
            attributes = surfaceAttributes,
            selector = surfaceSelector,
            modifier = Modifier
                .requiredSize(size)
                .absoluteOffset { key.visibleBounds.topLeft.toIntOffset() }
                .alpha(sweepAlpha)
                .then(lightModifier),
            supportsBackgroundImage = true,
            backgroundOverride = skinBackground,
        ) {
            if (activeOrnament != null) {
                KeyOrnamentArt(
                    activeOrnament,
                    KeyOrnamentPaint(
                        accent = ornamentAccent,
                        structure = ornamentStyle.background(),
                        isPressed = surfaceSelector == SnyggSelector.PRESSED,
                        shiftState = evaluator.state.inputShiftState,
                        isCtrlLatched = evaluator.state.isCtrlPressed,
                        isAltLatched = evaluator.state.isAltPressed,
                        deleteSwipeLevel = deleteSwipeLevel,
                        grilleLit = if (isGrille) BoardMotion.grilleLit else 0,
                        rhythmDots = if (isSpaceRun) BoardMotion.rhythm else 0f,
                        deleteAccent = deleteAccent,
                        deleteSwipeForward = isSpaceRun && DeleteSwipeReadout.isForward,
                        cursorTravel = if (isSpaceRun) DeleteSwipeReadout.cursorTravel else 0,
                        status = if (isSpaceRun) {
                            spaceStatus(
                                isCtrl = evaluator.state.isCtrlPressed,
                                isAlt = evaluator.state.isAltPressed,
                                shiftState = evaluator.state.inputShiftState,
                                packageName = evaluator.editorInfo.packageName,
                                type = evaluator.editorInfo.inputAttributes.type,
                                variation = evaluator.editorInfo.inputAttributes.variation,
                            )
                        } else {
                            null
                        },
                    ),
                )
            }
            TextKeyContent(
                key, evaluator, surfaceAttributes, surfaceSelector,
                showCornerHint = true, ornament = activeOrnament, suppressGlyph = suppressGlyph,
                labelColor = skinLabelColor,
            )
        }
    }
    if (debugShowTouchBoundaries) TouchBoundary(key)
}

@Composable
private fun TouchBoundary(key: TextKey) = with(LocalDensity.current) {
    Box(
        modifier = Modifier
            .requiredSize(key.touchBounds.size.toDpSize())
            .absoluteOffset { key.touchBounds.topLeft.toIntOffset() }
            .border(Dp.Hairline, Color.Red),
    )
}

private const val ROW_EDGE_NONE = "none"

/** Ctrl-reveal chatter: the sweep crosses a 400 dp board in about 120 ms; each plate blinks 70 ms. */
private const val CHATTER_MS_PER_DP = 0.3f
private const val CHATTER_BLINK_MS = 70L

private val PLATE_LABEL_INSET = 4.dp

/**
 * Which keys open and close their row, for the theme's `edge` attribute (`start`, `end`, `both` or
 * `none`). LCARS rows read as one segmented bar with pill caps at its ends, so the theme rounds only
 * these keys and leaves the rest square.
 */
private fun rowEdges(keyboard: TextKeyboard): Map<TextKey, String> = buildMap {
    for (row in keyboard.rows()) {
        val first = row.firstOrNull() ?: continue
        val last = row.last()
        if (first === last) {
            put(first, "both")
        } else {
            put(first, "start")
            put(last, "end")
        }
    }
}

/** Space between a preview pill and the top of the key it belongs to. */
private val POPUP_GAP = 3.dp

/** Plate and cap split: the reference measures a 42px plate over a 66px cap. */
private const val KEY_PLATE_WEIGHT = 0.39f
private const val KEY_CAP_WEIGHT = 1f - KEY_PLATE_WEIGHT

/**
 * Which keys carry a hint plate when the theme opts in: letter keys of the character layout. Mod-row
 * keys are excluded the same way [LayoutManager.addRowHints] excludes them, and a letter with no hint
 * still gets an empty plate so every column in a letter row reads as one stacked object.
 */
private fun isPlateCandidate(key: TextKey, evaluator: ComputingEvaluator): Boolean {
    if (!key.isHintable || evaluator.keyboard.mode != KeyboardMode.CHARACTERS) return false
    val data = key.computedData
    return data.type == KeyType.CHARACTER && Character.isLetter(data.code)
}

@Composable
private fun BoxScope.TextKeyContent(
    key: TextKey,
    evaluator: ComputingEvaluator,
    attributes: Map<String, Any>,
    selector: SnyggSelector,
    showCornerHint: Boolean,
    ornament: KeyOrnament? = null,
    suppressGlyph: Boolean = false,
    labelColor: Color = Color.Unspecified,
) {
    if (suppressGlyph || ornament?.replacesGlyph == true) return
    val glyphAlignment = ornament?.glyphAlignment ?: Alignment.Center
    val isTelPadKey = key.computedData.type == KeyType.NUMERIC && evaluator.keyboard.mode == KeyboardMode.PHONE
    key.label?.let { label ->
        var customLabel = label
        if (key.computedData.code == KeyCode.SPACE) {
            val prefs by FlorisPreferenceStore
            val spaceBarMode by prefs.keyboard.spaceBarMode.observeAsState()
            when (spaceBarMode) {
                SpaceBarMode.NOTHING -> return@let
                SpaceBarMode.CURRENT_LANGUAGE -> {}
                SpaceBarMode.SPACE_BAR_KEY -> customLabel = "␣"
            }
        }
        SnyggText(
            modifier = Modifier
                .wrapContentSize()
                .align(if (isTelPadKey) BiasAlignment(-0.5f, 0f) else glyphAlignment),
            text = customLabel,
            color = labelColor,
        )
    }
    // Hints are always computed (plates need them); the corner hint keeps its own visibility pref.
    // The phone pad's letter groups were never behind that pref.
    val hintPrefs by FlorisPreferenceStore
    val cornerHintsVisible by hintPrefs.keyboard.keyHintsVisible.observeAsState()
    if (showCornerHint && (cornerHintsVisible || isTelPadKey)) key.hintedLabel?.let { hintedLabel ->
        SnyggText(
            elementName = FlorisImeUi.KeyHint.elementName,
            attributes = attributes,
            selector = selector,
            modifier = Modifier
                .wrapContentSize()
                .align(if (isTelPadKey) BiasAlignment(0.5f, 0f) else Alignment.TopEnd),
            text = hintedLabel,
            // Hints are secondary: the skin's label colour, dimmed.
            color = if (labelColor.isSpecified) labelColor.copy(alpha = 0.7f) else Color.Unspecified,
        )
    }
    key.foregroundImageVector?.let { imageVector ->
        if (key.computedData.code == KeyCode.ENTER && key.label != "enter") {
            // don't render vector
        } else {
            SnyggIcon(
                modifier = Modifier.align(glyphAlignment),
                imageVector = imageVector,
                contentDescription = null,
                tint = labelColor,
            )
        }
    }
}

@Suppress("unused_parameter")
private class TextKeyboardLayoutController(
    context: Context,
) : SwipeGesture.Listener, GlideTypingGesture.Listener {
    private val prefs by FlorisPreferenceStore
    private val editorInstance by context.editorInstance()
    private val keyboardManager by context.keyboardManager()

    private val inputEventDispatcher get() = keyboardManager.inputEventDispatcher
    private val inputFeedbackController get() = FlorisImeService.inputFeedbackController()
    private val keyHintConfiguration = prefs.keyboard.keyHintConfiguration()
    private val pointerMap: PointerMap<TouchPointer> = PointerMap { TouchPointer() }
    lateinit var popupUiController: PopupUiController

    private var initSelectionStart: Int = 0
    private var initSelectionEnd: Int = 0
    var isGliding by mutableStateOf(false)
    var spatialFrame: SpatialCoordinateFrame? = null

    val glideTypingDetector = GlideTypingGesture.Detector(context)
    val glideDataForDrawing = mutableStateListOf<Pair<GlideTypingGesture.Detector.Position, Long>>()
    val fadingGlide = mutableStateListOf<Pair<GlideTypingGesture.Detector.Position, Long>>()
    var fadingGlideRadius by mutableFloatStateOf(0.0f)
    private val swipeGestureDetector = SwipeGesture.Detector(this)

    lateinit var keyboard: TextKeyboard
    var size = Size.Zero

    // Must stay in step with `glideEnabled` above: this one gates touch dispatch, that one gates
    // layout registration and the trail. If they disagree, gliding half-works.
    val isGlideEnabled: Boolean get() = prefs.glide.enabled.get() &&
        keyboardManager.activeState.keyVariation != KeyVariation.PASSWORD

    fun onTouchEventInternal(event: MotionEvent) {
        flogDebug { "event=$event" }
        swipeGestureDetector.onTouchEvent(event)
        if (isGlideEnabled && keyboard.mode == KeyboardMode.CHARACTERS) {
            val glidePointer = pointerMap.findById(0)
            val isNotBlocked = glidePointer?.hasTriggeredLongPress != true
            if (isNotBlocked && glideTypingDetector.onTouchEvent(event, glidePointer?.initialKey)) {
                for (pointer in pointerMap) {
                    if (pointer.activeKey != null) {
                        onTouchCancelInternal(event, pointer)
                    }
                }
                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    pointerMap.clear()
                }
                isGliding = true
                return
            }
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val pointerIndex = event.actionIndex
                val pointerId = event.getPointerId(pointerIndex)
                val pointer = pointerMap.add(pointerId, pointerIndex)
                if (pointer != null) {
                    swipeGestureDetector.onTouchDown(event, pointer)
                    onTouchDownInternal(event, pointer)
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val pointerIndex = event.actionIndex
                val pointerId = event.getPointerId(pointerIndex)
                val oldPointer = pointerMap.findById(pointerId)
                if (oldPointer != null) {
                    swipeGestureDetector.onTouchCancel(event, oldPointer)
                    onTouchCancelInternal(event, oldPointer)
                    pointerMap.removeById(oldPointer.id)
                }
                // Search for active character keys and cancel them
                for (pointer in pointerMap) {
                    val activeKey = pointer.activeKey
                    if (activeKey != null && popupUiController.isSuitableForPopups(activeKey)) {
                        swipeGestureDetector.onTouchCancel(event, pointer)
                        onTouchUpInternal(event, pointer)
                    }
                }
                val pointer = pointerMap.add(pointerId, pointerIndex)
                if (pointer != null) {
                    swipeGestureDetector.onTouchDown(event, pointer)
                    onTouchDownInternal(event, pointer)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for (pointerIndex in 0 until event.pointerCount) {
                    val pointerId = event.getPointerId(pointerIndex)
                    val pointer = pointerMap.findById(pointerId)
                    if (pointer != null) {
                        pointer.index = pointerIndex
                        val alwaysTriggerOnMove = (pointer.hasTriggeredGestureMove
                            && (pointer.initialKey?.computedData?.code == KeyCode.DELETE
                            && prefs.gestures.deleteKeySwipeLeft.get().let {
                                it == SwipeAction.DELETE_CHARACTERS_PRECISELY || it == SwipeAction.SELECT_CHARACTERS_PRECISELY
                            }
                            || pointer.initialKey?.computedData?.code == KeyCode.SPACE
                            || pointer.initialKey?.computedData?.code == KeyCode.CJK_SPACE
                            || pointer.initialKey?.computedData?.code == KeyCode.CURSOR_JOYSTICK
                            || pointer.isShiftForwardDelete))
                        if (swipeGestureDetector.onTouchMove(event, pointer, alwaysTriggerOnMove) || pointer.hasTriggeredGestureMove) {
                            pointer.hasTriggeredGestureMove = true
                            pointer.activeKey?.let { activeKey ->
                                // Don't cancel SPACE long-press: the swipe detector fires before the
                                // 2.5x long-press delay, killing the mod-row toggle coroutine.
                                // Only cancel once the long-press has already been handled.
                                val isSpaceKey = activeKey.computedData.code == KeyCode.SPACE ||
                                    activeKey.computedData.code == KeyCode.CJK_SPACE
                                if (!isSpaceKey || pointer.hasTriggeredLongPress) {
                                    inputEventDispatcher.sendCancel(activeKey.computedDataOnDown)
                                }
                            }
                        } else {
                            onTouchMoveInternal(event, pointer)
                        }
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val pointerIndex = event.actionIndex
                val pointerId = event.getPointerId(pointerIndex)
                val pointer = pointerMap.findById(pointerId)
                if (pointer != null) {
                    pointer.index = pointerIndex
                    if (swipeGestureDetector.onTouchUp(event, pointer) || pointer.hasTriggeredGestureMove) {
                        commitSwipeDeletion(pointer)
                        onTouchCancelInternal(event, pointer)
                    } else {
                        onTouchUpInternal(event, pointer)
                    }
                    pointerMap.removeById(pointer.id)
                }
            }
            MotionEvent.ACTION_UP -> {
                val pointerIndex = event.actionIndex
                val pointerId = event.getPointerId(pointerIndex)
                for (pointer in pointerMap) {
                    if (pointer.id == pointerId) {
                        pointer.index = pointerIndex
                        if (swipeGestureDetector.onTouchUp(event, pointer) || pointer.hasTriggeredGestureMove) {
                            commitSwipeDeletion(pointer)
                            onTouchCancelInternal(event, pointer)
                        } else {
                            onTouchUpInternal(event, pointer)
                        }
                    } else {
                        swipeGestureDetector.onTouchCancel(event, pointer)
                        onTouchCancelInternal(event, pointer)
                    }
                }
                pointerMap.clear()
            }
            MotionEvent.ACTION_CANCEL -> {
                for (pointer in pointerMap) {
                    swipeGestureDetector.onTouchCancel(event, pointer)
                    onTouchCancelInternal(event, pointer)
                }
                pointerMap.clear()
            }
        }
    }

    private fun onTouchDownInternal(event: MotionEvent, pointer: TouchPointer) {
        flogDebug(LogTopic.TEXT_KEYBOARD_VIEW) { "pointer=$pointer" }

        val key = keyboard.getKeyForPos(event.getX(pointer.index), event.getY(pointer.index))
        pointer.downTimeMs = event.eventTime
        // Sliding off a key re-enters here with a MOVE sample; keep the physical
        // contact's first sample so x0/y0, mv and pressure describe the real touch.
        if (pointer.downX.isNaN()) {
            pointer.downX = event.getX(pointer.index)
            pointer.downY = event.getY(pointer.index)
            pointer.downTouchMajor = event.getTouchMajor(pointer.index)
            pointer.downPressure = event.getPressure(pointer.index)
        }
        if (key != null && key.isEnabled) {
            key.computedDataOnDown = key.computedData
            pointer.shiftStateOnDown = keyboardManager.activeState.inputShiftState
            pointer.pressedKeyInfo = inputEventDispatcher.sendDown(
                data = key.computedData,
                onLongPress = onLongPress@ {
                    pointer.hasTriggeredLongPress = true
                    when (key.computedData.code) {
                        KeyCode.SPACE, KeyCode.CJK_SPACE -> {
                            // The hull has no rows to hide: without its dock it would fall back to the old board.
                            if (HullGeometry.isHull(keyboard)) return@onLongPress false
                            android.util.Log.i("FlorisBoard_Debug", "Space long press trigger in TextKeyboardLayout")
                            keyboardManager.handleSpaceLongPress()
                            true
                        }
                        KeyCode.SHIFT -> {
                            if (!inputEventDispatcher.isUninterruptedEventSequence(key.computedData)) {
                                return@onLongPress false
                            }
                            // Holding Shift turns the dial, on every board: Ctrl latches (or a modifier the
                            // dial latched before drops), and sliding on picks Alt or Escape. Returning true
                            // blocks Shift's up, so the release cancels Shift instead of latching a capital.
                            // Caps lock stays on a double tap of Shift.
                            keyboardManager.onShiftDialHold()
                            inputFeedbackController?.keyLongPress(key.computedData)
                            pointer.isShiftDialEngaged = true
                            true
                        }
                        KeyCode.LANGUAGE_SWITCH -> {
                            inputEventDispatcher.sendDownUp(TextKeyData.SYSTEM_INPUT_METHOD_PICKER)
                            true
                        }
                        // The same holds these two have on the command strip.
                        KeyCode.IME_UI_MODE_MEDIA -> {
                            inputFeedbackController?.keyLongPress(key.computedData)
                            inputEventDispatcher.sendDownUp(TextKeyData.IME_UI_MODE_CLIPBOARD)
                            true
                        }
                        KeyCode.CLIPBOARD_PASTE -> {
                            inputFeedbackController?.keyLongPress(key.computedData)
                            inputEventDispatcher.sendDownUp(TextKeyData.IME_UI_MODE_CLIPBOARD)
                            true
                        }
                        KeyCode.VOICE_INPUT -> {
                            inputFeedbackController?.keyLongPress(key.computedData)
                            keyboardManager.activeState.imeUiMode = ImeUiMode.VOICE_HISTORY
                            true
                        }
                        else -> {
                            if (popupUiController.isSuitableForPopups(key) && key.computedPopups.getPopupKeys(
                                    keyHintConfiguration
                                ).isNotEmpty()
                            ) {
                                popupUiController.extend(key, size)
                                inputFeedbackController?.keyLongPress(key.computedData)
                                true
                            } else {
                                false
                            }
                        }
                    }
                },
            )
            if (prefs.keyboard.popupEnabled.get() && popupUiController.isSuitableForPopups(key)) {
                popupUiController.show(key)
            }
            inputFeedbackController?.keyPress(key.computedData)
            BoardLight.onKeyDown(
                key = key,
                x = event.getX(pointer.index),
                y = event.getY(pointer.index),
                isSpace = key.computedData.code == KeyCode.SPACE || key.computedData.code == KeyCode.CJK_SPACE,
            )
            key.isPressed = true
            HullHold.downAt = event.eventTime
            for (other in pointerMap) if (other !== pointer && other.isPageHeld) other.isPageUsed = true
            if (pointer.initialKey == null) {
                pointer.initialKey = key
                if (MomentarySymbols.starts(key.computedData.code, keyboard.mode)) {
                    // The page opens as the finger lands, so the other thumb can type on it right away.
                    pointer.isPageHeld = true
                    keyboardManager.activeState.keyboardMode = KeyboardMode.SYMBOLS
                }
            }
            pointer.activeKey = key
            initSelectionStart = editorInstance.activeContent.selection.start
            initSelectionEnd = editorInstance.activeContent.selection.end
        } else {
            pointer.activeKey = null
        }
    }

    private fun onTouchMoveInternal(event: MotionEvent, pointer: TouchPointer) {
        flogDebug(LogTopic.TEXT_KEYBOARD_VIEW) { "pointer=$pointer" }

        val initialKey = pointer.initialKey
        val activeKey = pointer.activeKey
        if (initialKey != null && activeKey != null) {
            if (popupUiController.isShowingExtendedPopup) {
                val x = event.getX(pointer.index)
                val y = event.getY(pointer.index)
                if (!popupUiController.propagateMotionEvent(activeKey, x, y)) {
                    onTouchCancelInternal(event, pointer)
                    onTouchDownInternal(event, pointer)
                }
            } else {
                if ((event.getX(pointer.index) < activeKey.touchBounds.left - 0.1f * activeKey.touchBounds.width)
                    || (event.getX(pointer.index) > activeKey.touchBounds.right + 0.1f * activeKey.touchBounds.width)
                    || (event.getY(pointer.index) < activeKey.touchBounds.top - 0.35f * activeKey.touchBounds.height)
                    || (event.getY(pointer.index) > activeKey.touchBounds.bottom + 0.35f * activeKey.touchBounds.height)
                ) {
                    // While the other thumb types, the one holding 123 may drift.
                    if (pointer.isPageUsed) return
                    if (pointer.isPageHeld && !pointer.isMomentarySymbols && activeKey === initialKey) {
                        // Sliding off 123 uses its page for one key, like a laptop's Fn.
                        pointer.isMomentarySymbols = true
                        inputFeedbackController?.gestureMovingSwipe(initialKey.computedData)
                    }
                    onTouchCancelInternal(event, pointer)
                    onTouchDownInternal(event, pointer)
                }
            }
        }
    }

    private fun onTouchUpInternal(event: MotionEvent, pointer: TouchPointer) {
        flogDebug(LogTopic.TEXT_KEYBOARD_VIEW) { "pointer=$pointer" }
        if (pointer.isMomentarySymbols) {
            finishMomentarySymbols(event, pointer)
            return
        }
        if (pointer.isPageHeld) {
            // A tap leaves the page open. If the other thumb typed on it meanwhile, it closes again.
            val wasUsed = pointer.isPageUsed
            onTouchCancelInternal(event, pointer)
            if (wasUsed) keyboardManager.activeState.keyboardMode = KeyboardMode.CHARACTERS
            return
        }
        when (pointer.initialKey?.computedData?.code) {
            KeyCode.DELETE, KeyCode.SHIFT -> DeleteSwipeReadout.level = 0
            KeyCode.SPACE, KeyCode.CJK_SPACE -> DeleteSwipeReadout.cursorTravel = 0
        }
        pointer.pressedKeyInfo?.cancelJobs()
        pointer.pressedKeyInfo = null

        if (pointer.hasTriggeredMassSelection) {
            pointer.hasTriggeredMassSelection = false
            editorInstance.massSelection.end()
        }

        val initialKey = pointer.initialKey
        val activeKey = pointer.activeKey
        if (initialKey?.computedData?.code == KeyCode.CURSOR_JOYSTICK && activeKey === initialKey &&
            !pointer.hasTriggeredGestureMove
        ) {
            // A tap on the joystick: its left half is Home, its right half End.
            val bounds = initialKey.touchBounds
            val tap = CursorJoystick.tapCode(event.getX(pointer.index), bounds.left, bounds.right)
            initialKey.isPressed = false
            inputEventDispatcher.sendCancel(initialKey.computedDataOnDown)
            inputEventDispatcher.sendDownUp(
                if (tap == KeyCode.MOVE_START_OF_LINE) TextKeyData.MOVE_START_OF_LINE else TextKeyData.MOVE_END_OF_LINE,
            )
            pointer.activeKey = null
            pointer.hasTriggeredGestureMove = false
            return
        }
        if (initialKey != null && activeKey != null) {
            val popupSuitable = popupUiController.isSuitableForPopups(activeKey)
            val popupData = if (popupSuitable) {
                popupUiController.getActiveKeyData(activeKey)
            } else {
                null
            }
            val producedData = popupData ?: activeKey.computedData
            val code = producedData.code
            val keyCode = activeKey.computedData.code
            val keyName = when (keyCode) {
                KeyCode.DELETE -> "BKSP"
                KeyCode.DELETE_WORD -> "BKSP_WORD"
                KeyCode.SHIFT -> "SHIFT"
                KeyCode.SPACE, KeyCode.CJK_SPACE -> "SPACE"
                KeyCode.ENTER -> "ENTER"
                else -> if (keyCode in KeyCode.Spec.CHARACTERS) {
                    String(Character.toChars(keyCode))
                } else {
                    activeKey.computedData.label.ifEmpty { keyCode.toString() }
                }
            }
            val willProduce = !pointer.hasTriggeredGestureMove && (!popupSuitable || popupData != null)
            val character = when {
                !willProduce -> null
                code == KeyCode.SPACE || code == KeyCode.CJK_SPACE -> " "
                code in KeyCode.Spec.CHARACTERS && code != KeyCode.ENTER -> String(Character.toChars(code))
                else -> null
            }
            val x = event.getX(pointer.index)
            val y = event.getY(pointer.index)
            // Every key carries spatial evidence: space, backspace and punctuation misses are
            // errors too. xn/yn stay in the alpha frame, so keys outside it fall outside 0..1.
            val frame = spatialFrame
            val spatial = frame?.resolveTouch(x, y) { _, _ -> activeKey }
            val isAlphaKey = keyCode in 'a'.code..'z'.code || keyCode in 'A'.code..'Z'.code
            val keyBounds = if (frame != null && !isAlphaKey) {
                val bounds = activeKey.visibleBounds
                val topLeft = frame.normalize(bounds.left, bounds.top)
                val bottomRight = frame.normalize(bounds.right, bounds.bottom)
                listOf(topLeft.x, topLeft.y, bottomRight.x, bottomRight.y)
                    .map { Math.round(it * 10_000f) / 10_000f }
            } else {
                null
            }
            // Letters typed into emoji search never reach the app, so they are not typing.
            if (!dev.patrickgold.florisboard.ime.media.emoji.EmojiSearchState.isActive) when {
                keyName == "BKSP" -> ComposingTouchTrace.onBackspace()
                keyName == "BKSP_WORD" -> ComposingTouchTrace.reset()
                character != null && character.length == 1 && character[0].isLetter() ->
                    ComposingTouchTrace.onLetter(character[0], spatial?.dx, spatial?.dy)
                character == "'" -> ComposingTouchTrace.onLetter('\'', null, null)
                character != null -> ComposingTouchTrace.reset()
            }
            if (!dev.patrickgold.florisboard.ime.media.emoji.EmojiSearchState.isActive) HarvestManager.recordTouch(
                HarvestTouch(
                    character = character,
                    key = keyName,
                    xn = spatial?.xn,
                    yn = spatial?.yn,
                    dx = spatial?.dx,
                    dy = spatial?.dy,
                    px = (event.rawX + x - event.x).toInt(),
                    py = (event.rawY + y - event.y).toInt(),
                    durationMs = (event.eventTime - pointer.downTimeMs).coerceAtLeast(0L),
                    source = when {
                        popupData != null && popupData != activeKey.computedData -> "POPUP"
                        pointer.hasTriggeredLongPress -> "LONGPRESS"
                        else -> "TAP"
                    },
                    keyBounds = keyBounds,
                    extras = touchExtras(event, pointer, frame, x, y),
                ),
            )
            activeKey.isPressed = false
            if (popupSuitable) {
                val retData = popupData
                if (retData != null && !pointer.hasTriggeredGestureMove) {
                    if (retData == activeKey.computedData) {
                        if (activeKey.computedData != activeKey.computedDataOnDown) {
                            inputEventDispatcher.sendCancel(activeKey.computedDataOnDown)
                            inputEventDispatcher.sendDownUp(activeKey.computedData)
                        } else {
                            inputEventDispatcher.sendUp(activeKey.computedDataOnDown)
                        }
                    } else {
                        inputEventDispatcher.sendCancel(activeKey.computedDataOnDown)
                        inputEventDispatcher.sendDownUp(retData)
                    }
                } else {
                    inputEventDispatcher.sendCancel(activeKey.computedDataOnDown)
                }
                popupUiController.hide()
            } else {
                if (pointer.hasTriggeredGestureMove) {
                    inputEventDispatcher.sendCancel(activeKey.computedDataOnDown)
                } else {
                    if (activeKey.computedData != activeKey.computedDataOnDown) {
                        inputEventDispatcher.sendCancel(activeKey.computedDataOnDown)
                        inputEventDispatcher.sendDownUp(activeKey.computedData)
                    } else {
                        inputEventDispatcher.sendUp(activeKey.computedDataOnDown)
                    }
                }
            }
            pointer.activeKey = null
        }
        pointer.hasTriggeredGestureMove = false
    }

    /**
     * Ends a slide from 123: types the symbol-page key under the finger, then returns to the letters.
     * The key is looked up on the board as it is now, because the finger may not have moved since the
     * page switched and the pressed key still belongs to the letter page.
     */
    private fun finishMomentarySymbols(event: MotionEvent, pointer: TouchPointer) {
        pointer.pressedKeyInfo?.cancelJobs()
        pointer.pressedKeyInfo = null
        pointer.activeKey?.let { activeKey ->
            activeKey.isPressed = false
            inputEventDispatcher.sendCancel(activeKey.computedDataOnDown)
        }
        popupUiController.hide()
        pointer.activeKey = null
        pointer.hasTriggeredGestureMove = false
        val key = keyboard.getKeyForPos(event.getX(pointer.index), event.getY(pointer.index))
        if (keyboard.mode == KeyboardMode.SYMBOLS && key != null && key.isEnabled &&
            MomentarySymbols.types(key.computedData.code)
        ) {
            inputEventDispatcher.sendDownUp(key.computedData)
        }
        keyboardManager.activeState.keyboardMode = KeyboardMode.CHARACTERS
    }

    private fun onTouchCancelInternal(event: MotionEvent, pointer: TouchPointer) {
        flogDebug(LogTopic.TEXT_KEYBOARD_VIEW) { "pointer=$pointer" }
        DeleteSwipeReadout.level = 0
        DeleteSwipeReadout.cursorTravel = 0
        pointer.pressedKeyInfo?.cancelJobs()
        pointer.pressedKeyInfo = null

        if (pointer.hasTriggeredMassSelection) {
            pointer.hasTriggeredMassSelection = false
            editorInstance.massSelection.end()
        }

        val activeKey = pointer.activeKey
        if (activeKey != null) {
            activeKey.isPressed = false
            inputEventDispatcher.sendCancel(activeKey.computedDataOnDown)
            if (popupUiController.isSuitableForPopups(activeKey)) {
                popupUiController.hide()
            }
            pointer.activeKey = null
        }
        pointer.hasTriggeredGestureMove = false
    }

    override fun onSwipe(event: SwipeGesture.Event): Boolean {
        val pointer = pointerMap.findById(event.pointerId) ?: return false
        val initialKey = pointer.initialKey ?: return false
        val activeKey = pointer.activeKey
        flogDebug(LogTopic.TEXT_KEYBOARD_VIEW)

        if (initialKey.computedData.code == KeyCode.SHIFT && pointer.isShiftDialEngaged) {
            // The dial is held: a slide picks Alt or Escape instead of Ctrl, once.
            if (event.type == SwipeGesture.Type.TOUCH_MOVE && pointer.shiftDialChoice == null) {
                ShiftDial.choiceFor(event.direction)?.let { choice ->
                    pointer.shiftDialChoice = choice
                    keyboardManager.onShiftDialSlide(choice)
                    inputFeedbackController?.keyLongPress(initialKey.computedData)
                }
            }
            return true
        }

        if (initialKey.computedData.code == KeyCode.SHIFT && (pointer.isShiftForwardDelete ||
                ShiftForwardDelete.engages(
                    isMove = event.type == SwipeGesture.Type.TOUCH_MOVE,
                    direction = event.direction,
                    isStillOnShift = activeKey?.computedData?.code == KeyCode.SHIFT,
                    hasLongPressed = pointer.hasTriggeredLongPress,
                    isRawInputEditor = editorInstance.activeInfo.isRawInputEditor,
                ))
        ) {
            pointer.isShiftForwardDelete = true
            return handleShiftForwardDeleteSwipe(event)
        }

        return when (initialKey.computedData.code) {
            KeyCode.DELETE -> handleDeleteSwipe(event)
            KeyCode.SPACE, KeyCode.CJK_SPACE -> handleSpaceSwipe(event)
            KeyCode.CURSOR_JOYSTICK -> handleJoystickSwipe(event)
            else -> when {
                (initialKey.computedData.code == KeyCode.SHIFT && activeKey?.computedData?.code == KeyCode.SPACE ||
                    initialKey.computedData.code == KeyCode.SHIFT && activeKey?.computedData?.code == KeyCode.CJK_SPACE) &&
                    event.type == SwipeGesture.Type.TOUCH_MOVE -> handleSpaceSwipe(event)
                initialKey.computedData.code == KeyCode.SHIFT && activeKey?.computedData?.code != KeyCode.SHIFT &&
                    event.type == SwipeGesture.Type.TOUCH_UP -> {
                    activeKey?.let {
                        inputEventDispatcher.sendUp(popupUiController.getActiveKeyData(it) ?: it.computedDataOnDown)
                    }
                    inputEventDispatcher.sendCancel(TextKeyData.SHIFT)
                    true
                }
                initialKey.computedData.code > KeyCode.SPACE && !popupUiController.isShowingExtendedPopup -> when {
                    !isGlideEnabled && !pointer.hasTriggeredGestureMove -> when (event.type) {
                        SwipeGesture.Type.TOUCH_UP -> {
                            val swipeAction = when (event.direction) {
                                SwipeGesture.Direction.UP -> prefs.gestures.swipeUp.get()
                                SwipeGesture.Direction.DOWN -> prefs.gestures.swipeDown.get()
                                SwipeGesture.Direction.LEFT -> prefs.gestures.swipeLeft.get()
                                SwipeGesture.Direction.RIGHT -> prefs.gestures.swipeRight.get()
                                else -> SwipeAction.NO_ACTION
                            }
                            if (swipeAction != SwipeAction.NO_ACTION) {
                                keyboardManager.executeSwipeAction(swipeAction)
                                true
                            } else {
                                false
                            }
                        }
                        else -> false
                    }
                    else -> false
                }
                else -> false
            }
        }
    }

    private fun handleDeleteSwipe(event: SwipeGesture.Event): Boolean {
        if (editorInstance.activeInfo.isRawInputEditor) return false

        if (event.type == SwipeGesture.Type.TOUCH_MOVE) {
            val pointer = pointerMap.findById(event.pointerId)
            val isUndo = DeleteSwipeUndo.hasText && DeleteSwipeUndo.isUndoGesture(event.absUnitCountX, event.absUnitCountY)
            if (pointer != null && isUndo != pointer.isDeleteUndoArmed) {
                pointer.isDeleteUndoArmed = isUndo
                inputFeedbackController?.gestureMovingSwipe(TextKeyData.DELETE)
            }
            if (isUndo) {
                // Swiping up from Delete puts back the last swipe deletion; the gauge shows how much.
                if (editorInstance.activeContent.selection.isSelectionMode) {
                    editorInstance.setSelectionSurrounding(0, OperationUnit.CHARACTERS, OperationScope.BEFORE_CURSOR)
                }
                DeleteSwipeReadout.isForward = false
                updateDeleteSwipeReadout(DeleteSwipeUndo.restoreLength)
                return true
            }
        }

        return when (event.type) {
            SwipeGesture.Type.TOUCH_MOVE -> when (prefs.gestures.deleteKeySwipeLeft.get()) {
                SwipeAction.DELETE_CHARACTERS_PRECISELY, SwipeAction.SELECT_CHARACTERS_PRECISELY -> {
                    DeleteSwipeReadout.isForward = false
                    if (abs(event.relUnitCountX) > 0) {
                        inputFeedbackController?.gestureMovingSwipe(TextKeyData.DELETE)
                    }
                    val activeSelection = editorInstance.activeContent.selection
                    updateDeleteSwipeReadout(if (activeSelection.isValid) -event.absUnitCountX - 1 else 0)
                    if (activeSelection.isValid) {
                        if (!inputEventDispatcher.isPressed(KeyCode.SHIFT)) {
                            // Backward select
                            editorInstance.setSelectionSurrounding(
                                n = -event.absUnitCountX - 1,
                                unit = OperationUnit.CHARACTERS,
                                scope = OperationScope.BEFORE_CURSOR,
                            )
                        } else {
                            // Forward select
                            editorInstance.setSelectionSurrounding(
                                n = -event.absUnitCountX - 1,
                                unit = OperationUnit.CHARACTERS,
                                scope = OperationScope.AFTER_CURSOR,
                            )
                        }
                    }
                    true
                }
                SwipeAction.DELETE_WORDS_PRECISELY, SwipeAction.SELECT_WORDS_PRECISELY -> {
                    DeleteSwipeReadout.isForward = false
                    if (abs(event.relUnitCountX) > 0) {
                        inputFeedbackController?.gestureMovingSwipe(TextKeyData.DELETE)
                    }
                    val activeSelection = editorInstance.activeContent.selection
                    updateDeleteSwipeReadout(if (activeSelection.isValid) -event.absUnitCountX / 2 - 1 else 0)
                    if (activeSelection.isValid) {
                        if (!inputEventDispatcher.isPressed(KeyCode.SHIFT)) {
                            // Backward select
                            editorInstance.setSelectionSurrounding(
                                n = -event.absUnitCountX / 2 - 1,
                                unit = OperationUnit.WORDS,
                                scope = OperationScope.BEFORE_CURSOR,
                            )
                        } else {
                            // Forward select
                            editorInstance.setSelectionSurrounding(
                                n = -event.absUnitCountX / 2 - 1,
                                unit = OperationUnit.WORDS,
                                scope = OperationScope.AFTER_CURSOR,
                            )
                        }
                    }
                    true
                }
                else -> false
            }
            SwipeGesture.Type.TOUCH_UP -> {
                if (event.direction == SwipeGesture.Direction.LEFT &&
                    prefs.gestures.deleteKeySwipeLeft.get() == SwipeAction.DELETE_WORD
                ) {
                    keyboardManager.executeSwipeAction(prefs.gestures.deleteKeySwipeLeft.get())
                    true
                } else {
                    false
                }
            }
        }
    }

    /**
     * Tap Shift and drag right: the mirror of the Delete key's swipe, selecting text after the cursor as
     * the finger travels and deleting it on release. It follows the Delete swipe's precision setting
     * (characters or words, delete or select only), ticks the same haptics and fills the spacebar gauge
     * from its left end, so the two read as one tool pointed in two directions.
     */
    private fun handleShiftForwardDeleteSwipe(event: SwipeGesture.Event): Boolean {
        if (event.type != SwipeGesture.Type.TOUCH_MOVE) return true
        val unit = ShiftForwardDelete.unitFor(prefs.gestures.deleteKeySwipeLeft.get())
        val n = ShiftForwardDelete.selectedUnits(event.absUnitCountX, unit)
        DeleteSwipeReadout.isForward = true
        if (abs(event.relUnitCountX) > 0) {
            inputFeedbackController?.gestureMovingSwipe(TextKeyData.DELETE)
        }
        val activeSelection = editorInstance.activeContent.selection
        updateDeleteSwipeReadout(if (activeSelection.isValid) n else 0)
        if (activeSelection.isValid) {
            editorInstance.setSelectionSurrounding(n = n, unit = unit, scope = OperationScope.AFTER_CURSOR)
        }
        return true
    }

    /**
     * On release of a Delete or Shift swipe, deletes what the swipe selected, unless the Delete swipe is
     * set to select only.
     */
    private fun commitSwipeDeletion(pointer: TouchPointer) {
        if (!pointer.hasTriggeredGestureMove) return
        if (pointer.isDeleteUndoArmed) {
            DeleteSwipeUndo.take()?.let { (text, wasForward) ->
                val at = editorInstance.activeContent.selection.start
                editorInstance.commitText(text)
                // Text deleted forward came from after the cursor, so the cursor goes back in front of it.
                if (wasForward && at >= 0) editorInstance.setSelection(at, at)
            }
            return
        }
        // The drag cancelled Shift's press, which drops the shift state; put back what it was (caps lock
        // in particular) so a forward delete never changes the case of what comes next.
        if (pointer.isShiftForwardDelete) keyboardManager.activeState.inputShiftState = pointer.shiftStateOnDown
        val isDeleteSwipe = pointer.initialKey?.computedData?.code == KeyCode.DELETE || pointer.isShiftForwardDelete
        if (!isDeleteSwipe) return
        val action = prefs.gestures.deleteKeySwipeLeft.get()
        if (action == SwipeAction.SELECT_CHARACTERS_PRECISELY || action == SwipeAction.SELECT_WORDS_PRECISELY) return
        val content = editorInstance.activeContent
        if (content.selection.isSelectionMode) {
            DeleteSwipeUndo.remember(content.selectedText, isForward = pointer.isShiftForwardDelete)
            editorInstance.deleteBackwards(OperationUnit.CHARACTERS)
        }
    }

    /**
     * Feeds the spacebar's delete gauge with how many units the swipe has selected, mirroring the
     * `n` passed to `setSelectionSurrounding`. A firmer haptic marks the gauge filling.
     */
    private fun updateDeleteSwipeReadout(selectedUnits: Int) {
        val level = selectedUnits.coerceAtLeast(0)
        val previous = DeleteSwipeReadout.level
        if (level == previous) return
        DeleteSwipeReadout.level = level
        if (previous < SPACE_DOT_COUNT && level >= SPACE_DOT_COUNT) {
            inputFeedbackController?.deleteSwipeGaugeFull()
        }
    }

    /** Drags on the cursor joystick move the cursor; see [CursorJoystick]. */
    private fun handleJoystickSwipe(event: SwipeGesture.Event): Boolean {
        val pointer = pointerMap.findById(event.pointerId) ?: return false
        if (event.type != SwipeGesture.Type.TOUCH_MOVE) return true
        // The first move arrives after the swipe threshold; like Space, don't count that slack.
        val firstMove = !pointer.hasTriggeredGestureMove
        val dx = event.relUnitCountX.let { if (firstMove && it != 0) it - Integer.signum(it) else it }
        val (lines, carry) = CursorJoystick.lines(pointer.joystickYUnits + event.relUnitCountY)
        pointer.joystickYUnits = carry
        if (dx == 0 && lines == 0) return true
        inputFeedbackController?.gestureMovingSwipe(TextKeyData.SPACE)
        if (!pointer.hasTriggeredMassSelection) {
            pointer.hasTriggeredMassSelection = true
            editorInstance.massSelection.begin()
        }
        if (dx != 0) keyboardManager.handleArrow(if (dx < 0) KeyCode.ARROW_LEFT else KeyCode.ARROW_RIGHT, abs(dx))
        if (lines != 0) keyboardManager.handleArrow(if (lines < 0) KeyCode.ARROW_UP else KeyCode.ARROW_DOWN, abs(lines))
        return true
    }

    private fun handleSpaceSwipe(event: SwipeGesture.Event): Boolean {
        val pointer = pointerMap.findById(event.pointerId) ?: return false

        return when (event.type) {
            SwipeGesture.Type.TOUCH_MOVE -> when (event.direction) {
                SwipeGesture.Direction.LEFT -> {
                    val action = prefs.gestures.spaceBarSwipeLeft.get()
                    if (action == SwipeAction.MOVE_CURSOR_LEFT) {
                        abs(event.relUnitCountX).let {
                            val count = if (!pointer.hasTriggeredGestureMove) it - 1 else it
                            if (count > 0) {
                                inputFeedbackController?.gestureMovingSwipe(TextKeyData.SPACE)
                                if (!pointer.hasTriggeredMassSelection) {
                                    pointer.hasTriggeredMassSelection = true
                                    editorInstance.massSelection.begin()
                                }
                                keyboardManager.handleArrow(KeyCode.ARROW_LEFT, count)
                                DeleteSwipeReadout.cursorTravel -= count
                            }
                        }
                        true
                    } else {
                        action != SwipeAction.NO_ACTION
                    }
                }
                SwipeGesture.Direction.RIGHT -> {
                    val action = prefs.gestures.spaceBarSwipeRight.get()
                    if (action == SwipeAction.MOVE_CURSOR_RIGHT) {
                        abs(event.relUnitCountX).let {
                            val count = if (!pointer.hasTriggeredGestureMove) it - 1 else it
                            if (count > 0) {
                                inputFeedbackController?.gestureMovingSwipe(TextKeyData.SPACE)
                                if (!pointer.hasTriggeredMassSelection) {
                                    pointer.hasTriggeredMassSelection = true
                                    editorInstance.massSelection.begin()
                                }
                                keyboardManager.handleArrow(KeyCode.ARROW_RIGHT, count)
                                DeleteSwipeReadout.cursorTravel += count
                            }
                        }
                        true
                    } else {
                        action != SwipeAction.NO_ACTION
                    }
                }
                else -> false
            }
            SwipeGesture.Type.TOUCH_UP -> when (event.direction) {
                SwipeGesture.Direction.LEFT -> {
                    prefs.gestures.spaceBarSwipeLeft.get().let {
                        when {
                            it == SwipeAction.NO_ACTION -> {
                                false
                            }
                            it != SwipeAction.MOVE_CURSOR_LEFT -> {
                                keyboardManager.executeSwipeAction(it)
                                true
                            }
                            else -> {
                                false
                            }
                        }
                    }
                }
                SwipeGesture.Direction.RIGHT -> {
                    prefs.gestures.spaceBarSwipeRight.get().let {
                        when {
                            it == SwipeAction.NO_ACTION -> {
                                false
                            }
                            it != SwipeAction.MOVE_CURSOR_RIGHT -> {
                                keyboardManager.executeSwipeAction(it)
                                true
                            }
                            else -> {
                                false
                            }
                        }
                    }
                }
                else -> {
                    if (event.absUnitCountY < -6) {
                        keyboardManager.executeSwipeAction(prefs.gestures.spaceBarSwipeUp.get())
                        true
                    } else {
                        false
                    }
                }
            }
        }
    }

    override fun onGlideAddPoint(point: GlideTypingGesture.Detector.Position) {
        if (isGlideEnabled) {
            glideDataForDrawing.add(point to System.currentTimeMillis())
        }
    }

    override fun onGlideComplete(data: GlideTypingGesture.Detector.PointerData) {
        onGlideCancelled()
    }

    override fun onGlideCancelled() {
        if (prefs.glide.showTrail.get()) {
            fadingGlide.clear()
            fadingGlide.addAll(glideDataForDrawing)

            val animator = ValueAnimator.ofFloat(prefs.glide.trailWidth.get().toFloat(), 0.0f)
            animator.interpolator = AccelerateInterpolator()
            animator.duration = prefs.glide.trailDuration.get().toLong()
            animator.addUpdateListener {
                fadingGlideRadius = it.animatedValue as Float
            }
            animator.start()

            glideDataForDrawing.clear()
            isGliding = false
        }
    }

    fun drawGlideTrail(
        drawScope: ContentDrawScope,
        gestureData: MutableList<Pair<GlideTypingGesture.Detector.Position, Long>>,
        targetDist: Float,
        initialRadius: Float,
        radiusReductionFactor: Float,
        color: Color,
        shape: GlideTrailShape = GlideTrailShape.ROUND,
    ) {
        var radius = initialRadius
        var drawnPoints = 0
        var prevX = gestureData.lastOrNull()?.first?.x ?: 0.0f
        var prevY = gestureData.lastOrNull()?.first?.y ?: 0.0f
        val time = System.currentTimeMillis()

        outer@ for (i in gestureData.size - 1 downTo 1) {
            if (time - gestureData[i - 1].second > prefs.glide.trailDuration.get()) break

            val dx = prevX - gestureData[i - 1].first.x
            val dy = prevY - gestureData[i - 1].first.y
            val dist = sqrt(dx * dx + dy * dy)

            val numPoints = (dist / targetDist).toInt()
            for (j in 0 until numPoints) {
                radius *= radiusReductionFactor
                val intermediateX =
                    gestureData[i].first.x * (1 - j.toFloat() / numPoints) + gestureData[i - 1].first.x * (j.toFloat() / numPoints)
                val intermediateY =
                    gestureData[i].first.y * (1 - j.toFloat() / numPoints) + gestureData[i - 1].first.y * (j.toFloat() / numPoints)
                
                when (shape) {
                    GlideTrailShape.ROUND -> drawScope.drawCircle(color, radius, center = Offset(intermediateX, intermediateY))
                    GlideTrailShape.SQUARE -> drawScope.drawRect(
                        color = color,
                        topLeft = Offset(intermediateX - radius, intermediateY - radius),
                        size = Size(radius * 2, radius * 2)
                    )
                    GlideTrailShape.DIAMOND -> { 
                        // Simple diamond approximation (rotated square) or just square for now
                        drawScope.drawRect(
                            color = color,
                            topLeft = Offset(intermediateX - radius, intermediateY - radius),
                            size = Size(radius * 2, radius * 2)
                        )
                    }
                }
                drawnPoints += 1
                prevX = intermediateX
                prevY = intermediateY
            }
        }
    }

    /**
     * Touch-path and state signals for the harvest: where the finger went down (it can slide
     * before lifting), contact size and pressure, how many other fingers were down (rollover),
     * and the shift state and keyboard mode the key was pressed in. Rounded to keep lines short.
     */
    private fun touchExtras(
        event: MotionEvent,
        pointer: TouchPointer,
        frame: SpatialCoordinateFrame?,
        upX: Float,
        upY: Float,
    ): Map<String, Any?> {
        fun r(v: Float) = Math.round(v * 10_000f) / 10_000f
        val extras = linkedMapOf<String, Any?>()
        if (frame != null && !pointer.downX.isNaN()) {
            val down = frame.normalize(pointer.downX, pointer.downY)
            extras["x0"] = r(down.x)
            extras["y0"] = r(down.y)
            val travel = kotlin.math.hypot(upX - pointer.downX, upY - pointer.downY)
            extras["mv"] = r(travel / frame.representativeKeyWidth.coerceAtLeast(1f))
        }
        extras["maj"] = Math.round(maxOf(pointer.downTouchMajor, event.getTouchMajor(pointer.index)))
        extras["pr"] = r(pointer.downPressure)
        extras["roll"] = (event.pointerCount - 1).coerceAtLeast(0)
        extras["shift"] = pointer.shiftStateOnDown.name
        extras["mode"] = keyboardManager.activeState.keyboardMode.name
        return extras
    }

    private class TouchPointer : Pointer() {
        var initialKey: TextKey? = null
        var activeKey: TextKey? = null
        var hasTriggeredGestureMove: Boolean = false
        var hasTriggeredLongPress: Boolean = false
        var hasTriggeredMassSelection: Boolean = false
        /** A drag right from Shift became a forward delete; it stays one until the finger lifts. */
        var isShiftForwardDelete: Boolean = false
        /** The shift state before this touch went down, restored after a forward delete from Shift. */
        var shiftStateOnDown: InputShiftState = InputShiftState.UNSHIFTED
        /** A swipe up from Delete that will restore the last swipe deletion on release. */
        var isDeleteUndoArmed: Boolean = false
        /** The touch slid off 123 and types one key of its page where it lifts. */
        var isMomentarySymbols: Boolean = false
        /** The touch went down on 123 and opened its page. */
        var isPageHeld: Boolean = false
        /** Another finger typed while [isPageHeld]. */
        var isPageUsed: Boolean = false
        /** Holding Shift latched Ctrl on this touch, so a slide now works the dial. */
        var isShiftDialEngaged: Boolean = false
        var shiftDialChoice: ShiftDial.Choice? = null
        /** Vertical joystick drag not yet turned into a line move. */
        var joystickYUnits: Int = 0
        var pressedKeyInfo: InputEventDispatcher.PressedKeyInfo? = null
        var downTimeMs: Long = 0L
        /** Where and how the finger first landed, for the harvest's touch-path fields. */
        var downX: Float = Float.NaN
        var downY: Float = Float.NaN
        var downTouchMajor: Float = 0f
        var downPressure: Float = 0f

        override fun reset() {
            super.reset()
            initialKey = null
            activeKey = null
            hasTriggeredGestureMove = false
            hasTriggeredLongPress = false
            hasTriggeredMassSelection = false
            isShiftForwardDelete = false
            shiftStateOnDown = InputShiftState.UNSHIFTED
            isDeleteUndoArmed = false
            isMomentarySymbols = false
            isPageHeld = false
            isPageUsed = false
            isShiftDialEngaged = false
            shiftDialChoice = null
            joystickYUnits = 0
            pressedKeyInfo = null
            downTimeMs = 0L
            downX = Float.NaN
            downY = Float.NaN
            downTouchMajor = 0f
            downPressure = 0f
        }

        override fun toString(): String {
            return "${TouchPointer::class.simpleName} { id=$id, index=$index, initialKey=$initialKey, activeKey=$activeKey }"
        }
    }
}
