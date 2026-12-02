package com.cutagent.editor.model

import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class TextReflowTest {
    private val title=Title(text="Text reflows without stretching",endUs=5*SECOND,scale=2f)
    private val box=SelectionBox(150f,200f,240f,60f)
    @Test fun `side grip changes logical wrap width and preserves glyph proportions and style`() {
        val next=TextStyle.reflow(title,box,TransformDelta(stretchX=.5f),300f)
        assertEquals(.2f,next.wrapWidth,.0001f)
        assertEquals(title,next.copy(wrapWidth=title.wrapWidth))
        assertEquals(1f,next.stretchX,0f);assertEquals(1f,next.stretchY,0f)
    }
    @Test fun `vertical grip requests more lines by narrowing column without changing font size`() {
        val next=TextStyle.reflow(title,box,TransformDelta(stretchY=2f),300f)
        assertEquals(.2f,next.wrapWidth,.0001f);assertEquals(title.size,next.size,0f)
    }
    @Test fun `word wrapping clears legacy letter distortion and bounds extreme drags`() {
        val next=TextStyle.reflow(title.copy(stretchX=2f,stretchY=3f),box,TransformDelta(stretchX=.001f),300f)
        assertEquals(.04f,next.wrapWidth,0f);assertEquals(1f,next.stretchX,0f);assertEquals(1f,next.stretchY,0f)
    }
    @Test fun `font alignment and wrapping persist and migrate without changing older titles`() {
        val p=Project(clips=listOf(Clip(outUs=5*SECOND,background=Background())),titles=listOf(title.copy(font="poppins",alignment="right",wrapWidth=.4f)))
        Validator.validate(p,emptyMap());assertEquals(p,decodeProject(projectJson.encodeToString(p)))
        val old=decodeProject("""{"version":7,"titles":[{"endUs":5000000,"stretchX":2.0}]}""").titles.single()
        assertEquals("system",old.font);assertEquals("center",old.alignment);assertEquals(0f,old.wrapWidth,0f);assertEquals(2f,old.stretchX,0f)
    }
    @Test fun `wrapping font and alignment update existing preview effects`() {
        val p=Project(titles=listOf(title))
        assertTrue(PreviewChanges.canReuse(p,p.copy(titles=listOf(title.copy(font="inter",alignment="left",wrapWidth=.6f)))))
    }
}
