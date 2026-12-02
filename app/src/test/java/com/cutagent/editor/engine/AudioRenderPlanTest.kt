@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.engine

import androidx.media3.common.C
import com.cutagent.editor.model.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],manifest=Config.NONE)
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class,androidx.media3.common.util.ExperimentalApi::class])
class AudioRenderPlanTest {
    @get:Rule val files=TemporaryFolder()
    private fun source(id: String,mime: String="video/mp4",audio: Boolean=true)=Source(id,files.newFile(id).path,id,mime,20*SECOND,1920,1080,hasAudio=audio)
    @Test fun `speech audio export has no video or effects and preserves trims speed and timeline silence`() {
        val source=source("video");val muted=source("muted")
        val p=Project(clips=listOf(Clip(outUs=SECOND,background=Background()),
            Clip(sourceId=source.id,inUs=2*SECOND,outUs=10*SECOND,speed=2f),
            Clip(sourceId=muted.id,outUs=2*SECOND,muted=true)))
        val composition=AudioRenderPlan.build(p,mapOf(source.id to source,muted.id to muted),"main")
        assertTrue(composition.effects.videoEffects.isEmpty())
        val sequence=composition.sequences.single()
        assertEquals(setOf(C.TRACK_TYPE_AUDIO),sequence.trackTypes)
        val items=sequence.editedMediaItems
        assertEquals(3,items.size)
        assertEquals(SECOND,items.first().durationUs)
        assertEquals(2*SECOND,items.last().durationUs)
        val actual=items[1]
        assertTrue(actual.removeVideo);assertFalse(actual.removeAudio)
        assertEquals(2f,actual.speedProvider.getSpeed(0),0f)
        assertEquals(2*SECOND,actual.mediaItem.clippingConfiguration.startPositionUs)
        assertEquals(10*SECOND,actual.mediaItem.clippingConfiguration.endPositionUs)
        assertTrue(actual.effects.videoEffects.isEmpty());assertTrue(actual.effects.audioProcessors.isEmpty())
    }
    @Test fun `selected overlay or narration excludes other sources but retains project timestamp offsets`() {
        val main=source("main");val overlay=source("overlay");val music=source("music","audio/mp4")
        val layer=ImageLayer(sourceId=overlay.id,startUs=2*SECOND,endUs=5*SECOND,inUs=SECOND)
        val narration=Music(sourceId=music.id,startUs=SECOND,endUs=4*SECOND)
        val p=Project(clips=listOf(Clip(sourceId=main.id,outUs=8*SECOND)),images=listOf(layer),music=listOf(narration))
        val sources=listOf(main,overlay,music).associateBy {it.id}
        for((target,source,start) in listOf(Triple(layer.id,overlay,2*SECOND),Triple(narration.id,music,SECOND))) {
            val items=AudioRenderPlan.build(p,sources,target).sequences.single().editedMediaItems
            assertEquals(start,items.first().durationUs)
            assertEquals(1,items.count {it.mediaItem.localConfiguration!=null})
            assertTrue(items[1].mediaItem.localConfiguration!!.uri.toString().endsWith(source.id))
            assertTrue(items[1].removeVideo)
        }
    }
    @Test fun `silent or missing audio source fails before starting a download`() {
        val silent=source("silent",audio=false)
        val p=Project(clips=listOf(Clip(sourceId=silent.id,outUs=SECOND)))
        assertTrue(runCatching {AudioRenderPlan.build(p,mapOf(silent.id to silent),"main")}.isFailure)
    }
}
