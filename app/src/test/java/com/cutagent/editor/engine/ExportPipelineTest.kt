@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.engine

import android.os.Looper
import androidx.media3.common.Format
import androidx.media3.transformer.*
import com.cutagent.editor.model.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],manifest=Config.NONE)
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
class ExportPipelineTest {
    @Test fun `styled mirrored and masked photos take the same GPU route in preview and export`() {
        val photo=image("styled-photo","image/png")
        // Still looks and flips are baked into a preview overlay (LightPreviewTest); animated effects, mirrors and shaped
        // masks keep the GPU layer route in both.
        for(layer in listOf(ImageLayer(sourceId=photo.id,endUs=5*SECOND,effects=Grade(effect=VideoLooks.effects.last().id)),
            ImageLayer(sourceId=photo.id,endUs=5*SECOND,effects=Grade(mirror="left")),
            ImageLayer(sourceId=photo.id,endUs=5*SECOND,mask=Mask("circle",feather=.1f)))) {
            val p=Project(clips=listOf(Clip(outUs=5*SECOND,background=Background())),images=listOf(layer))
            for(preview in listOf(true,false)) {
                val plan=RenderPlan.build(p,mapOf(photo.id to photo),preview)
                assertEquals(2,plan.sequences.size)
                val item=plan.sequences.first().editedMediaItems.single {it.mediaItem.localConfiguration!=null}
                assertTrue(item.effects.videoEffects.any {it is EditorEffect})
                loader(item).let {try {assertTrue(it is ImageAssetLoader)} finally {it.release()}}
            }
        }
    }
    @Test fun `transferred video overlay retains native source trimming speed and audio routing`() {
        val video=Source("moving",files.newFile("video").path,"Video","video/mp4",20*SECOND,1920,1080,hasAudio=true)
        val p=Project(clips=listOf(Clip(outUs=8*SECOND,background=Background())),
            images=listOf(ImageLayer(sourceId=video.id,startUs=SECOND,endUs=4*SECOND,inUs=2*SECOND,speed=2f)))
        val item=RenderPlan.build(p,mapOf(video.id to video)).sequences.first().editedMediaItems.single {it.mediaItem.localConfiguration!=null}
        assertEquals(2*SECOND,item.mediaItem.clippingConfiguration.startPositionUs)
        assertEquals(8*SECOND,item.mediaItem.clippingConfiguration.endPositionUs)
        assertEquals(2f,item.speedProvider.getSpeed(0),0f)
        assertFalse(item.removeAudio);assertFalse(item.removeVideo)
        val speech=com.cutagent.editor.captions.Captioning.slices(p,mapOf(video.id to video),p.images.single().id).single()
        assertEquals(8*SECOND,speech.outUs);assertEquals(2f,speech.speed,0f);assertEquals(SECOND,speech.timelineStartUs)
    }
    @get:Rule val files=TemporaryFolder()
    private val listener=object: AssetLoader.Listener {
        override fun onDurationUs(durationUs: Long) {}
        override fun onTrackCount(trackCount: Int) {}
        override fun onTrackAdded(inputFormat: Format,supportedOutputTypes: Int)=true
        override fun onOutputFormat(format: Format): SampleConsumer?=null
        override fun onError(exportException: ExportException) {throw AssertionError(exportException)}
    }
    private fun loader(item: EditedMediaItem): AssetLoader=ExportPipeline.assetLoaderFactory(RuntimeEnvironment.getApplication())
        .createAssetLoader(item,Looper.getMainLooper(),listener,AssetLoader.CompositionSettings(Composition.HDR_MODE_KEEP_HDR,false))
    private fun image(id: String,mime: String): Source {
        val file=files.newFile(id)
        RuntimeEnvironment.getApplication().assets.open("background-seed.png").use {input ->file.outputStream().use {input.copyTo(it)}}
        // PNG bytes also suffice for the JPEG routing check: decoding does not start here.
        return Source(id,file.path,id,mime,5*SECOND,100,100)
    }
    @Test fun `extensionless photos in the main track select Media3 image loader in preview and export`() {
        for(mime in listOf("image/png","image/jpeg")) {
            val photo=image("main-${mime.substringAfter('/')}",mime)
            val project=Project(clips=listOf(Clip(sourceId=photo.id,outUs=5*SECOND)))
            for(preview in listOf(false,true)) {
                val item=RenderPlan.build(project,mapOf(photo.id to photo),preview).sequences.single().editedMediaItems.single()
                assertEquals(mime,item.mediaItem.localConfiguration!!.mimeType)
                loader(item).let {try {assertTrue(it is ImageAssetLoader)} finally {it.release()}}
            }
        }
    }
    @Test fun `photo overlays and person cutout photos select Media3 image loader for export`() {
        val photo=image("overlay", "image/png")
        for(cutout in listOf(Cutout(),Cutout(mode="people"))) {
            val project=Project(clips=listOf(Clip(outUs=5*SECOND,background=Background())),
                images=listOf(ImageLayer(sourceId=photo.id,startUs=SECOND,endUs=4*SECOND,cutout=cutout)))
            val item=RenderPlan.build(project,mapOf(photo.id to photo)).sequences.first().editedMediaItems.single {it.mediaItem.localConfiguration!=null}
            loader(item).let {try {assertTrue(it is ImageAssetLoader)} finally {it.release()}}
            // Reproduce the old plan: absent MIME + absent extension picks the video loader.
            val broken=EditedMediaItem.Builder(item.mediaItem.buildUpon().setMimeType(null).build()).setDurationUs(photo.durationUs).build()
            loader(broken).let {try {assertTrue(it is ExoPlayerAssetLoader)} finally {it.release()}}
        }
    }
    @Test fun `generated backgrounds retain PNG MIME and use image loader`() {
        val project=Project(clips=listOf(Clip(outUs=5*SECOND,background=Background())))
        val item=RenderPlan.build(project,emptyMap()).sequences.single().editedMediaItems.single()
        assertEquals("image/png",item.mediaItem.localConfiguration!!.mimeType)
        loader(item).let {try {assertTrue(it is ImageAssetLoader)} finally {it.release()}}
    }
    @Test fun `export errors include root cause and Media3 code instead of only asset loader error`() {
        val error=ExportException.createForAssetLoader(IllegalStateException("No supported audio or video tracks"),ExportException.ERROR_CODE_UNSPECIFIED)
        val message=ExportPipeline.errorMessage(error)
        assertTrue(message,message.contains("No supported audio or video tracks"));assertTrue(message,message.contains("ERROR_CODE_UNSPECIFIED"))
        val missing=ExportException.createForAssetLoader(java.io.FileNotFoundException("Missing photo"),ExportException.ERROR_CODE_IO_FILE_NOT_FOUND)
        assertTrue(ExportPipeline.errorMessage(missing).contains("ERROR_CODE_IO_FILE_NOT_FOUND"))
        assertEquals("Export: IllegalStateException",ExportPipeline.errorMessage(IllegalStateException()))
    }
}
