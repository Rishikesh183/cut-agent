package com.cutagent.editor.model

import org.junit.Assert.*
import org.junit.Test

class TrimFrameTest {
    private val shot=Clip(sourceId="take",inUs=12*SECOND,outUs=24*SECOND)
    private val saved=Placement(shot,8*SECOND)

    @Test fun fractionalJoinNeverFallsBackIntoThePreviousClip() {
        val p=Project(clips=listOf(shot.copy(inUs=0,outUs=1_033_333),shot.copy(id="second")))
        assertEquals(1033L,TrimFrame.playerMs(p,1_033_332))
        assertEquals(1034L,TrimFrame.playerMs(p,1_033_333))
        assertEquals(1034L,TrimFrame.playerMs(p,1_033_334))
        assertFalse(TimelineCut.canSplit(p,shot.id,1_033_333))
        assertTrue(TimelineCut.canSplit(p,shot.id,1_500_000))
    }

    @Test fun trimmingRetimedClipKeepsLastKeyInsideTheVisibleSpan() {
        val c=Clip(sourceId="take",outUs=3*SECOND,speed=1.5f,keys=listOf(MotionKey(0),MotionKey(2*SECOND)))
        val result=Edits.trim(Project(clips=listOf(c)),c.id,100_001,2_000_000).clips.single()
        assertEquals(result.durationUs,result.keys.last().timeUs)
    }

    @Test fun leftHandleUsesTheOriginalSourceClockWithoutMovingTheTimeline() {
        val shorter=TrimFrame.main(saved,shot.copy(inUs=15*SECOND),true,30)
        assertEquals(11*SECOND,shorter.timelineUs)
        assertEquals(15*SECOND,shorter.sourceUs)
        assertFalse(shorter.outside)
        val restored=TrimFrame.main(saved,shot.copy(inUs=8*SECOND),true,30)
        assertEquals(8*SECOND,restored.sourceUs)
        assertEquals(saved.startUs,restored.timelineUs)
        assertTrue(restored.outside)
    }

    @Test fun rightHandleShowsLastRetainedFrameAtDifferentSpeeds() {
        for(speed in listOf(.25f,.5f,1f,2f,4f)) for(fps in listOf(24,30,60)) {
            val original=shot.copy(speed=speed)
            val draft=original.copy(outUs=18*SECOND)
            val frame=TrimFrame.main(Placement(original,8*SECOND),draft,false,fps)
            assertFalse(frame.outside)
            assertTrue(frame.sourceUs!! in draft.inUs until draft.outUs)
            val p=Project(output=Output(fps=fps),clips=listOf(Clip(outUs=8*SECOND,background=Background()),original))
            val edit=TimelineCut.trim(p,draft,false)
            assertEquals(edit.positionUs.toDouble(),frame.timelineUs.toDouble(),2.0)
            assertTrue(edit.positionUs < edit.project.durationUs)
            val extended=TrimFrame.main(Placement(original,8*SECOND),original.copy(outUs=28*SECOND),false,fps)
            assertTrue(extended.outside)
            assertTrue(extended.sourceUs!! in original.outUs until 28*SECOND)
        }
    }

    @Test fun tinyClipAndTimedLayerNeverPreviewTheFollowingShot() {
        val tiny=shot.copy(speed=4f,outUs=shot.inUs+MIN_CLIP)
        assertEquals(shot.inUs,TrimFrame.main(Placement(tiny,0),tiny,false,24).sourceUs)
        val item=LayerItem("v",LayerKind.IMAGE,"Camera",2*SECOND,7*SECOND)
        val video=ImageLayer(id="v",sourceId="take",startUs=item.startUs,endUs=item.endUs,inUs=4*SECOND,speed=2f)
        val before=TrimFrame.layer(item,item.copy(startUs=SECOND),true,30,video)
        assertTrue(before.outside)
        assertEquals(2*SECOND,before.sourceUs)
        val inside=TrimFrame.layer(item,item.copy(endUs=6*SECOND),false,30,video)
        assertEquals(6*SECOND-33_333,inside.timelineUs)
        assertFalse(inside.outside)
    }

    @Test fun isolatedSourceKeepsCanvasAndCropWithoutCompositingOtherTracks() {
        val video=Source(id="take",path="test",name="Video",mime="video/mp4",durationUs=40*SECOND,width=1920,height=1080)
        val sources=mapOf(video.id to video)
        val clip=shot.copy(speed=2f,geometry=ClipGeometry(crop=SourceCrop(left=.1f)))
        val p=Project(clips=listOf(Clip(outUs=8*SECOND,background=Background()),clip),titles=listOf(Title(endUs=SECOND)))
        val source=TrimFrame.sourceProject(p,clip.id,sources)!!
        Validator.validate(source,sources)
        assertEquals(CanvasSize.resolve(p,sources),CanvasSize.resolve(source,sources))
        assertEquals(clip.geometry,source.clips.single().geometry)
        assertTrue(source.muted)
        assertTrue(source.titles.isEmpty())
        assertEquals(video.durationUs,source.durationUs)
        assertEquals(0L,source.clips.single().inUs)
        assertEquals(12*SECOND,p.clips.last().inUs)
    }
}
