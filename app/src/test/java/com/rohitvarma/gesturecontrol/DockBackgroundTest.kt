package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DockBackgroundTest {
    private val density = 2.625f

    @Test
    fun innerLiveWallpaperDirectsSetupToAnExistingCoverPhoto() {
        val reason = dockLiveWallpaperStatus(DockStatus.OFF, true, 5) { true }
        assertEquals(DockStatus.USE_COVER_SCREEN, reason)
        assertTrue(reason.keepWhileOff)
        val stored = mutableMapOf<String, Any>()
        val prefs = preferences(stored)
        DockBackgroundPreferences.setStatus(prefs, reason)
        assertEquals(reason, DockBackgroundPreferences.status(prefs))
    }

    @Test
    fun noCoverPhotoOrAnUnreadableCoverDoesNotSuggestFolding() {
        assertEquals(DockStatus.LIVE_WALLPAPER, dockLiveWallpaperStatus(DockStatus.OFF, true, 5) { false })
        assertEquals(DockStatus.LIVE_WALLPAPER, dockLiveWallpaperStatus(DockStatus.OFF, true, 5) {
            throw SecurityException("Cover wallpaper unavailable")
        })
    }

    @Test
    fun replacingAnActiveDockKeepsItsExplanationWithoutQueryingTheCover() {
        var queried = false
        val reason = dockLiveWallpaperStatus(DockStatus.ON, true, 5) { queried = true; true }
        assertEquals(DockStatus.TURNED_OFF_LIVE, reason)
        assertTrue(reason.keepWhileOff)
        assertFalse(queried)
    }

    @Test
    fun otherPhonesAndCoverSetupNeverProbeOrRecommendAnotherScreen() {
        for ((samsung, which) in listOf(false to 1, false to 5, false to 17, true to 1, true to 17)) {
            var queried = false
            assertEquals(DockStatus.LIVE_WALLPAPER,
                dockLiveWallpaperStatus(DockStatus.OFF, samsung, which) { queried = true; true })
            assertFalse(queried)
        }
        assertTrue(DockStatus.LIVE_WALLPAPER.keepWhileOff)
        assertTrue(DockStatus.REPLACED_REPEATEDLY.keepWhileOff)
        assertFalse(DockStatus.ON.keepWhileOff)
        assertFalse(DockStatus.WORKING.keepWhileOff)
    }

    @Test
    fun dialsAndPresetsAreConsistent() {
        val keys = mutableSetOf<String>()
        DockLook.entries.forEach { look ->
            assertTrue(look.name, look.dials.isNotEmpty())
            assertTrue(look.name, look.presets.size >= 2)
            look.dials.forEach { spec ->
                val name = "${look.name}.${spec.dial}"
                assertTrue(name, keys.add(spec.key(look)))
                assertTrue(name, spec.default in spec.min..spec.max)
                assertTrue(name, spec.hint.isNotBlank() && spec.hint.length <= 80 && !spec.hint.endsWith("."))
            }
            // Reach, Roundness and Cover the Google bar only mean something for a panel.
            val hasPanelDials = look.dials.any { it.dial == DockDial.REACH || it.dial == DockDial.ROUNDNESS }
            assertEquals(look.name, look.panel, hasPanelDials)
            look.presets.forEach { preset ->
                preset.values.forEach { (dial, value) ->
                    val spec = look.dials.firstOrNull { it.dial == dial }
                    assertNotNull("${look.name} ${preset.displayName} sets $dial it doesn't have", spec)
                    assertTrue("${look.name} ${preset.displayName} $dial", value in spec!!.min..spec.max)
                }
            }
            // Every dial for something that moves or reacts reaches 0 (nothing moves or reacts).
            look.dials.filter { it.dial == DockDial.MOTION || it.dial == DockDial.FINGER }.forEach {
                assertEquals("${look.name}.${it.dial}", 0, it.min)
            }
        }
    }

    @Test
    fun everyLookHasOpacityAndPanelsTheRestOfShape() {
        DockLook.entries.forEach { look ->
            val dials = look.dials.map { it.dial }
            assertTrue(look.name, DockDial.OPACITY in dials)
            assertEquals(look.name, look.panel, DockDial.BLUR in dials && DockDial.REACH_Y in dials)
            // Today's look until the dials are moved; Custom pane starts frosted, as Good Lock's does.
            if (look != DockLook.CUSTOM_PANE) {
                assertEquals(100, look.dials.first { it.dial == DockDial.OPACITY }.default)
                look.dials.firstOrNull { it.dial == DockDial.BLUR }?.let { assertEquals(0, it.default) }
            }
            look.presets.forEach { preset -> assertTrue(preset.values.keys.none { it.shape }) }
        }
    }

    @Test
    fun topAndBottomPaddingStartsWhereReachWasAndPresetsLeaveShape() {
        val stored = mutableMapOf<String, Any>()
        val prefs = preferences(stored)
        val look = DockLook.FROST_SLAB
        fun spec(dial: DockDial) = look.dials.first { it.dial == dial }
        stored[spec(DockDial.REACH).key(look)] = 160
        assertEquals(160, DockBackgroundPreferences.read(prefs).tunings.getValue(look).percent(DockDial.REACH_Y))
        stored[spec(DockDial.REACH_Y).key(look)] = 40
        stored[spec(DockDial.OPACITY).key(look)] = 55
        DockBackgroundPreferences.applyPreset(prefs, look, look.presets[1])
        val tuning = DockBackgroundPreferences.read(prefs).tunings.getValue(look)
        assertEquals(listOf(160, 40, 55), listOf(DockDial.REACH, DockDial.REACH_Y, DockDial.OPACITY).map(tuning::percent))
        assertEquals(15, tuning.percent(DockDial.TINT))
        // Side and top padding move the panel's edges on their own.
        val geometry = DockGeometry.fallback(1080, 2410, density)
        val panel = dockPanel(geometry, look, tuning, coverSearchBar = false, density)
        assertEquals(geometry.iconRadius + 10f * density * 0.4f, panel.halfHeight, 0.01f)
    }

    @Test
    fun customPaneKeepsItsTextureAndDefaultsToTheFirstDarkOne() {
        val stored = mutableMapOf<String, Any>()
        val prefs = preferences(stored)
        assertEquals(DockPaneFill(), DockBackgroundPreferences.read(prefs).pane)
        stored[DockBackgroundPreferences.KEY_PANE_KIND] = "texture"
        stored[DockBackgroundPreferences.KEY_PANE_TEXTURE] = "pearl"
        val pane = DockBackgroundPreferences.read(prefs).pane
        assertEquals(DockPaneKind.TEXTURE, pane.kind)
        assertEquals(DockPaneTexture.PEARL, pane.texture)
        stored[DockBackgroundPreferences.KEY_PANE_TEXTURE] = "retired"
        assertEquals(DockPaneTexture.MIDNIGHT_QUILT, DockBackgroundPreferences.read(prefs).pane.texture)
        // The shader picks a texture by its place in the list.
        assertEquals(11, DockPaneTexture.entries.size)
    }

    private fun preferences(stored: MutableMap<String, Any>): SharedPreferences {
        val editor = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "putInt", "putString" -> { stored[args[0] as String] = args[1]; proxy }
                "apply" -> null
                else -> error("Unexpected preference edit: ${method.name}")
            }
        } as SharedPreferences.Editor
        return Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getInt", "getBoolean", "getString" -> stored[args[0]] ?: args[1]
                "edit" -> editor
                else -> error("Unexpected preference read: ${method.name}")
            }
        } as SharedPreferences
    }

    /** The Pixel 11 Pro's home screen as its launcher reports it (2026-10-05). */
    private fun pixelButtons(): Pair<List<DockRect>, List<String>> {
        val buttons = mutableListOf<DockRect>()
        val labels = mutableListOf<String>()
        val xs = listOf(57f, 261f, 465f, 669f, 873f)
        // Two rows of labelled workspace icons.
        for ((row, top) in listOf(1338f, 1617f).withIndex()) {
            xs.forEachIndexed { i, left ->
                buttons += DockRect(left, top, left + 150f, top + 210f)
                labels += "Row$row App$i"
            }
        }
        // The dock: unlabelled cells.
        listOf("Phone", "Messages", "Chrome", "Camera", "Photos").forEachIndexed { i, label ->
            buttons += DockRect(xs[i], 1938f, xs[i] + 150f, 2107f)
            labels += label
        }
        // The Google bar under it, with its own icon-sized buttons inside (read on the phone,
        // 2026-10-05: taken for the dock until buttons inside a bar were left out).
        buttons += DockRect(63f, 2144f, 1017f, 2291f)
        labels += "Search"
        listOf(63f, 640f, 760f, 878f).forEachIndexed { i, left ->
            buttons += DockRect(left, 2144f, left + 139f, 2291f)
            labels += "Bar button $i"
        }
        buttons += DockRect(48f, 430f, 1032f, 900f)
        labels += "Widget"
        return buttons to labels
    }

    @Test
    fun findsThePixelDockAndSearchBar() {
        val (buttons, labels) = pixelButtons()
        val (geometry, dockLabels) = DockGeometry.findDock(buttons, labels, 1080, 2410, density)!!
        assertEquals(listOf("Phone", "Messages", "Chrome", "Camera", "Photos"), dockLabels)
        assertEquals(listOf(132f, 336f, 540f, 744f, 948f), geometry.iconCentersX)
        assertEquals(2022.5f, geometry.iconCenterY, 0.01f)
        assertEquals(69f, geometry.iconRadius, 0.01f)
        assertEquals(DockRect(63f, 2144f, 1017f, 2291f), geometry.searchBar)
    }

    @Test
    fun noDockWithoutARowOfIcons() {
        val one = listOf(DockRect(57f, 1938f, 207f, 2107f))
        assertNull(DockGeometry.findDock(one, listOf("Phone"), 1080, 2410, density))
        val high = listOf(DockRect(57f, 300f, 207f, 450f), DockRect(261f, 300f, 411f, 450f))
        assertNull(DockGeometry.findDock(high, listOf("A", "B"), 1080, 2410, density))
    }

    @Test
    fun geometrySurvivesBeingSaved() {
        val (buttons, labels) = pixelButtons()
        val found = DockGeometry.findDock(buttons, labels, 1080, 2410, density)!!.first
            .copy(packages = listOf("a.b", "", "c.d", "e", "f"), glowColours = listOf(1, 0, -16776961, 4, 5))
        assertEquals(found, DockGeometry.decode(found.encode()))
        assertNull(DockGeometry.decode("nonsense"))
    }

    @Test
    fun panelStaysOnScreenAndCanCoverTheSearchBar() {
        val geometry = DockGeometry.findDock(pixelButtons().first, pixelButtons().second, 1080, 2410, density)!!.first
        val tuning = DockTuning(DockLook.FROST_SLAB, mapOf(DockDial.REACH to 200, DockDial.ROUNDNESS to 100))
        val panel = dockPanel(geometry, DockLook.FROST_SLAB, tuning, coverSearchBar = false, density)
        assertTrue(panel.centerX - panel.halfWidth >= 6f * density - 0.01f)
        assertTrue(panel.centerX + panel.halfWidth <= 1080f - 6f * density + 0.01f)
        assertEquals(panel.halfHeight, panel.radius, 0.01f)
        val covered = dockPanel(geometry, DockLook.FROST_SLAB, tuning, coverSearchBar = true, density)
        assertTrue(covered.centerY + covered.halfHeight > 2291f)
        // Not for looks without a panel.
        val glow = dockPanel(geometry, DockLook.ICON_GLOW, tuning, coverSearchBar = true, density)
        assertTrue(glow.centerY + glow.halfHeight <= 2144.5f)
    }

    @Test
    fun fadeHidesFastAndReturnsWithTheDock() {
        // Opening the drawer: zoom rises to about 0.33; the look is gone by 0.12.
        val drawer = DockZoomFade()
        assertTrue(drawer.onZoom(0.05f) in 0.5f..0.75f)
        assertEquals(0f, drawer.onZoom(0.12f), 0.001f)
        drawer.onZoom(0.33f)
        // Closing it: the icons return late, so the look stays hidden until the zoom falls below 0.4
        // and is whole again by 0.12.
        assertEquals(0f, drawer.onZoom(0.40f), 0.001f)
        assertTrue(drawer.onZoom(0.25f) in 0.3f..0.7f)
        assertEquals(1f, drawer.onZoom(0.12f), 0.001f)
        // Home gesture from an app: zoom falls from 0.7; the icons are back by about 0.4.
        val app = DockZoomFade()
        app.onZoom(0.70f)
        assertEquals(0f, app.alpha, 0.001f)
        assertEquals(0f, app.onZoom(0.62f), 0.001f)
        assertEquals(1f, app.onZoom(0.40f), 0.001f)
        // It never flickers back down while the zoom keeps falling.
        assertEquals(1f, app.onZoom(0.30f), 0.001f)
        assertEquals(1f, app.onZoom(0f), 0.001f)
    }

    @Test
    fun theOppoLaunchersAnnouncementsSayWhereTheDockIs() {
        // OplusLauncher's own strings, and what it announced on the Oppo Find X9 (2026-11-07).
        val names = LauncherStateMatcher(setOf("App list", "Recent apps"), setOf("Page %1\$d of %2\$d"))
        assertEquals(true, names.classify("App list"))
        assertEquals(true, names.classify("Recent apps"))
        assertEquals(false, names.classify("Page 1 of 3"))
        assertEquals(false, names.classify("Page 12 of 12"))
        assertNull(names.classify(""))
        assertNull(names.classify("Office"))
        assertNull(names.classify("No recent tasks"))
        assertNull(names.classify("Page one of 3"))
        // Another language's format, with its own digits.
        val arabic = LauncherStateMatcher(setOf("قائمة التطبيقات"), setOf("الصفحة %1\$d من %2\$d"))
        assertEquals(false, arabic.classify("الصفحة ١ من ٣"))
        // Brackets and dots in a format are text, not pattern.
        assertTrue(LauncherStateMatcher.formatRegex("(%d.%d)").matches("(2.5)"))
        assertFalse(LauncherStateMatcher.formatRegex("(%d.%d)").matches("2x5"))
    }

    @Test
    fun theDrawerOrRecentsStaysAnnouncedWhenTheWallpaperComesBack() {
        try {
            // Drawer announced, an app opened from it (wallpaper hidden), Back into the drawer (shown again).
            DockWallpaperRuntime.setWallpaperVisible(true)
            DockWallpaperRuntime.setLauncherAway(true)
            DockWallpaperRuntime.setWallpaperVisible(false)
            DockWallpaperRuntime.setWallpaperVisible(true)
            assertTrue(DockWallpaperRuntime.launcherAway)
            // Recents from an app: the wallpaper may show before or after the announcement.
            DockWallpaperRuntime.setLauncherAway(false)
            DockWallpaperRuntime.setWallpaperVisible(false)
            DockWallpaperRuntime.setWallpaperVisible(true)
            DockWallpaperRuntime.setLauncherAway(true)
            assertTrue(DockWallpaperRuntime.launcherAway)
            DockWallpaperRuntime.setWallpaperVisible(false)
            DockWallpaperRuntime.setLauncherAway(true)
            DockWallpaperRuntime.setWallpaperVisible(true)
            assertTrue(DockWallpaperRuntime.launcherAway)
            // A dock check that began before a newer announcement must not clear it.
            val stamp = DockWallpaperRuntime.launcherAnnouncements
            DockWallpaperRuntime.launcherAnnounced(true)
            assertFalse(DockWallpaperRuntime.confirmHome(stamp))
            assertTrue(DockWallpaperRuntime.launcherAway)
            // One with no announcement since does.
            assertTrue(DockWallpaperRuntime.confirmHome(DockWallpaperRuntime.launcherAnnouncements))
            assertFalse(DockWallpaperRuntime.launcherAway)
            // A home page announced clears it too.
            DockWallpaperRuntime.launcherAnnounced(true)
            DockWallpaperRuntime.launcherAnnounced(false)
            assertFalse(DockWallpaperRuntime.launcherAway)
        } finally {
            DockWallpaperRuntime.setLauncherAway(false)
            DockWallpaperRuntime.setWallpaperVisible(false)
        }
    }

    @Test
    fun theDockIconDrawnAgainShowsTheLookBeforeTheLauncherSaysHome() {
        val watch = DockReturnWatch(settleMillis = 1_500L)
        // Drawer or Recents: the icon can't be read or is hidden, nothing happens.
        assertEquals(DockReturnWatch.Act.NONE, watch.step(now = 0L, away = true, stamp = 7L, shown = null))
        assertEquals(DockReturnWatch.Act.NONE, watch.step(now = 40L, away = true, stamp = 7L, shown = false))
        assertTrue(watch.keepWatching(now = 40L, away = true))
        // Drawn again as ColorOS starts back to Home: show.
        assertEquals(DockReturnWatch.Act.SHOW, watch.step(now = 80L, away = true, stamp = 7L, shown = true))
        watch.showed(now = 80L, stamp = 7L)
        assertEquals(DockReturnWatch.Act.NONE, watch.step(now = 120L, away = false, stamp = 7L, shown = true))
        // Unreadable for a moment is not hidden.
        assertEquals(DockReturnWatch.Act.NONE, watch.step(now = 160L, away = false, stamp = 7L, shown = null))
        // Hidden again before the launcher said anything (a swipe home let go of): hide.
        assertEquals(DockReturnWatch.Act.HIDE, watch.step(now = 400L, away = false, stamp = 7L, shown = false))
        watch.hid()
        assertTrue(watch.keepWatching(now = 440L, away = true))
        assertEquals(DockReturnWatch.Act.SHOW, watch.step(now = 900L, away = true, stamp = 7L, shown = true))
        watch.showed(now = 900L, stamp = 7L)
        // Once the launcher has spoken (a newer stamp), a hidden icon is the launcher's business: the drawer
        // opening again is announced.
        assertEquals(DockReturnWatch.Act.NONE, watch.step(now = 1_000L, away = false, stamp = 8L, shown = false))
        // And after the settle time the watch stops.
        assertEquals(DockReturnWatch.Act.NONE, watch.step(now = 2_500L, away = false, stamp = 7L, shown = false))
        assertFalse(watch.keepWatching(now = 2_500L, away = false))
    }

    @Test
    fun recentsAnnouncedWhileTheIconsStillFadeOutDoesNotShowTheLook() {
        val watch = DockReturnWatch(settleMillis = 1_500L)
        watch.start()
        // OplusLauncher says "Recent apps" as Recents starts: the dock icons are still drawn, fading out.
        assertEquals(DockReturnWatch.Act.NONE, watch.step(now = 0L, away = true, stamp = 3L, shown = true))
        assertEquals(DockReturnWatch.Act.NONE, watch.step(now = 40L, away = true, stamp = 3L, shown = true))
        // Gone, then drawn again on the way Home: that shows it.
        assertEquals(DockReturnWatch.Act.NONE, watch.step(now = 80L, away = true, stamp = 4L, shown = false))
        assertEquals(DockReturnWatch.Act.SHOW, watch.step(now = 3_000L, away = true, stamp = 4L, shown = true))
        watch.showed(now = 3_000L, stamp = 4L)
        // Seen on Home, then Recents again from a fresh watch: it must see them hidden first once more.
        assertEquals(DockReturnWatch.Act.NONE, watch.step(now = 3_040L, away = false, stamp = 4L, shown = true))
        watch.start()
        assertEquals(DockReturnWatch.Act.NONE, watch.step(now = 9_000L, away = true, stamp = 5L, shown = true))
    }

    @Test
    fun aSwipeHomeLetGoOfHidesTheDockAgainUnlessTheLauncherSpoke() {
        try {
            DockWallpaperRuntime.launcherAnnounced(true)
            val stamp = DockWallpaperRuntime.launcherAnnouncements
            assertTrue(DockWallpaperRuntime.confirmHome(stamp))
            assertTrue(DockWallpaperRuntime.revokeHome(stamp))
            assertTrue(DockWallpaperRuntime.launcherAway)
            assertTrue(DockWallpaperRuntime.confirmHome(stamp))
            // The launcher announced a home page meanwhile: the old check can't hide it.
            DockWallpaperRuntime.launcherAnnounced(false)
            assertFalse(DockWallpaperRuntime.revokeHome(stamp))
            assertFalse(DockWallpaperRuntime.launcherAway)
        } finally {
            DockWallpaperRuntime.setLauncherAway(false)
        }
    }

    @Test
    fun aLauncherThatHoldsTheZoomAtOneReadsAsAtRest() {
        // ColorOS (Oppo Find X9): 1.0 from the start, and it never moves.
        val colorOs = LauncherZoom()
        assertEquals(0f, colorOs.read(1f), 0f)
        assertTrue(colorOs.held)
        assertEquals(0f, colorOs.read(1f), 0f)
        val fade = DockZoomFade()
        assertEquals(1f, fade.onZoom(colorOs.read(1f)), 0f)

        // The Pixel Launcher: anything but 1.0 means it zooms, and from then on 1.0 is a full zoom.
        val pixel = LauncherZoom()
        assertEquals(0.33f, pixel.read(0.33f), 0f)
        assertFalse(pixel.held)
        assertEquals(1f, pixel.read(1f), 0f)
        assertFalse(pixel.held)
        assertEquals(0f, pixel.read(0f), 0f)

        // A stale 1.0 before a launcher that zooms has sent anything else.
        val late = LauncherZoom()
        late.read(1f)
        assertTrue(late.held)
        assertEquals(0.7f, late.read(0.7f), 0f)
        assertFalse(late.held)
    }

    @Test
    fun aZoomWhileTheWallpaperIsHiddenOrLockedDoesNotDecide() {
        // The Oppo (2026-11-09): 1.0 on Home, 0.0 as the screen comes on to the lock screen, 1.0 again.
        val colorOs = LauncherZoom()
        assertEquals(0f, colorOs.read(1f) { true }, 0f)
        assertEquals(0f, colorOs.read(0f) { false }, 0f)
        assertTrue(colorOs.held)
        assertEquals(1, colorOs.ignored)
        assertEquals(0f, colorOs.read(1f) { true }, 0f)
        assertTrue(colorOs.held)
        val fade = DockZoomFade()
        assertEquals(1f, fade.onZoom(colorOs.read(1f) { true }), 0f)

        // Asked only for a value that would decide: a held 1.0 never asks.
        var asked = 0
        colorOs.read(1f) { asked++; true }
        assertEquals(0, asked)

        // The Pixel: a first value while locked waits; the first one on Home decides, and after that
        // nothing is asked and every value is read as sent, locked or not.
        val pixel = LauncherZoom()
        assertEquals(0f, pixel.read(0.4f) { false }, 0f)
        assertEquals(0f, pixel.read(0f) { true }, 0f)
        assertFalse(pixel.held)
        assertEquals(0.7f, pixel.read(0.7f) { asked++; false }, 0f)
        assertEquals(0, asked)
        assertFalse(pixel.held)
    }

    @Test
    fun touchFadesOutAfterLift() {
        val touch = DockTouch()
        touch.press(100f, 2000f)
        repeat(20) { touch.step(0.016f) }
        assertTrue(touch.strength > 0.95f)
        touch.move(400f, 2000f)
        repeat(20) { touch.step(0.016f) }
        assertEquals(400f, touch.x, 1f)
        touch.release()
        var frames = 0
        while (touch.step(0.016f)) frames++
        assertEquals(0f, touch.strength, 0f)
        // About two seconds at most, so a tap still shows but nothing lingers.
        assertTrue(frames.toString(), frames in 60..160)
    }
}
