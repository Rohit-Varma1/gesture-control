package com.rohitvarma.gesturecontrol

import org.junit.Assert.*
import org.junit.Test
import com.rohitvarma.gesturecontrol.WallpaperComponentCall.Argument.*

class WallpaperComponentCallTest {
    @Test fun android13RetainsComponentPackageAndUserOnly() {
        assertEquals(listOf(COMPONENT, PACKAGE, USER), call("android.content.ComponentName", "java.lang.String", "int"))
    }
    @Test fun android14RetainsHomeFlagBeforeUser() {
        assertEquals(listOf(COMPONENT, PACKAGE, WHICH, USER), call("android.content.ComponentName", "java.lang.String", "int", "int"))
    }
    @Test fun pixelAndOppoDescriptionSignatureIsUnchanged() {
        assertEquals(listOf(DESCRIPTION, PACKAGE, WHICH, USER), call("android.app.wallpaper.WallpaperDescription", "java.lang.String", "int", "int"))
    }
    @Test fun samsungFoldAcceptsItsActualTrailingBundle() {
        assertEquals(listOf(DESCRIPTION, PACKAGE, WHICH, USER, EXTRAS), call("android.app.wallpaper.WallpaperDescription", "java.lang.String", "int", "int", "android.os.Bundle"))
    }
    @Test fun olderSamsungComponentSignatureAlsoHasExtras() {
        assertEquals(listOf(COMPONENT, PACKAGE, WHICH, USER, EXTRAS), call("android.content.ComponentName", "java.lang.String", "int", "int", "android.os.Bundle"))
    }
    @Test fun unknownSignaturesFailBeforeSendingAnything() {
        assertNull(call("android.app.wallpaper.WallpaperDescription", "java.lang.String", "int", "int", "boolean"))
        assertNull(call("android.app.wallpaper.WallpaperDescription", "java.lang.String", "int", "int", "int", "android.os.Bundle"))
        assertNull(call("android.app.wallpaper.WallpaperDescription", "java.lang.String", "android.os.Bundle", "int", "int"))
        assertNull(call("android.content.Intent", "java.lang.String", "int", "int"))
        assertNull(call())
    }
    @Test fun screenTargetsNeverIncludeLockAndDoNotFollowTheNextLidState() {
        val cover = WallpaperComponentCall.homeWhich(true, 0)
        val inner = WallpaperComponentCall.homeWhich(true, 1)
        assertEquals(17, cover)
        assertEquals(5, inner)
        for (which in listOf(cover, inner, WallpaperComponentCall.homeWhich(false, null), WallpaperComponentCall.homeWhich(true, -1))) {
            assertEquals(0, which and 2)
            assertTrue(WallpaperComponentCall.validHomeWhich(which))
        }
        assertEquals(1, WallpaperComponentCall.homeWhich(false, 0))
        assertEquals(1, WallpaperComponentCall.homeWhich(false, 1))
    }
    @Test fun unreadableSamsungScreenIsNotTreatedAsCurrentHome() {
        for (lid in listOf(null, 2, -2)) {
            assertThrows(IllegalStateException::class.java) { WallpaperComponentCall.homeWhich(true, lid) }
        }
        for (which in listOf(-1, 0, 2, 3, 6, 18, 19, 9)) assertFalse(WallpaperComponentCall.validHomeWhich(which))
    }
    private fun call(vararg names: String) = WallpaperComponentCall.arguments(names.toList())
}
