package com.cutagent.editor.model

import org.junit.Assert.*
import org.junit.Test

class CropGeometryTest {
    private val c=SourceCrop(.1f,.2f,.15f,.25f)
    @Test fun `four side grips are independently reachable`() {
        assertEquals(CropHandle.LEFT,CropGeometry.hit(c,.1f,.4f,.03f,.03f))
        assertEquals(CropHandle.RIGHT,CropGeometry.hit(c,.8f,.4f,.03f,.03f))
        assertEquals(CropHandle.TOP,CropGeometry.hit(c,.4f,.15f,.03f,.03f))
        assertEquals(CropHandle.BOTTOM,CropGeometry.hit(c,.4f,.75f,.03f,.03f))
    }
    @Test fun `corners inside and outside resolve to different actions`() {
        assertEquals(CropHandle.TOP_LEFT,CropGeometry.hit(c,.1f,.15f,.03f,.03f))
        assertEquals(CropHandle.BOTTOM_RIGHT,CropGeometry.hit(c,.8f,.75f,.03f,.03f))
        assertEquals(CropHandle.MOVE,CropGeometry.hit(c,.4f,.4f,.03f,.03f))
        assertEquals(CropHandle.NONE,CropGeometry.hit(c,.01f,.4f,.03f,.03f))
    }
    @Test fun `left grip removes left source pixels without touching other edges`() {
        val out=CropGeometry.drag(c,CropHandle.LEFT,.1f,0f,2f)
        assertEquals(.2f,out.left,1e-6f);assertEquals(c.right,out.right,1e-6f)
        assertEquals(c.top,out.top,1e-6f);assertEquals(c.bottom,out.bottom,1e-6f)
    }
    @Test fun `right top and bottom grips use their corresponding source coordinates`() {
        assertEquals(.3f,CropGeometry.drag(c,CropHandle.RIGHT,-.1f,0f,2f).right,1e-6f)
        assertEquals(.25f,CropGeometry.drag(c,CropHandle.TOP,0f,.1f,2f).top,1e-6f)
        assertEquals(.35f,CropGeometry.drag(c,CropHandle.BOTTOM,0f,-.1f,2f).bottom,1e-6f)
    }
    @Test fun `corner drag changes two edges`() {
        val out=CropGeometry.drag(c,CropHandle.BOTTOM_LEFT,.1f,-.1f,2f)
        assertEquals(.2f,out.left,1e-6f);assertEquals(.35f,out.bottom,1e-6f)
        assertEquals(c.right,out.right,1e-6f);assertEquals(c.top,out.top,1e-6f)
    }
    @Test fun `dragging cannot cross the opposite edge or leave the source`() {
        for(handle in CropHandle.entries) for(delta in listOf(-10f,10f)) {
            val out=CropGeometry.drag(c,handle,delta,delta,2f)
            CanvasGeometry.validate(ClipGeometry(crop=out))
            assertTrue(out.width>=.019999f && out.height>=.019999f)
        }
    }
    @Test fun `dragging inside preserves crop size and stops at the source boundary`() {
        val out=CropGeometry.drag(c,CropHandle.MOVE,10f,-10f,2f)
        assertEquals(0f,out.right,1e-6f);assertEquals(0f,out.top,1e-6f)
        assertEquals(c.width,out.width,1e-6f);assertEquals(c.height,out.height,1e-6f)
    }
    @Test fun `preset aspect stays locked when any edge or corner is resized`() {
        for(ratio in CanvasSize.ratios.drop(1)) for(source in listOf(2352 to 1088,1080 to 1920)) {
            val (a,b)=ratio.split(':').map {it.toFloat()};val target=a/b
            val initial=CanvasGeometry.cropToRatio(source.first,source.second,ratio)
            for(handle in CropHandle.entries.filter {it!=CropHandle.NONE && it!=CropHandle.MOVE}) {
                val out=CropGeometry.drag(initial,handle,.08f,.08f,source.first.toFloat()/source.second,target)
                CanvasGeometry.validate(ClipGeometry(crop=out))
                assertEquals(target,source.first*out.width/(source.second*out.height),.0001f)
            }
        }
    }
    @Test fun `locked crop stays valid at extreme drags`() {
        for(ratio in listOf("9:16","16:9","1:1")) {
            val target=ratio.split(':').let {it[0].toFloat()/it[1].toFloat()}
            val initial=CanvasGeometry.cropToRatio(2352,1088,ratio)
            for(handle in CropHandle.entries) for(delta in listOf(-100f,100f)) {
                val out=CropGeometry.drag(initial,handle,delta,delta,2352f/1088,target)
                CanvasGeometry.validate(ClipGeometry(crop=out))
                assertEquals(target,2352*out.width/(1088*out.height),.0001f)
            }
        }
    }
    @Test fun `crop edits retain output canvas and selected clip placement`() {
        val clip=Clip(sourceId="s",outUs=10*SECOND,geometry=ClipGeometry(scale=.5f,x=.3f,y=.7f))
        val base=Project(clips=listOf(clip),output=Output(720,1280,ratio="9:16"))
        val crop=CropGeometry.drag(SourceCrop(),CropHandle.LEFT,.25f,0f,2f)
        val changed=base.copy(clips=listOf(clip.copy(geometry=clip.geometry.copy(crop=crop))))
        val restored=decodeProject(projectJson.encodeToString(Project.serializer(),changed))
        assertEquals(base.output,restored.output);assertEquals(clip.geometry.copy(crop=crop),restored.clips.single().geometry)
        assertEquals(base.durationUs,restored.durationUs)
    }
    @Test fun `tiny crops choose the closest of overlapping side grips`() {
        val small=SourceCrop(.4f,.57f,.4f,.57f)
        assertEquals(CropHandle.TOP_LEFT,CropGeometry.hit(small,.401f,.401f,.05f,.05f))
        assertEquals(CropHandle.BOTTOM_RIGHT,CropGeometry.hit(small,.429f,.429f,.05f,.05f))
    }
    @Test(expected=IllegalArgumentException::class) fun `invalid motion is rejected`() {CropGeometry.drag(c,CropHandle.LEFT,Float.NaN,0f,2f)}
}
