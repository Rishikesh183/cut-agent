@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.engine

import android.graphics.Color
import com.cutagent.editor.captions.*
import com.cutagent.editor.data.Store
import com.cutagent.editor.model.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],manifest=Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
class CaptionRenderTest {
    @Test fun `typewriter reveals actual glyphs with stable layout cached steps and matching export`() {
        val title=Captioning.titles(listOf(CaptionCue(SECOND,3*SECOND,"Hello beautiful world")),"outline").single().copy(entrance=Animation("typewriter",350_000))
        var p=Project(titles=listOf(title))
        val output=Output(720,1280)
        val preview=TimedTitle(title,output,null,{p})
        val export=TimedTitle(title,output,null)
        fun pixels(bitmap: android.graphics.Bitmap)=IntArray(bitmap.width*bitmap.height).also {bitmap.getPixels(it,0,bitmap.width,0,0,bitmap.width,bitmap.height)}
        val early=preview.getBitmap(SECOND)
        val earlyPixels=pixels(early)
        assertTrue(earlyPixels.any {Color.alpha(it)>0})
        assertSame(early,preview.getBitmap(SECOND+1))
        val full=preview.getBitmap(SECOND+400_000)
        assertTrue(early.isRecycled)
        assertEquals(early.width,full.width);assertEquals(early.height,full.height)
        assertTrue(earlyPixels.count {Color.alpha(it)>0}<pixels(full).count {Color.alpha(it)>0})
        for(time in listOf(SECOND,SECOND+100_000,SECOND+400_000)) {
            assertArrayEquals(pixels(export.getBitmap(time)),pixels(preview.getBitmap(time)))
        }
        p=p.copy(titles=listOf(title.copy(entrance=Animation())))
        val withoutAnimation=pixels(preview.getBitmap(SECOND))
        assertArrayEquals(pixels(export.getBitmap(SECOND+400_000)),withoutAnimation)
        assertEquals(1,preview.getBitmap(3*SECOND).width)
        preview.release();export.release()
    }
    @Test fun `hidden typewriter letters leave neither outlines nor shadows`() {
        val title=Title(text="Hidden words",endUs=SECOND,decoration=TextDecoration(strokeWidth=3f))
        val blank=TitleRaster.bitmap(title,Output(720,1280),0)
        val pixels=IntArray(blank.width*blank.height)
        blank.getPixels(pixels,0,blank.width,0,0,blank.width,blank.height)
        assertTrue(pixels.all {Color.alpha(it)==0})
        blank.recycle()
    }
    @Test fun `caption batch keeps only active raster and live edits still update its style and placement`() {
        val titles=Captioning.titles(listOf(CaptionCue(0,SECOND,"First"),CaptionCue(2*SECOND,3*SECOND,"Second")),"box")
        var p=Project(clips=listOf(Clip(outUs=4*SECOND,background=Background())),titles=titles)
        val overlays=titleOverlays(titles,Output(720,1280),null,{p})
        assertEquals(1,overlays.size)
        val overlay=overlays.single() as TimedCaptionSequence
        val first=overlay.getBitmap(100_000)
        assertTrue(first.width>1);assertTrue(Color.alpha(first.getPixel(first.width/2,first.height-2))>0)
        assertEquals(0f,overlay.getOverlaySettings(SECOND).alphaScale,0f)
        assertFalse(first.isRecycled) // Settings cannot recycle the just-uploaded texture bitmap.
        assertEquals(1,overlay.getBitmap(SECOND).width)
        assertTrue(first.isRecycled)
        val second=overlay.getBitmap(2*SECOND)
        p=p.copy(titles=p.titles.map {if(it.id==titles[1].id) it.copy(text="New words",x=.2f,decoration=TextDecoration(strokeWidth=3f)) else it})
        val changed=overlay.getBitmap(2*SECOND)
        assertNotSame(second,changed);assertTrue(second.isRecycled)
        assertEquals(-.6f,overlay.getOverlaySettings(2*SECOND).backgroundFrameAnchor.first,.001f)
        val box=TitleRaster.box(p.titles[1],CanvasDimensions(720,1280),720f,1280f)
        assertEquals(changed.width.toFloat(),box.width,0f);assertEquals(changed.height.toFloat(),box.height,0f)
        overlay.release()
    }
    @Test fun `overlapping caption edits preserve separate renderers and trigger pipeline regrouping`() {
        val captions=Captioning.titles(listOf(CaptionCue(0,SECOND,"One"),CaptionCue(SECOND,2*SECOND,"Two")),"outline")
        val p=Project(titles=captions)
        val changed=p.copy(titles=listOf(captions[0].copy(endUs=2*SECOND),captions[1]))
        assertFalse(PreviewChanges.canReuse(p,changed))
        assertTrue(PreviewChanges.canReuse(p,p.copy(titles=captions.map {it.copy(color="#FFE55B")})))
        val overlays=titleOverlays(changed.titles,Output(720,1280),null,null)
        assertEquals(2,overlays.size)
        overlays.forEach {it.release()}
    }
    @Test fun `caption batch is one persistent undo action and preserves existing manually edited text`()=runBlocking {
        val store=Store.get(RuntimeEnvironment.getApplication())
        val initial=store.create("Caption transaction")
        val manual=Title(text="Do not replace me",endUs=SECOND)
        val before=Project(clips=listOf(Clip(outUs=5*SECOND,background=Background())),titles=listOf(manual))
        val saved=store.commit(initial.id,initial.revision,before)
        val cues=Captioning.titles(listOf(CaptionCue(SECOND,2*SECOND,"Generated one"),CaptionCue(3*SECOND,4*SECOND,"Generated two")),"yellow")
        val added=store.commit(saved.id,saved.revision,before.copy(titles=before.titles+cues))
        assertEquals(saved.cursor+1,added.cursor)
        assertEquals(manual,decodeProject(added.json).titles.first())
        val undone=store.history(added.id,added.revision,-1)
        assertEquals(before,decodeProject(undone.json))
        val redone=store.history(undone.id,undone.revision,1)
        assertEquals(cues,decodeProject(redone.json).titles.drop(1))
        store.delete(initial.id)
    }
    @Test fun `manual sequential titles share a rendering texture and uppercase preview matches export glyphs`() {
        val titles=List(15) {Title(text="Manual $it",startUs=it*SECOND,endUs=(it+1)*SECOND)}
        val overlays=titleOverlays(titles,Output(720,1280),null,null)
        assertEquals(1,overlays.size)
        val sequence=overlays.single() as TimedCaptionSequence
        val first=sequence.getBitmap(100_000)
        assertTrue(sequence.getBitmap(SECOND+100_000).width>1);assertTrue(first.isRecycled)
        sequence.release()
        val title=Title(text="Straße in india",endUs=3*SECOND,capitalize=true,wordStyle=CaptionWordStyle(pattern="spotlight"))
        assertEquals("STRASSE IN INDIA",TitleRaster.layout(title,720,1280).text.toString())
        val preview=TimedTitle(title,Output(720,1280),null)
        val export=TimedTitle(decodeProject(projectJson.encodeToString(Project.serializer(),Project(titles=listOf(title)))).titles.single(),Output(720,1280),null)
        fun pixels(bitmap: android.graphics.Bitmap)=IntArray(bitmap.width*bitmap.height).also {bitmap.getPixels(it,0,bitmap.width,0,0,bitmap.width,bitmap.height)}
        for(time in listOf(0L,SECOND,2*SECOND)) assertArrayEquals(pixels(preview.getBitmap(time)),pixels(export.getBitmap(time)))
        val plain=title.copy(text=title.displayText,capitalize=false)
        assertEquals(TitleRaster.box(plain,CanvasDimensions(720,1280),720f,1280f),TitleRaster.box(title,CanvasDimensions(720,1280),720f,1280f))
        preview.release();export.release()
    }

}
