@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.engine

import androidx.media3.common.ColorInfo
import androidx.media3.common.DebugViewProvider
import androidx.media3.common.PlaybackException
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.common.VideoGraph
import androidx.media3.common.util.Size
import androidx.media3.effect.SingleInputVideoGraph
import com.cutagent.editor.model.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],manifest=Config.NONE)
class PreviewPipelineTest {
    @get:Rule val files=TemporaryFolder()
    private fun source(id: String,mime: String="video/mp4")=Source(id,files.newFile(id).absolutePath,id,mime,10*SECOND,1920,1080,hasAudio=true)
    private fun graph(factory: VideoGraph.Factory)=factory.create(RuntimeEnvironment.getApplication(),ColorInfo.SDR_BT709_LIMITED,
        DebugViewProvider.NONE,object: VideoGraph.Listener {},Executor {it.run()},0,true)

    @Test fun `1080p at 60fps uses settings accepted by actual single input graph`() {
        val video=source("main")
        val project=Project(clips=listOf(Clip(sourceId=video.id,outUs=10*SECOND)),output=Output(1920,1080,60))
        for(preview in listOf(false,true)) {
            val composition=RenderPlan.build(project,mapOf(video.id to video),preview)
            assertSame(VideoCompositorSettings.DEFAULT,composition.videoCompositorSettings)
            assertEquals(60,composition.sequences.single().editedMediaItems.single().frameRate)
            val factory=PreviewPipeline.videoGraphFactory(composition)
            assertFalse(factory.supportsMultipleInputs())
            val graph=graph(factory)
            assertTrue(graph is SingleInputVideoGraph)
            // This is the Media3 call that threw on the phone before decoding began.
            graph.setCompositorSettings(composition.videoCompositorSettings)
            graph.release()
        }
    }

    @Test fun `music and text do not require a multi input video compositor`() {
        val video=source("main");val audio=source("music","audio/mp4")
        val project=Project(clips=listOf(Clip(sourceId=video.id,outUs=10*SECOND)),
            music=listOf(Music(sourceId=audio.id,endUs=5*SECOND)),titles=listOf(Title(endUs=5*SECOND)))
        val composition=RenderPlan.build(project,mapOf(video.id to video,audio.id to audio),true)
        assertEquals(2,composition.sequences.size)
        assertFalse(PreviewPipeline.videoGraphFactory(composition).supportsMultipleInputs())
        graph(PreviewPipeline.videoGraphFactory(composition)).apply {setCompositorSettings(composition.videoCompositorSettings);release()}
        assertEquals(1,composition.effects.videoEffects.size)
    }

    @Test fun `photo and video overlays use multi input graph with timed transparency at 60fps`() {
        for(mime in listOf("image/png","video/mp4")) {
            val video=source("main-${mime.substringBefore('/')}");val overlay=source("overlay-${mime.substringBefore('/')}",mime)
            val project=Project(clips=listOf(Clip(sourceId=video.id,outUs=10*SECOND)),output=Output(1920,1080,60),
                images=listOf(ImageLayer(sourceId=overlay.id,startUs=2*SECOND,endUs=7*SECOND)))
            val composition=RenderPlan.build(project,mapOf(video.id to video,overlay.id to overlay))
            assertTrue(PreviewPipeline.videoGraphFactory(composition).supportsMultipleInputs())
            assertNotSame(VideoCompositorSettings.DEFAULT,composition.videoCompositorSettings)
            val settings=composition.videoCompositorSettings
            assertEquals(Size(1920,1080),settings.getOutputSize(mutableListOf(Size(1920,1080),Size(1920,1080))))
            assertEquals(0f,settings.getOverlaySettings(0,2*SECOND-1).alphaScale,0f)
            assertEquals(1f,settings.getOverlaySettings(0,2*SECOND).alphaScale,0f)
            assertEquals(0f,settings.getOverlaySettings(0,7*SECOND).alphaScale,0f)
            assertEquals(1f,settings.getOverlaySettings(1,7*SECOND).alphaScale,0f)
            // Gap items do not carry the selected fps; actual media items must.
            assertTrue(composition.sequences.flatMap {it.editedMediaItems}.filter {it.mediaItem.localConfiguration!=null}.all {it.frameRate==60})
        }
    }

    @Test fun `generated background remains a single input at 60fps`() {
        val project=Project(clips=listOf(Clip(outUs=5*SECOND,background=Background())),output=Output(1080,1920,60,ratio="9:16"))
        val composition=RenderPlan.build(project,emptyMap(),true)
        assertSame(VideoCompositorSettings.DEFAULT,composition.videoCompositorSettings)
        assertFalse(PreviewPipeline.videoGraphFactory(composition).supportsMultipleInputs())
        assertEquals(60,composition.sequences.single().editedMediaItems.single().frameRate)
    }

    @Test fun `preview error exposes runtime cause and code without blaming video size`() {
        val error=PlaybackException("error from player 0",IllegalArgumentException("Invalid compositor configuration"),PlaybackException.ERROR_CODE_UNSPECIFIED)
        val message=PreviewPipeline.errorMessage(error)
        assertTrue(message.contains("Invalid compositor configuration"))
        assertTrue(message.contains("ERROR_CODE_UNSPECIFIED"))
        assertFalse(message.contains("smaller"))
    }
}
