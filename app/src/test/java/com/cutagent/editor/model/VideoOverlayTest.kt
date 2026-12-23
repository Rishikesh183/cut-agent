package com.cutagent.editor.model

import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class VideoOverlayTest {
    private val sources=mapOf(
        "base" to Source("base","/base","Base","video/mp4",30*SECOND,1080,1920),
        "video" to Source("video","/video","Overlay","video/mp4",8*SECOND,1920,1080,true),
        "photo" to Source("photo","/photo","Photo","image/png",5*SECOND,1000,1000))
    private fun project(vararg overlays: ImageLayer)=Project(clips=listOf(Clip(sourceId="base",outUs=30*SECOND)),images=overlays.toList())
    @Test fun `extra overlay capacity is for stills and staggered items share a track`() {
        fun sequence(count: Int,videos: Int)=List(count) { i ->
            ImageLayer(sourceId=if(i<videos) "video" else "photo",startUs=i*400_000L,endUs=(i+1)*400_000L)
        }
        val photos=sequence(64,0)
        Validator.validate(project(*photos.toTypedArray()),sources)
        assertEquals(1,RenderTracks.pack(photos).size)
        Validator.validate(project(*sequence(64,32).toTypedArray()),sources)
        assertThrows(IllegalArgumentException::class.java) {Validator.validate(project(*sequence(65,0).toTypedArray()),sources)}
        assertThrows(IllegalArgumentException::class.java) {Validator.validate(project(*sequence(64,33).toTypedArray()),sources)}
    }
    @Test fun `eight simultaneous overlays still leave no room for another title`() {
        val p=project(*Array(64) {i -> ImageLayer(sourceId="photo",startUs=i/8*SECOND,endUs=(i/8+1)*SECOND)})
        Validator.validate(p,sources)
        val title=Title(text="Score",startUs=0,endUs=SECOND)
        Validator.validate(p.copy(images=p.images.drop(1),titles=listOf(title)),sources)
        assertThrows(IllegalArgumentException::class.java) {Validator.validate(p.copy(titles=listOf(title)),sources)}
    }
    @Test fun `overlay track accepts photos and videos and keeps five second defaults`() {
        val range=Layers.defaultRange(30*SECOND,10*SECOND,sources.getValue("video").durationUs)
        val p=project(ImageLayer(sourceId="video",startUs=range.startUs,endUs=range.endUs),ImageLayer(sourceId="photo",endUs=5*SECOND))
        Validator.validate(p,sources)
        assertEquals(5*SECOND,range.durationUs);assertEquals("Overlay",LayerKind.IMAGE.label)
        assertTrue(Layers.items(p,sources).all {it.kind==LayerKind.IMAGE})
    }
    @Test fun `short source video bounds insertion instead of showing a frozen tail`() {
        assertEquals(2*SECOND,Layers.defaultRange(30*SECOND,10*SECOND,2*SECOND).durationUs)
    }
    @Test fun `trimming left video edge preserves source out and advances source in`() {
        val layer=ImageLayer(sourceId="video",startUs=2*SECOND,endUs=7*SECOND,inUs=SECOND)
        val p=Layers.trim(project(layer),layer.id,3*SECOND,7*SECOND)
        assertEquals(2*SECOND,p.images.single().inUs);Validator.validate(p,sources)
    }
    @Test fun `moving overlay retains its source in audio crop and cutout`() {
        val layer=ImageLayer(sourceId="video",startUs=2*SECOND,endUs=7*SECOND,inUs=SECOND,volume=.3f,muted=true,crop=SourceCrop(left=.1f),cutout=Cutout("people"))
        val result=Layers.shift(project(layer),layer.id,4*SECOND)
        assertEquals(layer,result.images.single().copy(startUs=layer.startUs,endUs=layer.endUs))
        Validator.validate(result,sources)
    }
    @Test fun `video split keeps source continuous and retains styling and audio`() {
        val layer=ImageLayer(sourceId="video",startUs=2*SECOND,endUs=7*SECOND,inUs=SECOND,cutout=Cutout("people"),opacity=.7f,volume=.4f)
        val result=Layers.split(project(layer),layer.id,4*SECOND)
        assertEquals(4*SECOND,result.images[0].endUs);assertEquals(4*SECOND,result.images[1].startUs)
        assertEquals(3*SECOND,result.images[1].inUs)
        assertTrue(result.images.all {it.cutout==layer.cutout && it.opacity==layer.opacity && it.volume==layer.volume})
        Validator.validate(result,sources)
    }
    @Test fun `photo trim can extend earlier without creating negative source in`() {
        val layer=ImageLayer(sourceId="photo",startUs=2*SECOND,endUs=7*SECOND)
        val result=Layers.trim(project(layer),layer.id,0,7*SECOND)
        assertEquals(0L,result.images.single().inUs);Validator.validate(result,sources)
    }
    @Test fun `mixed stack order styling timing and cutout survive reopening`() {
        val p=project(ImageLayer(sourceId="video",startUs=SECOND,endUs=6*SECOND,inUs=2*SECOND,cutout=Cutout("people")),ImageLayer(sourceId="photo",endUs=7*SECOND))
        assertEquals(p,decodeProject(projectJson.encodeToString(p)));Validator.validate(p,sources)
    }
    @Test fun `staggered video layers can exceed three when they do not overlap`() {
        Validator.validate(project(*(0..4).map {ImageLayer(sourceId="video",startUs=it*5*SECOND,endUs=(it+1)*5*SECOND)}.toTypedArray()),sources)
    }
    @Test(expected=IllegalArgumentException::class) fun `reject fourth overlapping video overlay`() {
        Validator.validate(project(*Array(4) {ImageLayer(sourceId="video",endUs=5*SECOND)}),sources)
    }
    @Test(expected=IllegalArgumentException::class) fun `reject overlay extending past original video`() {
        Validator.validate(project(ImageLayer(sourceId="video",endUs=5*SECOND,inUs=4*SECOND)),sources)
    }
    @Test(expected=IllegalArgumentException::class) fun `reject overflowing source time`() {
        Validator.validate(project(ImageLayer(sourceId="video",endUs=5*SECOND,inUs=Long.MAX_VALUE)),sources)
    }
    @Test(expected=IllegalArgumentException::class) fun `reject overlay split outside selected layer`() {
        val layer=ImageLayer(sourceId="video",startUs=2*SECOND,endUs=7*SECOND)
        Layers.split(project(layer),layer.id,SECOND)
    }
}
