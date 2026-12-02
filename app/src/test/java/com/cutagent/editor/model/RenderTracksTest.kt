package com.cutagent.editor.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderTracksTest {
    private fun layer(id: String,start: Long,end: Long)=ImageLayer(id=id,sourceId="s",startUs=start,endUs=end)

    @Test fun layersThatNeverMeetShareOneTrack() {
        val tracks=RenderTracks.pack((0 until 30).map {layer("l$it",it*SECOND,it*SECOND+SECOND/2)})
        assertEquals(1,tracks.size)
        assertEquals(30,tracks[0].size)
    }

    @Test fun overlappingLayersKeepTheirStacking() {
        // top-first: a over b over c, all overlapping; d overlaps nothing.
        val a=layer("a",0,3*SECOND);val b=layer("b",SECOND,4*SECOND);val c=layer("c",2*SECOND,5*SECOND);val d=layer("d",6*SECOND,7*SECOND)
        val tracks=RenderTracks.pack(listOf(a,b,c,d))
        fun track(id: String)=tracks.indexOfFirst {t ->t.any {it.id==id}}
        assertTrue(track("a")<track("b") && track("b")<track("c"))
        assertEquals(3,tracks.size)
    }

    @Test fun eachTrackIsTimeOrderedWithoutOverlaps() {
        val layers=listOf(layer("x",5*SECOND,6*SECOND),layer("y",0,SECOND),layer("z",SECOND/2,2*SECOND))
        RenderTracks.pack(layers).forEach {track ->
            track.zipWithNext().forEach {(p,n) ->assertTrue(p.endUs<=n.startUs)}
        }
    }
}
