package com.cutagent.editor.model

import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class CanvasManipulationTest {
    @Test fun `square video shrinks inside portrait canvas without changing aspect or canvas`() {
        val canvas=CanvasDimensions(720,1280)
        val original=CanvasGeometry.fit(1080,1080,canvas,SourceCrop(),false)
        val g=CanvasManipulation.clip(ClipGeometry(),0f,0f,.5f)
        assertEquals(360f,original.width*g.scale*canvas.width,.001f)
        assertEquals(360f,original.height*g.scale*canvas.height,.001f)
        assertEquals(CanvasDimensions(720,1280),canvas)
        assertNull(CanvasGeometry.sourcePoint(.1f,.5f,1080,1080,canvas,g))
    }
    @Test fun `pan moves the shrunken video to a new center while retaining source crop`() {
        val crop=SourceCrop(.1f,.1f,.1f,.1f)
        val g=CanvasManipulation.clip(ClipGeometry(scale=.5f,crop=crop),-.25f,-.25f,1f)
        val center=CanvasGeometry.sourcePoint(.25f,.25f,1080,1080,CanvasDimensions(720,1280),g)!!
        assertEquals(.5f,center.first,1e-6f);assertEquals(.5f,center.second,1e-6f)
        assertEquals(crop,g.crop);assertEquals(.5f,g.scale,0f)
    }
    @Test fun `image gesture scales width and moves only selected overlay properties`() {
        val before=ImageLayer(sourceId="image",startUs=SECOND,endUs=6*SECOND,width=.6f,opacity=.4f,rotation=20f,crop=SourceCrop(left=.1f))
        val after=CanvasManipulation.image(before,.1f,-.2f,.5f)
        assertEquals(before.copy(x=.6f,y=.3f,width=.3f),after)
    }
    @Test fun `text gesture retains wording styling and timing`() {
        val before=Title(text="Cricket",endUs=5*SECOND,y=.5f,size=48f,bold=false,color="#FFFFFF")
        assertEquals(before.copy(x=.25f,y=.75f,scale=.5f),CanvasManipulation.title(before,-.25f,.25f,.5f))
    }
    @Test fun `gestures respect saved scale position and text size limits`() {
        assertEquals(ClipGeometry(scale=.1f,x=0f,y=1f),CanvasManipulation.clip(ClipGeometry(),-4f,4f,.01f))
        assertEquals(4f,CanvasManipulation.clip(ClipGeometry(),0f,0f,100f).scale,0f)
        assertEquals(.01f,CanvasManipulation.image(ImageLayer(sourceId="i",endUs=SECOND),0f,0f,.001f).width,0f)
        assertEquals(16f,CanvasManipulation.image(ImageLayer(sourceId="i",endUs=SECOND),0f,0f,100f).width,0f)
        assertEquals(.1f,CanvasManipulation.title(Title(endUs=SECOND),0f,0f,.01f).scale,0f)
    }
    @Test fun `gesture placement and crop survive native save reopen with fixed output size`() {
        val source=Source("s","/s.mp4","Square","video/mp4",10*SECOND,1080,1080)
        val image=Source("i","/i.png","Image","image/png",5*SECOND,1000,1000)
        val clip=Clip(sourceId=source.id,outUs=10*SECOND,geometry=CanvasManipulation.clip(ClipGeometry(crop=SourceCrop(left=.2f)),.1f,-.2f,.5f))
        val p=Project(clips=listOf(clip),images=listOf(CanvasManipulation.image(ImageLayer(sourceId=image.id,endUs=5*SECOND),-.1f,.2f,.5f)),output=Output(720,1280,ratio="9:16"))
        val restored=decodeProject(projectJson.encodeToString(p))
        Validator.validate(restored,mapOf(source.id to source,image.id to image))
        assertEquals(p,restored);assertEquals(CanvasDimensions(720,1280),CanvasSize.resolve(restored,mapOf(source.id to source)))
    }
    @Test fun `stationary gesture leaves the media unchanged`() {
        val g=ClipGeometry(scale=.6f,x=.3f,y=.2f,crop=SourceCrop(top=.1f))
        assertEquals(g,CanvasManipulation.clip(g,0f,0f,1f))
    }
    @Test(expected=IllegalArgumentException::class) fun `nonfinite gesture is rejected`() {
        CanvasManipulation.clip(ClipGeometry(),Float.NaN,0f,1f)
    }
}
