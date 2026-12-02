@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.effect.OverlayEffect
import com.cutagent.editor.model.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],manifest=Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveOverlayTest {
    @get:Rule val files=TemporaryFolder()
    private val base=Clip(outUs=10*SECOND,background=Background())
    private fun source(id: String,mime: String="image/png")=Source(id,files.newFile("$id.png").absolutePath,id,mime,10*SECOND,200,100)
    @Test fun `plain photo and title previews share one cached video input`() {
        val photo=source("photo");val p=Project(clips=listOf(base),images=listOf(ImageLayer(sourceId=photo.id,endUs=5*SECOND)),titles=listOf(Title(endUs=5*SECOND)))
        val composition=RenderPlan.build(p,mapOf(photo.id to photo),preview=true)
        assertEquals(1,composition.sequences.size)
        assertTrue(PreviewPipeline.canRedraw(composition))
        assertSame(VideoCompositorSettings.DEFAULT,composition.videoCompositorSettings)
        assertTrue(composition.effects.videoEffects.single() is OverlayEffect)
        assertFalse(PreviewPipeline.canRedraw(RenderPlan.build(p,mapOf(photo.id to photo))))
    }
    @Test fun `photo texture optimization preserves ordering above and below video overlays`() {
        val photo=source("photo");val video=source("video","video/mp4")
        val a=ImageLayer(sourceId=photo.id,endUs=5*SECOND);val b=ImageLayer(sourceId=video.id,endUs=5*SECOND)
        val sources=mapOf(photo.id to photo,video.id to video)
        val topPhoto=RenderPlan.build(Project(clips=listOf(base),images=listOf(b,a)),sources,true)
        val belowVideo=RenderPlan.build(Project(clips=listOf(base),images=listOf(a,b)),sources,true)
        assertEquals(2,topPhoto.sequences.size);assertEquals(3,belowVideo.sequences.size)
        assertFalse(PreviewPipeline.canRedraw(topPhoto));assertFalse(PreviewPipeline.canRedraw(belowVideo))
        val cutout=RenderPlan.build(Project(clips=listOf(base),images=listOf(a.copy(cutout=Cutout("people")))),sources,true)
        assertEquals(2,cutout.sequences.size)
    }
    @Test fun `typing rerasterizes text but position stretch and rotation reuse its bitmap`() {
        val title=Title(text="Before",endUs=5*SECOND)
        var project=Project(clips=listOf(base),titles=listOf(title))
        val overlay=TimedTitle(title,Output(720,1280),null,{project})
        val first=overlay.getBitmap(SECOND)
        project=project.copy(titles=listOf(title.copy(x=.2f,rotation=40f,scale=1.5f,stretchX=2f,stretchY=.5f)))
        assertSame(first,overlay.getBitmap(SECOND))
        assertEquals(3f,overlay.getOverlaySettings(SECOND).scale.first,0f)
        assertEquals(.75f,overlay.getOverlaySettings(SECOND).scale.second,0f)
        assertEquals(-40f,overlay.getOverlaySettings(SECOND).rotationDegrees,0f)
        project=project.copy(titles=listOf(project.titles.single().copy(text="After editing")))
        val second=overlay.getBitmap(SECOND)
        assertNotSame(first,second);assertTrue(first.isRecycled)
        val box=TitleRaster.box(project.titles.single(),CanvasDimensions(720,1280),720f,1280f)
        assertEquals(second.width*3f,box.width,.001f);assertEquals(second.height*.75f,box.height,.001f)
        overlay.release()
    }
    @Test fun `fade and slide left update an existing live title and saved export uses the same animation`() {
        val title=Title(startUs=2*SECOND,endUs=7*SECOND)
        var project=Project(clips=listOf(base),titles=listOf(title))
        var draft: OverlayDraft?=null
        val live=TimedTitle(title,Output(720,1280),{draft},{project})
        assertEquals(1f,live.getOverlaySettings(title.startUs+100_000).alphaScale,0f)
        for(preset in listOf("fade","slide_left")) {
            val changed=title.copy(entrance=Animation(preset),exit=Animation("fade"))
            draft=OverlayDraft(title=changed)
            val early=live.getOverlaySettings(changed.startUs+100_000)
            assertTrue(early.alphaScale>0f && early.alphaScale<1f)
            if(preset=="slide_left") assertTrue(early.backgroundFrameAnchor.first>0f)
            project=project.copy(titles=listOf(changed));draft=null
            val saved=decodeProject(projectJson.encodeToString(Project.serializer(),project)).titles.single()
            val export=TimedTitle(saved,Output(720,1280),null)
            val exported=export.getOverlaySettings(saved.startUs+100_000)
            assertEquals(early.alphaScale,exported.alphaScale,0f)
            assertEquals(early.backgroundFrameAnchor,exported.backgroundFrameAnchor)
            assertEquals(1f,live.getOverlaySettings(saved.startUs+SECOND).alphaScale,0f)
            assertTrue(live.getOverlaySettings(saved.endUs-100_000).alphaScale<1f)
            assertEquals(0f,live.getOverlaySettings(saved.endUs).alphaScale,0f)
            export.release()
        }
        live.release()
    }
    @Test fun `photo decoding preserves alpha and caches pixels during live transform`() {
        val source=source("alpha")
        val bitmap=Bitmap.createBitmap(200,100,Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.RED);bitmap.setPixel(0,0,Color.TRANSPARENT)
        java.io.File(source.path).outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
        val image=ImageLayer(sourceId=source.id,startUs=SECOND,endUs=5*SECOND,width=.5f)
        var project=Project(clips=listOf(base),images=listOf(image))
        // Windows Robolectric cannot use Android ImageDecoder's file-descriptor JNI.
        // Supply real decoded PNG pixels to exercise the cache/crop/alpha/transform path.
        var loads=0
        val overlay=TimedPhoto(image,source,Output(720,1280),null,{project},{loads++;checkNotNull(BitmapFactory.decodeFile(it.path))})
        val pixels=overlay.getBitmap(SECOND)
        assertEquals(0,Color.alpha(pixels.getPixel(0,0)))
        val initial=overlay.getOverlaySettings(SECOND)
        project=project.copy(images=listOf(image.copy(x=.25f,stretchX=2f,rotation=25f)))
        assertSame(pixels,overlay.getBitmap(SECOND))
        assertEquals(1,loads)
        val next=overlay.getOverlaySettings(SECOND)
        assertEquals(initial.scale.first*2,next.scale.first,.001f)
        assertEquals(initial.scale.second,next.scale.second,.001f)
        assertEquals(-25f,next.rotationDegrees,0f)
        assertEquals(0f,overlay.getOverlaySettings(SECOND-1).alphaScale,0f)
        assertEquals(0f,overlay.getOverlaySettings(5*SECOND).alphaScale,0f)
        project=project.copy(images=listOf(image.copy(crop=SourceCrop(left=.25f))))
        assertEquals(150,overlay.getBitmap(SECOND).width)
        overlay.release()
    }
}
