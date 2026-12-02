package com.cutagent.editor.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.core.content.ContextCompat
import com.cutagent.editor.R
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
class LauncherIconTest {
    @Test fun `adaptive launcher artwork fills its mask without the old black padded square`() {
        val context=RuntimeEnvironment.getApplication()
        val sheet=Bitmap.createBitmap(640,320,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(sheet);canvas.drawColor(Color.rgb(90,90,90))
        for((index,id) in listOf(R.mipmap.ic_launcher,R.mipmap.ic_launcher_round).withIndex()) {
            val icon=ContextCompat.getDrawable(context,id) as AdaptiveIconDrawable
            // Background is the tightly bounded artwork, not a black ColorDrawable.
            assertTrue(icon.background is android.graphics.drawable.BitmapDrawable)
            val artwork=(icon.background as android.graphics.drawable.BitmapDrawable).bitmap
            assertTrue(Color.alpha(artwork.getPixel(artwork.width/2,0))>0)
            assertTrue(Color.alpha(artwork.getPixel(0,artwork.height/2))>0)
            icon.setBounds(index*320+20,20,index*320+300,300);icon.draw(canvas)
        }
        val file=File("build/reports/launcher-icons.png");file.parentFile?.mkdirs()
        file.outputStream().use {sheet.compress(Bitmap.CompressFormat.PNG,100,it)}
        sheet.recycle()
    }
}
