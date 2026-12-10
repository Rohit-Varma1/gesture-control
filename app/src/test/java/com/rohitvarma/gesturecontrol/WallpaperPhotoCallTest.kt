package com.rohitvarma.gesturecontrol

import org.junit.Assert.*
import org.junit.Test
import com.rohitvarma.gesturecontrol.WallpaperPhotoCall.Argument.*

class WallpaperPhotoCallTest {
    private val prefix = listOf("java.lang.String", "java.lang.String", "android.app.IWallpaperManagerCallback", "int", "android.os.Bundle", "int")
    private val base = listOf(PACKAGE, ATTRIBUTION, CALLBACK, WHICH, PARAMS, USER)
    @Test fun pixelAndOppoUseTheirReadOnlyProbedSignatures() {
        assertEquals(base + CROPPED, WallpaperPhotoCall.arguments(prefix + "boolean"))
    }
    @Test fun samsungHomeReadDoesNotBorrowTheLockReadOrUserAsDisplay() {
        assertEquals(base + listOf(CROPPED, LOCK_READ, DISPLAY), WallpaperPhotoCall.arguments(prefix + listOf("boolean", "boolean", "int")))
    }
    @Test fun olderAndroidRetainsItsArgumentOrder() {
        assertEquals(base, WallpaperPhotoCall.arguments(prefix))
    }
    @Test fun unknownReadSignaturesFailClosed() {
        assertNull(WallpaperPhotoCall.arguments(prefix + listOf("boolean", "int", "boolean")))
        assertNull(WallpaperPhotoCall.arguments(prefix + listOf("int", "int")))
        assertNull(WallpaperPhotoCall.arguments(prefix.dropLast(1)))
    }
}
