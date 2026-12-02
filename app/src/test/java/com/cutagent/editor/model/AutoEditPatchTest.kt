package com.cutagent.editor.model

import org.junit.Assert.*
import org.junit.Test

class AutoEditPatchTest {
    private val clip=Clip(id="clip",sourceId="source",outUs=10*SECOND)
    private val base=Project(clips=listOf(clip),titles=listOf(Title(id="text",endUs=5*SECOND)))
    @Test fun `unchanged controls create no edit`() {assertTrue(AutoEditPatch(base,base).empty)}
    @Test fun `later volume edit preserves an earlier color edit on the same clip`() {
        val volume=AutoEditPatch(base,base.copy(clips=listOf(clip.copy(volume=.4f))))
        val colored=base.copy(clips=listOf(clip.copy(effects=Grade(saturation=.5f))))
        val result=volume.apply(colored)
        assertEquals(.4f,result.clips.single().volume,0f)
        assertEquals(.5f,result.clips.single().effects.saturation,0f)
    }
    @Test fun `nested visual edits merge without overwriting other effect fields`() {
        val contrast=AutoEditPatch(base,base.copy(clips=listOf(clip.copy(effects=Grade(contrast=2f)))))
        val brightness=base.copy(clips=listOf(clip.copy(effects=Grade(brightness=.5f))))
        assertEquals(Grade(brightness=.5f,contrast=2f),contrast.apply(brightness).clips.single().effects)
    }
    @Test fun `text save preserves new layers canvas and clip reordering`() {
        val patch=AutoEditPatch(base,base.copy(titles=base.titles.map {it.copy(text="Hello")}))
        val current=base.copy(clips=listOf(clip.copy(id="second"),clip),images=listOf(ImageLayer(sourceId="image",endUs=5*SECOND)),output=Output(ratio="9:16"))
        val result=patch.apply(current)
        assertEquals("Hello",result.titles.single().text)
        assertEquals(current.clips,result.clips);assertEquals(current.images,result.images);assertEquals(current.output,result.output)
    }
    @Test fun `pending edit cannot resurrect a deleted layer`() {
        val patch=AutoEditPatch(base,base.copy(titles=base.titles.map {it.copy(text="Hello")}))
        assertTrue(patch.apply(base.copy(titles=emptyList())).titles.isEmpty())
    }
    @Test fun `applying a frozen edit twice creates the same result`() {
        val after=base.copy(clips=listOf(clip.copy(mask=Mask(shape="circle"))))
        val patch=AutoEditPatch(base,after)
        assertEquals(after,patch.apply(patch.apply(base)))
    }
    @Test(expected=IllegalStateException::class) fun `conflicting changes to same field are rejected`() {
        val patch=AutoEditPatch(base,base.copy(titles=base.titles.map {it.copy(text="First")}))
        patch.apply(base.copy(titles=base.titles.map {it.copy(text="Second")}))
    }
    @Test fun `timing edit preserves clamping of dependent layers`() {
        val after=Edits.trim(base,clip.id,0,2*SECOND)
        val patch=AutoEditPatch(base,after)
        assertEquals(after,patch.apply(base))
        assertEquals(2*SECOND,patch.apply(base).titles.single().endUs)
    }
    @Test fun `reverting a control after an earlier save remains a real edit`() {
        val saved=base.copy(clips=listOf(clip.copy(volume=.4f)))
        val patch=AutoEditPatch(saved,base)
        assertFalse(patch.empty);assertEquals(base,patch.apply(saved))
    }
}
