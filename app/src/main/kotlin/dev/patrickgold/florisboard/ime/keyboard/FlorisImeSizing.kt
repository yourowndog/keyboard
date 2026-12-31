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

package dev.patrickgold.florisboard.ime.keyboard

import android.content.Context
import android.content.res.Resources
import android.os.Build
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsCompat
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.ime.keyboard.geometry.GeometryOrientation
import dev.patrickgold.florisboard.ime.keyboard.geometry.TextKeyboardGeometryBridge
import dev.patrickgold.florisboard.ime.keyboard.geometry.rememberGeometryPreferences
import dev.patrickgold.florisboard.ime.smartbar.ExtendedActionsPlacement
import dev.patrickgold.florisboard.ime.smartbar.SmartbarLayout
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullGeometry
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullSizes
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.florisboard.lib.observeAsTransformingState
import dev.patrickgold.florisboard.lib.util.ViewUtils
import dev.patrickgold.jetpref.datastore.model.observeAsState
import org.florisboard.lib.android.AndroidVersion
import org.florisboard.lib.android.isOrientationLandscape

private val LocalKeyboardRowBaseHeight = staticCompositionLocalOf { 65.dp }
private val LocalSmartbarHeight = staticCompositionLocalOf { 40.dp }

object FlorisImeSizing {
    val keyboardRowBaseHeight: Dp
        @Composable
        @ReadOnlyComposable
        get() = LocalKeyboardRowBaseHeight.current

    val smartbarHeight: Dp
        @Composable
        @ReadOnlyComposable
        get() = LocalSmartbarHeight.current

    /**
     * The keyboard frame's height, taken from the same solve that places the keys.
     *
     * There is no frame arithmetic here any more. `TextKeyboardGeometryBridge` is asked for the
     * intrinsic height of the very rows the layout is about to place, under the very preferences it
     * is about to place them with, so the frame and its contents cannot disagree about how tall a
     * utility row is or how many gaps there are.
     */
    @Composable
    fun keyboardUiHeight(): Dp {
        val configuration = LocalConfiguration.current
        val context = LocalContext.current
        val keyboardManager by context.keyboardManager()
        // Which rows decide this window's height is declared per mode by KeyboardFrameGroup and
        // resolved in KeyboardManager, which is the only place able to compute the text-entry
        // group's reference surface. No mode test survives here, and no cast: the frame reference
        // is already a TextKeyboard.
        val keyboard by keyboardManager.frameReferenceKeyboard.collectAsState()
        // Everything in this function is in dp, including the geometry preferences, so the solved
        // frame height is a dp value directly.
        val geometryPrefs = rememberGeometryPreferences(
            rowBaseHeight = keyboardRowBaseHeight.value.toDouble(),
            convertLength = { it.toDouble() },
        )
        val orientation = if (configuration.isOrientationLandscape()) {
            GeometryOrientation.LANDSCAPE
        } else {
            GeometryOrientation.PORTRAIT
        }
        val solvedHeight = remember(keyboard, geometryPrefs, configuration.screenWidthDp, orientation) {
            keyboard?.let {
                TextKeyboardGeometryBridge.frameHeight(
                    keyboard = it,
                    prefs = geometryPrefs,
                    availableWidth = configuration.screenWidthDp.toDouble(),
                    orientation = orientation,
                )
            }
        }
        // The hull places its own keys, by the same settings, on a sheet that is measured in smart bars.
        val hullHeight = remember(keyboard, geometryPrefs, configuration.screenWidthDp) {
            keyboard?.let { HullGeometry.planOf(it, isTerminal = false, HullSizes.of(geometryPrefs, configuration.screenWidthDp.toDouble(), HullGeometry.barPerRow(it))) }
                ?.sheet?.keysPerBar
        }
        if (hullHeight != null) return smartbarHeight * hullHeight
        // A sentinel keyboard has no rows to measure, and before the first evaluator update there is
        // no keyboard at all. Four canonical rows is what the loading and editing placeholders
        // occupy, and is the height the window has always reserved for them.
        return (solvedHeight?.toFloat() ?: (keyboardRowBaseHeight.value * FALLBACK_ROW_COUNT)).dp
    }

    /** How high the smart bar is for a base row of 1, by the board that decides this window's height. */
    @Composable
    internal fun smartbarPerRow(): Float {
        val keyboardManager by LocalContext.current.keyboardManager()
        val keyboard by keyboardManager.frameReferenceKeyboard.collectAsState()
        return remember(keyboard) { keyboard?.takeIf(HullGeometry::isHull)?.let(HullGeometry::barPerRow) ?: 0.753f }
    }

    /** Rows reserved for a keyboard that declares none, so the window never collapses to nothing. */
    private const val FALLBACK_ROW_COUNT = 4

    @Composable
    fun smartbarUiHeight(): Dp {
        val prefs by FlorisPreferenceStore
        val smartbarEnabled by prefs.smartbar.enabled.observeAsState()
        val smartbarLayout by prefs.smartbar.layout.observeAsState()
        val extendedActionsExpanded by prefs.smartbar.extendedActionsExpanded.observeAsState()
        val extendedActionsPlacement by prefs.smartbar.extendedActionsPlacement.observeAsState()
        val height =
            if (smartbarEnabled) {
                if (smartbarLayout == SmartbarLayout.SUGGESTIONS_ACTIONS_EXTENDED && extendedActionsExpanded &&
                    extendedActionsPlacement != ExtendedActionsPlacement.OVERLAY_APP_UI) {
                    smartbarHeight * 2
                } else {
                    smartbarHeight
                }
            } else {
                0.dp
            }
        return height
    }

    @Composable
    fun imeUiHeight(): Dp {
        return keyboardUiHeight() + smartbarUiHeight()
    }

    object Static {
        var keyboardRowBaseHeightPx: Int = 0

        var smartbarHeightPx: Int = 0
    }
}

@Composable
fun ProvideKeyboardRowBaseHeight(content: @Composable () -> Unit) {
    val prefs by FlorisPreferenceStore
    val resources = LocalContext.current.resources
    val configuration = LocalConfiguration.current

    // Keyboard height is profile-scoped as of Stage 04: a six-row Coding keyboard wants a different
    // height from prose. One-handed mode below stays global — it describes how the device is being
    // held, not which keyboard is showing.
    val activeProfileId by prefs.keyboard.activeProfileId.observeAsState()
    val profile = prefs.keyboard.profile(KeyboardProfile.fromId(activeProfileId))

    val heightFactorPortrait by profile.heightFactorPortrait.observeAsTransformingState { it.toFloat() / 100f }
    val heightFactorLandscape by profile.heightFactorLandscape.observeAsTransformingState { it.toFloat() / 100f }
    val oneHandedMode by prefs.keyboard.oneHandedModeEnabled.observeAsState()
    val oneHandedModeScaleFactor by prefs.keyboard.oneHandedModeScaleFactor.observeAsTransformingState { it.toFloat() / 100f }

    // Only set systemBarHeights on api 35 or later because https://developer.android.com/about/versions/15/behavior-changes-15#stable-configuration
    val systemBarHeights = if (AndroidVersion.ATLEAST_API35_V) {
        systemBarHeights()
    } else {
        0
    }
    val baseRowHeight = remember(
        configuration, resources, heightFactorPortrait, heightFactorLandscape,
        oneHandedMode, oneHandedModeScaleFactor, systemBarHeights,
    ) {
        calcInputViewHeight(resources, systemBarHeights) * when {
            configuration.isOrientationLandscape() -> heightFactorLandscape
            else -> heightFactorPortrait * (if (oneHandedMode) oneHandedModeScaleFactor else 1f)
        }
    }
    val smartbarHeight = baseRowHeight * FlorisImeSizing.smartbarPerRow()

    SideEffect {
        FlorisImeSizing.Static.keyboardRowBaseHeightPx = baseRowHeight.toInt()
        FlorisImeSizing.Static.smartbarHeightPx = smartbarHeight.toInt()
    }

    CompositionLocalProvider(
        LocalKeyboardRowBaseHeight provides ViewUtils.px2dp(baseRowHeight).dp,
        LocalSmartbarHeight provides ViewUtils.px2dp(smartbarHeight).dp,
    ) {
        content()
    }
}

@RequiresApi(Build.VERSION_CODES.R)
@Composable
fun systemBarHeights(): Int {
    val view = LocalView.current
    val context = LocalContext.current

    // Get the navigationBarHeight
    val insets = WindowInsetsCompat.toWindowInsetsCompat(view.rootWindowInsets)
    val navigationBarHeight = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom

    // Use windowManager because the IME ui does not have statusBars insets
    val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    val metrics = windowManager.currentWindowMetrics
    val statusBarHeight = metrics.windowInsets.getInsets(WindowInsetsCompat.Type.statusBars()).top

    return navigationBarHeight + statusBarHeight
}

/**
 * Calculates the input view height based on the current screen dimensions and the auto
 * selected dimension values.
 *
 * This method and the fraction values have been inspired by [OpenBoard](https://github.com/dslul/openboard)
 * but are not 1:1 the same. This implementation differs from the
 * [original](https://github.com/dslul/openboard/blob/90ae4c8aec034a8935e1fd02b441be25c7dba6ce/app/src/main/java/org/dslul/openboard/inputmethod/latin/utils/ResourceUtils.java)
 * by calculating the average of the min and max height values, then taking at least the input
 * view base height and return this resulting value.
 */
private fun calcInputViewHeight(resources: Resources, systemBarHeights: Int): Float {
    val dm = resources.displayMetrics
    val height = dm.heightPixels - systemBarHeights
    val width = dm.widthPixels
    val minBaseSize = when {
        resources.configuration.isOrientationLandscape() -> resources.getFraction(
            R.fraction.inputView_minHeightFraction, height, height
        )
        else -> resources.getFraction(
            R.fraction.inputView_minHeightFraction, width, width
        )
    }
    val maxBaseSize = resources.getFraction(
        R.fraction.inputView_maxHeightFraction, height, height
    )
    return ((minBaseSize + maxBaseSize) / 2.0f).coerceAtLeast(
        resources.getDimension(R.dimen.inputView_baseHeight)
    ) * 0.21f
}
