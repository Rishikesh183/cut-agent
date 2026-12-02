@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.engine

import android.graphics.Bitmap
import com.cutagent.editor.model.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
class MotionLibraryRenderTest {
    @Test fun `photo crossfade creates a real second video input for preview and export`() {
        val context=RuntimeEnvironment.getApplication()
        val file=File(context.cacheDir,"photo.png")
        val bitmap=Bitmap.createBitmap(32,32,Bitmap.Config.ARGB_8888);bitmap.eraseColor(android.graphics.Color.RED)
        file.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
        val source=Source(id="photo",path=file.path,name="Photo",mime="image/png",durationUs=5*SECOND,width=32,height=32)
        val p=Project(clips=listOf(Clip(id="a",sourceId="photo",outUs=2*SECOND,transition=ClipTransition("b","photo_crossfade")),Clip(id="b",sourceId="photo",outUs=2*SECOND)))
        for(preview in listOf(false,true)) {
            val composition=RenderPlan.build(p,mapOf("photo" to source),preview)
            assertEquals(2,composition.sequences.size)
            assertFalse(PreviewPipeline.canRedraw(composition))
            val ghost=composition.sequences.first().editedMediaItems.single {it.mediaItem.localConfiguration!=null}
            assertEquals("image/png",ghost.mediaItem.localConfiguration!!.mimeType)
            assertTrue(ghost.effects.videoEffects.any {it is EditorEffect})
            val many=p.copy(clips=(0 until 15).map {i ->Clip(id="scene-$i",sourceId="photo",outUs=2*SECOND,
                transition=if(i<14) ClipTransition("scene-${i+1}","photo_crossfade") else ClipTransition())})
            val longSequence=RenderPlan.build(many,mapOf("photo" to source),preview)
            assertEquals("Many joins must reuse one extra video input",2,longSequence.sequences.size)
            assertEquals(14,longSequence.sequences.first().editedMediaItems.count {it.mediaItem.localConfiguration!=null})
        }
    }

    @Test fun `word reveal and counter raster caches change with playback and restore after release`() {
        val context=RuntimeEnvironment.getApplication();FontBook.prepare(context)
        val words=Title(text="Today was a great game",endUs=2*SECOND,font="poppins",entrance=Animation("word_reveal",SECOND))
        val renderer=TimedTitle(words,Output(720,1280),null,null)
        fun ink(bitmap: Bitmap): Int {val p=IntArray(bitmap.width*bitmap.height);bitmap.getPixels(p,0,bitmap.width,0,0,bitmap.width,bitmap.height);return p.count {it ushr 24>0}}
        val first=ink(renderer.getBitmap(0));val last=ink(renderer.getBitmap(SECOND))
        assertTrue(first>0 && last>first)
        renderer.release();assertEquals(first,ink(renderer.getBitmap(0)));renderer.release()
        val counter=TimedTitle(words.copy(entrance=Animation("count_up",SECOND),counter=TextCounter(to=123.0)),Output(720,1280),null,null)
        val a=counter.getBitmap(0);val width=a.width
        val b=counter.getBitmap(SECOND)
        assertTrue(b.width>width);counter.release()
    }
}
