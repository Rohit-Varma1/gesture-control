package com.rohitvarma.gesturecontrol

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.*
import org.junit.Test

class GalleryOpeningTest {
    private val slots = List(9) { i -> Rect(36f + i % 3 * 346f, 722f + i / 3 * 360f, 348f + i % 3 * 346f, 1044f + i / 3 * 360f) }
    private fun scene(kind: GalleryKind, scale: Float = 1f, depth: Float = 1f) = GalleryScene(kind).apply {
        layout(1080f * scale, 2410f * scale, this@GalleryOpeningTest.slots.map { Rect(it.left * scale, it.top * scale, it.right * scale, it.bottom * scale) },
            Rect(0f, 0f, 1080f * scale, 2410f * scale), 3, 42f * scale, mapOf(OpeningDial.SPACE to depth))
    }
    private fun assertRect(s: GalleryScene, p: GalleryScene.Pane, r: Rect) {
        val q = FloatArray(8)
        assertTrue(s.corners(p, q))
        val expected = floatArrayOf(r.left, r.top, r.right, r.top, r.right, r.bottom, r.left, r.bottom)
        q.forEachIndexed { i, value -> assertEquals("corner $i", expected[i], value, 0.05f) }
    }
    @Test fun beginsAsTheActualScreenAndLandsExactlyInTheRealSlots() {
        GalleryKind.entries.forEach { kind -> listOf(.4f, 1f, 1.3333f).forEach { scale ->
            val s = scene(kind, scale)
            s.update(0f)
            assertRect(s, s.app, Rect(0f, 0f, 1080f * scale, 2410f * scale))
            s.update(s.openMillis - .01f)
            slots.forEachIndexed { i, r -> assertRect(s, s.cards[i], Rect(r.left * scale, r.top * scale, r.right * scale, r.bottom * scale)) }
            assertEquals(0f, s.atmosphere, 0f)
            assertEquals(1f, s.cardAlpha, 0f)
            assertEquals(1f, s.pictureMix, 0f)
        } }
    }
    @Test fun projectionsStayFiniteAndCardsSortByCameraDepth() {
        GalleryKind.entries.forEach { kind -> listOf(0f, 1f, 2f).forEach { depth ->
            val s = scene(kind, depth = depth)
            val q = FloatArray(8)
            for (frame in 0..180) {
                s.update(frame / 180f * s.openMillis)
                assertTrue(s.corners(s.app, q))
                assertEquals((0 until s.count).toSet(), s.order.take(s.count).toSet())
                var previous = Float.MAX_VALUE
                for (i in 0 until s.count) {
                    val pane = s.cards[s.order[i]]
                    assertTrue(s.corners(pane, q))
                    assertTrue(s.distance(pane) <= previous + .001f)
                    previous = s.distance(pane)
                }
            }
        } }
    }
    @Test fun interruptedReturnStartsExactlyAtTheCurrentSceneAndFinishesAtTheScreen() {
        listOf(RotundaOpening, ConcertinaOpening, SilkVaultOpening, TerracesOpening).forEach { opening ->
            listOf(0f, 230f, 900f, opening.openMillis).forEach { cut ->
                assertEquals(cut, opening.moment(false, cut, 0f, cut, true, true)!!, 0f)
                assertEquals(0f, opening.moment(false, cut, 1f, cut, true, true)!!, 0f)
                var last = cut
                for (f in 0..120) {
                    val t = opening.moment(false, cut, f / 120f, cut, true, true)!!
                    assertTrue(t <= last); last = t
                }
            }
        }
    }
    @Test fun realCardsAndSceneNeverDoubleDrawAtHandoffAndAwayExitFinishes() {
        listOf(RotundaOpening, ConcertinaOpening, SilkVaultOpening, TerracesOpening).forEach { opening ->
            val pose = CardPose()
            opening.poseCard(pose, true, opening.openMillis - .1f, 0f, false, true, 1f, true, -1f)
            assertEquals(0f, pose.alpha, 0f)
            pose.reset()
            opening.poseCard(pose, true, opening.openMillis, 0f, false, true, 1f, true, -1f)
            assertEquals(1f, pose.alpha, 0f)
            pose.reset()
            opening.poseCard(pose, false, Float.MAX_VALUE, 1f, false, true, 1f, true, -1f)
            assertEquals(0f, pose.alpha, 0f)
        }
    }
    @Test fun singleColumnPartialRowsAndEmptyListsRemainProjectable() {
        GalleryKind.entries.forEach { kind -> for (cols in 1..4) for (count in listOf(0, 1, 7, 16)) {
            val s = GalleryScene(kind)
            val rects = List(count) { i -> val w = 1000f / cols; Rect(40f + i % cols * w, 350f + i / cols * 300f, 20f + (i % cols + 1) * w, 620f + i / cols * 300f) }
            s.layout(1080f, 2410f, rects, null, cols, 42f, emptyMap())
            for (frame in 0..60) {
                s.update(frame / 60f * s.openMillis)
                for (i in 0 until count) assertTrue(s.corners(s.cards[i], FloatArray(8)))
            }
        } }
    }
}
