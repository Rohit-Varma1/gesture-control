package com.rohitvarma.gesturecontrol

import org.junit.Assert.*
import org.junit.Test

class ScreenshotSurfaceSceneTest {
    private val width = 1080f / 2.625f
    private val height = 2410f / 2.625f

    @Test fun cameraMatchesTheAcceptedWebGLDrafts() {
        // Camera fixtures evaluated from the accepted HTML drafts, independently of the Kotlin port.
        val fixtures = arrayOf(
            floatArrayOf(0f, .25f, .7580432f, 205.71429f, 459.04762f, -50.46617f, 11.47599f),
            floatArrayOf(0f, .52f, .5962135f, 204.13074f, 467.46630f, -113.70209f, 24.80799f),
            floatArrayOf(0f, .70f, .4524268f, 188.68749f, 511.06724f, -121.03368f, 23.81202f),
            floatArrayOf(0f, 1.15f, .1720539f, 72.39861f, 742.33121f, -87.58514f, 22.69072f),
            floatArrayOf(1f, .25f, .8692458f, 205.71429f, 459.04762f, 1.11207f, -.68005f),
            floatArrayOf(1f, .52f, .9343508f, 205.69713f, 459.15066f, 1.97263f, -.49570f),
            floatArrayOf(1f, .70f, .8645214f, 203.51731f, 471.67310f, 2.28838f, -.66522f),
            floatArrayOf(1f, 1.15f, .3305705f, 107.15970f, 681.45102f, 2.07929f, -.69202f),
        )
        fixtures.forEach { f ->
            val s = ScreenshotSurfaceScene(f[0] == 1f, width, height).apply { frame(f[1]) }
            val actual = floatArrayOf(s.scale, s.centerX, s.centerY, s.offsetX, s.offsetY)
            actual.forEachIndexed { i, v -> assertEquals("fixture ${f.toList()} coordinate $i", f[i + 2], v, .002f) }
        }
    }

    @Test fun bothLooksStartAtTheCapturedPixelsAndFinishOnTheEditableThumbnail() {
        for (wormhole in listOf(false, true)) for (depth in listOf(.5f, 1f, if (wormhole) 1.5f else 1.2f)) {
            val s = ScreenshotSurfaceScene(wormhole, width, height).apply { this.depth = depth }
            val p = FloatArray(3)
            for (u in listOf(0f, .25f, .5f, 1f)) for (v in listOf(0f, .5f, 1f)) {
                s.frame(0f); s.project(u, v, p)
                assertEquals(u * width, p[0], .001f); assertEquals(v * height, p[1], .001f)
                s.frame(s.finish); s.project(u, v, p)
                assertEquals(20f + u * 104f, p[0], .001f)
                assertEquals(height - 175f + (v - .5f) * height * 104f / width, p[1], .001f)
                assertEquals(1f, s.opening, .00001f)
            }
        }
    }

    @Test fun dialExtremesStayFiniteAndInsideTheScreenThroughoutTheFlight() {
        val p = FloatArray(3)
        for (wormhole in listOf(false, true)) for (depth in listOf(.5f, 1f, if (wormhole) 1.5f else 1.2f))
            for (twist in listOf(.5f, 1f, 1.5f)) {
                val s = ScreenshotSurfaceScene(wormhole, width, height).apply { this.depth = depth; this.twist = twist }
                for (frame in 0..90) {
                    s.frame(s.finish * frame / 90)
                    for (j in 0..32) for (i in 0..16) {
                        s.project(i / 16f, j / 32f, p)
                        assertTrue("invalid projection", p.all { it.isFinite() })
                        assertTrue("horizontal clipping $wormhole $depth $twist $frame: ${p[0]}", p[0] in -1f..(width + 1f))
                        assertTrue("vertical clipping $wormhole $depth $twist $frame: ${p[1]}", p[1] in -1f..(height + 1f))
                    }
                }
            }
    }
}
