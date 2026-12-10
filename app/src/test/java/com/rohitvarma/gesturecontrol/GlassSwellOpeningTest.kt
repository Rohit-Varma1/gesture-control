package com.rohitvarma.gesturecontrol

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Glass swell's port against the approved draft (lens.js), whose numbers here were read from the
 * draft's own code run in Node on his Pixel's geometry (1080 x 2410, thumb at 2000, the draft's
 * twelve cards).
 */
class GlassSwellOpeningTest {
    private val model = GlassSwellModel(height = 2410f, thumbY = 2000f, wobble = 1f)

    // The draft's cards (assets/geometry.json): 313 x 323 at these top-left corners.
    private val cardX = floatArrayOf(38f, 383f, 730f)
    private val cardY = floatArrayOf(693f, 1053f, 1415f, 1776f)
    private fun centre(i: Int) = Offset(cardX[i % 3] + 313f / 2f, cardY[i / 3] + 323f / 2f)

    @Test
    fun theDropFollowsTheDraft() {
        assertEquals(676f, model.exitT, 0f)
        val s = GlassSwellModel.State()
        // t, R, centre x, centre y, lead, a2, a3 (lens.js openState).
        listOf(
            floatArrayOf(10f, 86.7f, 1106.0f, 2017.3f, 0.0068f, 0f, 0f),
            floatArrayOf(100f, 503.1f, 1096.0f, 1924.5f, 0.1356f, 0.0071f, -0.0071f),
            floatArrayOf(200f, 754.4f, 958.9f, 1719.8f, 0.1261f, 0.0610f, 0.0171f),
            floatArrayOf(400f, 1120.5f, 691.6f, 1378.6f, 0.0921f, -0.0214f, -0.0108f),
            floatArrayOf(600f, 1440.5f, 560.1f, 1225.2f, 0.0196f, 0.0025f, 0.0005f),
            floatArrayOf(700f, 1590.3f, 560.0f, 1225.0f, 0f, 0f, 0f),
        ).forEach { (t, r, cx, cy, lead, a2, a3) ->
            model.openState(t, s)
            assertEquals("R at $t", r, s.r, 0.15f)
            assertEquals("cx at $t", cx, s.cx, 0.15f)
            assertEquals("cy at $t", cy, s.cy, 0.15f)
            assertEquals("lead at $t", lead, s.lead, 0.0006f)
            assertEquals("a2 at $t", a2, s.a2, 0.0006f)
            assertEquals("a3 at $t", a3, s.a3, 0.0006f)
        }
        // t, R, centre x, centre y, lead, a2 (lens.js closeState).
        listOf(
            floatArrayOf(0f, 1560.9f, 560.0f, 1225.0f, 0f, -0.0007f),
            floatArrayOf(100f, 1132.1f, 872.5f, 1363.7f, 0.0727f, -0.0398f),
            floatArrayOf(250f, 561.3f, 1305.7f, 1736.3f, 0.1123f, 0.0170f),
            floatArrayOf(439f, 250.3f, 1354.4f, 2000.0f, 0.0271f, 0.0164f),
        ).forEach { (t, r, cx, cy, lead, a2) ->
            model.closeState(t, s)
            assertEquals("close R at $t", r, s.r, 0.5f)
            assertEquals("close cx at $t", cx, s.cx, 0.5f)
            assertEquals("close cy at $t", cy, s.cy, 0.5f)
            assertEquals("close lead at $t", lead, s.lead, 0.001f)
            assertEquals("close a2 at $t", a2, s.a2, 0.001f)
        }
    }

    @Test
    fun cardsAreSetDownWhenTheDraftSetsThemDown() {
        val release = floatArrayOf(370f, 315f, 302f, 319f, 248f, 229f, 301f, 207f, 168f, 328f, 201f, 127f)
        val arrive = floatArrayOf(104f, 134f, 156f, 126f, 166f, 202f, 132f, 178f, 234f, 116f, 160f, 217f)
        repeat(12) { i ->
            val c = centre(i)
            val k = model.card(i, c.x, c.y)
            assertEquals("card $i set down", release[i], model.releaseOf(k), 1f)
            assertEquals("card $i lifted again", arrive[i], model.arriveOf(k), 1f)
        }
    }

    @Test
    fun theLastFramesAreTheGridAndTheApp() {
        val s = GlassSwellModel.State()
        // The opening's last frame: the flat top covers every corner, no magnification, no tint left.
        model.openState(719f, s)
        listOf(0f to 0f, 1080f to 0f, 0f to 2410f, 1080f to 2410f).forEach { (x, y) ->
            assertTrue(s.depthAt(x, y) > GlassSwellModel.W_RIM.toFloat())
        }
        assertEquals(1f, s.mag, 0f)
        assertTrue(s.tint < 0.001f && s.refl < 0.0002f)
        // The closing's last frame: the bead has left the screen and the app is untouched around it.
        model.closeState(GlassSwellModel.CLOSE_MS.toFloat(), s)
        assertTrue(s.cx - s.r * (1f + s.lead + kotlin.math.abs(s.a2) + kotlin.math.abs(s.a3)) > 1080f)
        assertEquals(0f, s.push, 0f)
        assertEquals(0f, s.ao, 0f)
        assertEquals(0f, s.dark, 0f)
        assertEquals(0f, s.lod, 0f)
    }

    @Test
    fun cardsRideAndLandAndEveryDialReachesNothing() {
        val bounds = Size(1080f, 2410f)
        val thumb = Offset(1080f, 2000f)
        fun pose(i: Int, opening: Boolean, t: Float, exit: Float, returning: Boolean, dials: Map<OpeningDial, Float> = emptyMap()): CardPose {
            val c = centre(i)
            val slot = Rect(c.x - 156.5f, c.y - 161.5f, c.x + 156.5f, c.y + 161.5f)
            return CardPose().also {
                VisualRecentsMotion.pose(
                    it, RecentsMotion.GLASS_SWELL, opening, t, exit, slot, i, 12, i / 3, i % 3, 4, bounds, 2.625f,
                    returning = returning, pictureShown = true, thumb = thumb, dials = dials,
                )
            }
        }
        // Lifted on the swell as drafted at the start: 109%, drifted 30 px, tilted 7 degrees.
        val start = pose(0, opening = true, t = 0f, exit = 0f, returning = false)
        assertEquals(1.09f, start.scaleX, 0.0001f)
        assertEquals(30f, kotlin.math.hypot(start.translationX, start.translationY), 0.01f)
        assertEquals(7f, kotlin.math.hypot(start.rotationX, start.rotationY), 0.01f)
        assertEquals(1f, start.alpha, 0f)
        // Lift 0: flat all the way.
        val flat = pose(0, opening = true, t = 0f, exit = 0f, returning = false, dials = mapOf(OpeningDial.LIFT to 0f))
        assertEquals(1f, flat.scaleX, 0f)
        assertEquals(0f, flat.translationX, 0f)
        assertEquals(0f, flat.rotationX, 0f)
        // Settled from 680 ms on, exactly.
        repeat(12) { i ->
            val p = pose(i, opening = true, t = 680f, exit = 0f, returning = false)
            assertEquals(1f, p.scaleX, 0f)
            assertEquals(0f, p.translationX, 0f)
            assertEquals(0f, p.rotationY, 0f)
        }
        // Closing back into the app: lifted again, never faded (the app covers them at the end).
        val back = pose(11, opening = false, t = 0f, exit = 1f, returning = true)
        assertEquals(1f, back.alpha, 0f)
        assertEquals(1.09f, back.scaleX, 0.0001f)
        // Wobble 0: a clean circle.
        val calm = GlassSwellModel(2410f, 2000f, wobble = 0f)
        val s = GlassSwellModel.State()
        listOf(100f, 200f, 300f).forEach { t ->
            calm.openState(t, s)
            assertEquals(0f, s.lead, 0f)
            assertEquals(0f, s.a2, 0f)
            assertEquals(0f, s.a3, 0f)
        }
    }

    @Test
    fun aSwipeFromTheLeftIsTheMirrorImage() {
        val bounds = Size(1080f, 2410f)
        val c = centre(4)
        val slot = Rect(c.x - 156.5f, c.y - 161.5f, c.x + 156.5f, c.y + 161.5f)
        val mirrored = Rect(1080f - slot.right, slot.top, 1080f - slot.left, slot.bottom)
        val right = CardPose()
        val left = CardPose()
        VisualRecentsMotion.pose(right, RecentsMotion.GLASS_SWELL, true, 100f, 0f, slot, 4, 12, 1, 1, 4, bounds, 2.625f,
            pictureShown = true, thumb = Offset(1080f, 2000f))
        VisualRecentsMotion.pose(left, RecentsMotion.GLASS_SWELL, true, 100f, 0f, mirrored, 4, 12, 1, 1, 4, bounds, 2.625f,
            pictureShown = true, thumb = Offset(0f, 2000f))
        assertEquals(right.translationX, -left.translationX, 0.001f)
        assertEquals(right.translationY, left.translationY, 0.001f)
        assertEquals(right.rotationY, -left.rotationY, 0.001f)
        assertEquals(right.rotationX, left.rotationX, 0.001f)
    }

    @Test
    fun withNoPictureEachCardComesInAsTheRimReachesIt() {
        val bounds = Size(1080f, 2410f)
        val c = centre(0)
        val slot = Rect(c.x - 156.5f, c.y - 161.5f, c.x + 156.5f, c.y + 161.5f)
        fun alphaAt(t: Float) = CardPose().also {
            VisualRecentsMotion.pose(it, RecentsMotion.GLASS_SWELL, true, t, 0f, slot, 0, 12, 0, 0, 4, bounds, 2.625f,
                pictureShown = false, thumb = Offset(1080f, 2000f))
        }.alpha
        assertEquals(0f, alphaAt(0f), 0f)
        assertEquals(1f, alphaAt(700f), 0f)
        assertTrue((0..700 step 10).map { alphaAt(it.toFloat()) }.zipWithNext().all { (a, b) -> b >= a })
    }

    @Test
    fun theHeaderPillsLieUnderTheGlass() {
        val o = GlassSwellOpening
        assertEquals(1f, o.chrome(true, 0f, 0f, picture = true, returning = false), 0f)
        assertEquals(0f, o.chrome(true, 0f, 0f, picture = false, returning = false), 0f)
        assertEquals(1f, o.chrome(false, 0f, 0.8f, picture = true, returning = true), 0f)
        assertEquals(0f, o.chrome(false, 0f, 0.8f, picture = true, returning = false), 0f)
    }

    @Test
    fun hisPixelKeepsTheDraftsNumbersExactly() {
        assertEquals(1.0, model.rScale, 0.0)
    }

    @Test
    fun everyScreenShapeEndsOnTheGridAndStartsTheClosingFlat() {
        // Height in draft units (1080 across): OnePlus Open inner, the Fold inner, his Pixel in
        // landscape, the Settings preview (84 x 132 dp), the Oppo; the thumb at 83% of the height.
        listOf(1162f, 1513f, 484f, 1697f, 2373f, 2410f).forEach { h ->
            listOf(0.83f * h, 0.5f * h, 0.2f * h).forEach { y ->
                val m = GlassSwellModel(height = h, thumbY = y, wobble = 1f)
                val s = GlassSwellModel.State()
                val where = "height $h thumb $y"
                assertTrue("$where: the rim leaves the screen in time (${m.exitT})", m.exitT < 700f)
                m.openState(719f, s)
                listOf(0f to 0f, 1080f to 0f, 0f to h, 1080f to h).forEach { (x, cy) ->
                    assertTrue("$where: corner $x,$cy is ${s.depthAt(x, cy)} deep", s.depthAt(x, cy) > GlassSwellModel.W_RIM.toFloat() + 2f)
                }
                assertTrue("$where: tint ${s.tint}", s.tint < 0.001f)
                assertTrue("$where: reflection ${s.refl}", s.refl < 0.0002f)
                assertEquals(where, 1f, s.mag, 0f)
                m.closeState(0f, s)
                assertEquals("$where: closing starts flat", 1f, s.mag, 0f)
                assertEquals("$where: closing starts clear", 0f, s.tint, 0f)
                listOf(0f to 0f, 1080f to 0f, 0f to h, 1080f to h).forEach { (x, cy) ->
                    assertTrue("$where: closing's corner $x,$cy inside", s.depthAt(x, cy) > 0f)
                }
            }
        }
    }

    private val bounds = Size(1080f, 2410f)
    private val thumb = Offset(1080f, 2000f)

    private fun poseOf(i: Int, opening: Boolean, t: Float, exit: Float, returning: Boolean, picture: Boolean = true) = CardPose().also {
        val c = centre(i)
        val slot = Rect(c.x - 156.5f, c.y - 161.5f, c.x + 156.5f, c.y + 161.5f)
        VisualRecentsMotion.pose(
            it, RecentsMotion.GLASS_SWELL, opening, t, exit, slot, i, 12, i / 3, i % 3, 4, bounds, 2.625f,
            returning = returning, pictureShown = picture, thumb = thumb,
        )
    }

    private fun assertSamePose(where: String, a: CardPose, b: CardPose) {
        assertEquals(where, a.translationX, b.translationX, 0.001f)
        assertEquals(where, a.translationY, b.translationY, 0.001f)
        assertEquals(where, a.scaleX, b.scaleX, 0.0001f)
        assertEquals(where, a.rotationX, b.rotationX, 0.001f)
        assertEquals(where, a.rotationY, b.rotationY, 0.001f)
        assertEquals(where, a.alpha, b.alpha, 0.0001f)
    }

    @Test
    fun aTapOutsideMidOpeningPlaysTheOpeningBack() {
        val o = GlassSwellOpening
        val s = GlassSwellModel.State()
        val open = GlassSwellModel.State()
        // Cut at 300 ms: the closing's first frame is the opening's 300 ms (even if the overlay's
        // opening clock runs on through the closing), and it plays back to nothing at 1x.
        assertEquals(GlassSwellOpening.PHASE_OPEN, o.moment(model, true, 300f, 0f, false, 1080f, 2410f))
        repeat(12) { i -> assertSamePose("card $i", poseOf(i, true, 300f, 0f, false), poseOf(i, false, 300f, 0f, true)) }
        assertEquals(GlassSwellOpening.PHASE_REWIND, o.moment(model, false, 300f, 0f, true, 1080f, 2410f))
        model.openState(o.momentTime, s)
        model.openState(300f, open)
        assertEquals(open.r, s.r, 0f)
        assertEquals(GlassSwellOpening.PHASE_REWIND, o.moment(model, false, 420f, 100f / 440f, true, 1080f, 2410f))
        assertEquals(200f, o.momentTime, 0.01f)
        o.moment(model, false, 600f, 300f / 440f, true, 1080f, 2410f)
        model.openState(o.momentTime, s)
        assertEquals("the app exactly, no drop", 0f, s.r, 0f)
        // Cut once the rim had left the screen: the drafted closing, which starts on the grid.
        o.moment(model, true, 690f, 0f, false, 1080f, 2410f)
        assertEquals(GlassSwellOpening.PHASE_CLOSE, o.moment(model, false, 690f, 0f, true, 1080f, 2410f))
        // Settled: the drafted closing.
        o.moment(model, true, 999f, 0f, false, 1080f, 2410f)
        assertEquals(GlassSwellOpening.PHASE_CLOSE, o.moment(model, false, Float.MAX_VALUE, 0.5f, true, 1080f, 2410f))
    }

    @Test
    fun goingAwayMidOpeningFadesTheDropAndSettlesTheCards() {
        val o = GlassSwellOpening
        o.moment(model, true, 250f, 0f, false, 1080f, 2410f)
        repeat(12) { i -> assertSamePose("card $i", poseOf(i, true, 250f, 0f, false), poseOf(i, false, 250f, 0f, false)) }
        assertEquals(GlassSwellOpening.PHASE_AWAY_CUT, o.moment(model, false, 250f, 0f, false, 1080f, 2410f))
        // The drop goes on spreading as it fades.
        o.moment(model, false, 330f, 80f / 440f, false, 1080f, 2410f)
        assertEquals(330f, o.momentTime, 0.01f)
        // Every card gone at the end, lifted ones set down.
        repeat(12) { i ->
            val p = poseOf(i, false, 400f, 1f, false)
            assertTrue("card $i: $p", p.alpha < 0.02f)
            assertEquals(0f, p.rotationX, 0.0001f)
        }
        // With no picture, a card the rim had not reached stays out.
        o.moment(model, true, 20f, 0f, false, 1080f, 2410f)
        assertEquals(0f, poseOf(0, false, 20f, 0.1f, false, picture = false).alpha, 0f)
        // Settled: the drafted closing away, no drop.
        o.moment(model, true, 999f, 0f, false, 1080f, 2410f)
        assertEquals(GlassSwellOpening.PHASE_AWAY, o.moment(model, false, Float.MAX_VALUE, 0.2f, false, 1080f, 2410f))
    }

    @Test
    fun aPreviewNeverTakesTheOverlaysCut() {
        val o = GlassSwellOpening
        o.moment(model, true, 300f, 0f, false, 1080f, 2410f)
        assertEquals(GlassSwellOpening.PHASE_REWIND, o.moment(model, false, 300f, 0f, true, 1080f, 2410f))
        // A preview (another size) closing after it settled, at the same time.
        val small = GlassSwellModel(2410f, 2000f, 1f)
        assertEquals(GlassSwellOpening.PHASE_CLOSE, o.moment(small, false, 2100f, 0.2f, true, 220f, 491f))
        assertEquals(GlassSwellOpening.PHASE_REWIND, o.moment(model, false, 420f, 0.3f, true, 1080f, 2410f))
    }

    private operator fun FloatArray.component6() = this[5]
    private operator fun FloatArray.component7() = this[6]
}
