package com.cutagent.editor.model

import org.junit.Assert.*
import org.junit.Test

class ColorAndRefreshTest {
    @Test fun `HSV color round trips include black white primary and arbitrary colors`() {
        listOf("#000000","#FFFFFF","#FF0000","#00FF00","#0000FF","#A78BFA","#175E94","#FF4266").forEach {
            assertEquals(it,WheelColor.parse(it).hex())
        }
    }
    @Test fun `wheel pointer clamps saturation and follows screen angle`() {
        val c=WheelColor(0f,0f,1f)
        assertEquals("#FF0000",c.at(200f,0f,100f).hex())
        assertEquals(90f,c.at(0f,100f,100f).hue,0f)
        assertEquals("#FFFFFF",c.at(0f,0f,100f).hex())
    }
    @Test fun `only one redraw can be in flight and latest changes coalesce`() {
        val gate=FrameRefreshGate()
        assertTrue(gate.request());repeat(1000) {assertFalse(gate.request())}
        assertTrue(gate.completed());assertTrue(gate.request());assertFalse(gate.completed())
        assertTrue(gate.request());gate.reset();assertTrue(gate.request())
    }
}
