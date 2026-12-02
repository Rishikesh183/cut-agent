package com.cutagent.editor.model

import org.junit.Assert.*
import org.junit.Test

class TimelineViewportTest {
    @Test fun `zoom changes distance but preserves time`() {
        for(rate in listOf(9.0,72.0,143.3,1234.5,2880.0)) {
            assertEquals(SECOND,TimelineViewport.time(TimelineViewport.x(SECOND,0.0,rate),0.0,rate))
        }
    }
    @Test fun `adaptive frame ruler labels cross a second boundary without drift`() {
        val rate=250.0;val grid=TimelineViewport.ruler(rate,30,82f)
        val ticks=TimelineViewport.ticks(0.0,350f,rate,grid,30,10*SECOND)
        assertEquals(listOf("0f","10f","20f","1s"),ticks.take(4).map {it.label})
        assertEquals(SECOND,ticks[3].timeUs)
    }
    @Test fun `adaptive frame ruler respects a different output fps`() {
        val rate=440.0;val grid=TimelineViewport.ruler(rate,25,82f)
        val ticks=TimelineViewport.ticks(0.0,500f,rate,grid,25,10*SECOND)
        assertEquals(SECOND,ticks[5].timeUs)
    }
    @Test fun `playhead remains centered at all zooms including edit boundaries`() {
        for(head in listOf(0L,10*SECOND,100*SECOND)) for(rate in listOf(9.0,72.0,432.0,2880.0)) {
            assertEquals(200f,TimelineViewport.x(head,TimelineViewport.centeredStart(head,400f,rate),rate),.001f)
        }
    }
    @Test fun `frame zoom remains accurate late in a ten hour edit with bounded tick count`() {
        val start=10*60*60*SECOND.toDouble();val rate=2880.0
        val ticks=TimelineViewport.ticks(start,400f,rate,TimelineViewport.ruler(rate,30,82f),30,(10*60*60+5)*SECOND)
        assertTrue(ticks.size<12)
        assertEquals(start.toLong(),ticks.first().timeUs)
        assertEquals(96f,TimelineViewport.x(ticks[1].timeUs,start,rate),.01f)
    }
    @Test fun `ruler automatically transitions from seconds to single frames`() {
        assertFalse(TimelineViewport.ruler(72.0,30,82f).frames)
        assertTrue(TimelineViewport.ruler(144.0,30,82f).frames)
        assertEquals(RulerScale(1,true),TimelineViewport.ruler(2880.0,30,82f))
    }
    @Test fun `all layers and ruler move by the same distance during playback`() {
        val a=TimelineViewport.centeredStart(SECOND,400f,432.0)
        val b=TimelineViewport.centeredStart(2*SECOND,400f,432.0)
        for(t in listOf(0L,SECOND,5*SECOND)) assertEquals(-432f,TimelineViewport.x(t,b,432.0)-TimelineViewport.x(t,a,432.0),.001f)
    }
    @Test fun `drag scrubs under fixed playhead in the direction of content movement`() {
        assertEquals(3*SECOND,TimelineViewport.scrub(2*SECOND,-72f,72.0,10*SECOND,30))
        assertEquals(0L,TimelineViewport.scrub(SECOND,400f,72.0,10*SECOND,30))
        assertEquals(10*SECOND,TimelineViewport.scrub(SECOND,-4000f,72.0,10*SECOND,30))
    }
    @Test fun `frame snapping uses rational output timestamp`() {
        assertEquals(333333L,TimelineViewport.snap(334000,30))
        assertEquals(1_000_000L,TimelineViewport.snap(999999,30))
    }
    @Test fun `negative viewport padding never creates negative ruler timestamps`() {
        val start=TimelineViewport.centeredStart(0,400f,72.0)
        val ticks=TimelineViewport.ticks(start,400f,72.0,TimelineViewport.ruler(72.0,30,82f),30,100000)
        assertEquals(listOf(0L),ticks.map {it.timeUs})
    }
    @Test fun `adaptive labels maintain spacing at fractional zoom and device densities`() {
        for(density in listOf(1f,2.625f,3.5f)) for(rate in listOf(9.0,65.3,100.1,440.2,900.8,2880.0)) {
            val scale=TimelineViewport.ruler(rate*density,30,82*density)
            assertTrue(scale.intervalUs(30)/SECOND*rate>=82-.01)
        }
    }
}
