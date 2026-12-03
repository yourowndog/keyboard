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

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import dev.patrickgold.florisboard.ime.theme.FlorisImeUi
import org.florisboard.lib.snygg.SnyggStylesheet
import java.io.File
import java.lang.reflect.Proxy
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LcarsChassisRendererContractTest {

    private val epsilon = 0.02f
    private val alphaTolerance = 1f / 255f
    private val degToRad = (Math.PI / 180.0).toFloat()

    private val repoRoot: File by lazy {
        val workingDirectory = System.getProperty("user.dir") ?: error("Missing user.dir")
        generateSequence(File(workingDirectory).absoluteFile) { it.parentFile }
            .first { File(it, "app/src/main/kotlin").isDirectory }
    }

    private class RecordedPathOps {
        var moveCount = 0
        var lineCount = 0
        var arcCount = 0
        var closeCount = 0
    }

    /**
     * Dynamic JVM proxy for Compose [Path] so [LcarsChassisPaths] and [LcarsChassisPathCache]
     * can be exercised on plain JVM unit tests without `android.graphics.Path` stubs.
     */
    private fun proxyPath(ops: RecordedPathOps = RecordedPathOps()): Path {
        return Proxy.newProxyInstance(
            Path::class.java.classLoader,
            arrayOf(Path::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "moveTo" -> {
                    ops.moveCount++
                    Unit
                }
                "lineTo" -> {
                    ops.lineCount++
                    Unit
                }
                "arcTo" -> {
                    ops.arcCount++
                    Unit
                }
                "close" -> {
                    ops.closeCount++
                    Unit
                }
                "isEmpty", "isConvex" -> false
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.get(0)
                "toString" -> "TestProxyPath(${System.identityHashCode(proxy)})"
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Integer.TYPE -> 0
                    java.lang.Float.TYPE -> 0f
                    else -> null
                }
            }
        } as Path
    }

    @Test
    fun `path cache reuses built paths on matching key and invalidates on geometry, density, or snap changes`() {
        val recordedOps = mutableListOf<RecordedPathOps>()
        val cache = LcarsChassisPathCache(
            pathFactory = {
                val ops = RecordedPathOps()
                recordedOps.add(ops)
                proxyPath(ops)
            },
        )
        val geomA = LcarsChassisGeometry(viewportWidth = 1080f, viewportHeight = 800f, moduleHeight = 64f)
        val geomB = LcarsChassisGeometry(viewportWidth = 1080f, viewportHeight = 840f, moduleHeight = 64f)

        val first = cache.getOrBuild(geomA, density = 2.625f, snapChannelsToPixels = true)
        assertEquals(1, cache.buildCount, "initial miss builds once")
        assertEquals(4, recordedOps.size, "one build creates exactly 4 Path instances")
        assertTrue(recordedOps.all { it.moveCount == 1 && it.closeCount == 1 }, "every chassis path moves once and closes")

        val hit = cache.getOrBuild(geomA, density = 2.625f, snapChannelsToPixels = true)
        assertSame(first, hit, "identical key must return cached LcarsChassisPaths")
        assertSame(first.primary, hit.primary)
        assertSame(first.secondary, hit.secondary)
        assertSame(first.deck, hit.deck)
        assertSame(first.viewportClip, hit.viewportClip)
        assertEquals(1, cache.buildCount, "cache hit must not allocate new paths")
        assertEquals(4, recordedOps.size)

        // Invalidate on geometry change
        val onGeomChange = cache.getOrBuild(geomB, density = 2.625f, snapChannelsToPixels = true)
        assertNotSame(first, onGeomChange)
        assertEquals(2, cache.buildCount)

        // Invalidate on density change
        val onDensityChange = cache.getOrBuild(geomB, density = 3.0f, snapChannelsToPixels = true)
        assertNotSame(onGeomChange, onDensityChange)
        assertEquals(3, cache.buildCount)

        // Invalidate on snapChannelsToPixels toggle
        val onSnapChange = cache.getOrBuild(geomB, density = 3.0f, snapChannelsToPixels = false)
        assertNotSame(onDensityChange, onSnapChange)
        assertEquals(4, cache.buildCount)

        // Explicit clear forces rebuild even with identical key
        cache.clear()
        val afterClear = cache.getOrBuild(geomB, density = 3.0f, snapChannelsToPixels = false)
        assertNotSame(onSnapChange, afterClear)
        assertEquals(5, cache.buildCount)
    }

    @Test
    fun `resolveLcarsChassisDescriptors snaps subpixel channel and shifts secondary rail and viewport clip continuously`() {
        // At H=28dp, channel = 28 * 0.011 = 0.308dp. On 2.625x density, 0.308 * 2.625 = 0.8085px (< 1.5px),
        // which snaps to 1.0px = 1 / 2.625 = 0.38095dp.
        val geom = LcarsChassisGeometry(viewportWidth = 480f, viewportHeight = 320f, moduleHeight = 28f)
        val density = 2.625f

        val unsnapped = resolveLcarsChassisDescriptors(geom, density = density, snapChannelsToPixels = false)
        val snapped = resolveLcarsChassisDescriptors(geom, density = density, snapChannelsToPixels = true)

        assertEquals(geom.channel, unsnapped.effectiveChannel, 0.001f)
        assertEquals(1f / density, snapped.effectiveChannel, 0.001f)
        assertNotEquals(unsnapped.effectiveChannel, snapped.effectiveChannel)

        // Secondary rail top edge must shift from T + rawChannel to T + effectiveChannel
        val snappedFirstLine = snapped.secondary.segments.first() as LcarsChassisGeometry.Segment.Line
        assertEquals(geom.primaryThickness + snapped.effectiveChannel, snappedFirstLine.y1, 0.001f)

        // Secondary arcs remain concentric with primary arcs at (arcCenterX, arcCenterY)
        val snappedArcs = snapped.secondary.segments.filterIsInstance<LcarsChassisGeometry.Segment.Arc>()
        assertEquals(2, snappedArcs.size)
        assertEquals(geom.primaryInnerRadius - snapped.effectiveChannel, snappedArcs[0].radius, 0.001f)
        assertEquals(
            geom.primaryInnerRadius - snapped.effectiveChannel - geom.secondaryThickness,
            snappedArcs[1].radius,
            0.001f,
        )

        // Viewport clip shifts to match snapped channel
        assertEquals(
            geom.primaryShoulderWidth + snapped.effectiveChannel + geom.secondaryShoulderWidth,
            snapped.viewportClip.bounds.minX,
            0.001f,
        )
        assertEquals(
            geom.primaryThickness + snapped.effectiveChannel + geom.secondaryThickness,
            snapped.viewportClip.bounds.minY,
            0.001f,
        )

        // Every snapped path must preserve strict G0 segment continuity
        assertContinuous(snapped.primary, "primary")
        assertContinuous(snapped.secondary, "secondary")
        assertContinuous(snapped.deck, "deck")
        assertContinuous(snapped.viewportClip, "viewportClip")
    }

    @Test
    fun `resolveLcarsChassisDescriptors coerces sub-half-pixel channel at 1x density to at least 1 pixel`() {
        // At H=32dp on 1.0x density, raw channel = 0.352px (< 0.5px); must coerce to 1px rather than collapsing to 0.
        val geom = LcarsChassisGeometry(viewportWidth = 480f, viewportHeight = 320f, moduleHeight = 32f)
        val snapped = resolveLcarsChassisDescriptors(geom, density = 1.0f, snapChannelsToPixels = true)
        assertEquals(1.0f, snapped.effectiveChannel, 0.001f)
        assertContinuous(snapped.secondary, "secondary@1x")
    }

    @Test
    fun `chassis capability is gated strictly by smartbar-chassis-rail-primary role and never by theme ID`() {
        assertFalse(hasExplicitLcarsChassisCapability(Color.Unspecified))
        assertFalse(hasExplicitLcarsChassisCapability(Color.Transparent))
        assertTrue(hasExplicitLcarsChassisCapability(Color(0xFFFF6B35)))

        // Opt-in stylesheet via @defines var
        val optInStylesheet = SnyggStylesheet.v2 {
            defines {
                "--lcars-rail" to rgbaColor(255, 107, 53)
            }
            FlorisImeUi.SmartbarChassisRailPrimary.elementName {
                "background" to `var`("--lcars-rail")
            }
        }
        assertTrue(optInStylesheet.declaresLcarsChassisCapability())

        // Transparent rail explicitly disables capability
        val transparentRailStylesheet = SnyggStylesheet.v2 {
            FlorisImeUi.SmartbarChassisRailPrimary.elementName {
                "background" to rgbaColor(255, 107, 53, 0f)
            }
        }
        assertFalse(transparentRailStylesheet.declaresLcarsChassisCapability())

        // Every currently bundled theme (including lcars_jefferies, lcars_neon, etc.) lacks the opt-in
        // role and therefore remains 100% on baseline rendering.
        val themesDir = File(repoRoot, "app/src/main/assets/ime/theme")
        val bundledStylesheets = themesDir.walkTopDown()
            .filter { it.isFile && it.parentFile?.name == "stylesheets" && it.extension == "json" }
            .sortedBy { it.name }
            .toList()
        assertTrue(bundledStylesheets.isNotEmpty(), "Expected bundled stylesheets in assets")
        assertTrue(
            bundledStylesheets.any { it.name.contains("lcars") },
            "Expected LCARS stylesheets in bundled assets",
        )
        for (file in bundledStylesheets) {
            val parsed = SnyggStylesheet.fromJson(file.readText()).getOrThrow()
            assertFalse(
                parsed.declaresLcarsChassisCapability(),
                "Bundled theme ${file.name} should not implicitly enable analytic chassis without opting in",
            )
        }

        // Guard TextInputLayout.kt against regressing to theme-ID substring checks.
        val textInputSource = File(
            repoRoot,
            "app/src/main/kotlin/dev/patrickgold/florisboard/ime/text/TextInputLayout.kt",
        ).readText()
        assertFalse(
            textInputSource.contains("""contains("lcars"""", ignoreCase = true),
            "TextInputLayout.kt must never gate chassis rendering on theme ID substring",
        )
        assertTrue(
            textInputSource.contains("KeyboardBackdrop("),
            "TextInputLayout.kt must preserve KeyboardBackdrop",
        )
    }

    @Test
    fun `theme color resolution follows primary, secondary, and deck fallback hierarchy`() {
        val explicitPrimary = Color(0xFFFF9900)
        val explicitSecondary = Color(0xFFCC6699)
        val explicitDeck = Color(0xFF0A0E17)
        val smartbarFallback = Color(0xFF336699)
        val windowFallback = Color(0xFF111827)

        // 1. All roles explicitly specified
        val fullExplicit = resolveLcarsChassisThemeColors(
            primaryRailBackground = explicitPrimary,
            smartbarBackground = smartbarFallback,
            secondaryRailBackground = explicitSecondary,
            keyboardChassisBackground = explicitDeck,
            windowBackground = windowFallback,
        )
        assertEquals(explicitPrimary, fullExplicit.primaryRail)
        assertEquals(explicitSecondary, fullExplicit.secondaryRail)
        assertEquals(explicitDeck, fullExplicit.deck)

        // 2. Fallbacks to smartbar, 0.6x primary alpha, and window
        val fromFallbacks = resolveLcarsChassisThemeColors(
            primaryRailBackground = Color.Unspecified,
            smartbarBackground = smartbarFallback,
            secondaryRailBackground = Color.Unspecified,
            keyboardChassisBackground = Color.Unspecified,
            windowBackground = windowFallback,
        )
        assertEquals(smartbarFallback, fromFallbacks.primaryRail)
        assertEquals(0.6f, fromFallbacks.secondaryRail.alpha, alphaTolerance)
        assertEquals(smartbarFallback.red, fromFallbacks.secondaryRail.red, alphaTolerance)
        assertEquals(windowFallback, fromFallbacks.deck)

        // 3. Ultimate defaults when all queried backgrounds are Unspecified
        val ultimateDefaults = resolveLcarsChassisThemeColors(
            primaryRailBackground = Color.Unspecified,
            smartbarBackground = Color.Unspecified,
            secondaryRailBackground = Color.Unspecified,
            keyboardChassisBackground = Color.Unspecified,
            windowBackground = Color.Unspecified,
        )
        assertEquals(DefaultLcarsPrimaryRailColor, ultimateDefaults.primaryRail)
        assertEquals(DefaultLcarsDeckColor, ultimateDefaults.deck)
    }

    private fun assertContinuous(descriptor: LcarsChassisGeometry.PathDescriptor, label: String) {
        val segs = descriptor.segments
        for (i in 0 until segs.size - 1) {
            val (ex, ey) = endpoint(segs[i])
            val (sx, sy) = startpoint(segs[i + 1])
            assertTrue(
                abs(ex - sx) <= epsilon && abs(ey - sy) <= epsilon,
                "$label discontinuity between segment $i ($ex, $ey) and ${i + 1} ($sx, $sy)",
            )
        }
    }

    private fun startpoint(seg: LcarsChassisGeometry.Segment): Pair<Float, Float> = when (seg) {
        is LcarsChassisGeometry.Segment.Line -> seg.x1 to seg.y1
        is LcarsChassisGeometry.Segment.Arc -> {
            val rad = seg.startAngle * degToRad
            (seg.cx + seg.radius * cos(rad)) to (seg.cy + seg.radius * sin(rad))
        }
    }

    private fun endpoint(seg: LcarsChassisGeometry.Segment): Pair<Float, Float> = when (seg) {
        is LcarsChassisGeometry.Segment.Line -> seg.x2 to seg.y2
        is LcarsChassisGeometry.Segment.Arc -> {
            val rad = (seg.startAngle + seg.sweepAngle) * degToRad
            (seg.cx + seg.radius * cos(rad)) to (seg.cy + seg.radius * sin(rad))
        }
    }
}
