package com.cutagent.editor.model

import org.junit.Assert.*
import org.junit.Test

class PackedTracksTest {
    private fun item(id: String,start: Int,end: Int)=LayerItem(id,LayerKind.TEXT,id,start*SECOND,end*SECOND)
    @Test fun `fifteen captions and manual titles at different times occupy one track`() {
        val titles=List(15) {Title(text="Text $it",startUs=it*SECOND,endUs=(it+1)*SECOND,captionGroupId=if(it<10) "captions" else "")}
        val p=Project(clips=listOf(Clip(outUs=20*SECOND,background=Background())),titles=titles)
        val rows=Layers.rows(p,emptyMap(),emptySet(),emptySet()).filter {it.kind==LayerKind.TEXT && !it.header}
        assertEquals(1,rows.size);assertEquals(15,rows.single().children.size)
        assertEquals(46,rows.single().height)
        assertEquals(titles.map {it.id},rows.single().children.map {it.id})
        assertEquals(1,TitleTracks.batches(titles).size)
    }
    @Test fun `nested and adjoining intervals use exactly the peak simultaneous track count`() {
        val source=listOf(item("late",8,10),item("long",0,12),item("early",0,4),item("middle",2,6),item("after",6,8))
        val lanes=Layers.lanes(source)
        assertEquals(3,lanes.size)
        assertEquals(source.map {it.id}.sorted(),lanes.flatten().map {it.id}.sorted())
        assertTrue(lanes.all {lane ->lane.zipWithNext().all {(a,b) ->a.endUs<=b.startUs}})
        assertEquals(listOf("late","long","early","middle","after"),source.map {it.id})
    }
    @Test fun `overlay audio and text pack independently and expanding a folded track never duplicates items`() {
        val p=Project(clips=listOf(Clip(outUs=10*SECOND,background=Background())),
            titles=listOf(Title(endUs=SECOND),Title(startUs=SECOND,endUs=2*SECOND)),
            images=listOf(ImageLayer(sourceId="photo",endUs=SECOND),ImageLayer(sourceId="video",startUs=SECOND,endUs=2*SECOND)),
            music=listOf(Music(sourceId="audio",endUs=SECOND),Music(sourceId="other",startUs=SECOND,endUs=2*SECOND)))
        val rows=Layers.rows(p,emptyMap(),emptySet(),setOf("lane:TEXT:0"))
        val tracks=rows.filter {it.children.isNotEmpty()}
        assertEquals(3,tracks.size);assertTrue(tracks.all {it.children.size==2})
        assertEquals(32,tracks.first {it.kind==LayerKind.TEXT}.height)
        val expanded=Layers.rows(p,emptyMap(),emptySet(),emptySet())
        assertEquals(3,expanded.count {it.children.isNotEmpty()})
        val collided=p.copy(titles=p.titles+Title(endUs=2*SECOND))
        assertEquals(2,Layers.rows(collided,emptyMap(),emptySet(),emptySet()).count {it.kind==LayerKind.TEXT && !it.header})
        assertEquals(1,Layers.rows(p,emptyMap(),emptySet(),emptySet()).count {it.kind==LayerKind.TEXT && !it.header})
    }
    @Test fun `text renderer batching preserves overlapping z order and timing changes rebuild only when needed`() {
        val low=Title(text="Below",startUs=5*SECOND,endUs=10*SECOND)
        val high=Title(text="Above",endUs=10*SECOND)
        val later=Title(text="Later",startUs=10*SECOND,endUs=12*SECOND)
        val p=Project(titles=listOf(low,high,later))
        // "Later" never meets "Above", so it shares the lowest batch; "Above" still draws over "Below".
        assertEquals(listOf(listOf(low.id,later.id),listOf(high.id)),TitleTracks.signature(p.titles))
        assertTrue(PreviewChanges.canReuse(p,p.copy(titles=listOf(low.copy(startUs=6*SECOND),high,later))))
        val adjacent=Project(titles=listOf(low.copy(startUs=0),later))
        assertFalse(PreviewChanges.canReuse(adjacent,adjacent.copy(titles=listOf(adjacent.titles[0],later.copy(startUs=9*SECOND)))))
    }
    @Test fun `many overlapping text moments stay under the overlay shader limit`() {
        // Ten moments, each with a label, a line and a payoff on screen together, plus captions between them.
        val titles=(0 until 10).flatMap {m ->List(3) {Title(text="m$m-$it",startUs=m*4*SECOND,endUs=m*4*SECOND+3*SECOND)}}+
            List(30) {Title(text="cap $it",startUs=it*SECOND+SECOND/2,endUs=it*SECOND+SECOND,captionGroupId="captions")}
        val batches=TitleTracks.batches(titles)
        assertTrue("${batches.size} batches",batches.size<=4)
        assertEquals(titles.size,batches.sumOf {it.size})
        batches.forEach {batch ->batch.forEachIndexed {i,a ->batch.drop(i+1).forEach {b ->assertFalse(a.startUs<b.endUs && b.startUs<a.endUs)}}}
    }
}
