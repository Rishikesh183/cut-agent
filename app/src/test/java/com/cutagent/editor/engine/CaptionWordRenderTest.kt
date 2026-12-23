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
    @Test fun speechFramesAreStableAfterSeeking() {
        val sheet=Bitmap.createBitmap(1440,1080,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(sheet)
        canvas.drawColor(Color.rgb(39,54,67))
        val label=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.WHITE;textSize=30f}
        CaptionWords.animated.forEachIndexed {i,pattern ->
            val cue=CaptionCue(0,SECOND,"After 52",listOf(0L,500_000L))
            val title=Captioning.titles(listOf(cue),pattern,capitalize=pattern!="paper_mark").single()
            val overlay=TimedTitle(title,output,null)
            val early=pixels(overlay.getBitmap(200_000L))
            val late=pixels(overlay.getBitmap(900_000L))
            if(pattern=="paper_mark") {
                val red=Color.parseColor(title.wordStyle.highlightColor)
                assertFalse(early.contains(red))
                assertTrue(late.contains(red))
            }
            assertFalse(pattern,early.contentEquals(late))
            assertArrayEquals(pattern,early,pixels(overlay.getBitmap(200_000L)))
            if(pattern!="paper_mark") assertFalse(pattern,late.contentEquals(pixels(overlay.getBitmap(535_000L))))
            canvas.drawText(Captioning.preset(pattern).label,40f,i*270f+44f,label)
            listOf(200_000L,900_000L).forEachIndexed {j,time ->
                val bitmap=overlay.getBitmap(time)
                canvas.drawBitmap(bitmap,720f*j+(720-bitmap.width)/2f,i*270f+145f-bitmap.height/2f,null)
            }
            overlay.release()
        }
        val file=java.io.File("build/reports/speech-motion.png")
        file.parentFile?.mkdirs()
        file.outputStream().use {sheet.compress(Bitmap.CompressFormat.PNG,100,it)}
        sheet.recycle()
    }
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
    @Test fun `every caption preset renders into a review sheet at two spoken words`() {
        val presets=Captioning.presets
        val row=250
        val sheet=Bitmap.createBitmap(1500,80+row*presets.size,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(sheet);canvas.drawColor(Color.rgb(64,86,72))
        val label=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.WHITE;textSize=24f}
        presets.forEachIndexed {index,preset ->
            val title=Captioning.titles(listOf(CaptionCue(0,3*SECOND,"Today it was great game")),preset.id,capitalize=preset.capitalize).first()
            Validator.validate(Project(clips=listOf(Clip(outUs=3*SECOND,background=Background())),titles=listOf(title)),emptyMap())
            canvas.drawText("${preset.label} · ${preset.font} · ${preset.wordStyle.pattern}",24f,50f+index*row,label)
            listOf(0,CaptionWords.words(title.text).lastIndex).forEachIndexed {column,active ->
                val bitmap=TitleRaster.bitmap(title,output,activeWord=active)
                val bounds=TitleRaster.box(title,CanvasDimensions(720,1280),720f,1280f)
                assertEquals(bitmap.width.toFloat(),bounds.width,0f);assertEquals(bitmap.height.toFloat(),bounds.height,0f)
                assertTrue(preset.id,pixels(bitmap).any {Color.alpha(it)>0})
                canvas.drawBitmap(bitmap,20f+column*750+(720-bitmap.width)/2f,65f+index*row,null);bitmap.recycle()
            }
        }
        val file=java.io.File("build/reports/caption-presets.png");file.parentFile?.mkdirs()
        file.outputStream().use {sheet.compress(Bitmap.CompressFormat.PNG,100,it)};sheet.recycle()
    }
    @Test fun `caption fonts render two-line titles into a review sheet`() {
        val fonts=TextStyle.fonts.filter {it.category in listOf("Pop","Sport","Bold") || it.id in listOf("bricolage","baloo_tammudu")}
        val row=300
        val sheet=Bitmap.createBitmap(1500,40+row*((fonts.size+1)/2),Bitmap.Config.ARGB_8888)
        val canvas=Canvas(sheet);canvas.drawColor(Color.rgb(64,86,72))
        val label=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.WHITE;textSize=20f}
        fonts.forEachIndexed {index,font ->
            val x=20f+(index%2)*750;val y=10f+(index/2)*row
            val title=Title(text=if(font.category=="Telugu") "ఆట మొదలు MATCH DAY" else "MATCH DAY SIX SIXES",font=font.id,bold=true,size=40f,wrapWidth=.5f,
                endUs=SECOND,decoration=TextDecoration(strokeWidth=2f))
            canvas.drawText(font.name,x,y+20,label)
            val bitmap=TitleRaster.bitmap(title,output);canvas.drawBitmap(bitmap,x,y+28,null);bitmap.recycle()
        }
        val file=java.io.File("build/reports/caption-fonts.png");file.parentFile?.mkdirs()
        file.outputStream().use {sheet.compress(Bitmap.CompressFormat.PNG,100,it)};sheet.recycle()
    }
    @Test fun `new caption fonts keep two-line captions about 1 point 2 em apart`() {
        val report=TextStyle.fonts.filter {it.asset!=null}.map {font ->
            val layout=TitleRaster.layout(Title(text="MATCH DAY SIX SIXES",font=font.id,bold=true,size=40f,wrapWidth=.3f,endUs=SECOND),720,1280)
            assertTrue(font.name,layout.lineCount>1)
            font to (layout.getLineBaseline(1)-layout.getLineBaseline(0))/layout.paint.textSize
        }
        println(report.joinToString("\n") {(font,em) ->"${font.id} ${"%.2f".format(em)}"})
        report.filter {(font,_) ->font.category in listOf("Pop","Sport") || font.id in listOf("rubik","bricolage","baloo_tammudu")}
            .forEach {(font,em) ->assertTrue("${font.id} line advance $em em",em in .95f..(if(font.category=="Telugu") 1.4f else 1.3f))}
    }
    @Test fun `spotlight box is centered on capital letters`() {
        val title=Captioning.titles(listOf(CaptionCue(0,3*SECOND,"today it was great")),"spotlight").single()
        val layout=TitleRaster.layout(title,720,1280)
        val rect=TitleRaster.highlightRects(title,layout,0).single()
        val cap=android.graphics.Rect();layout.paint.getTextBounds("H",0,1,cap)
        val baseline=layout.getLineBaseline(0)
        // ALL CAPS line: the box spans cap height to baseline, not a phantom descender band.
        assertEquals((baseline+cap.top).toFloat(),rect.top,1f)
        assertEquals((baseline+cap.bottom).toFloat(),rect.bottom,1.5f)
    }
    @Test fun `spoken word patterns change only the expected words and keep the texture size`() {
        for(id in listOf("bold_pop","word_build","karaoke","neon","line_box")) {
            val title=Captioning.titles(listOf(CaptionCue(0,3*SECOND,"aa bb cc dd")),id).single()
            val a=TitleRaster.bitmap(title,output,activeWord=0);val b=TitleRaster.bitmap(title,output,activeWord=2)
            assertEquals(id,a.width,b.width);assertEquals(id,a.height,b.height)
            assertFalse(id,pixels(a).contentEquals(pixels(b)))
            a.recycle();b.recycle()
        }
        val reveal=Captioning.titles(listOf(CaptionCue(0,3*SECOND,"aa bb cc dd")),"word_build").single()
        val first=pixels(TitleRaster.bitmap(reveal,output,activeWord=0));val last=pixels(TitleRaster.bitmap(reveal,output,activeWord=3))
        assertTrue("later words are hidden until spoken",first.count {Color.alpha(it)>0}<last.count {Color.alpha(it)>0})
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
