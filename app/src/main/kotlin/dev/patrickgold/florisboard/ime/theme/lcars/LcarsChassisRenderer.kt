/*
 * Copyright (C) 2026 The OmniBoard Authors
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

package dev.patrickgold.florisboard.ime.theme.lcars

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.patrickgold.florisboard.ime.theme.FlorisImeUi
import org.florisboard.lib.snygg.Snygg
import org.florisboard.lib.snygg.SnyggAnnotationRule
import org.florisboard.lib.snygg.SnyggElementRule
import org.florisboard.lib.snygg.SnyggSinglePropertySet
import org.florisboard.lib.snygg.SnyggStylesheet
import org.florisboard.lib.snygg.ui.rememberSnyggThemeQuery
import org.florisboard.lib.snygg.value.SnyggDefinedVarValue
import org.florisboard.lib.snygg.value.SnyggDynamicColorValue
import org.florisboard.lib.snygg.value.SnyggStaticColorValue
import kotlin.math.cos
import kotlin.math.sin

/**
 * Converts the pure [LcarsChassisGeometry] to Compose [Path] objects.
 *
 * This is the rendering bridge between the analytic model and the
 * Canvas / drawBehind drawing surface. Paths are built by placing the
 * first segment's start point, then drawing each subsequent segment from
 * where the previous one ended — no gaps or unintended diagonal connectors.
 */
class LcarsChassisPaths(
    val primary: Path,
    val secondary: Path,
    val deck: Path,
    val viewportClip: Path,
)

/** Degrees-to-radians conversion factor. */
private const val DEG_TO_RAD = (Math.PI / 180.0).toFloat()

internal val DefaultLcarsPrimaryRailColor = Color(0xFFFF6B35)
internal val DefaultLcarsDeckColor = Color(0xFF1A1A2E)

/**
 * Resolved platform-independent path descriptors after applying optional physical-pixel snapping
 * to the thin inter-rail channel.
 */
internal data class ResolvedLcarsChassisDescriptors(
    val effectiveChannel: Float,
    val primary: LcarsChassisGeometry.PathDescriptor,
    val secondary: LcarsChassisGeometry.PathDescriptor,
    val deck: LcarsChassisGeometry.PathDescriptor,
    val viewportClip: LcarsChassisGeometry.PathDescriptor,
)

/**
 * Resolves the four chassis [LcarsChassisGeometry.PathDescriptor]s, optionally snapping the thin
 * inter-rail [LcarsChassisGeometry.channel] to a whole physical pixel width at [density] (minimum
 * 1 px when [LcarsChassisGeometry.channel] > 0) and shifting the concentric secondary rail and
 * viewport clip accordingly so G0 endpoint continuity and concentric arc centers are preserved.
 */
internal fun resolveLcarsChassisDescriptors(
    geometry: LcarsChassisGeometry,
    density: Float,
    snapChannelsToPixels: Boolean = true,
): ResolvedLcarsChassisDescriptors {
    val rawChannel = geometry.channel
    val effectiveChannel = if (snapChannelsToPixels && density > 0f && rawChannel > 0f) {
        val snapped = LcarsChassisGeometry.snapToPixel(rawChannel, density)
            .coerceAtLeast(1f / density)
        // Ensure concentric secondary inner radius stays strictly positive even at extreme scales.
        val maxChannel = geometry.primaryInnerRadius - geometry.secondaryThickness - 0.01f
        if (maxChannel > 0f && snapped <= maxChannel) snapped else rawChannel
    } else {
        rawChannel
    }

    if (effectiveChannel == rawChannel) {
        return ResolvedLcarsChassisDescriptors(
            effectiveChannel = rawChannel,
            primary = geometry.primaryRail(),
            secondary = geometry.secondaryRail(),
            deck = geometry.deckPath(),
            viewportClip = geometry.viewportClip(),
        )
    }

    return ResolvedLcarsChassisDescriptors(
        effectiveChannel = effectiveChannel,
        primary = geometry.primaryRail(),
        secondary = buildSnappedSecondaryRail(geometry, effectiveChannel),
        deck = geometry.deckPath(),
        viewportClip = buildSnappedViewportClip(geometry, effectiveChannel),
    )
}

private fun buildSnappedSecondaryRail(
    geometry: LcarsChassisGeometry,
    effectiveChannel: Float,
): LcarsChassisGeometry.PathDescriptor {
    val segs = mutableListOf<LcarsChassisGeometry.Segment>()
    val T = geometry.primaryThickness
    val C = effectiveChannel
    val ST = geometry.secondaryThickness
    val SW = geometry.secondaryShoulderWidth
    val VW = geometry.viewportWidth
    val VH = geometry.viewportHeight
    val cx = geometry.arcCenterX
    val cy = geometry.arcCenterY

    val outerR = geometry.primaryInnerRadius - C
    val innerR = outerR - ST
    val secLeft = geometry.primaryShoulderWidth + C
    val innerArcStartX = cx - innerR

    segs.add(LcarsChassisGeometry.Segment.Line(VW, T + C, cx, T + C))
    segs.add(LcarsChassisGeometry.Segment.Arc(cx, cy, outerR, -90f, -90f))
    segs.add(LcarsChassisGeometry.Segment.Line(T + C, cy, secLeft, cy))
    segs.add(LcarsChassisGeometry.Segment.Line(secLeft, cy, secLeft, VH))
    segs.add(LcarsChassisGeometry.Segment.Line(secLeft, VH, secLeft + SW, VH))
    segs.add(LcarsChassisGeometry.Segment.Line(secLeft + SW, VH, secLeft + SW, cy))
    segs.add(LcarsChassisGeometry.Segment.Line(secLeft + SW, cy, innerArcStartX, cy))
    segs.add(LcarsChassisGeometry.Segment.Arc(cx, cy, innerR, -180f, 90f))
    segs.add(LcarsChassisGeometry.Segment.Line(cx, T + C + ST, VW, T + C + ST))

    return LcarsChassisGeometry.PathDescriptor(segs)
}

private fun buildSnappedViewportClip(
    geometry: LcarsChassisGeometry,
    effectiveChannel: Float,
): LcarsChassisGeometry.PathDescriptor {
    val left = geometry.primaryShoulderWidth + effectiveChannel + geometry.secondaryShoulderWidth
    val top = geometry.primaryThickness + effectiveChannel + geometry.secondaryThickness
    val segs = listOf(
        LcarsChassisGeometry.Segment.Line(geometry.viewportWidth, top, left, top),
        LcarsChassisGeometry.Segment.Line(left, top, left, geometry.viewportHeight),
        LcarsChassisGeometry.Segment.Line(left, geometry.viewportHeight, geometry.viewportWidth, geometry.viewportHeight),
        LcarsChassisGeometry.Segment.Line(geometry.viewportWidth, geometry.viewportHeight, geometry.viewportWidth, top),
    )
    return LcarsChassisGeometry.PathDescriptor(segs)
}

/**
 * Build [LcarsChassisPaths] from a [LcarsChassisGeometry] model.
 *
 * @param geometry              the pure geometry model in logical dp units.
 * @param density               the Compose density for pixel conversion and channel snapping.
 * @param snapChannelsToPixels  if true, snap thin inter-rail channels to integral physical pixels.
 * @param pathFactory           factory for Compose [Path] instances (injectable for JVM tests).
 */
fun LcarsChassisPaths(
    geometry: LcarsChassisGeometry,
    density: Float,
    snapChannelsToPixels: Boolean = false,
    pathFactory: () -> Path = ::Path,
): LcarsChassisPaths {
    fun buildPath(descriptor: LcarsChassisGeometry.PathDescriptor): Path {
        return pathFactory().apply {
            if (descriptor.segments.isEmpty()) return@apply

            // Move to the first segment's start point
            val first = descriptor.segments.first()
            when (first) {
                is LcarsChassisGeometry.Segment.Line -> {
                    moveTo(first.x1 * density, first.y1 * density)
                    lineTo(first.x2 * density, first.y2 * density)
                }
                is LcarsChassisGeometry.Segment.Arc -> {
                    val startAngleRad = first.startAngle * DEG_TO_RAD
                    val sx = first.cx + first.radius * cos(startAngleRad)
                    val sy = first.cy + first.radius * sin(startAngleRad)
                    moveTo(sx * density, sy * density)
                    arcTo(
                        rect = Rect(
                            left = (first.cx - first.radius) * density,
                            top = (first.cy - first.radius) * density,
                            right = (first.cx + first.radius) * density,
                            bottom = (first.cy + first.radius) * density,
                        ),
                        startAngleDegrees = first.startAngle,
                        sweepAngleDegrees = first.sweepAngle,
                        forceMoveTo = false,
                    )
                }
            }

            // Append remaining segments — each starts where the prior ended
            for (i in 1 until descriptor.segments.size) {
                val seg = descriptor.segments[i]
                when (seg) {
                    is LcarsChassisGeometry.Segment.Line -> {
                        lineTo(seg.x2 * density, seg.y2 * density)
                    }
                    is LcarsChassisGeometry.Segment.Arc -> {
                        arcTo(
                            rect = Rect(
                                left = (seg.cx - seg.radius) * density,
                                top = (seg.cy - seg.radius) * density,
                                right = (seg.cx + seg.radius) * density,
                                bottom = (seg.cy + seg.radius) * density,
                            ),
                            startAngleDegrees = seg.startAngle,
                            sweepAngleDegrees = seg.sweepAngle,
                            forceMoveTo = false,
                        )
                    }
                }
            }

            close()
        }
    }

    val descriptors = resolveLcarsChassisDescriptors(
        geometry = geometry,
        density = density,
        snapChannelsToPixels = snapChannelsToPixels,
    )

    return LcarsChassisPaths(
        primary = buildPath(descriptors.primary),
        secondary = buildPath(descriptors.secondary),
        deck = buildPath(descriptors.deck),
        viewportClip = buildPath(descriptors.viewportClip),
    )
}

/**
 * Single-entry cache for [LcarsChassisPaths] keyed by `(geometry, density, snapChannelsToPixels)`.
 *
 * Eliminates per-frame allocation of four Compose [Path] objects inside [DrawScope.drawLcarsChassis]
 * while automatically rebuilding whenever viewport dimensions, module height, display density, or
 * snapping mode change.
 */
class LcarsChassisPathCache(
    private val pathFactory: () -> Path = ::Path,
) {
    private data class CacheKey(
        val geometry: LcarsChassisGeometry,
        val density: Float,
        val snapChannelsToPixels: Boolean,
    )

    private var cachedKey: CacheKey? = null
    private var cachedPaths: LcarsChassisPaths? = null

    var buildCount: Int = 0
        private set

    fun getOrBuild(
        geometry: LcarsChassisGeometry,
        density: Float,
        snapChannelsToPixels: Boolean = true,
    ): LcarsChassisPaths {
        val key = CacheKey(geometry, density, snapChannelsToPixels)
        val existing = cachedPaths
        if (existing != null && cachedKey == key) {
            return existing
        }
        val built = LcarsChassisPaths(
            geometry = geometry,
            density = density,
            snapChannelsToPixels = snapChannelsToPixels,
            pathFactory = pathFactory,
        )
        cachedKey = key
        cachedPaths = built
        buildCount++
        return built
    }

    fun clear() {
        cachedKey = null
        cachedPaths = null
    }
}

@Composable
fun rememberLcarsChassisPathCache(): LcarsChassisPathCache {
    return remember { LcarsChassisPathCache() }
}

@Composable
fun rememberLcarsChassisPaths(
    geometry: LcarsChassisGeometry,
    density: Float,
    snapChannelsToPixels: Boolean = true,
): LcarsChassisPaths {
    return remember(geometry, density, snapChannelsToPixels) {
        LcarsChassisPaths(
            geometry = geometry,
            density = density,
            snapChannelsToPixels = snapChannelsToPixels,
        )
    }
}

/**
 * Draws the LCARS chassis using semantic role colors.
 *
 * @param geometry              the pure geometry model.
 * @param primaryColor          color for the primary (outer) rail.
 * @param secondaryColor        color for the secondary (inner) rail.
 * @param deckColor             color for the keyboard deck.
 * @param strokeWidth           optional stroke width (dp); 0 = fill only.
 * @param snapChannelsToPixels  if true, snap thin channels to physical pixels.
 * @param pathCache             optional [LcarsChassisPathCache] to reuse [Path] instances across frames.
 */
fun DrawScope.drawLcarsChassis(
    geometry: LcarsChassisGeometry,
    primaryColor: Color,
    secondaryColor: Color,
    deckColor: Color,
    strokeWidth: Dp = 0.dp,
    snapChannelsToPixels: Boolean = true,
    pathCache: LcarsChassisPathCache? = null,
) {
    val density = this.density
    if (density <= 0f || !geometry.isValid()) return

    val paths = pathCache?.getOrBuild(
        geometry = geometry,
        density = density,
        snapChannelsToPixels = snapChannelsToPixels,
    ) ?: LcarsChassisPaths(
        geometry = geometry,
        density = density,
        snapChannelsToPixels = snapChannelsToPixels,
    )

    val drawStyle = if (strokeWidth > 0.dp) Stroke(width = strokeWidth.toPx()) else Fill

    // Deck background first (largest, behind everything)
    drawPath(
        path = paths.deck,
        color = deckColor,
        style = drawStyle,
    )

    // Secondary rail
    drawPath(
        path = paths.secondary,
        color = secondaryColor,
        style = drawStyle,
    )

    // Primary rail (on top)
    drawPath(
        path = paths.primary,
        color = primaryColor,
        style = drawStyle,
    )
}

// ── Snygg theme role & capability adapter ─────────────────────────────

/**
 * Pure capability check: returns `true` only when the queried `smartbar-chassis-rail-primary`
 * element explicitly declares a specified, non-transparent background color.
 *
 * Chassis rendering is strictly capability-gated by Snygg role declaration — never by theme ID
 * substring — so classic/raster LCARS themes and standard themes remain 100% untouched.
 */
internal fun hasExplicitLcarsChassisCapability(primaryRailBackground: Color): Boolean {
    return primaryRailBackground.isSpecified && primaryRailBackground.alpha > 0f
}

/**
 * Inspects a [SnyggStylesheet] directly (without Compose runtime) to determine whether any
 * `smartbar-chassis-rail-primary` rule declares a non-transparent background capability.
 */
internal fun SnyggStylesheet.declaresLcarsChassisCapability(): Boolean {
    val defines = (rules[SnyggAnnotationRule.Defines] as? SnyggSinglePropertySet)?.properties.orEmpty()
    for ((rule, propertySet) in rules) {
        if (rule !is SnyggElementRule) continue
        if (rule.elementName != FlorisImeUi.SmartbarChassisRailPrimary.elementName) continue
        val props = (propertySet as? SnyggSinglePropertySet)?.properties ?: continue
        val rawBg = props[Snygg.Background] ?: continue
        val resolved = if (rawBg is SnyggDefinedVarValue) defines[rawBg.key] else rawBg
        when (resolved) {
            is SnyggStaticColorValue -> if (hasExplicitLcarsChassisCapability(resolved.color)) return true
            is SnyggDynamicColorValue -> return true
            else -> Unit
        }
    }
    return false
}

/**
 * Returns `true` when the active Snygg theme explicitly opts into analytic LCARS chassis rendering
 * by declaring a specified, non-transparent background on `smartbar-chassis-rail-primary`.
 */
@Composable
fun rememberLcarsChassisCapability(
    attributes: Map<String, Any> = emptyMap(),
): Boolean {
    val primaryRailStyle = rememberSnyggThemeQuery(
        elementName = FlorisImeUi.SmartbarChassisRailPrimary.elementName,
        attributes = attributes,
    )
    return hasExplicitLcarsChassisCapability(
        primaryRailBackground = primaryRailStyle.background(default = Color.Unspecified),
    )
}

/**
 * Resolved colors for the LCARS chassis from the active Snygg theme.
 *
 * Each field carries a fallback color used when the theme does not define
 * the corresponding secondary/deck chassis role. Fallbacks derive from existing Snygg
 * elements (smartbar, window, keyboard-chassis) so partial declarations remain usable.
 */
data class LcarsChassisThemeColors(
    val primaryRail: Color,
    val secondaryRail: Color,
    val deck: Color,
)

internal fun resolveLcarsChassisThemeColors(
    primaryRailBackground: Color,
    smartbarBackground: Color,
    secondaryRailBackground: Color,
    keyboardChassisBackground: Color,
    windowBackground: Color,
): LcarsChassisThemeColors {
    val primaryRailColor = when {
        primaryRailBackground.isSpecified -> primaryRailBackground
        smartbarBackground.isSpecified -> smartbarBackground
        else -> DefaultLcarsPrimaryRailColor
    }
    val secondaryRailColor = when {
        secondaryRailBackground.isSpecified -> secondaryRailBackground
        else -> primaryRailColor.copy(alpha = primaryRailColor.alpha * 0.6f)
    }
    val deckColor = when {
        keyboardChassisBackground.isSpecified -> keyboardChassisBackground
        windowBackground.isSpecified -> windowBackground
        else -> DefaultLcarsDeckColor
    }
    return LcarsChassisThemeColors(
        primaryRail = primaryRailColor,
        secondaryRail = secondaryRailColor,
        deck = deckColor,
    )
}

/**
 * Resolves LCARS chassis colors from the active Snygg theme.
 *
 * Queries the active Snygg theme for the following element roles, with
 * ordered fallbacks:
 *
 * - `smartbar-chassis-rail-primary`   → `smartbar` background fallback
 * - `smartbar-chassis-rail-secondary` → `primaryRail` with 0.6× alpha fallback
 * - `keyboard-chassis`                → `window` background fallback
 *
 * @param attributes Snygg query attributes (mode, shift state, etc.)
 */
@Composable
fun rememberLcarsChassisThemeColors(
    attributes: Map<String, Any> = emptyMap(),
): LcarsChassisThemeColors {
    val primaryRailStyle = rememberSnyggThemeQuery(
        elementName = FlorisImeUi.SmartbarChassisRailPrimary.elementName,
        attributes = attributes,
    )
    val smartbarStyle = rememberSnyggThemeQuery(
        elementName = FlorisImeUi.Smartbar.elementName,
        attributes = attributes,
    )
    val secondaryRailStyle = rememberSnyggThemeQuery(
        elementName = FlorisImeUi.SmartbarChassisRailSecondary.elementName,
        attributes = attributes,
    )
    val deckStyle = rememberSnyggThemeQuery(
        elementName = FlorisImeUi.KeyboardChassis.elementName,
        attributes = attributes,
    )
    val windowStyle = rememberSnyggThemeQuery(
        elementName = FlorisImeUi.Window.elementName,
        attributes = attributes,
    )

    return resolveLcarsChassisThemeColors(
        primaryRailBackground = primaryRailStyle.background(default = Color.Unspecified),
        smartbarBackground = smartbarStyle.background(default = Color.Unspecified),
        secondaryRailBackground = secondaryRailStyle.background(default = Color.Unspecified),
        keyboardChassisBackground = deckStyle.background(default = Color.Unspecified),
        windowBackground = windowStyle.background(default = Color.Unspecified),
    )
}
