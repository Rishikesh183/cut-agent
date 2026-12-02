package com.cutagent.editor.model

import org.junit.Assert.*
import org.junit.Test

class PreviewChangesTest {
    private val clip=Clip(sourceId="video",outUs=10*SECOND)
    private val image=ImageLayer(sourceId="photo",endUs=5*SECOND)
    private val title=Title(endUs=5*SECOND)
    private val p=Project(clips=listOf(clip),images=listOf(image),titles=listOf(title))
    @Test fun `move resize stretch rotate color and text edits retain pipeline`() {
        val next=p.copy(clips=listOf(clip.copy(geometry=ClipGeometry(scale=.5f),effects=Grade(brightness=.2f),mask=Mask(shape="circle"))),
            images=listOf(image.copy(x=.2f,y=.8f,width=.6f,stretchX=2f,stretchY=.3f,rotation=45f,opacity=.5f,crop=SourceCrop(left=.1f))),
            titles=listOf(title.copy(text="New text",size=80f,color="#123456",bold=false,rotation=60f,stretchY=2f,startUs=SECOND)))
        assertTrue(PreviewChanges.canReuse(p,next))
    }
    @Test fun `timing source audio speed and cutout changes rebuild pipeline`() {
        val changes=listOf(p.copy(clips=listOf(clip.copy(outUs=8*SECOND))),p.copy(clips=listOf(clip.copy(speed=2f))),
            p.copy(clips=listOf(clip.copy(volume=.5f))),p.copy(images=listOf(image.copy(startUs=SECOND))),
            p.copy(images=listOf(image.copy(sourceId="other"))),p.copy(images=listOf(image.copy(cutout=Cutout("people")))))
        assertTrue(changes.all {!PreviewChanges.canReuse(p,it)})
    }
    @Test fun `adding deleting and reordering layers rebuilds correct stack`() {
        val extra=image.copy(id="second")
        val two=p.copy(images=listOf(image,extra))
        assertFalse(PreviewChanges.canReuse(p,two));assertFalse(PreviewChanges.canReuse(two,two.copy(images=two.images.reversed())))
        assertFalse(PreviewChanges.canReuse(p,p.copy(titles=emptyList())))
    }
    @Test fun `canvas fps and resolution changes rebuild whereas background colors update live`() {
        assertFalse(PreviewChanges.canReuse(p,p.copy(output=p.output.copy(fps=60))))
        assertFalse(PreviewChanges.canReuse(p,p.copy(output=p.output.copy(width=1920))))
        assertTrue(PreviewChanges.canReuse(p,p.copy(output=p.output.copy(background="#00AAFF"))))
        val bg=p.copy(clips=listOf(clip.copy(background=Background())))
        assertTrue(PreviewChanges.canReuse(bg,bg.copy(clips=listOf(bg.clips.single().copy(background=Background(color="#FF0000"))))))
        assertFalse(PreviewChanges.canReuse(p,bg))
    }
}
