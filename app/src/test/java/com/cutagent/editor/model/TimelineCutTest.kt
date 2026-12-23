package com.cutagent.editor.model

import org.junit.Assert.*
import org.junit.Test

class TimelineCutTest {
    private val take = Clip(sourceId="recording",outUs=24*SECOND)
    private val original = Project(clips=listOf(take))
    private val split = TimelineCut.split(original,take.id,8*SECOND)
    private val three = TimelineCut.split(split.project,split.selected!!,12*SECOND).project
    private val middle = three.clips[1]

    @Test fun deleteMiddleKeepsSourceFrameAndRestoresOriginalFourSeconds() {
        val result = TimelineCut.delete(three,middle.id,13*SECOND)
        val right = result.project.clips.last()
        assertEquals(9*SECOND,result.positionUs)
        assertEquals(right.id,result.selected)
        assertEquals(12*SECOND,right.inUs)
        assertEquals(13*SECOND,right.inUs + result.positionUs - 8*SECOND)
        val draft = TimelineCut.edge(right,true,-3_970_000,take.outUs,result.project.clips.first(),90_000)
        assertEquals(8*SECOND,draft.inUs)
        val restored = TimelineCut.trim(result.project,draft,true)
        assertEquals(8*SECOND,restored.positionUs)
        assertEquals(original.durationUs,restored.project.durationUs)
        assertEquals(8*SECOND,restored.project.clips.first().outUs)
        assertEquals(24*SECOND,restored.project.clips.last().outUs)
    }

    @Test fun deleteMapsBeforeInsideEndAndLastClip() {
        for (time in listOf(7L,8L,10L,12L,13L)) {
            val result=TimelineCut.delete(three,middle.id,time*SECOND)
            assertEquals((when {time<8 -> time;time<=12 -> 8L;else -> time-4})*SECOND,result.positionUs)
            assertEquals(if(time<8) three.clips.first().id else three.clips.last().id,result.selected)
        }
        val end=TimelineCut.delete(three,three.clips.last().id,20*SECOND)
        assertEquals(middle.id,end.selected)
        assertEquals(12*SECOND,end.positionUs)
        val empty=TimelineCut.delete(original,take.id,SECOND)
        assertNull(empty.selected)
        assertEquals(0L,empty.positionUs)
    }

    @Test fun fastSourceAndRightEdgeUseOriginalTimes() {
        val fast=take.copy(speed=2f)
        val p=Project(clips=listOf(fast))
        val a=TimelineCut.split(p,fast.id,4*SECOND)
        val b=TimelineCut.split(a.project,fast.id,6*SECOND)
        val cut=TimelineCut.delete(b.project,a.selected!!,7*SECOND)
        assertEquals(5*SECOND,cut.positionUs)
        val left=TimelineCut.edge(cut.project.clips.first(),false,2*SECOND,take.outUs,cut.project.clips.last(),0)
        val restored=TimelineCut.trim(cut.project,left,false)
        assertEquals(12*SECOND,left.outUs)
        assertEquals(12*SECOND,restored.project.durationUs)
        assertEquals(6*SECOND-33_333,restored.positionUs)
        assertEquals(0L,TimelineCut.edge(middle,true,-30*SECOND,take.outUs,null,0).inUs)
        assertEquals(take.outUs,TimelineCut.edge(middle,false,30*SECOND,take.outUs,null,0).outUs)
    }

    @Test fun deletingAnOverlayDoesNotRippleMainVideo() {
        val title=Title(endUs=3*SECOND)
        val result=TimelineCut.delete(original.copy(titles=listOf(title)),title.id,9*SECOND)
        assertEquals(original,result.project)
        assertEquals(9*SECOND,result.positionUs)
    }
}
