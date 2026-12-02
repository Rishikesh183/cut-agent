package com.cutagent.editor.model

import org.junit.Assert.*
import org.junit.Test

class LayerEndsTest {
    private val a=Clip(outUs=5*SECOND,background=Background())
    private val b=Clip(outUs=10*SECOND,background=Background())
    private val title=Title(startUs=2*SECOND,endUs=4*SECOND)
    private val p=Project(clips=listOf(a,b),titles=listOf(title))
    @Test fun `clip end and video end differ and preserve layer start`() {
        val options=LayerEnds.options(p,title.id,emptyMap())
        assertEquals(listOf(5*SECOND,15*SECOND),options.map {it.endUs})
        val changed=LayerEnds.apply(p,title.id,options.last(),emptyMap())
        assertEquals(2*SECOND,changed.titles.single().startUs);assertEquals(15*SECOND,changed.titles.single().endUs)
        assertEquals(p.clips,changed.clips);Validator.validate(changed,emptyMap())
    }
    @Test fun `a layer starting at the join uses the following clip`() {
        val next=p.copy(titles=listOf(title.copy(startUs=5*SECOND,endUs=8*SECOND)))
        assertEquals(15*SECOND,LayerEnds.options(next,title.id,emptyMap()).first().endUs)
    }
    @Test fun `video and audio extension respects source in and available duration`() {
        val video=Source("v","/v","Video","video/mp4",8*SECOND,1920,1080,true)
        val overlay=ImageLayer(sourceId="v",startUs=2*SECOND,endUs=4*SECOND,inUs=3*SECOND)
        val music=Music(sourceId="v",startUs=SECOND,endUs=3*SECOND,inUs=5*SECOND)
        val next=p.copy(images=listOf(overlay),music=listOf(music))
        val sources=mapOf("v" to video)
        val v=LayerEnds.options(next,overlay.id,sources).last()
        val m=LayerEnds.options(next,music.id,sources).last()
        assertEquals(7*SECOND,v.endUs);assertTrue(v.sourceLimited)
        assertEquals(4*SECOND,m.endUs);assertTrue(m.sourceLimited)
        val changed=LayerEnds.apply(LayerEnds.apply(next,overlay.id,v,sources),music.id,m,sources)
        assertEquals(3*SECOND,changed.images.single().inUs);assertEquals(5*SECOND,changed.music.single().inUs)
        Validator.validate(changed,sources)
    }
    @Test fun `short final text does not extend beyond video end`() {
        val tiny=p.copy(titles=listOf(title.copy(startUs=p.durationUs-1000,endUs=p.durationUs)))
        assertEquals(p.durationUs,LayerEnds.options(tiny,title.id,emptyMap()).first().endUs)
    }
    @Test(expected=IllegalArgumentException::class) fun `reject stale option after clip boundaries change`() {
        val option=LayerEnds.options(p,title.id,emptyMap()).first()
        LayerEnds.apply(p.copy(clips=listOf(a.copy(outUs=7*SECOND),b)),title.id,option,emptyMap())
    }
}
