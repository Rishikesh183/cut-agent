package com.cutagent.editor.model

import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.encodeToString

class EditingTest {
    private val source=Source(id="source",path="/test.mp4",name="Test",mime="video/mp4",durationUs=60*SECOND,hasAudio=true)
    private val sources=mapOf(source.id to source)
    private fun clip(duration: Double)=Clip(sourceId=source.id,outUs=micros(duration))
    @Test fun `combined edit uses one continuous 15 point 8 second timeline`() {
        val a=clip(5.8);val b=clip(10.0)
        val p=Project(clips=listOf(a,b))
        assertEquals(15_800_000L,p.durationUs)
        assertEquals(5_800_000L,p.placements()[1].startUs)
        Validator.validate(p,sources)
    }
    @Test fun `split maps output clock through source in and speed`() {
        val c=Clip(sourceId=source.id,inUs=2*SECOND,outUs=10*SECOND,speed=2f,mask=Mask(shape="circle"))
        val result=Edits.split(Project(clips=listOf(c)),c.id,SECOND)
        assertEquals(4*SECOND,result.durationUs)
        assertEquals(4*SECOND,result.clips[0].outUs)
        assertEquals(result.clips[0].outUs,result.clips[1].inUs)
        assertNotEquals(result.clips[0].id,result.clips[1].id)
        assertEquals(c.mask,result.clips[1].mask)
        Validator.validate(result,sources)
    }
    @Test fun `linear motion grows from 50 to 100 percent then holds`() {
        val keys=listOf(MotionKey(0,scale=.5f),MotionKey(2*SECOND,scale=1f))
        assertEquals(.75f,Motion.at(keys,SECOND).scale,1e-6f)
        assertEquals(1f,Motion.at(keys,3*SECOND).scale,1e-6f)
    }
    @Test fun `trim retains sampled easing instead of restarting the curve`() {
        val keys=listOf(MotionKey(0,scale=.5f,easing="ease_in_out"),MotionKey(4*SECOND,scale=2f))
        val cropped=Motion.crop(keys,SECOND,3*SECOND)
        for(time in 0L..2*SECOND step 100_000) {
            assertEquals(Motion.at(keys,time+SECOND).scale,Motion.at(cropped,time).scale,2e-5f)
        }
    }
    @Test fun `cropping already cropped curves remains continuous`() {
        val keys=listOf(MotionKey(0,scale=.3f,easing="ease_out"),MotionKey(8*SECOND,scale=3f))
        val twice=Motion.crop(Motion.crop(keys,SECOND,7*SECOND),SECOND,4*SECOND)
        for(time in 0L..3*SECOND step 100_000) assertEquals(Motion.at(keys,time+2*SECOND).scale,Motion.at(twice,time).scale,2e-5f)
    }
    @Test fun `hold motion jumps exactly at the next key`() {
        val keys=listOf(MotionKey(0,scale=.5f,easing="hold"),MotionKey(SECOND,scale=2f))
        assertEquals(.5f,Motion.at(keys,SECOND-1).scale,0f)
        assertEquals(2f,Motion.at(keys,SECOND).scale,0f)
    }
    @Test fun `split preserves outer animation edges`() {
        val c=clip(4.0).copy(entrance=Animation("pop"),exit=Animation("fade"))
        val p=Edits.split(Project(clips=listOf(c)),c.id,2*SECOND)
        assertEquals("pop",p.clips[0].entrance.preset);assertEquals("none",p.clips[0].exit.preset)
        assertEquals("none",p.clips[1].entrance.preset);assertEquals("fade",p.clips[1].exit.preset)
    }
    @Test fun `speed changes rescale keys in output time`() {
        val c=clip(4.0).copy(keys=listOf(MotionKey(0,scale=.5f),MotionKey(4*SECOND,scale=2f)))
        val p=Edits.speed(Project(clips=listOf(c)),c.id,2f)
        assertEquals(2*SECOND,p.durationUs);assertEquals(2*SECOND,p.clips[0].keys[1].timeUs)
        assertEquals(Motion.at(c.keys,2*SECOND).scale,Motion.at(p.clips[0].keys,SECOND).scale,1e-6f)
    }
    @Test fun `deletion clamps global layers without moving their start`() {
        val a=clip(3.0);val b=clip(5.0)
        val title=Title(startUs=2*SECOND,endUs=7*SECOND)
        val removed=Title(startUs=4*SECOND,endUs=7*SECOND)
        val p=Edits.delete(Project(clips=listOf(a,b),titles=listOf(title,removed)),b.id)
        assertEquals(listOf(title.copy(endUs=3*SECOND)),p.titles)
    }
    @Test fun `master mute preserves individual clip volume`() {
        val c=clip(2.0).copy(volume=.35f)
        val p=Project(clips=listOf(c),muted=true)
        assertEquals(.35f,p.copy(muted=false).clips.first().volume,0f)
    }
    @Test fun `mute toggles only the chosen clip and keeps its volume`() {
        val a=clip(2.0).copy(volume=.35f);val b=clip(3.0)
        val p=Edits.setMuted(Project(clips=listOf(a,b)),a.id,true)
        assertEquals(true,Edits.muted(p,sources,a.id));assertEquals(false,Edits.muted(p,sources,b.id))
        assertEquals(.35f,p.clips[0].volume,0f)
        assertEquals(false,Edits.muted(Edits.setMuted(p,a.id,false),sources,a.id))
        Validator.validate(p,sources)
    }
    @Test fun `mute applies to video overlays and audio layers`() {
        val c=clip(5.0)
        val overlay=ImageLayer(sourceId=source.id,endUs=2*SECOND)
        val music=Music(sourceId=source.id,endUs=2*SECOND)
        val p=Edits.setMuted(Edits.setMuted(Project(clips=listOf(c),images=listOf(overlay),music=listOf(music)),overlay.id,true),music.id,true)
        assertTrue(p.images[0].muted);assertTrue(p.music[0].muted);assertFalse(p.clips[0].muted)
    }
    @Test fun `items without sound cannot be muted`() {
        val photo=Source(id="photo",path="/p.jpg",name="P",mime="image/jpeg",durationUs=0)
        val silent=Source(id="silent",path="/s.mp4",name="S",mime="video/mp4",durationUs=60*SECOND)
        val all=sources+(photo.id to photo)+(silent.id to silent)
        val still=Clip(sourceId=photo.id,outUs=SECOND);val quiet=Clip(sourceId=silent.id,outUs=SECOND)
        val title=Title(endUs=SECOND)
        val p=Project(clips=listOf(still,quiet),titles=listOf(title))
        assertNull(Edits.muted(p,all,still.id));assertNull(Edits.muted(p,all,quiet.id))
        assertNull(Edits.muted(p,all,title.id));assertNull(Edits.muted(p,all,null))
    }
    @Test fun `native project round trip preserves masks and motion`() {
        val p=Project(clips=listOf(clip(3.0).copy(mask=Mask("linear",feather=.1f,invert=true),keys=listOf(MotionKey(SECOND,scale=.5f)))))
        assertEquals(p,projectJson.decodeFromString<Project>(projectJson.encodeToString(p)))
    }
    @Test(expected=IllegalArgumentException::class) fun `reject a future native schema`() {Validator.validate(Project(version=99),sources)}
    @Test(expected=IllegalArgumentException::class) fun `reject duplicate clip ids`() { val c=clip(2.0);Validator.validate(Project(clips=listOf(c,c)),sources) }
    @Test(expected=IllegalArgumentException::class) fun `reject source bound overflow`() {Validator.validate(Project(clips=listOf(clip(61.0))),sources)}
    @Test(expected=IllegalArgumentException::class) fun `reject duplicate motion times`() {Validator.validate(Project(clips=listOf(clip(2.0).copy(keys=listOf(MotionKey(0),MotionKey(0))))),sources)}
    @Test(expected=IllegalArgumentException::class) fun `reject nonfinite grade`() {Validator.validate(Project(clips=listOf(clip(2.0).copy(effects=Grade(brightness=Float.NaN)))),sources)}
    @Test(expected=IllegalArgumentException::class) fun `reject zero length split`() {val c=clip(2.0);Edits.split(Project(clips=listOf(c)),c.id,0)}
    @Test(expected=IllegalArgumentException::class) fun `reject unknown fields rather than lose effects`() {projectJson.decodeFromString<Project>("""{"unimplemented_cutout":true}""")}
    @Test fun `time boundary rounds once to nearest microsecond`() {assertEquals(1234568L,micros(1.2345678))}
    @Test(expected=IllegalArgumentException::class) fun `time conversion rejects infinity`() {micros(Double.POSITIVE_INFINITY)}
    @Test fun `animation clamps each edge to half of a tiny clip`() {
        val a=Animation("fade",3*SECOND)
        assertEquals(1f,animationPose(a,50_000,100_000).alpha,0f)
        assertEquals(0f,animationPose(a,0,100_000).alpha,0f)
        assertEquals(0f,animationPose(a,100_000,100_000,true).alpha,0f)
    }
    @Test fun `removing shape leaves other saved effects intact`() {
        val c=clip(2.0).copy(mask=Mask("circle"),effects=Grade(saturation=.4f,mirror="left"))
        assertEquals(c.effects,c.copy(mask=c.mask.copy(shape="none")).effects)
    }
    @Test(expected=IllegalArgumentException::class) fun `reject a text layer workload beyond the render budget`() {
        val c=clip(3.0)
        Validator.validate(Project(clips=listOf(c),titles=List(9) {Title(endUs=2*SECOND)}),sources)
    }
    @Test fun `touching title intervals are half open and do not overlap`() {
        val c=clip(3.0)
        val titles=List(8) {Title(endUs=SECOND)}+Title(startUs=SECOND,endUs=2*SECOND)
        Validator.validate(Project(clips=listOf(c),titles=titles),sources)
    }
}
