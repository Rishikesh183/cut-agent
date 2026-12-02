package com.cutagent.editor.model

import org.junit.Assert.*
import org.junit.Test

class AnimationPreviewTest {
    @Test fun `entrance and exit replay the title boundary regardless of middle playhead`() {
        val title=Title(startUs=2*SECOND,endUs=7*SECOND,entrance=Animation("fade"),exit=Animation("slide_left"))
        val enter=AnimationPreview.range(title,false);val exit=AnimationPreview.range(title,true)
        assertEquals(title.startUs,enter.startUs)
        assertTrue(enter.endUs>title.startUs+title.entrance.durationUs)
        assertEquals(title.endUs,exit.endUs)
        assertTrue(exit.startUs<title.endUs-title.exit.durationUs)
    }
    @Test fun `short titles keep preview ranges inside their actual lifetime`() {
        val title=Title(startUs=SECOND,endUs=SECOND+50_000,entrance=Animation("fade",3*SECOND),exit=Animation("pop",3*SECOND))
        for(exit in listOf(false,true)) {
            val range=AnimationPreview.range(title,exit)
            assertTrue(range.startUs>=title.startUs);assertTrue(range.endUs<=title.endUs);assertTrue(range.endUs>range.startUs)
        }
    }
}
