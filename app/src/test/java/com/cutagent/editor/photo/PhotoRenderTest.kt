package com.cutagent.editor.photo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoRenderTest {
    /** Renders the editorial template like the phone's Save JPG. Set PHOTO_PREVIEW_SRC to a picture to see a real
     * post in app/build/photo-preview.png; without it a synthetic picture is used. */
    /** Phone crash 2026-12-20: an image exactly filling its frame made the crop clamp's min a hair above its max. */
    @Test fun imagesThatExactlyFillTheirFrameNeverCrash() {
        PhotoRender.prepare(RuntimeEnvironment.getApplication())
        val bmp=Bitmap.createBitmap(300,400,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888))
        val rnd=kotlin.random.Random(3)
        repeat(400) {
            val w=50f+rnd.nextFloat()*900f
            val l=PhotoLayer("i",PhotoLayer.IMAGE,x=rnd.nextFloat()*300f,y=rnd.nextFloat()*300f,w=w,h=w*4f/3f,src="b",opacity=.6f)
            PhotoRender.draw(canvas,PhotoDoc("d",layers=listOf(l))) {bmp}
        }
    }

    @Test fun variableFontsGetTheirRealWeightFromTheSharedFontBook() {
        PhotoRender.prepare(RuntimeEnvironment.getApplication())
        assertEquals(600,PhotoRender.face("inter",600).weight)
        assertSame(PhotoRender.face("inter",600),com.cutagent.editor.engine.FontBook.weighted("inter",600))
    }

    @Test fun rendersTheEditorialTemplate() {
        PhotoRender.prepare(RuntimeEnvironment.getApplication())
        val src=System.getenv("PHOTO_PREVIEW_SRC")?.let {BitmapFactory.decodeFile(it)} ?: Bitmap.createBitmap(900,1200,Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawRect(0f,0f,900f,1200f,Paint().apply {shader=LinearGradient(0f,0f,900f,1200f,Color.rgb(40,90,160),Color.rgb(200,150,60),Shader.TileMode.CLAMP)})
        }
        val content=PostContent(tagLeft="IPL 2026 · Qualifier 1",tagRight="MI vs CSK",headline="The {GOAT.}",name="Jasprit Bumrah",
            hero="4/8",heroLabel="Best IPL figures",stats=listOf(PostStat("2.00","Economy"),PostStat("18","Dot balls"),PostStat("1","Maidens")),
            balls=listOf("0","W","0","1","0","4","0","0","W","0","1","0"),footerLeft="4 – 1 – 8 – 1",
            footerRight="Overs · Maidens · Runs · Wickets",accent="#D4A017",base="#07121F")
        val doc=Editorial.build(content,listOf(PhotoAsset("p.jpg")),measure=PhotoRender::height)
        val out=PhotoRender.export(doc) {if(it=="p.jpg") src else null}
        assertEquals(1080,out.width);assertEquals(1350,out.height)
        // The base colour shows at the bottom; the picture shows at the top.
        val corner=out.getPixel(1070,1340)  // film grain moves it a little
        assertTrue(Integer.toHexString(corner),abs(Color.red(corner)-7)<16 && abs(Color.green(corner)-18)<16 && abs(Color.blue(corner)-31)<16)
        assertNotEquals(out.getPixel(540,60),out.getPixel(1070,1340))
        val hero=doc.layers.first {it.name=="Hero number"}
        assertTrue(PhotoRender.height(hero)>150f)
        File("build").mkdirs()
        File("build/photo-preview.png").outputStream().use {out.compress(Bitmap.CompressFormat.PNG,100,it)}
    }

    @Test fun storyDesignsFitAllFormatsAndKeepSelectedAssets() {
        PhotoRender.prepare(RuntimeEnvironment.getApplication())
        val picture=System.getenv("PHOTO_PREVIEW_SRC")?.let {BitmapFactory.decodeFile(it)}
        val picks=listOf(PhotoAsset("other"),PhotoAsset("lead",aspect=picture?.let {it.width.toFloat()/it.height} ?: 1.65f))
        val sample=PostContent(tagLeft="North CC",tagRight="vs South CC",reviewed=true,leadPhoto=2,
            focusX=58,focusY=38,accent="#FFAD46",base="#08172B")
        val xi=sample.copy(layout="xi",headline="Playing XI",dek="Impact sub · Ali Khan",
            lineup=listOf("Dev Patel (C)","Kiran Shah","Rohan Rao (WK)","Arjun Singh","Jay Kumar","Ravi Singh",
                "Deepak Verma","Lee Jones","Bhuvneshwar Kumar","Nick Brown","Max Thomas"))
        val news=sample.copy(layout="news",tagLeft="Injury update",headline="Rao to miss first two games",
            dek="A calf strain will keep the opener out of the first round.",credit="North CC")
        val quote=sample.copy(layout="quote",tagLeft="After the match",tagRight="",
            dek="We have to be patient and bat the full session.",credit="Captain Rao")
        val statement=quote.copy(layout="statement",headline="Training ground closure",
            tagLeft="Club notice",dek="The ground will remain closed on Monday. Training will resume on Tuesday.",credit="North CC")
        val squad=xi.copy(layout="squad",headline="Squad",lineup=List(24) {"Long player name "+(it+1)})
        for((w,h) in PhotoDoc.ratios.values) for(c in listOf(xi,news,quote,statement,squad,quote.copy(dek="Full session. ".repeat(25)))) {
            val doc=Editorial.build(c,picks,w,h,measure=PhotoRender::height)
            assertEquals(doc,PhotoDoc.decode(doc.encode()))
            val lead=doc.layers.single {it.isImage && !it.hidden}
            assertEquals("lead",lead.src)
            assertEquals(.58f,lead.fx)
            assertEquals("other",doc.layers.single {it.hidden}.src)
            assertEquals(c.lineup,doc.layers.filter {it.name.startsWith("Player ")}.map {it.text})
            if(c.credit.isNotEmpty()) assertEquals(c.credit,doc.layers.single {it.name=="Attribution"}.text)
            val visible=doc.layers.filter {it.isText}
            for((i,l) in visible.withIndex()) {
                val label=""+c.layout+" "+w+"x"+h+" "+l.name
                assertTrue(label,l.x>=0 && l.y>=0 && l.x+l.w<=w+1 && l.y+l.h<=h+1)
                for(b in visible.drop(i+1)) {
                    assertFalse(label+" overlaps "+b.name,l.x<b.x+b.w-1 && b.x<l.x+l.w-1 && l.y<b.y+b.h-1 && b.y<l.y+l.h-1)
                }
            }
            if(picture!=null && h==1350 && c.dek.length<150) {
                val poster=PhotoRender.export(doc) {picture}
                val preview=Bitmap.createScaledBitmap(poster,432,540,true)
                File("build/photo-"+c.layout+".png").outputStream().use {preview.compress(Bitmap.CompressFormat.PNG,100,it)}
                preview.recycle()
                poster.recycle()
            }
        }
        picture?.recycle()
    }

    @Test fun fullFrameKeepsBothEdgesAndRejectedPicksStayEditable() {
        val bitmap=Bitmap.createBitmap(200,50,Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.GREEN)
        val layer=PhotoLayer("p",PhotoLayer.IMAGE,w=100f,h=100f,fit=true,src="p")
        val canvas=PhotoRender.export(PhotoDoc("p",width=100,height=100,layers=listOf(layer))) {bitmap}
        assertEquals(Color.GREEN,canvas.getPixel(99,50))
        assertEquals(Color.GREEN,canvas.getPixel(0,50))
        assertNotEquals(Color.GREEN,canvas.getPixel(50,0))
        val c=PostContent(layout="news",headline="Rain delays play",reviewed=true)
        val doc=Editorial.build(c,listOf(PhotoAsset("p")))
        assertTrue(doc.layers.single {it.isImage}.hidden)
        assertTrue(Editorial.build(c,emptyList()).layers.none {it.isImage})
    }
}
