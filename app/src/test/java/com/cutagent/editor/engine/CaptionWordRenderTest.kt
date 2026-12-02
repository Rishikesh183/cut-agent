package com.cutagent.editor.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import com.cutagent.editor.captions.*
import com.cutagent.editor.model.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],manifest=Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
class CaptionWordRenderTest {
    @Before fun prepareBundledFont() {FontBook.prepare(RuntimeEnvironment.getApplication())}
    private val output=Output(720,1280)
    private fun pixels(bitmap: Bitmap)=IntArray(bitmap.width*bitmap.height).also {bitmap.getPixels(it,0,bitmap.width,0,0,bitmap.width,bitmap.height)}
    @Test fun `bundled Poppins styles render into a review sheet`() {
        val examples=listOf("Alternating white / gold" to "alternating","Word spotlight: first word" to "spotlight","Word spotlight: next word" to "spotlight")
        val sheet=Bitmap.createBitmap(760,1100,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(sheet);canvas.drawColor(Color.rgb(20,23,31))
        val label=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.LTGRAY;textSize=24f}
        examples.forEachIndexed {index,(name,style) ->
            val title=Captioning.titles(listOf(CaptionCue(0,3*SECOND,"Today it was great game")),style).single()
            val bitmap=TitleRaster.bitmap(title,output,activeWord=if(index==2) 1 else 0)
            canvas.drawText(name,32f,55f+index*350,label)
            canvas.drawBitmap(bitmap,(sheet.width-bitmap.width)/2f,80f+index*350,null)
            assertTrue(pixels(bitmap).any {Color.alpha(it)>0});bitmap.recycle()
        }
        val file=java.io.File("build/reports/caption-word-styles.png");file.parentFile?.mkdirs()
        file.outputStream().use {sheet.compress(Bitmap.CompressFormat.PNG,100,it)};sheet.recycle()
    }
    @Test fun `alternating words use actual two-color glyphs and larger even words with stable shaping`() {
        val title=Captioning.titles(listOf(CaptionCue(0,3*SECOND,"Same same same same same")),"alternating").single()
        val layout=TitleRaster.layout(title,720,1280)
        val text=layout.text as Spanned
        val sizes=text.getSpans(0,text.length,RelativeSizeSpan::class.java)
        assertEquals(2,sizes.size)
        val words=CaptionWords.words(title.text)
        assertEquals(words.filterIndexed {i,_ ->i%2==1}.map {it.start},sizes.map {text.getSpanStart(it)})
        assertTrue(sizes.all {it.sizeChange>1f})
        val initial=TitleRaster.bitmap(title,output)
        val colors=pixels(initial)
        assertTrue(colors.any {it==Color.WHITE})
        assertTrue(colors.any {it==Color.parseColor(title.wordStyle.secondaryColor)})
        val changed=title.copy(color="#29D7CF",wordStyle=title.wordStyle.copy(secondaryColor="#FF79B0"))
        val next=TitleRaster.bitmap(changed,output)
        assertEquals(initial.width,next.width);assertEquals(initial.height,next.height)
        val updated=pixels(next)
        assertTrue(updated.any {it==Color.parseColor(changed.color)})
        assertTrue(updated.any {it==Color.parseColor(changed.wordStyle.secondaryColor)})
        assertEquals("alternating",changed.wordStyle.pattern)
        initial.recycle();next.recycle()
    }
    @Test fun `only the active word has a red box and seeking preview export agree`() {
        val title=Captioning.titles(listOf(CaptionCue(SECOND,6*SECOND,"aa bb cc dd ee")),"spotlight").single()
        var project=Project(titles=listOf(title))
        val preview=TimedTitle(title,output,null,{project})
        val export=TimedTitle(title,output,null)
        val first=preview.getBitmap(SECOND+100_000)
        val firstPixels=pixels(first)
        assertSame(first,preview.getBitmap(SECOND+500_000))
        val second=preview.getBitmap(2*SECOND+100_000)
        assertTrue(first.isRecycled);assertFalse(firstPixels.contentEquals(pixels(second)))
        val layout=TitleRaster.layout(title,720,1280)
        val firstRect=TitleRaster.highlightRects(title,layout,0).single()
        val secondRect=TitleRaster.highlightRects(title,layout,1).single()
        assertTrue(secondRect.left>firstRect.right)
        // Word backgrounds move within the fixed caption texture; full-line box is absent.
        assertEquals("",title.decoration.background)
        assertTrue(firstPixels.any {it==Color.parseColor(title.wordStyle.highlightColor)})
        for(time in listOf(5*SECOND+100_000,SECOND+100_000,3*SECOND+100_000)) {
            assertArrayEquals(pixels(export.getBitmap(time)),pixels(preview.getBitmap(time)))
        }
        val before=preview.getBitmap(3*SECOND+100_000)
        project=project.copy(titles=listOf(title.copy(wordStyle=title.wordStyle.copy(highlightColor="#275CAD"))))
        val recolored=preview.getBitmap(3*SECOND+100_000)
        assertTrue(before.isRecycled);assertTrue(pixels(recolored).any {it==Color.parseColor("#275CAD")})
        assertTrue(PreviewChanges.canReuse(Project(titles=listOf(title)),project))
        val bounds=TitleRaster.box(project.titles.single(),CanvasDimensions(720,1280),720f,1280f)
        assertEquals(recolored.width.toFloat(),bounds.width,0f);assertEquals(recolored.height.toFloat(),bounds.height,0f)
        assertEquals(1,preview.getBitmap(6*SECOND).width)
        preview.release();export.release()
    }
    @Test fun `wrapped highlights stay separate per line and hidden alternating glyphs have no ghosts`() {
        val title=Title(text="Extraordinary football highlights",endUs=SECOND,size=36f,wrapWidth=.25f,
            wordStyle=CaptionWordStyle(pattern="spotlight"))
        val layout=TitleRaster.layout(title,720,1280)
        val rects=TitleRaster.highlightRects(title,layout,0)
        assertTrue("lines=${layout.lineCount}, wordLines=${layout.getLineForOffset(0)}..${layout.getLineForOffset(12)}, rects=$rects, width=${layout.width}",rects.size>1)
        assertTrue(rects.all {it.width()<=layout.width+.01f && it.height()<=layout.height})
        val alternate=title.copy(wordStyle=CaptionWordStyle(pattern="alternating"),decoration=TextDecoration(strokeWidth=2f))
        val hidden=TitleRaster.bitmap(alternate,output,0)
        assertTrue(pixels(hidden).all {Color.alpha(it)==0})
        hidden.recycle()
    }
}
