package com.rohitvarma.gesturecontrol

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.*
import org.junit.Test

class ContinuousOpeningTest {
    private fun scene(kind: ContinuousKind, cols: Int = 3, count: Int = 9, scale: Float = 1f): ContinuousScene {
        val step=1038f/cols
        val slots=List(count) { i -> Rect((36f+i%cols*step)*scale,(722f+i/cols*360)*scale,(2f+(i%cols+1)*step)*scale,(1044f+i/cols*360)*scale) }
        return ContinuousScene(kind).apply { layout(1080*scale,2410*scale,slots,Rect(0f,0f,1080*scale,2410*scale),cols) }
    }
    @Test fun curlBeginsAtTheScreenAndEndsEntirelyOutsideItsLeftEdge() {
        for(scale in listOf(.28f,1f,1.333f)) {
            val s=scene(ContinuousKind.CURL,scale=scale);val xy=FloatArray(2)
            for(i in 0..120) {
                val x=s.width*i/120f
                s.update(0f);s.curl(x,241*scale,xy,0)
                assertEquals(x,xy[0],.001f);assertEquals(241*scale,xy[1],.001f)
                s.update(1500f);s.curl(x,241*scale,xy,0)
                assertTrue("curl remains on screen at $i: ${xy[0]}",xy[0]<0f)
            }
        }
    }
    @Test fun curlLiftFollowsTheRevealAndSettlesBeforeNativeCardHandover() {
        for (cols in 1..4) for (scale in listOf(.28f, 1f, 1.333f)) {
            val s = scene(ContinuousKind.CURL, cols, 12, scale)
            val previous = FloatArray(s.count) { 96f * scale }
            val opening = Array(301) { FloatArray(s.count) }
            for (frame in 0..300) {
                s.update(frame * 5f)
                for (k in 0 until s.count) {
                    val lift = s.curlCardLift(s.slots[k])
                    assertTrue("lift reverses during opening", lift <= previous[k] + .001f)
                    assertTrue(lift in 0f..(96f * scale + .001f))
                    previous[k] = lift
                    opening[frame][k] = lift
                    if (frame == 300) assertEquals(0f, lift, .001f)
                }
                if (cols > 1) assertTrue(s.curlCardLift(s.slots[0]) >= s.curlCardLift(s.slots[cols-1]))
            }
            for (frame in 300 downTo 0) {
                s.update(frame * 5f)
                for (k in 0 until s.count) assertEquals(opening[frame][k], s.curlCardLift(s.slots[k]), 0f)
            }
        }
    }
    @Test fun curlRespondsPromptlyAndLiftDialHasARealZeroAndSafeMaximum() {
        val s = scene(ContinuousKind.CURL)
        val xy = FloatArray(2)
        s.update(100f)
        var edge = Float.NEGATIVE_INFINITY
        for (i in 0..120) {
            s.curl(s.width*i/120f, 0f, xy, 0)
            edge = maxOf(edge, xy[0])
        }
        assertTrue("page must visibly reveal within its first 100ms", edge < s.width - 10f)
        for (amount in listOf(0f, 1f, 2f)) {
            s.revealLift = amount
            s.update(0f)
            assertEquals(96f * amount, s.curlCardLift(s.slots[0]), .001f)
            val nearBottom = Rect(36f, 2100f, 334f, 2380f)
            assertTrue(s.curlCardLift(nearBottom) <= 22.001f)
            for (time in 0..1500 step 5) {
                s.update(time.toFloat())
                if (amount == 0f) s.slots.forEach { assertEquals(0f, s.curlCardLift(it), 0f) }
            }
            s.slots.forEach { assertEquals(0f, s.curlCardLift(it), .001f) }
        }
        assertTrue(OpeningDial.REVEAL_LIFT in OpeningDial.of(RecentsMotion.CURL))
        assertFalse(OpeningDial.REVEAL_LIFT in OpeningDial.of(RecentsMotion.THREEFOLD))
    }
    @Test fun turningRowsStartAsUnbrokenScreenAndLandExactlyOnActualCardSlots() {
        for(cols in 1..4) for(count in listOf(1,7,9,16)) for(scale in listOf(.28f,1f)) {
            val s=scene(ContinuousKind.THREEFOLD,cols,count,scale);val xy=FloatArray(2)
            s.update(0f)
            for(i in 0 until s.rows) {
                val r=s.rowAt(i);s.rowPoint(r,0f,0f,xy,0)
                assertEquals(0f,xy[0],.002f);assertEquals(s.height*i/s.rows,xy[1],.002f)
                s.rowPoint(r,1f,1f,xy,0)
                assertEquals(s.width,xy[0],.002f);assertEquals(s.height*(i+1)/s.rows,xy[1],.002f)
            }
            s.update(1500f)
            for(k in 0 until count) {
                val r=s.rowAt(k/cols);val slot=s.slots[k]
                s.rowPoint(r,(slot.left-r.target.left)/r.target.width,(slot.top-r.target.top)/r.target.height,xy,0)
                assertEquals(slot.left,xy[0],.003f);assertEquals(slot.top,xy[1],.003f)
                s.rowPoint(r,(slot.right-r.target.left)/r.target.width,(slot.bottom-r.target.top)/r.target.height,xy,0)
                assertEquals(slot.right,xy[0],.003f);assertEquals(slot.bottom,xy[1],.003f)
            }
        }
    }
    @Test fun turningCardFacesClearTheScreenEdges() {
        val s=scene(ContinuousKind.THREEFOLD);val xy=FloatArray(2)
        for(frame in 0..300) {
            s.update(frame*5f)
            for(i in 0 until s.rows) {
                val r=s.rowAt(i)
                if(!r.back) continue
                for(u in 0..1) for(v in 0..1) {
                    s.rowPoint(r,u.toFloat(),v.toFloat(),xy,0)
                    assertTrue("left edge ${xy[0]}",xy[0]>=7.9f)
                    assertTrue("right edge ${xy[0]}",xy[0]<=s.width-7.9f)
                }
            }
        }
    }
    @Test fun projectionsStayFiniteThroughoutBothMotions() {
        for(kind in ContinuousKind.entries) {
            val s=scene(kind);val xy=FloatArray(2)
            for(frame in 0..300) {
                s.update(frame*5f)
                for(i in 0..80) { s.curl(s.width*i/80f,0f,xy,0);assertTrue(xy.all { it.isFinite() }) }
                for(i in 0 until s.rows) for(u in 0..1) for(v in 0..1) {
                    s.rowPoint(s.rowAt(i),u.toFloat(),v.toFloat(),xy,0);assertTrue(xy.all { it.isFinite() })
                }
            }
        }
    }
    @Test fun interruptedReturnRetracesCurrentPoseAndAwayNeverRestoresTheApp() {
        for(opening in listOf(CurlOpening,ThreefoldOpening)) for(cut in listOf(0f,400f,1100f,1500f)) {
            assertEquals(cut,opening.moment(false,cut,0f,cut,true,true)!!,0f)
            assertEquals(0f,opening.moment(false,cut,1f,cut,true,true)!!,0f)
            assertTrue(opening.moment(false,cut,.5f,cut,false,true)!!>=cut)
            val pose=CardPose()
            opening.poseCard(pose,false,cut,1f,false,true,1f,true,cut)
            assertEquals(0f,pose.alpha,0f)
        }
    }
}
