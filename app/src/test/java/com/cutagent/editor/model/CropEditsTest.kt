package com.cutagent.editor.model

import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class CropEditsTest {
    private val source=Source("source","/clip.mp4","Video","video/mp4",10*SECOND,2352,1088)
    private val sources=mapOf(source.id to source)
    private val clip=Clip(id="clip",sourceId=source.id,outUs=10*SECOND)
    private fun project(output: Output=Output(720,1280,cover=true,ratio="9:16"),geometry: ClipGeometry=ClipGeometry())=
        Project(clips=listOf(clip.copy(geometry=geometry)),output=output)
    private val smallCrop=SourceCrop(.02f,.03f,.04f,.01f)

    /** Sample just inside the displayed edges, avoiding floating point boundary ambiguity. */
    private fun assertSelection(p: Project) {
        val c=p.clips.first();val g=c.geometry;val canvas=CanvasSize.resolve(p,sources)
        val size=CanvasGeometry.fit(source.displayWidth,source.displayHeight,canvas,g,p.output.cover,c.effects.rotation)
        val aspect=canvas.width.toFloat()/canvas.height;val angle=c.effects.rotation*PI.toFloat()/180
        for(a in listOf(.00001f,.99999f)) for(b in listOf(.00001f,.99999f)) {
            val x=(a-.5f)*size.width*g.scale;val y=(b-.5f)*size.height*g.scale
            val u=g.x+cos(angle)*x-sin(angle)*y/aspect
            val v=g.y+sin(angle)*x*aspect+cos(angle)*y
            assertTrue("Selection should stay in the canvas: $u, $v",u in 0f..1f && v in 0f..1f)
            val point=CanvasGeometry.sourcePoint(u,v,source.displayWidth,source.displayHeight,canvas,g,p.output.cover,c.effects.rotation)
            assertNotNull(point)
            assertEquals(g.crop.left+a*g.crop.width,point!!.first,.0001f)
            assertEquals(g.crop.top+b*g.crop.height,point.second,.0001f)
        }
    }
    @Test fun `small edge crop is not cropped again by portrait fill canvas`() {
        val original=project()
        // Reproduce the old path: Fill clips much more than the selected source edges.
        val old=CanvasGeometry.sourcePoint(0f,.5f,2352,1088,CanvasDimensions(720,1280),ClipGeometry(crop=smallCrop),true)!!
        assertTrue(old.first>smallCrop.left+.3f)
        val result=CropEdits.apply(original,clip.id,smallCrop,sources)
        assertEquals(smallCrop,result.clips.single().geometry.crop)
        assertTrue(result.clips.single().geometry.fitCrop)
        assertSelection(result)
        assertEquals(original.output,result.output)
    }
    @Test fun `asymmetric crop remains fully visible in original ratio canvas`() {
        assertSelection(CropEdits.apply(project(Output(ratio="original",cover=true)),clip.id,SourceCrop(top=.07f),sources))
    }
    @Test fun `previous zoom and pan cannot trim extra source edges on closing crop`() {
        val result=CropEdits.apply(project(geometry=ClipGeometry(scale=3f,x=.1f,y=.95f)),clip.id,smallCrop,sources)
        assertEquals(1f,result.clips.single().geometry.scale,0f)
        assertSelection(result)
    }
    @Test fun `crop preserves a smaller video size and keeps its center when it fits`() {
        val g=ClipGeometry(scale=.4f,x=.3f,y=.8f)
        val result=CropEdits.apply(project(geometry=g),clip.id,smallCrop,sources)
        assertEquals(g.scale,result.clips.single().geometry.scale,0f)
        assertEquals(g.x,result.clips.single().geometry.x,0f)
        assertEquals(g.y,result.clips.single().geometry.y,0f)
        assertSelection(result)
    }
    @Test fun `all ratios and static rotations retain the selected corners`() {
        for(ratio in CanvasSize.ratios.drop(1)) for(rotation in listOf(-180f,-90f,-37f,0f,33f,90f,180f)) {
            val canvas=CanvasSize.preset(ratio,720)
            val p=project(Output(canvas.width,canvas.height,cover=true,ratio=ratio)).let {
                it.copy(clips=listOf(it.clips.single().copy(effects=Grade(rotation=rotation))))
            }
            assertSelection(CropEdits.apply(p,clip.id,smallCrop,sources))
        }
    }
    @Test fun `repeated crop saves are idempotent and do not compound source edges`() {
        val once=CropEdits.apply(project(),clip.id,smallCrop,sources)
        var result=once
        repeat(20) {result=CropEdits.apply(result,clip.id,smallCrop,sources)}
        assertEquals(once,result)
        val next=SourceCrop(.05f,.03f,.04f,.01f)
        result=CropEdits.apply(result,clip.id,next,sources)
        assertEquals(next,result.clips.single().geometry.crop)
        assertSelection(result)
    }
    @Test fun `reset restores whole source and manual zoom remains available afterward`() {
        val cropped=CropEdits.apply(project(),clip.id,smallCrop,sources)
        val reset=CropEdits.apply(cropped,clip.id,SourceCrop(),sources)
        assertSelection(reset)
        assertEquals(SourceCrop(),reset.clips.single().geometry.crop)
        val zoomed=CanvasManipulation.clip(reset.clips.single().geometry,0f,0f,2f)
        assertEquals(2f,zoomed.scale,0f)
        assertTrue(zoomed.fitCrop)
    }
    @Test fun `save reopen split and undo preserve crop framing`() {
        val before=project()
        val result=CropEdits.apply(before,clip.id,smallCrop,sources)
        val restored=decodeProject(projectJson.encodeToString(result))
        assertEquals(result,restored);assertSelection(restored)
        assertTrue(Edits.split(restored,clip.id,5*SECOND).clips.all {it.geometry==result.clips.single().geometry})
        assertEquals(before,decodeProject(projectJson.encodeToString(before)))
        Validator.validate(restored,sources)
    }
    @Test fun `crop keeps other clips timing grades keys and canvas unchanged`() {
        val first=clip.copy(effects=Grade(brightness=.2f),keys=listOf(MotionKey(SECOND,scale=.8f)),entrance=Animation("fade"))
        val other=clip.copy(id="other",geometry=ClipGeometry(scale=2f))
        val p=project().copy(clips=listOf(first,other))
        val result=CropEdits.apply(p,clip.id,smallCrop,sources)
        assertEquals(other,result.clips[1]);assertEquals(p.output,result.output)
        assertEquals(first,result.clips[0].copy(geometry=first.geometry))
    }
    @Test fun `v3 migration keeps prior framing until user adjusts crop`() {
        val old=decodeProject("""{"version":3,"clips":[{"id":"clip","sourceId":"source","outUs":10000000,"geometry":{"scale":2,"crop":{"left":0.1}}}]}""")
        assertEquals(15,old.version)
        assertFalse(old.clips.single().geometry.fitCrop)
        assertEquals(2f,old.clips.single().geometry.scale,0f)
        assertTrue(CropEdits.apply(old,clip.id,smallCrop,sources).clips.single().geometry.fitCrop)
    }
    @Test(expected=IllegalArgumentException::class) fun `invalid selection cannot be committed`() {
        CropEdits.apply(project(),clip.id,SourceCrop(left=.6f,right=.5f),sources)
    }
}
