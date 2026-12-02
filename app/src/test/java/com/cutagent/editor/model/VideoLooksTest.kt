package com.cutagent.editor.model

import org.junit.Assert.*
import org.junit.Test

class VideoLooksTest {
    @Test fun `catalog IDs are unique and every shader effect validates and persists on both track types`() {
        assertEquals(25,VideoLooks.filters.size);assertEquals(23,VideoLooks.effects.size)
        assertEquals(25,VideoLooks.filters.map {it.id}.distinct().size)
        assertEquals(23,VideoLooks.effects.map {it.id}.distinct().size)
        val s=Source("s","video","video","video/mp4",10*SECOND,1920,1080)
        for(filter in VideoLooks.filters) for(effect in VideoLooks.effects) {
            val grade=Grade(look=filter.id,effect=effect.id)
            val p=Project(clips=listOf(Clip(sourceId=s.id,outUs=5*SECOND,effects=grade,opacity=.3f)),
                images=listOf(ImageLayer(sourceId=s.id,endUs=3*SECOND,effects=grade)))
            Validator.validate(p,mapOf(s.id to s))
            assertEquals(p,decodeProject(projectJson.encodeToString(Project.serializer(),p)))
        }
    }
    @Test fun `still looks frames and flips are baked but animated effects masks and mirrors must use the shader`() {
        val photo=Source("p","photo","photo","image/png",10*SECOND,1080,1080)
        val plain=ImageLayer(sourceId=photo.id,endUs=SECOND)
        val p=Project(images=listOf(plain))
        for(layer in listOf(plain.copy(effects=Grade(look="mono")),plain.copy(effects=Grade(flipX=true)),
            plain.copy(frame=PhotoFrame(border=9f,shadowOpacity=.6f)))) assertTrue(VideoLooks.photoCacheEligible(layer))
        for(layer in listOf(plain.copy(effects=Grade(effect=VideoLooks.effects.last().id)),plain.copy(effects=Grade(mirror=VisualTools.mirrors[1])),plain.copy(mask=Mask("circle",feather=.1f)))) {
            assertFalse(VideoLooks.photoCacheEligible(layer));assertFalse(PreviewChanges.canReuse(p,p.copy(images=listOf(layer)),mapOf(photo.id to photo)))
            assertTrue(PreviewChanges.canReuse(p.copy(images=listOf(layer)),p.copy(images=listOf(layer.copy(opacity=.2f))),mapOf(photo.id to photo)))
        }
        assertTrue(VideoLooks.photoCacheEligible(plain));assertTrue(VideoLooks.photoCacheEligible(plain.copy(opacity=.1f)))
        // A round window or porthole with a ring bakes once: the AI edit's speaking circle stays a cheap overlay.
        assertTrue(VideoLooks.photoCacheEligible(plain.copy(mask=Mask("circle",size=.4f,x=.8f,y=.3f,invert=true,stroke=7f,strokeColor="#E10600"))))
        assertFalse(VideoLooks.photoCacheEligible(plain.copy(mask=Mask("circle"),maskCanvas=true)))
        val video=photo.copy(mime="video/mp4")
        assertTrue(PreviewChanges.canReuse(p,p.copy(images=listOf(plain.copy(effects=Grade(look="mono")))),mapOf(video.id to video)))
    }
    @Test fun `effects are deterministic and splitting keeps their animation clock continuous`() {
        val grade=Grade(effect="shake",effectAmount=.8f,effectSpeed=1.5f)
        val a=VideoLooks.pose(grade,1_250_000)
        assertEquals(a,VideoLooks.pose(grade,1_250_000))
        assertEquals(a,VideoLooks.pose(VideoLooks.shifted(grade,SECOND),250_000))
        val p=Project(clips=listOf(Clip(id="c",outUs=5*SECOND,background=Background(),effects=grade)))
        val split=Edits.split(p,"c",SECOND)
        assertEquals(a,VideoLooks.pose(split.clips[1].effects,250_000))
        assertEquals(Grade(),VideoLooks.shifted(Grade(),SECOND))
        for(g in listOf(Grade(effect="unknown"),Grade(look="unknown"),Grade(lookAmount=Float.NaN),Grade(effectSpeed=0f)))
            assertTrue(runCatching {VideoLooks.validate(g)}.isFailure)
    }
}
