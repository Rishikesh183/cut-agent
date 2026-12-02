package com.cutagent.editor.model

import org.junit.Assert.*
import org.junit.Test

class MotionLibraryTest {
    private val photo=Source(id="photo",path="/tmp/photo.png",name="Photo",mime="image/png",durationUs=5*SECOND,width=1080,height=1920)
    private val video=Source(id="video",path="/tmp/video.mp4",name="Video",mime="video/mp4",durationUs=20*SECOND,width=1920,height=1080,hasAudio=true)
    private val sources=mapOf(photo.id to photo,video.id to video)
    private fun project()=Project(clips=listOf(Clip(id="main",sourceId="video",outUs=5*SECOND)))

    @Test fun `all older versions migrate with neutral keys framing points counters and fill`() {
        for(v in 1..14) {
            val p=decodeProject("""{"version":$v,"clips":[{"id":"main","sourceId":"video","outUs":5000000,"keys":[{"timeUs":0}]}],"titles":[{"endUs":1000000}]}""")
            assertEquals(15,p.version);assertEquals(1f,p.clips.single().keys.single().opacity,0f)
            assertEquals(0f,p.clips.single().keys.single().blur,0f);assertNull(p.clips.single().keys.single().maskX)
            assertEquals(PhotoFrame(),p.clips.single().frame);assertTrue(p.clips.single().pointEffects.isEmpty())
            assertEquals("solid",p.output.fillMode);assertEquals(TextCounter(),p.titles.single().counter)
            Validator.validate(p,sources)
        }
        assertTrue(runCatching {decodeProject("""{"version":16}""")}.isFailure)
    }

    @Test fun `opacity blur and mask positions sample together while old mask keys inherit static mask`() {
        val keys=listOf(MotionKey(0,opacity=0f,blur=1f,maskX=0f,maskY=0f),MotionKey(SECOND,opacity=1f,blur=0f,maskX=1f,maskY=1f))
        val k=Motion.at(keys,250_000,Mask())
        assertEquals(.25f,k.opacity,.00001f);assertEquals(.75f,k.blur,.00001f);assertEquals(.25f,k.maskX!!,.00001f)
        val inherited=Motion.at(listOf(MotionKey(0),MotionKey(SECOND)),SECOND/2,Mask(x=.2f,y=.8f))
        assertEquals(.2f,inherited.maskX!!,0f);assertEquals(.8f,inherited.maskY!!,0f)
        val mixed=listOf(MotionKey(0),MotionKey(SECOND,maskX=.8f))
        val mask=Mask(x=.2f,y=.8f)
        val cut=Motion.crop(mixed,250_000,750_000,mask)
        assertEquals(Motion.at(mixed,500_000,mask).maskX!!,Motion.at(cut,250_000,mask).maskX!!,.00001f)
        assertTrue(cut.all {it.maskY==null})
    }

    @Test fun `Back easing overshoots and cropped extrema retain original animation including raw alpha`() {
        assertTrue(Motion.ease(.7f,"back_out")>1f);assertTrue(Motion.ease(.2f,"back_in")<0f)
        for(easing in listOf("back_in","back_out","back_in_out")) {
            val keys=listOf(MotionKey(0,scale=.4f,x=.2f,opacity=.1f,blur=.8f,maskX=.1f,easing=easing),MotionKey(4*SECOND,scale=2f,x=.8f,opacity=.9f,blur=.1f,maskX=.9f))
            val cut=Motion.crop(keys,SECOND,4*SECOND)
            for(t in 0L..3*SECOND step 21_013L) {
                val a=Motion.at(keys,SECOND+t);val b=Motion.at(cut,t)
                assertEquals(easing,a.scale,b.scale,.0002f);assertEquals(a.opacity,b.opacity,.0002f)
                assertEquals(a.maskX!!,b.maskX!!,.0002f)
            }
        }
    }

    @Test fun `timed flash shake are deterministic bounded and retain phase through trim and split`() {
        val e=PointEffect(id="flash",preset="flash",timeUs=900_000,durationUs=400_000,amount=.8f)
        val shake=e.copy(id="shake",preset="shake")
        assertEquals(PointPose(),PointEffects.at(listOf(e,shake),899_999))
        assertEquals(PointPose(),PointEffects.at(listOf(e,shake),1_300_000))
        assertEquals(.8f,PointEffects.at(listOf(e),1_100_000).flash,.0001f)
        val cut=PointEffects.crop(listOf(e,shake),SECOND,2*SECOND)
        for(t in 0L..300_000L step 10_000L) {
            val a=PointEffects.at(listOf(e,shake),SECOND+t);val b=PointEffects.at(cut,t)
            assertEquals(a.flash,b.flash,.00001f);assertEquals(a.x,b.x,.00001f);assertEquals(a.y,b.y,.00001f)
        }
        val p=project().copy(clips=listOf(project().clips.single().copy(pointEffects=listOf(e,shake))))
        val split=Edits.split(p,"main",SECOND)
        Validator.validate(split,sources)
        assertEquals(PointEffects.at(listOf(e,shake),1_050_000).flash,PointEffects.at(split.clips[1].pointEffects,50_000).flash,.0001f)
        val fast=Edits.speed(p,"main",2f);Validator.validate(fast,sources)
        assertEquals(450_000L,fast.clips.single().pointEffects.first().timeUs)
    }

    @Test fun `frame point keys and mask motion survive persistence cross track moves and trims`() {
        val clip=project().clips.single().copy(frame=PhotoFrames.polaroid,pointEffects=listOf(PointEffect(timeUs=SECOND)),
            mask=Mask("linear"),keys=listOf(MotionKey(0,opacity=0f,maskX=0f),MotionKey(5*SECOND,opacity=1f,maskX=1f)))
        val p=project().copy(clips=listOf(clip),output=Output(fillMode="blur"),titles=listOf(Title(text="100",endUs=SECOND,entrance=Animation("count_up"),counter=TextCounter(to=123.0,suffix=" runs"))))
        Validator.validate(p,sources)
        assertEquals(p,decodeProject(projectJson.encodeToString(Project.serializer(),p)))
        val overlay=LayerTransfer.toOverlay(p,"main",sources);Validator.validate(overlay,sources)
        assertEquals(clip.frame,overlay.images.single().frame);assertEquals(clip.pointEffects,overlay.images.single().pointEffects)
        val restored=LayerTransfer.toMain(overlay,"main",sources);Validator.validate(restored,sources)
        assertEquals(clip.frame,restored.clips.single().frame)
        val short=Layers.trim(overlay,"main",SECOND,3*SECOND);Validator.validate(short,sources)
        assertTrue(short.images.single().keys.all {it.timeUs<=2*SECOND})
    }

    @Test fun `photo crossfade has a complementary alpha ramp without changing edit or other layer timing`() {
        val a=Clip(id="a",sourceId="photo",outUs=2*SECOND)
        val b=Clip(id="b",sourceId="photo",outUs=3*SECOND)
        val p=Project(clips=listOf(a,b),titles=listOf(Title(endUs=4*SECOND)))
        val fade=ClipTransitions.set(p,"a","photo_crossfade",400_000)
        Validator.validate(fade,sources)
        assertEquals(5*SECOND,fade.durationUs);assertEquals(p.titles,fade.titles)
        assertFalse(PreviewChanges.canReuse(p,fade,sources))
        val ghost=PhotoCrossfades.overlays(fade,sources).single()
        assertEquals(2*SECOND,ghost.startUs);assertEquals(2*SECOND+400_000,ghost.endUs)
        assertEquals(1f,Motion.at(ghost.keys,0).opacity,0f)
        assertEquals(.5f,Motion.at(ghost.keys,200_000).opacity,.0001f)
        assertEquals(0f,Motion.at(ghost.keys,400_000).opacity,0f)
        assertEquals(TransitionPose(),ClipTransitions.pose(fade,"b",0))
        val collision=fade.copy(images=listOf(ImageLayer(id="crossfade_a",sourceId="photo",endUs=SECOND)))
        assertNotEquals("crossfade_a",PhotoCrossfades.overlays(collision,sources).single().id)
        val chain=collision.copy(clips=listOf(a.copy(transition=ClipTransition("a_","photo_crossfade")),a.copy(id="a_",transition=ClipTransition("b","photo_crossfade")),b))
        val scenes=PhotoCrossfades.overlays(chain,sources)
        assertEquals(scenes.size,scenes.map {it.id}.distinct().size)
        assertTrue(runCatching {Validator.validate(fade.copy(clips=listOf(a.copy(sourceId="video",transition=fade.clips.first().transition),b)),sources)}.isFailure)
    }

    @Test fun `word reveal only reveals complete words and slam count up land on editable final values`() {
        val t=Title(text="Today was a great game",endUs=2*SECOND,entrance=Animation("word_reveal",SECOND))
        val ends=CaptionWords.words(t.text).map {it.end}.toIntArray()
        assertEquals("Today",t.text.take(TextReveal.visibleEnd(t,0,ends)))
        assertEquals("Today was a",t.text.take(TextReveal.visibleEnd(t,SECOND/2,ends)))
        assertEquals(t.text.length,TextReveal.visibleEnd(t,SECOND,ends))
        val slam=Animation("slam",400_000)
        assertEquals(3f,animationPose(slam,0,2*SECOND).scale,0f)
        assertEquals(AnimatedPose(),animationPose(slam,SECOND,2*SECOND))
        val counter=t.copy(text="Stat",entrance=Animation("count_up",SECOND),counter=TextCounter(to=120.0,suffix=" runs"))
        assertEquals("0 runs",TextCounters.at(counter,0).text)
        assertEquals("90 runs",TextCounters.at(counter,SECOND/2).text)
        assertEquals("120 runs",TextCounters.at(counter,SECOND).text)
        assertEquals("Stat",counter.text)
    }

    @Test fun `new invalid fields are rejected and fade shortcut preserves transform poses`() {
        val p=project();val c=p.clips.single()
        for(bad in listOf(c.copy(pointEffects=listOf(PointEffect(timeUs=5*SECOND))),c.copy(frame=PhotoFrame(color="red")),c.copy(keys=listOf(MotionKey(0,blur=Float.NaN)))))
            assertTrue(runCatching {Validator.validate(p.copy(clips=listOf(bad)),sources)}.isFailure)
        val keys=listOf(MotionKey(0,scale=.7f),MotionKey(5*SECOND,scale=1.4f))
        val fade=MotionPresets.fade(keys,5*SECOND)
        assertEquals(0f,fade.first().opacity,0f);assertEquals(0f,fade.last().opacity,0f)
        assertEquals(Motion.at(keys,2*SECOND).scale,Motion.at(fade,2*SECOND).scale,.0001f)
    }
}
