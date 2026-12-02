package com.cutagent.editor.model

import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class SelectionTransformTest {
    private val box=SelectionBox(200f,300f,100f,60f)
    private val image=ImageLayer(sourceId="photo",endUs=5*SECOND,width=.4f,crop=SourceCrop(left=.1f),rotation=25f)
    @Test fun `diagonal resizing changes both dimensions while retaining stretch crop timing and center`() {
        val delta=SelectionTransform.delta(box,TransformHandle.SCALE_NW,box.point(-1f,-1f),box.point(-2f,-2f))
        val next=SelectionTransform.image(image,delta)
        assertEquals(image.copy(width=.8f),next)
        val source=Source("photo","/photo","Photo","image/png",5*SECOND,800,600)
        val a=SelectionTransform.imageBox(image,source,CanvasDimensions(1080,1920),300f,500f)
        val b=SelectionTransform.imageBox(next,source,CanvasDimensions(1080,1920),300f,500f)
        assertEquals(a.width*2,b.width,.001f);assertEquals(a.height*2,b.height,.001f)
    }
    @Test fun `mid edge stretch changes only its axis including on rotated media`() {
        val tilted=box.copy(rotation=60f)
        val d=SelectionTransform.delta(tilted,TransformHandle.RIGHT,tilted.point(1f,0f),tilted.point(2f,0f))
        assertEquals(2f,d.stretchX,.0001f);assertEquals(1f,d.stretchY,0f);assertEquals(1f,d.scale,0f)
        val next=SelectionTransform.image(image,d)
        assertEquals(image.copy(stretchX=2f),next)
        val vertical=SelectionTransform.delta(tilted,TransformHandle.TOP,tilted.point(0f,-1f),tilted.point(0f,-.5f))
        assertEquals(.5f,vertical.stretchY,.0001f)
    }
    @Test fun `rotation handle measures angular movement without altering dimensions`() {
        val start=CanvasPoint(250f,300f);val end=CanvasPoint(200f,350f)
        val delta=SelectionTransform.delta(box,TransformHandle.ROTATE,start,end)
        assertEquals(90f,delta.rotation,.0001f)
        assertEquals(image.copy(rotation=115f),SelectionTransform.image(image,delta))
        assertEquals(-175f,SelectionTransform.angle(185f),0f)
    }
    @Test fun `handles hit rotated edges and content hit test rejects points outside rotated image`() {
        val tilted=box.copy(rotation=90f)
        assertEquals(TransformHandle.LEFT,tilted.hit(tilted.point(-1f,0f),10f))
        assertTrue(tilted.contains(CanvasPoint(200f,340f)))
        assertFalse(tilted.contains(CanvasPoint(245f,300f)))
        assertEquals(TransformHandle.MOVE,tilted.hit(CanvasPoint(200f,300f),5f))
    }
    @Test fun `text transforms preserve text content styling and timings`() {
        val title=Title(text="Editable",endUs=5*SECOND,size=40f,bold=false,color="#123456")
        assertEquals(title.copy(scale=1.5f,stretchX=2f,stretchY=.5f,rotation=-90f),
            SelectionTransform.title(title,TransformDelta(1.5f,2f,.5f,-90f)))
    }
    @Test fun `crossing the center cannot flip or create an invalid zero dimension`() {
        val d=SelectionTransform.delta(box,TransformHandle.RIGHT,box.point(1f,0f),box.point(-2f,0f))
        assertEquals(.1f,SelectionTransform.image(image,d).stretchX,0f)
    }
    @Test fun `v6 transforms migrate to neutral and v7 transforms round trip`() {
        val p=Project(clips=listOf(Clip(outUs=5*SECOND,background=Background())),images=listOf(image.copy(stretchX=2f,stretchY=.4f)),
            titles=listOf(Title(endUs=5*SECOND,rotation=70f,stretchX=.7f,stretchY=2f)))
        assertEquals(p,decodeProject(projectJson.encodeToString(p)))
        val old="""{"version":6,"titles":[{"id":"old","text":"Older text","endUs":5000000}]}"""
        val migrated=decodeProject(old)
        assertEquals(15,migrated.version);assertEquals(1f,migrated.titles.single().stretchX,0f);assertEquals(0f,migrated.titles.single().rotation,0f)
    }
    @Test(expected=IllegalArgumentException::class) fun `reject nonfinite persisted stretch`() {
        Validator.validate(Project(clips=listOf(Clip(outUs=5*SECOND,background=Background())),titles=listOf(Title(endUs=5*SECOND,stretchX=Float.NaN))),emptyMap())
    }
}
