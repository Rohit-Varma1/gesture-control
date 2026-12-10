package com.rohitvarma.gesturecontrol

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/** Ripple against its approved draft (ripple.js), on his Pixel's numbers: 1080 x 2410, thumb at 2000. */
class RippleOpeningTest {
    private val bounds = Size(1080f, 2410f)
    private val thumb = Offset(1080f, 2000f)
    private val model = RippleModel(2410f, 866f, 2000f)

    // The draft's cards (geometry.json): three across at 38, 383, 730; rows at 693, 1053, 1415, 1776; 313 x 323.
    private val cardX = floatArrayOf(38f, 383f, 730f)
    private val cardY = floatArrayOf(693f, 1053f, 1415f, 1776f)
    private fun slot(i: Int) = Rect(cardX[i % 3], cardY[i / 3], cardX[i % 3] + 313f, cardY[i / 3] + 323f)
    private fun radius(i: Int) = hypot(slot(i).center.x - 866f, slot(i).center.y - 2000f)

    private fun pose(
        i: Int,
        opening: Boolean,
        t: Float,
        exit: Float,
        returning: Boolean,
        picture: Boolean = true,
        dials: Map<OpeningDial, Float> = emptyMap(),
        thumbAt: Offset = thumb,
    ) = CardPose().also {
        VisualRecentsMotion.pose(
            it, RecentsMotion.RIPPLE, opening, t, exit, slot(i), i, 12, i / 3, i % 3, 4, bounds, 2.625f,
            returning = returning, pictureShown = picture, thumb = thumbAt, dials = dials,
        )
    }

    @Test
    fun theTrainFollowsTheDraft() {
        val s = RippleModel.State()
        // [t, R1, then each crest's radius, sigma, height] from the draft's openRings.
        val open = arrayOf(
            floatArrayOf(30f, 228.496f, 228.496f, 57.828f, 0.64312f, 0f, 56f, 0f, 0f, 56f, 0f),
            floatArrayOf(100f, 733.753f, 733.753f, 61.870f, 0.93512f, 493.753f, 59.950f, 0.67751f, 253.753f, 58.030f, 0.41613f),
            floatArrayOf(300f, 1943.357f, 1943.357f, 71.547f, 0.75941f, 1703.357f, 69.627f, 0.54773f, 1463.357f, 67.707f, 0.34243f),
            floatArrayOf(600f, 2900f, 2900f, 79.2f, 0.75f, 2660f, 77.28f, 0.525f, 2420f, 75.36f, 0.315f),
        )
        for (row in open) {
            model.openState(row[0], s)
            assertEquals("R1 at ${row[0]}", row[1], s.r1, 0.05f)
            for (k in 0 until 3) {
                assertEquals("open crest $k R at ${row[0]}", row[2 + 3 * k], s.r[k], 0.05f)
                assertEquals("open crest $k sigma at ${row[0]}", row[3 + 3 * k], s.s[k], 0.01f)
                assertEquals("open crest $k height at ${row[0]}", row[4 + 3 * k], s.a[k], 0.0005f)
            }
        }
        val close = arrayOf(
            floatArrayOf(30f, 2028.972f, 0.63644f, 0.44297f, 0.26578f, 0.74074f),
            floatArrayOf(200f, 1121.264f, 0.87138f, 0.58191f, 0.33410f, 1f),
            floatArrayOf(400f, 234.219f, 0.84546f, 0.57873f, 0.33575f, 1f),
        )
        for (row in close) {
            model.closeState(row[0], s)
            assertEquals("close R1 at ${row[0]}", row[1], s.r1, 0.05f)
            for (k in 0 until 3) assertEquals("close crest $k at ${row[0]}", row[2 + k], s.a[k], 0.0005f)
            assertEquals(row[5], s.fadeIn, 0.0005f)
        }
    }

    @Test
    fun cardsBobAsTheDraftsCardsBob() {
        // [card, t, lift, rock] from the draft's simulated springs.
        val open = arrayOf(
            floatArrayOf(0f, 300f, 0.80374f, -0.27409f), floatArrayOf(0f, 500f, -0.17473f, 0.14497f),
            floatArrayOf(5f, 150f, 0.50235f, 0.84819f), floatArrayOf(5f, 300f, 0.18607f, -0.53314f),
            floatArrayOf(10f, 50f, 0.09680f, 0.75175f), floatArrayOf(10f, 150f, 0.93809f, -0.77019f),
            floatArrayOf(11f, 150f, 0.85992f, -0.77882f), floatArrayOf(11f, 500f, 0.05170f, -0.02174f),
        )
        val out = FloatArray(2)
        for (row in open) {
            val i = row[0].toInt()
            model.bobAt(model.bob(radius(i)), true, row[1], out)
            assertEquals("card $i lift at ${row[1]}", row[2], out[0], 0.01f)
            assertEquals("card $i rock at ${row[1]}", row[3], out[1], 0.01f)
        }
        val close = arrayOf(floatArrayOf(0f, 300f, 0.71522f, 0.51986f), floatArrayOf(11f, 470f, 0.83763f, -0.92167f))
        for (row in close) {
            val i = row[0].toInt()
            model.bobAt(model.bob(radius(i)), false, row[1], out)
            assertEquals("card $i closing lift at ${row[1]}", row[2], out[0], 0.01f)
            assertEquals("card $i closing rock at ${row[1]}", row[3], out[1], 0.01f)
        }
    }

    @Test
    fun theCardsFloatAsDraftedAndEveryDialReachesNothing() {
        // Card 10 at 150 ms: lift 0.938, rock -0.770, as drafted.
        val p = pose(10, opening = true, t = 150f, exit = 0f, returning = false)
        assertEquals(1f + 0.05f * 0.93809f, p.scaleX, 0.001f)
        assertEquals(14f * 0.93809f, hypot(p.translationX, p.translationY), 0.15f)
        assertEquals(4.5f * 0.77019f, hypot(p.rotationX, p.rotationY), 0.05f)
        assertEquals(1f, p.alpha, 0f)
        val still = pose(10, opening = true, t = 150f, exit = 0f, returning = false, dials = mapOf(OpeningDial.BOB to 0f))
        assertEquals(1f, still.scaleX, 0f)
        assertEquals(0f, still.translationX, 0f)
        assertEquals(0f, still.rotationX, 0f)
        assertEquals(0f, still.rotationY, 0f)
    }

    @Test
    fun theOpeningEndsOnTheGridAndTheClosingOnTheApp() {
        repeat(12) { i ->
            val p = pose(i, opening = true, t = 711f, exit = 0f, returning = false)
            assertEquals(1f, p.scaleX, 0f)
            assertEquals(0f, p.translationX, 0f)
            assertEquals(0f, p.translationY, 0f)
            assertEquals(0f, p.rotationX, 0f)
            assertEquals(0f, p.rotationY, 0f)
            assertEquals(1f, p.alpha, 0f)
        }
        val s = RippleModel.State()
        // The opening: the whole train has left the screen well before its end.
        assertTrue(model.openGone(600f))
        model.openState(0f, s)
        assertEquals(0f, s.gridOn, 0f)
        assertEquals(0f, s.a[0], 0f)
        // The closing back into the app: the train has run into the thumb and left nothing there.
        model.closeState(RippleModel.CLOSE_MS, s)
        assertEquals(0f, s.r1, 0f)
        assertEquals(0f, s.gridOn, 0f)
        for (k in 0 until 3) assertEquals(0f, s.a[k], 0f)
        // Its first frame is the grid as it was (no water yet).
        model.closeState(0f, s)
        assertEquals(0f, s.fadeIn, 0f)
        for (k in 0 until 3) assertEquals(0f, s.a[k], 0f)
    }

    @Test
    fun withNoPictureEachCardComesInAsTheCrestReachesIt() {
        fun alpha(i: Int, t: Float) = pose(i, opening = true, t = t, exit = 0f, returning = false, picture = false).alpha
        repeat(12) { i ->
            assertEquals("card $i at the start", 0f, alpha(i, 0f), 0.01f)
            assertEquals("card $i settled", 1f, alpha(i, 600f), 0f)
        }
        // The card nearest the thumb comes in before the farthest.
        assertTrue(alpha(11, 120f) > alpha(0, 120f))
    }

    @Test
    fun goingAwayLeavesNothing() {
        repeat(12) { i ->
            assertTrue(pose(i, opening = false, t = 1000f, exit = 1f, returning = false).alpha < 0.02f)
        }
        // Cut short mid-opening, going away still leaves nothing.
        pose(0, opening = true, t = 200f, exit = 0f, returning = false)
        repeat(12) { i ->
            assertTrue(pose(i, opening = false, t = 300f, exit = 1f, returning = false).alpha < 0.02f)
        }
        pose(0, opening = true, t = 800f, exit = 0f, returning = false)
    }

    @Test
    fun aSwipeFromTheLeftIsTheMirrorImage() {
        val right = RippleOpening.modelFor(1080f, 2410f, Offset(1080f, 2000f))
        val left = RippleOpening.modelFor(1080f, 2410f, Offset(0f, 2000f))
        assertEquals(866f, right.cx, 0f)
        assertEquals(214f, left.cx, 0f)
        assertEquals(right.far, left.far, 0.001f)
        val mirrored = Rect(1080f - slot(2).right, slot(2).top, 1080f - slot(2).left, slot(2).bottom)
        val a = pose(2, opening = true, t = 220f, exit = 0f, returning = false)
        val b = CardPose().also {
            VisualRecentsMotion.pose(
                it, RecentsMotion.RIPPLE, true, 220f, 0f, mirrored, 0, 12, 0, 0, 4, bounds, 2.625f,
                returning = false, pictureShown = true, thumb = Offset(0f, 2000f),
            )
        }
        assertEquals(a.scaleX, b.scaleX, 0.0001f)
        assertEquals(a.translationX, -b.translationX, 0.01f)
        assertEquals(a.translationY, b.translationY, 0.01f)
        assertEquals(a.rotationY, -b.rotationY, 0.01f)
        assertEquals(a.rotationX, b.rotationX, 0.01f)
    }

    @Test
    fun anyScreenShapeClearsTheScreen() {
        listOf(Size(1080f, 2410f), Size(720f, 1600f), Size(2208f, 1840f), Size(1840f, 2208f)).forEach { size ->
            listOf(0f, 0.5f, 1f).forEach { y ->
                val m = RippleOpening.modelFor(size.width, size.height, Offset(size.width, size.height * y))
                assertTrue("$size at $y", m.openGone(RippleModel.T_RUN))
                assertTrue(m.runEnd >= 2900f)
            }
        }
    }
}
