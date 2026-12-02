@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.engine

import android.view.LayoutInflater
import android.view.SurfaceView
import androidx.media3.ui.PlayerView
import com.cutagent.editor.R
import com.cutagent.editor.model.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextLayoutAndSurfaceTest {
    @Test fun `text wraps into more lines and layout height grows without stretching glyphs`() {
        val text=Title(text="Finally the swing king is back and ready for the next match",endUs=5*SECOND,wrapWidth=.85f)
        val wide=TitleRaster.layout(text,720,1280)
        val narrow=TitleRaster.layout(text.copy(wrapWidth=.3f),720,1280)
        assertTrue(narrow.lineCount>wide.lineCount);assertTrue(narrow.height>wide.height)
        assertEquals(wide.paint.textSize,narrow.paint.textSize,0f)
    }
    @Test fun `text alignment changes line positions within a fixed wrapping box`() {
        val text=Title(text="Align me",endUs=5*SECOND,wrapWidth=.9f)
        val left=TitleRaster.layout(text.copy(alignment="left"),720,1280)
        val center=TitleRaster.layout(text.copy(alignment="center"),720,1280)
        val right=TitleRaster.layout(text.copy(alignment="right"),720,1280)
        assertTrue(left.getLineLeft(0)<center.getLineLeft(0));assertTrue(center.getLineLeft(0)<right.getLineLeft(0))
    }
    @Test fun `all bundled fonts load from actual app assets and render text`() {
        FontBook.prepare(RuntimeEnvironment.getApplication())
        TextStyle.fonts.forEach {font ->
            val title=Title(text="Cricket Studio",endUs=5*SECOND,font=font.id)
            assertNotNull(FontBook.typeface(font.id,false));assertNotNull(FontBook.typeface(font.id,true))
            val bitmap=TitleRaster.bitmap(title,Output(720,1280))
            assertTrue(bitmap.width>12 && bitmap.height>12);bitmap.recycle()
        }
    }
    @Test fun `preview attaches a real CompositionPlayer to its supported surface and detaches safely`() {
        val view=LayoutInflater.from(RuntimeEnvironment.getApplication()).inflate(R.layout.editor_player,null) as PlayerView
        assertTrue(view.videoSurfaceView is SurfaceView);assertFalse(view.useController)
        val project=Project(clips=listOf(Clip(outUs=5*SECOND,background=Background())))
        val composition=RenderPlan.build(project,emptyMap(),true)
        val player=PreviewPipeline.create(RuntimeEnvironment.getApplication(),composition)
        try {
            view.player=player
            player.setComposition(composition)
            assertSame(player,view.player)
            view.player=null
            assertNull(view.player)
            view.player=player
            assertSame(player,view.player)
        } finally {view.player=null;player.release()}
    }
    @Test fun `graphics allocation detection handles nested exceptions but excludes unrelated failures`() {
        assertTrue(PreviewPipeline.graphicsAllocationFailure(IllegalStateException("outer",RuntimeException("Error creating a new EGL surface, error code: 0x3003"))))
        assertFalse(PreviewPipeline.graphicsAllocationFailure(IllegalStateException("Unsupported source codec")))
    }
}
