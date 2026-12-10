package com.rohitvarma.gesturecontrol

import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotCardRoundTenTest {
    private val w = 1080f / 2.625f
    private val h = 2410f / 2.625f
    private val restX = ShaderCardLook.CARD_X
    private val restY = h - ShaderCardLook.CARD_FROM_BOTTOM
    private val restScale = ShaderCardLook.CARD_HX / (w / 2f)

    @Test
    fun swellAndBeamComeLastInTheOrderMadeWithTheirDials() {
        val looks = ScreenshotCardStyle.values()
        assertEquals(ScreenshotCardStyle.MIRROR, looks.last())
        assertEquals(looks.indexOf(ScreenshotCardStyle.BEAM) + 1, looks.indexOf(ScreenshotCardStyle.MIRROR))
        assertEquals(ScreenshotCardStyle.MIRROR, ScreenshotCardStyle.fromPreference("mirror"))
        assertEquals(
            listOf(ScreenshotCardDial.FLOOR, ScreenshotCardDial.REFLECTION, ScreenshotCardDial.FLOOR_LIGHT, ScreenshotCardDial.PANE, ScreenshotCardDial.PACE),
            ScreenshotCardDial.of(ScreenshotCardStyle.MIRROR),
        )
        for (dial in listOf(ScreenshotCardDial.FLOOR, ScreenshotCardDial.REFLECTION, ScreenshotCardDial.FLOOR_LIGHT)) assertEquals(0, dial.min)
        assertEquals(looks.indexOf(ScreenshotCardStyle.AURORA) + 1, looks.indexOf(ScreenshotCardStyle.SWELL))
        // Flow, Beads and Eclipse were removed (2026-12-05): whoever had one chosen gets Orb, and none is offered.
        for (gone in listOf("flow", "beads", "eclipse")) {
            assertEquals(ScreenshotCardStyle.ORB, ScreenshotCardStyle.fromPreference(gone))
            assertTrue(looks.none { it.storageValue == gone })
        }
        assertEquals(looks.indexOf(ScreenshotCardStyle.SWELL) + 1, looks.indexOf(ScreenshotCardStyle.BEAM))
        assertEquals(ScreenshotCardStyle.SWELL, ScreenshotCardStyle.fromPreference("swell"))
        assertEquals(ScreenshotCardStyle.BEAM, ScreenshotCardStyle.fromPreference("beam"))
        assertTrue(ScreenshotCardStyle.SWELL.shader && ScreenshotCardStyle.BEAM.shader)
        assertEquals(
            listOf(ScreenshotCardDial.SWELL, ScreenshotCardDial.LEAN, ScreenshotCardDial.SEA_LIGHT, ScreenshotCardDial.SHADOW, ScreenshotCardDial.PACE),
            ScreenshotCardDial.of(ScreenshotCardStyle.SWELL),
        )
        assertEquals(
            listOf(ScreenshotCardDial.BEAMS, ScreenshotCardDial.SWING, ScreenshotCardDial.PANE, ScreenshotCardDial.SHADOW, ScreenshotCardDial.PACE),
            ScreenshotCardDial.of(ScreenshotCardStyle.BEAM),
        )
        // Every dial of something that comes out reaches 0.
        for (dial in listOf(ScreenshotCardDial.SWELL, ScreenshotCardDial.LEAN, ScreenshotCardDial.SEA_LIGHT, ScreenshotCardDial.BEAMS, ScreenshotCardDial.SWING, ScreenshotCardDial.PANE)) {
            assertEquals(0, dial.min)
        }
    }

    private fun assertFlat(pose: LeanPose) {
        assertEquals(0f, pose.live, 0.0005f)
        assertEquals(1f, pose.c0[0], 0.0005f); assertEquals(0f, pose.c0[2], 0.0005f)
        assertEquals(1f, pose.c1[1], 0.0005f); assertEquals(0f, pose.c1[2], 0.0005f)
        assertEquals(1f, pose.c2[2], 0.0005f)
    }

    private fun assertOrthonormal(pose: LeanPose) {
        fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        for (axis in listOf(pose.c0, pose.c1, pose.c2)) assertEquals(1f, sqrt(dot(axis, axis)), 0.001f)
        assertEquals(0f, dot(pose.c0, pose.c1), 0.001f)
        assertEquals(0f, dot(pose.c0, pose.c2), 0.001f)
        assertEquals(0f, dot(pose.c1, pose.c2), 0.001f)
    }

    @Test
    fun swellStartsAsTheScreenAndEndsAsTheFlatCardAtEveryDial() {
        for (swell in listOf(0f, 1f, 2f)) for (lean in listOf(0f, 1f, 1.3f)) {
            val rig = SwellRig(w, h, restX, restY, restScale)
            rig.frame(0f, 0f, swell, lean)
            assertEquals(w / 2, rig.cx, 0.01f); assertEquals(h / 2, rig.cy, 0.01f); assertEquals(1f, rig.scale, 0.0005f)
            assertEquals(0f, rig.height, 0.0005f); assertEquals(0f, rig.dim, 0.0005f); assertEquals(0f, rig.radius, 0.0005f)
            assertFlat(rig)

            rig.frame(0.28f, 0f, swell, lean)
            assertOrthonormal(rig)
            if (swell > 0f) assertTrue("the sea is up mid-way", rig.height > 100f * swell) else assertEquals(0f, rig.height, 0.0005f)
            if (lean > 0f) assertTrue("the screen leans mid-way", rig.lean > 0.6f * lean) else assertEquals(0f, rig.lean, 0.0005f)
            // The far (top) edge goes away from the eye when it leans back.
            if (lean > 0f) assertTrue(rig.c1[2] > 0f)

            for (t in listOf(1.02f, 1.2f, 5f)) {
                rig.frame(t, 0f, swell, lean)
                assertEquals(restX, rig.cx, 0.01f); assertEquals(restY, rig.cy, 0.01f); assertEquals(restScale, rig.scale, 0.0005f)
                assertEquals(0f, rig.height, 0.0005f); assertEquals(0f, rig.dim, 0.0005f); assertEquals(12f, rig.radius, 0.0005f)
                assertFlat(rig)
            }
        }
    }

    @Test
    fun beamStartsAsTheScreenAndEndsAsTheFlatCardAtEveryDial() {
        for (beams in listOf(0f, 1f, 2f)) for (swing in listOf(0f, 1f, 1.5f)) for (glass in listOf(0f, 1f, 2f)) {
            val rig = BeamRig(w, h, restX, restY, restScale)
            rig.frame(0f, 0f, beams, swing, glass)
            assertEquals(w / 2, rig.cx, 0.01f); assertEquals(h / 2, rig.cy, 0.01f); assertEquals(1f, rig.scale, 0.0005f)
            assertEquals(0f, rig.strength, 0.0005f); assertEquals(0f, rig.dim, 0.0005f); assertEquals(2f, rig.thick, 0.0005f)
            assertFlat(rig)

            rig.frame(0.26f, 0f, beams, swing, glass)
            assertOrthonormal(rig)
            if (beams > 0f) assertTrue("the light is on mid-way", rig.strength > 0.9f * beams) else assertEquals(0f, rig.strength, 0.0005f)
            if (swing > 0f) assertTrue("the pane has swung mid-way", abs(rig.yaw) > 0.5f * swing) else assertEquals(0f, rig.yaw, 0.0005f)
            if (glass > 0f) assertTrue(rig.thick > 20f * glass) else assertEquals(2f, rig.thick, 0.0005f)

            for (t in listOf(1.02f, 1.2f, 5f)) {
                rig.frame(t, 0f, beams, swing, glass)
                assertEquals(restX, rig.cx, 0.01f); assertEquals(restY, rig.cy, 0.01f); assertEquals(restScale, rig.scale, 0.0005f)
                assertEquals(0f, rig.strength, 0.0005f); assertEquals(0f, rig.dim, 0.0005f); assertEquals(2f, rig.thick, 0.0005f)
                assertFlat(rig)
            }
        }
    }

    @Test
    fun mirrorStartsAsTheScreenStandsOnItsFloorAndEndsAsTheFlatCardAtEveryDial() {
        for (floor in listOf(0f, 0.5f, 1f)) for (glass in listOf(0f, 1f, 2f)) {
            val rig = MirrorRig(w, h, restX, restY, restScale)
            rig.frame(0f, 0f, floor, glass)
            assertEquals(w / 2, rig.cx, 0.01f); assertEquals(h / 2, rig.cy, 0.01f); assertEquals(1f, rig.scale, 0.0005f)
            assertEquals(0f, rig.floor, 0.0005f); assertEquals(0f, rig.dim, 0.0005f); assertEquals(2f, rig.thick, 0.0005f)
            // At the start the floor is at the screen's own foot, out of sight.
            assertEquals(h, rig.floorY, 0.01f)
            assertFlat(rig)

            rig.frame(0.3f, 0f, floor, glass)
            assertOrthonormal(rig)
            assertEquals("the floor is where the pane's foot is", rig.cy + h / 2 * rig.scale, rig.floorY, 0.01f)
            assertTrue("it has stepped back and up, so the floor in front of it shows", rig.floorY < h * 0.85f)
            assertEquals(floor, rig.floor, 0.0005f)
            assertTrue("it never leans, it only turns a little", rig.lean == 0f && rig.yaw < 0f)

            for (t in listOf(1.02f, 1.2f, 5f)) {
                rig.frame(t, 0f, floor, glass)
                assertEquals(restX, rig.cx, 0.01f); assertEquals(restY, rig.cy, 0.01f); assertEquals(restScale, rig.scale, 0.0005f)
                assertEquals(0f, rig.floor, 0.0005f); assertEquals(0f, rig.dim, 0.0005f); assertEquals(2f, rig.thick, 0.0005f)
                assertFlat(rig)
            }
        }
    }

    @Test
    fun flickingTheCardAwayMovesBothWithIt() {
        val swell = SwellRig(w, h, restX, restY, restScale).also { it.frame(1.2f, -120f, 1f, 1f) }
        val beam = BeamRig(w, h, restX, restY, restScale).also { it.frame(1.2f, -120f, 1f, 1f, 1f) }
        assertEquals(restX - 120f, swell.cx, 0.01f)
        assertEquals(restX - 120f, beam.cx, 0.01f)
    }

    @Test
    fun theProgramsUseOnlyWhatTheShaderLanguageAllows() {
        for (source in listOf(SHOT_SWELL_AGSL, SHOT_BEAM_AGSL, SHOT_MIRROR_AGSL)) {
            assertTrue("no reversed smoothstep", !source.contains("smoothstep("))
            assertTrue("no matrix helpers the language lacks", !source.contains("transpose(") && !source.contains("textureLod"))
            assertTrue(source.contains("half4 main(float2 xy)"))
        }
    }
}
