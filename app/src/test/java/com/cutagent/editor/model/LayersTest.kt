package com.cutagent.editor.model

import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.encodeToString

class LayersTest {
    private val video=Source("v","/v","Footage","video/mp4",20*SECOND)
    private val image=Source("i","/i","Logo","image/png",5*SECOND,100,100)
    private val audio=Source("a","/a","Music","audio/mp4",10*SECOND,hasAudio=true)
    private val sources=mapOf("v" to video,"i" to image,"a" to audio)
    private fun project()=Project(clips=listOf(Clip(sourceId="v",outUs=20*SECOND)))
    @Test fun `new independent layers get five seconds at the playhead`() {
        assertEquals(LayerRange(3*SECOND,8*SECOND),Layers.defaultRange(20*SECOND,3*SECOND))
    }
    @Test fun `end of timeline shifts start back to retain the five second default`() {
        assertEquals(LayerRange(15*SECOND,20*SECOND),Layers.defaultRange(20*SECOND,20*SECOND))
    }
    @Test fun `short edits and short audio use available duration`() {
        assertEquals(LayerRange(0,2*SECOND),Layers.defaultRange(2*SECOND,SECOND))
        assertEquals(LayerRange(3*SECOND,5*SECOND),Layers.defaultRange(20*SECOND,3*SECOND,2*SECOND))
    }
    @Test(expected=IllegalArgumentException::class) fun `cannot add a layer to an empty main edit`() {Layers.defaultRange(0,0)}
    @Test fun `image layer extends independently beyond still source nominal duration`() {
        val p=project().copy(images=listOf(ImageLayer(sourceId="i",startUs=8*SECOND,endUs=13*SECOND)))
        Validator.validate(p,sources)
        assertEquals(20*SECOND,p.durationUs)
    }
    @Test fun `every layer has a separate typed row`() {
        val p=project().copy(titles=listOf(Title(endUs=5*SECOND)),images=listOf(ImageLayer(sourceId="i",endUs=5*SECOND)),music=listOf(Music(sourceId="a",endUs=5*SECOND)))
        val rows=Layers.rows(p,sources,emptySet(),emptySet())
        assertEquals(listOf(LayerKind.IMAGE,LayerKind.TEXT,LayerKind.AUDIO),rows.filter {it.children.isNotEmpty()}.map {it.kind})
        assertTrue(rows.filter {it.children.isNotEmpty()}.all {it.height==46})
    }
    @Test fun `folding a group removes rows without muting or deleting content`() {
        val title=Title(endUs=5*SECOND);val p=project().copy(titles=listOf(title))
        val before=projectJson.encodeToString(p)
        val rows=Layers.rows(p,sources,setOf("TEXT"),emptySet())
        assertFalse(rows.any {row ->row.children.any {it.id==title.id}})
        assertTrue(rows.any {it.header && it.kind==LayerKind.TEXT && it.count==1 && !it.expanded})
        assertEquals(before,projectJson.encodeToString(p))
    }
    @Test fun `folding individual row retains a compact selectable tab`() {
        val title=Title(endUs=5*SECOND);val p=project().copy(titles=listOf(title))
        val row=Layers.rows(p,sources,emptySet(),setOf("lane:TEXT:0")).first {row ->row.children.any {it.id==title.id}}
        assertFalse(row.expanded);assertEquals(32,row.height)
    }
    @Test fun `moving selected text leaves image and audio timing alone`() {
        val title=Title(startUs=SECOND,endUs=6*SECOND)
        val p=project().copy(titles=listOf(title),images=listOf(ImageLayer(sourceId="i",endUs=5*SECOND)),music=listOf(Music(sourceId="a",endUs=5*SECOND)))
        val moved=Layers.shift(p,title.id,3*SECOND)
        assertEquals(4*SECOND,moved.titles[0].startUs);assertEquals(9*SECOND,moved.titles[0].endUs)
        assertEquals(p.images,moved.images);assertEquals(p.music,moved.music);assertEquals(p.clips,moved.clips)
    }
    @Test fun `layer move clamps to edit boundary without shortening it`() {
        val title=Title(startUs=SECOND,endUs=6*SECOND)
        val moved=Layers.shift(project().copy(titles=listOf(title)),title.id,30*SECOND).titles[0]
        assertEquals(15*SECOND,moved.startUs);assertEquals(20*SECOND,moved.endUs)
    }
    @Test fun `audio left trim advances source in and preserves source out`() {
        val m=Music(sourceId="a",startUs=SECOND,endUs=6*SECOND)
        val p=Layers.trim(project().copy(music=listOf(m)),m.id,2*SECOND,6*SECOND)
        assertEquals(SECOND,p.music[0].inUs);Validator.validate(p,sources)
    }
    @Test fun `deletion and timeline shortening handle image layers`() {
        val i=ImageLayer(sourceId="i",startUs=5*SECOND,endUs=15*SECOND)
        val p=project().copy(images=listOf(i))
        assertTrue(Edits.delete(p,i.id).images.isEmpty())
        val shorter=Edits.trim(p,p.clips[0].id,0,8*SECOND)
        assertEquals(8*SECOND,shorter.images[0].endUs)
    }
    @Test fun `old native projects migrate with empty image tracks and existing timings intact`() {
        val p=decodeProject("""{"version":2,"titles":[{"text":"Old title","startUs":1000000,"endUs":4000000}],"output":{"width":720,"height":1280}}""")
        assertEquals(15,p.version);assertTrue(p.images.isEmpty())
        assertEquals(SECOND,p.titles[0].startUs);assertEquals(4*SECOND,p.titles[0].endUs)
        assertEquals(720,p.output.width)
    }
    @Test fun `image styling survives save reopen and history snapshots`() {
        val i=ImageLayer(sourceId="i",endUs=5*SECOND,width=.2f,opacity=.6f,rotation=35f)
        val p=project().copy(images=listOf(i))
        assertEquals(p,decodeProject(projectJson.encodeToString(p)))
    }
    @Test(expected=IllegalArgumentException::class) fun `reject an audio source presented as an image layer`() {Validator.validate(project().copy(images=listOf(ImageLayer(sourceId="a",endUs=5*SECOND))),sources)}
    @Test(expected=IllegalArgumentException::class) fun `combined text and image overlay workload stays bounded`() {
        Validator.validate(project().copy(titles=List(5) {Title(endUs=5*SECOND)},images=List(4) {ImageLayer(sourceId="i",endUs=5*SECOND)}),sources)
    }
}
