package com.cutagent.editor.ui

import com.cutagent.editor.model.*
import org.junit.Assert.*
import org.junit.Test

class TimelineFilmstripTest {
    private val video=Source(path="",name="Take",mime="video/mp4",durationUs=60*SECOND)
    private val sources=mapOf(video.id to video)
    private val clip=Clip(sourceId=video.id,inUs=12*SECOND,outUs=40*SECOND,speed=2f)

    @Test fun tilesAreBoundedToTheViewportAndMoveWithTheSource() {
        val places=listOf(Placement(clip,8*SECOND))
        val visible=filmTiles(places,sources,8.0*SECOND,48.0,240f,48f)
        assertEquals(5,visible.size)
        assertEquals(13*SECOND,visible.first().key.timeUs)
        val shifted=filmTiles(places,sources,8.5*SECOND,48.0,240f,48f)
        assertEquals(visible.first().key,shifted.first().key)
        assertEquals(-24f,shifted.first().x,0f)
        assertTrue(filmTiles(places,sources,24.0*SECOND,48.0,240f,48f).isEmpty())
    }

    @Test fun draggingTheLeftGripRetainsDecodedTilesAndSeparatesIdenticalSources() {
        val saved=Placement(clip,8*SECOND)
        val before=filmTiles(listOf(saved),sources,8.0*SECOND,48.0,240f,48f)
        val draft=Placement(clip.copy(inUs=clip.inUs+SECOND),saved.startUs+500_000)
        val during=filmTiles(listOf(draft),sources,8.0*SECOND,48.0,240f,48f,saved)
        assertEquals(before,during)
        assertEquals(clip.id,during.first().clipId)
    }

    @Test fun tinyClipSamplesItsOwnLastFrameAndNeverTheNextTake() {
        val tiny=clip.copy(outUs=clip.inUs+MIN_CLIP)
        val tile=filmTiles(listOf(Placement(tiny,0)),sources,0.0,48.0,240f,48f).single()
        assertEquals(tiny.outUs-1,tile.key.timeUs)
    }
}
