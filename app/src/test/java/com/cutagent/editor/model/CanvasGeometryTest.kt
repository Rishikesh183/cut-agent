package com.cutagent.editor.model

import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class CanvasGeometryTest {
    private fun source(id: String="s",w: Int=1920,h: Int=1080,rotation: Int=0)=
        Source(id,"/source.mp4","Video","video/mp4",10*SECOND,w,h,rotationDegrees=rotation)
    private fun project(source: Source,output: Output=Output(ratio="original"))=
        Project(clips=listOf(Clip(sourceId=source.id,outUs=source.durationUs)),output=output)
    @Test fun `every requested canvas ratio is exact with even pixel dimensions`() {
        for(short in listOf(720,1080)) for(ratio in CanvasSize.ratios.drop(1)) {
            val size=CanvasSize.preset(ratio,short)
            val (w,h)=ratio.split(':').map {it.toInt()}
            assertEquals(size.width*h,size.height*w)
            assertEquals(0,size.width%2);assertEquals(0,size.height%2)
        }
    }
    @Test fun `landscape video fits centered inside portrait canvas without stretching`() {
        val canvas=CanvasDimensions(720,1280)
        val fitted=CanvasGeometry.fit(1920,1080,canvas,SourceCrop(),false)
        assertEquals(1f,fitted.width,1e-6f)
        assertEquals(405f/1280,fitted.height,1e-6f)
        val center=CanvasGeometry.sourcePoint(.5f,.5f,1920,1080,canvas,ClipGeometry())!!
        assertEquals(.5f,center.first,1e-6f);assertEquals(.5f,center.second,1e-6f)
        assertNull(CanvasGeometry.sourcePoint(.5f,.1f,1920,1080,canvas,ClipGeometry()))
    }
    @Test fun `moving video into top canvas margin reveals the full source instead of clipping padded input`() {
        val canvas=CanvasDimensions(720,1280);val g=ClipGeometry(y=.2f)
        val sample=CanvasGeometry.sourcePoint(.5f,.2f,1920,1080,canvas,g)!!
        assertEquals(.5f,sample.second,1e-6f)
        assertNull(CanvasGeometry.sourcePoint(.5f,.7f,1920,1080,canvas,g))
    }
    @Test fun `source crop is applied before fitting`() {
        val canvas=CanvasDimensions(1080,1080)
        val crop=SourceCrop(left=.25f,right=.25f)
        val fit=CanvasGeometry.fit(1920,1080,canvas,crop,false)
        assertEquals(960f/1080,fit.width,1e-6f);assertEquals(1f,fit.height,1e-6f)
        val left=CanvasGeometry.sourcePoint(.5f-fit.width/2,.5f,1920,1080,canvas,ClipGeometry(crop=crop))!!
        assertEquals(.25f,left.first,1e-6f)
    }
    @Test fun `cover positioning can reveal source previously outside the canvas`() {
        val canvas=CanvasDimensions(720,1280)
        val a=CanvasGeometry.sourcePoint(.5f,.5f,1920,1080,canvas,ClipGeometry(),true)!!
        val b=CanvasGeometry.sourcePoint(.5f,.5f,1920,1080,canvas,ClipGeometry(x=.8f),true)!!
        assertTrue(b.first<a.first)
    }
    @Test fun `crop presets keep the requested source aspect`() {
        for(ratio in CanvasSize.ratios.drop(1)) {
            val crop=CanvasGeometry.cropToRatio(1920,1080,ratio)
            val (w,h)=ratio.split(':').map {it.toFloat()}
            assertEquals(w/h,1920*crop.width/(1080*crop.height),1e-5f)
            CanvasGeometry.validate(ClipGeometry(crop=crop))
        }
    }
    @Test fun `default canvas uses rotated first clip pixel dimensions`() {
        val s=source(rotation=90)
        assertEquals(CanvasDimensions(1080,1920),CanvasSize.resolve(project(s),mapOf(s.id to s)))
    }
    @Test fun `default follows the first clip after reorder but explicit ratio stays fixed`() {
        val a=source();val b=source("b",1080,1440)
        val sources=mapOf(a.id to a,b.id to b)
        val p=project(a).copy(clips=project(a).clips+project(b).clips)
        assertEquals(CanvasDimensions(1920,1080),CanvasSize.resolve(p,sources))
        assertEquals(CanvasDimensions(1080,1440),CanvasSize.resolve(Edits.reorder(p,p.clips[1].id,-1),sources))
        assertEquals(CanvasDimensions(720,1280),CanvasSize.resolve(p.copy(output=Output(720,1280,ratio="9:16")),sources))
    }
    @Test fun `source crop never changes default canvas dimensions`() {
        val s=source();val p=project(s)
        val cropped=p.copy(clips=p.clips.map {it.copy(geometry=ClipGeometry(crop=SourceCrop(left=.4f)))})
        assertEquals(CanvasSize.resolve(p,mapOf(s.id to s)),CanvasSize.resolve(cropped,mapOf(s.id to s)))
    }
    @Test fun `v1 project upgrade preserves saved canvas and initializes crop and placement`() {
        val migrated=decodeProject("""{"format":"cutagent-native","version":1,"output":{"width":720,"height":1280},"clips":[{"sourceId":"s","outUs":1000000}]}""")
        assertEquals(15,migrated.version);assertEquals("custom",migrated.output.ratio)
        assertEquals(CanvasDimensions(720,1280),CanvasSize.resolve(migrated,emptyMap()))
        assertEquals(ClipGeometry(),migrated.clips.first().geometry)
    }
    @Test fun `crop and position survive save reopen split and undo snapshots`() {
        val s=source();val p=project(s)
        val g=ClipGeometry(scale=.7f,x=.3f,y=.2f,crop=SourceCrop(.1f,.2f,.05f,.1f))
        val before=projectJson.encodeToString(p)
        val changed=p.copy(clips=p.clips.map {it.copy(geometry=g)})
        val reopened=decodeProject(projectJson.encodeToString(changed))
        val split=Edits.split(reopened,reopened.clips[0].id,5*SECOND)
        assertTrue(split.clips.all {it.geometry==g})
        assertEquals(ClipGeometry(),decodeProject(before).clips[0].geometry)
    }
    @Test fun `size and rotation inverse mapping use canvas pixel aspect`() {
        val p=CanvasGeometry.sourcePoint(.5f,.75f,100,100,CanvasDimensions(100,100),ClipGeometry(),rotation=90f)!!
        assertEquals(.75f,p.first,1e-6f);assertEquals(.5f,p.second,1e-6f)
    }
    @Test(expected=IllegalArgumentException::class) fun `reject crop that removes the whole image`() {
        CanvasGeometry.validate(ClipGeometry(crop=SourceCrop(.6f,.4f)))
    }
    @Test(expected=IllegalArgumentException::class) fun `reject nonfinite crop coordinates`() {
        CanvasGeometry.validate(ClipGeometry(crop=SourceCrop(top=Float.NaN)))
    }
    @Test(expected=IllegalArgumentException::class) fun `reject unsupported future schema before migration`() {decodeProject("""{"version":16}""")}
    @Test fun `original odd dimensions are padded by at most one pixel for MP4`() {
        val s=source(w=1919,h=1079)
        assertEquals(CanvasDimensions(1920,1080),CanvasSize.resolve(project(s),mapOf(s.id to s)))
    }
    @Test fun `draft preview reduces GPU canvas without changing original export dimensions`() {
        val s=source(w=3840,h=2160);val p=project(s);val registry=mapOf(s.id to s)
        assertEquals(CanvasDimensions(1280,720),CanvasSize.preview(CanvasSize.resolve(p,registry)))
        assertEquals(CanvasDimensions(3840,2160),CanvasSize.resolve(p,registry))
    }
}
