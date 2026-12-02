package com.cutagent.editor.model

import org.junit.Assert.*
import org.junit.Test

class ClipTransitionsTest {
    @Test fun `all four transition packs have stable distinct IDs and bounded deterministic poses`() {
        assertEquals(5,ClipTransitions.packs.size);assertEquals(30,ClipTransitions.presets.size)
        assertEquals(30,ClipTransitions.presets.map {it.first}.distinct().size)
        for((preset,_) in ClipTransitions.presets.drop(1).filter {it.first!="photo_crossfade"}) {
            val original=project()
            val p=ClipTransitions.set(original,"a",preset,400_000)
            assertEquals(TransitionPose(),ClipTransitions.pose(p,"b",SECOND))
            for(i in 0..20) {
                val pose=ClipTransitions.pose(p,"b",i*10_000L)
                assertEquals(pose,ClipTransitions.pose(p,"b",i*10_000L))
                assertTrue(listOf(pose.amount,pose.white,pose.scale,pose.x,pose.y,pose.rotation,pose.blur,pose.pixel,pose.chromatic,pose.progress,pose.strength).all {it.isFinite()})
                assertTrue(pose.scale>0 && pose.amount in 0f..1f && pose.progress in 0f..1f)
            }
            val out=ClipTransitions.pose(p,"a",3*SECOND);val into=ClipTransitions.pose(p,"b",0)
            assertEquals(1f,out.strength,0f);assertEquals(1f,into.strength,0f)
            val staysFull=preset in ClipTransitions.packs.first {it.id=="punch"}.presets.map {it.first} && preset!="flash_zoom"
            if(staysFull) assertEquals(0f,out.amount,0f)
            else if(out.reveal==0) assertEquals(1f,out.amount,0f) else {assertEquals(1f,out.progress,0f);assertEquals(out.reveal,into.reveal)}
            assertTrue(PreviewChanges.canReuse(original,p))
        }
        val push=ClipTransitions.set(project(),"a","push_left",400_000)
        assertTrue(ClipTransitions.pose(push,"a",3*SECOND-100_000).x<0)
        assertTrue(ClipTransitions.pose(push,"b",100_000).x>0)
    }
    private val a=Clip(id="a",outUs=3*SECOND,background=Background())
    private val b=Clip(id="b",outUs=2*SECOND,background=Background())
    private val c=Clip(id="c",outUs=SECOND,background=Background())
    private fun project()=Project(clips=listOf(a,b,c),titles=listOf(Title(text="Keep timing",startUs=SECOND,endUs=4*SECOND)))
    @Test fun `boundary presets persist without moving clips captions or changing duration`() {
        val original=project()
        for(preset in ClipTransitions.presets.drop(1).filter {it.first!="photo_crossfade"}.map {it.first}) {
            val changed=ClipTransitions.set(original,"a",preset,400_000)
            Validator.validate(changed,emptyMap())
            assertEquals(original.durationUs,changed.durationUs)
            assertEquals(original.placements().map {it.startUs},changed.placements().map {it.startUs})
            assertEquals(original.titles,changed.titles)
            assertEquals(changed,decodeProject(projectJson.encodeToString(Project.serializer(),changed)))
            assertEquals(original,ClipTransitions.set(changed,"a","none",400_000))
        }
    }
    @Test fun `both halves meet at black or white and zoom only exists in its boundary window`() {
        val black=ClipTransitions.set(project(),"a","fade_black",400_000)
        assertEquals(1f,ClipTransitions.pose(black,"a",3*SECOND).amount,0f)
        assertEquals(1f,ClipTransitions.pose(black,"b",0).amount,0f)
        assertEquals(0f,ClipTransitions.pose(black,"a",SECOND).amount,0f)
        assertEquals(.5f,ClipTransitions.pose(black,"a",3*SECOND-100_000).amount,.001f)
        val white=ClipTransitions.set(black,"a","flash_white",400_000)
        assertEquals(1f,ClipTransitions.pose(white,"b",0).white,0f)
        val zoom=ClipTransitions.set(black,"a","zoom_fade",400_000)
        assertTrue(ClipTransitions.pose(zoom,"b",0).scale>1f)
        assertEquals(1f,ClipTransitions.pose(zoom,"b",SECOND).scale,0f)
        assertTrue(PreviewChanges.canReuse(black,zoom))
        assertEquals(ClipTransitions.pose(white,"b",0),ClipTransitions.pose(project(),"b",0,white.clips.first()))
    }
    @Test fun `split carries outgoing transition and delete reorder duplicate do not attach it to another clip`() {
        val before=ClipTransitions.set(project(),"a","fade_black",400_000)
        val split=Edits.split(before,"a",SECOND)
        assertEquals("none",split.clips[0].transition.preset)
        assertEquals("b",split.clips[1].transition.rightId)
        Validator.validate(split,emptyMap())
        assertEquals("none",Edits.delete(before,"b").clips.first().transition.preset)
        assertTrue(Edits.reorder(before,"b",1).clips.all {it.transition.preset=="none"})
        val duplicated=ClipTransitions.prune(before.copy(clips=listOf(before.clips[0],before.clips[0].copy(id="copy"),b,c)))
        assertEquals("none",duplicated.clips[0].transition.preset)
        assertEquals("b",duplicated.clips[1].transition.rightId)
    }
    @Test fun `short clips clamp the effect window and older projects migrate with no transition`() {
        val p=Project(clips=listOf(a.copy(outUs=50_000),b))
        val changed=ClipTransitions.set(p,"a","fade_black",2*SECOND)
        assertEquals(50_000L,ClipTransitions.duration(changed.clips[0],b))
        assertEquals(0f,ClipTransitions.pose(changed,"b",25_000).amount,0f)
        val old=decodeProject("""{"version":10,"clips":[{"id":"old","outUs":1000000}]}""")
        assertEquals(15,old.version);assertEquals(ClipTransition(),old.clips.single().transition)
        assertTrue(runCatching {ClipTransitions.set(project(),"c","fade_black",400_000)}.isFailure)
        assertTrue(runCatching {ClipTransitions.set(project(),"a","unknown",400_000)}.isFailure)
        assertTrue(runCatching {ClipTransitions.set(project(),"a","fade_black",1)}.isFailure)
    }
    @Test fun `shader and preview clocks use clip local time after the first clip and speed changes`() {
        val video=Clip(id="video",sourceId="source",inUs=10*SECOND,outUs=14*SECOND,speed=2f,entrance=Animation("fade"))
        val p=Project(clips=listOf(a,video))
        assertEquals(0L,AnimationPreview.localTime(video,3*SECOND,p))
        assertEquals(100_000L,AnimationPreview.localTime(video,3*SECOND+100_000,p))
        assertEquals(2*SECOND,AnimationPreview.localTime(video,6*SECOND,p))
        val range=AnimationPreview.range(video,3*SECOND,false)
        assertEquals(3*SECOND,range.startUs);assertTrue(range.endUs<=5*SECOND)
    }

    private fun joined(preset: String)=Project(clips=listOf(Clip(id="a",sourceId="s",inUs=0,outUs=2_000_000,transition=ClipTransition("b",preset,400_000)),Clip(id="b",sourceId="s",inUs=0,outUs=2_000_000)))

    @Test fun a_whip_crosses_the_frame_and_stays_full_at_the_cut() {
        val project=joined("whip_left")
        val out=ClipTransitions.pose(project,"a",2_000_000)
        val into=ClipTransitions.pose(project,"b",0)
        assertEquals(-2f,out.x,1e-4f);assertEquals(2f,into.x,1e-4f)
        assertEquals(0f,out.amount,0f);assertTrue(out.wrap && out.streakX>0f && out.streakY==0f)
        assertEquals(TransitionPose(),ClipTransitions.pose(project,"a",1_500_000))
    }

    @Test fun a_zoom_punch_goes_through_the_cut() {
        val project=joined("zoom_punch")
        assertTrue(ClipTransitions.pose(project,"a",2_000_000).scale>2f)
        assertTrue(ClipTransitions.pose(project,"b",0).scale<.7f)
    }

    @Test fun a_flash_zoom_whites_out_at_the_cut() {
        val cut=ClipTransitions.pose(joined("flash_zoom"),"a",2_000_000)
        assertEquals(1f,cut.white,0f);assertEquals(1f,cut.amount,1e-4f)
    }
}
