package com.cutagent.editor.model

import org.junit.Assert.*
import org.junit.Test

class LayerTransferTest {
    @Test fun `fractional speed at the original source end preserves exact source trim through both moves`() {
        val s=source.copy(durationUs=5_000_005)
        val c=Clip(id="fractional",sourceId=s.id,outUs=s.durationUs,speed=1.5f)
        val p=Project(clips=listOf(c));val map=mapOf(s.id to s)
        val lifted=LayerTransfer.toOverlay(p,c.id,map)
        Validator.validate(lifted,map);assertEquals(s.durationUs,lifted.images.single().sourceSpanUs)
        val restored=LayerTransfer.toMain(lifted,c.id,map)
        Validator.validate(restored,map);assertEquals(c.outUs,restored.clips.single().outUs);assertEquals(p.durationUs,restored.durationUs)
    }
    private val source=Source("video","video","Video","video/mp4",30*SECOND,1920,1080,hasAudio=true)
    private val sources=mapOf(source.id to source)
    private fun clip()=Clip(id="clip",sourceId=source.id,inUs=SECOND,outUs=9*SECOND,speed=2f,volume=.7f,opacity=.4f,
        effects=Grade(look="vintage",effect="glitch",flipX=true,mirror="left",rotation=20f),mask=Mask("circle",feather=.1f),
        geometry=ClipGeometry(scale=.8f,x=.3f,y=.6f,crop=SourceCrop(left=.1f),fitCrop=true),
        keys=listOf(MotionKey(0),MotionKey(4*SECOND,scale=1.2f)),entrance=Animation("fade"))
    @Test fun `main clip lifts to overlay without losing timing audio framing mask or effects`() {
        val c=clip();val p=Project(clips=listOf(c),titles=listOf(Title(text="Keep caption",startUs=SECOND,endUs=3*SECOND)))
        val moved=LayerTransfer.toOverlay(p,c.id,sources)
        Validator.validate(moved,sources)
        assertEquals(p.durationUs,moved.durationUs);assertEquals(p.titles,moved.titles)
        assertNotNull(moved.clips.single().background);assertTrue(moved.clips.single().muted)
        val overlay=moved.images.single()
        assertEquals(c.id,overlay.id);assertEquals(c.inUs,overlay.inUs);assertEquals(c.speed,overlay.speed,0f)
        assertEquals(c.outUs-c.inUs,overlay.sourceSpanUs);assertEquals(c.opacity,overlay.opacity,0f)
        assertEquals(c.volume,overlay.volume,0f);assertEquals(c.keys,overlay.keys);assertEquals(c.effects,overlay.effects)
        assertTrue(overlay.maskCanvas);assertEquals(c.mask,overlay.mask)
        assertEquals(CanvasSize.resolve(p,sources),CanvasSize.resolve(moved,sources));assertEquals("custom",moved.output.ratio)
        val canvas=CanvasSize.resolve(p,sources)
        assertEquals(CanvasGeometry.fit(source.displayWidth,source.displayHeight,canvas,c.geometry,p.output.cover,c.effects.rotation).width*c.geometry.scale,overlay.width,.00001f)
        val back=LayerTransfer.toMain(moved,c.id,sources)
        Validator.validate(back,sources)
        assertEquals(p.durationUs,back.durationUs);assertTrue(back.images.isEmpty());assertEquals(p.titles,back.titles)
        val restored=back.clips.single()
        assertEquals(c.keys,restored.keys);assertEquals(c.effects,restored.effects);assertEquals(c.opacity,restored.opacity,0f)
        assertEquals(c.inUs,restored.inUs);assertEquals(c.outUs,restored.outUs);assertEquals(c.mask,restored.mask);assertFalse(restored.maskLocal)
    }
    @Test fun `overlay replaces a main interval and preserves all surrounding source slices and layer clocks`() {
        val p=Project(clips=listOf(Clip(id="first",sourceId=source.id,outUs=10*SECOND)),
            images=listOf(ImageLayer(id="pip",sourceId=source.id,startUs=3*SECOND,endUs=6*SECOND,inUs=12*SECOND,
                speed=2f,width=.5f,stretchX=1.5f,mask=Mask("diamond"),effects=Grade(look="mono"))),
            titles=listOf(Title(text="Caption",startUs=SECOND,endUs=8*SECOND)))
        val moved=LayerTransfer.toMain(p,"pip",sources)
        Validator.validate(moved,sources)
        assertEquals(10*SECOND,moved.durationUs);assertEquals(p.titles,moved.titles);assertTrue(moved.images.isEmpty())
        assertEquals(listOf(0L,3*SECOND,6*SECOND),moved.placements().map {it.startUs})
        val c=moved.clips[1]
        assertEquals("pip",c.id);assertEquals(12*SECOND,c.inUs);assertEquals(18*SECOND,c.outUs);assertEquals(2f,c.speed,0f)
        assertTrue(c.maskLocal);assertEquals("mono",c.effects.look)
        assertEquals(6*SECOND,moved.clips.last().inUs)
        val canvas=CanvasSize.resolve(moved,sources)
        val fit=CanvasGeometry.fit(source.displayWidth,source.displayHeight,canvas,c.geometry,moved.output.cover,c.effects.rotation)
        assertEquals(.75f,fit.width*c.geometry.scale*c.stretchX,.0001f)
    }
    @Test fun `drop snaps away from tiny main fragments and clears transitions that no longer join`() {
        val p=Project(clips=listOf(Clip(id="a",sourceId=source.id,outUs=5*SECOND),Clip(id="b",sourceId=source.id,outUs=5*SECOND)),
            images=listOf(ImageLayer(id="pip",sourceId=source.id,startUs=0,endUs=2*SECOND)))
        val moved=LayerTransfer.toMain(ClipTransitions.set(p,"a","flash_white",400_000),"pip",sources,5*SECOND+10_000)
        Validator.validate(moved,sources)
        assertEquals(5*SECOND,moved.placements().first {it.clip.id=="pip"}.startUs)
        assertTrue(moved.clips.all {it.transition.preset=="none"})
        assertTrue(runCatching {LayerTransfer.toOverlay(Project(clips=listOf(Clip(outUs=SECOND,background=Background()))),"missing",sources)}.isFailure)
    }
    @Test fun `neutral old layers migrate and transfers persist through native serialization`() {
        val old=decodeProject("""{"version":13,"clips":[{"sourceId":"video","outUs":5000000}]}""")
        assertEquals(15,old.version);assertEquals(1f,old.clips.single().opacity,0f)
        val moved=LayerTransfer.toOverlay(old,old.clips.single().id,sources)
        assertEquals(moved,decodeProject(projectJson.encodeToString(Project.serializer(),moved)))
    }
}
