package com.cutagent.editor.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.cutagent.editor.engine.ExportPhase
import com.cutagent.editor.engine.ExportState
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w400dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExportProgressOverlayTest {
    @get:Rule val compose=createComposeRule()
    @Test fun `full screen export shows real percentage saving phase and closes when finished`() {
        var state by mutableStateOf(ExportState(busy=true,progress=42,phase=ExportPhase.RENDERING))
        compose.setContent {MaterialTheme {ExportProgressOverlay(state) {}}}
        compose.onNode(isDialog()).assertIsDisplayed()
        compose.onNodeWithText("42%").assertIsDisplayed()
        compose.onNodeWithText("Exporting your video").assertIsDisplayed()
        compose.runOnIdle {state=state.copy(progress=100,phase=ExportPhase.SAVING)}
        compose.onNodeWithText("100%").assertIsDisplayed()
        compose.onNodeWithText("Saving your video…").assertIsDisplayed()
        compose.runOnIdle {state=state.copy(busy=false)}
        compose.onNode(isDialog()).assertDoesNotExist()
    }
    @Test fun `unknown export progress stays indeterminate and cancel is sent once`() {
        var cancellations=0
        compose.setContent {MaterialTheme {ExportProgressOverlay(ExportState(busy=true)) {cancellations++}}}
        compose.onNodeWithText("Preparing your video…").assertIsDisplayed()
        compose.onNodeWithText("…").assertIsDisplayed()
        compose.onNodeWithText("0%").assertDoesNotExist()
        compose.onNodeWithText("Cancel export").performClick()
        compose.onNodeWithText("Stopping…").assertIsNotEnabled()
        compose.runOnIdle {assertEquals(1,cancellations)}
    }
    @Test fun `legacy blur softens edges without allocating a full screen bitmap`() {
        val context=RuntimeEnvironment.getApplication()
        val view=object: View(context) {
            override fun onDraw(canvas: Canvas) {
                canvas.drawColor(Color.BLACK)
                canvas.drawRect(0f,0f,width/2f,height.toFloat(),Paint().apply {color=Color.WHITE})
            }
        }
        view.layout(0,0,1000,2000)
        val capture=checkNotNull(ExportBackdrop.capture(view))
        assertEquals(180,capture.width);assertEquals(360,capture.height)
        val blurred=ExportBackdrop.blur(capture)
        val edge=blurred.getPixel(blurred.width/2,blurred.height/2)
        assertTrue(Color.red(edge) in 1..254)
        assertEquals(255,Color.alpha(edge))
        assertEquals(Color.WHITE,blurred.getPixel(0,blurred.height/2))
        blurred.recycle()
        val pixel=Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888).apply {eraseColor(Color.RED)}
        assertEquals(Color.RED,ExportBackdrop.blur(pixel).getPixel(0,0));pixel.recycle()
    }
    @Test fun `audio download progress uses audio labels and Downloads destination`() {
        var state by mutableStateOf(ExportState(busy=true,progress=50,phase=ExportPhase.RENDERING,audioOnly=true))
        compose.setContent {MaterialTheme {ExportProgressOverlay(state) {}}}
        compose.onNodeWithText("Exporting your audio").assertIsDisplayed()
        compose.runOnIdle {state=state.copy(progress=100,phase=ExportPhase.SAVING)}
        compose.onNodeWithText("Saving your audio…").assertIsDisplayed()
        compose.onNodeWithText("Finishing up in Downloads/CutAgent").assertIsDisplayed()
    }

}
