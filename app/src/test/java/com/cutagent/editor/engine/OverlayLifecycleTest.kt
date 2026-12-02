@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.engine

import android.graphics.Bitmap
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.GlUtil
import androidx.media3.effect.BitmapOverlay
import com.cutagent.editor.captions.CaptionCue
import com.cutagent.editor.captions.Captioning
import com.cutagent.editor.model.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** Use Media3's actual BitmapOverlay texture/cache lifecycle; only GPU IO is replaced.
 * Windows unit tests have no EGL surface. Native bitmap pixel reads still reject recycled pixels. */
@Implements(GlUtil::class)
class OverlayGlIo {
    companion object {
        @JvmStatic @Implementation fun generateTexture(): Int=1
        @JvmStatic @Implementation fun deleteTexture(textureId: Int) {}
        @JvmStatic @Implementation fun setTexture(textureId: Int,bitmap: Bitmap) {
            check(!bitmap.isRecycled) {"bitmap is recycled"}
            bitmap.getPixel(0,0)
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],manifest=Config.NONE,shadows=[OverlayGlIo::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
class OverlayLifecycleTest {
    private val output=Output(720,1280)
    private fun draw(overlay: BitmapOverlay,time: Long): Bitmap {
        overlay.getTextureId(time)
        overlay.getOverlaySettings(time)
        val size=overlay.getTextureSize(time)
        return overlay.getBitmap(time).also {
            assertFalse(it.isRecycled)
            assertEquals(it.width,size.width);assertEquals(it.height,size.height)
        }
    }
    @Test fun `title survives shader recreation at animated split with unchanged raster key`() {
        val title=Title(text="At the split",startUs=SECOND,endUs=5*SECOND,entrance=Animation("fade"))
        val overlay=TimedTitle(title,output,null)
        val gap=draw(overlay,0)
        val first=draw(overlay,2*SECOND)
        repeat(5) {
            // DefaultVideoFrameProcessor releases the old shader on a clip-effect change,
            // then creates a new shader from the same composition OverlayEffect object.
            overlay.release();overlay.release()
            assertTrue(first.isRecycled);assertTrue(gap.isRecycled)
            assertTrue(draw(overlay,2*SECOND).width>1)
            assertEquals(1,draw(overlay,5*SECOND).width)
        }
        overlay.release()
    }
    @Test fun `caption group recreates active renderer and transparent gaps after release`() {
        val titles=Captioning.titles(listOf(CaptionCue(SECOND,3*SECOND,"Today it was great game"),
            CaptionCue(4*SECOND,6*SECOND,"Next caption")),"spotlight")
        val overlay=TimedCaptionSequence(titles,output,null,null)
        val blank=draw(overlay,0)
        val before=draw(overlay,2*SECOND)
        overlay.release()
        assertTrue(before.isRecycled);assertTrue(blank.isRecycled)
        assertTrue(draw(overlay,2*SECOND).width>1) // Same caption ID as before release.
        assertEquals(1,draw(overlay,3*SECOND).width)
        assertTrue(draw(overlay,4*SECOND).width>1)
        assertTrue(draw(overlay,2*SECOND).width>1) // Seek backwards over the join.
        overlay.release()
        assertEquals(1,draw(overlay,3*SECOND).width)
        overlay.release()
    }
    @Test fun `photo releases bounded pixels and decodes again after input effect changes`() {
        val source=Source("photo","unused","photo","image/png",0,200,100)
        val image=ImageLayer(sourceId=source.id,startUs=SECOND,endUs=4*SECOND)
        var loads=0
        var project=Project(images=listOf(image))
        val overlay=TimedPhoto(image,source,output,null,{project},{
            loads++;Bitmap.createBitmap(200,100,Bitmap.Config.ARGB_8888)
        })
        val blank=draw(overlay,0)
        val first=draw(overlay,2*SECOND)
        repeat(5) {index ->
            project=project.copy(images=listOf(image.copy(crop=SourceCrop(left=if(index%2==0) .25f else 0f))))
            draw(overlay,2*SECOND)
            overlay.release();overlay.release()
            assertTrue(draw(overlay,2*SECOND).width>1)
            assertEquals(2*(index+1),loads)
            assertEquals(1,draw(overlay,4*SECOND).width)
            // Active pixels are freed outside the layer interval; another draw decodes once.
            if(index<4) draw(overlay,2*SECOND)
        }
        assertTrue(first.isRecycled);assertTrue(blank.isRecycled)
        overlay.release()
    }
    @Test fun `legacy image gap can be reused after repeated release without recycled placeholder`() {
        val source=Source("photo","unused","photo","image/png",0,200,100)
        val overlay=TimedImage(ImageLayer(sourceId=source.id,startUs=SECOND,endUs=4*SECOND),source,output)
        val blank=draw(overlay,0)
        overlay.release();overlay.release()
        assertTrue(blank.isRecycled)
        assertEquals(1,draw(overlay,5*SECOND).width)
        overlay.release()
    }
    @Test fun `renderer recovery is bounded across later failures and manual retry rearms it`() {
        val recovery=PreviewRecovery()
        val processing=PlaybackException("bitmap is recycled",null,PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED)
        val missingAsset=PlaybackException("missing source",null,PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)
        assertFalse(recovery.retry(missingAsset))
        assertTrue(recovery.retry(processing))
        assertFalse(recovery.retry(processing))
        recovery.reset()
        assertTrue(recovery.retry(processing))
        assertFalse(recovery.retry(processing))
    }
}
