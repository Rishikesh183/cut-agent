package com.cutagent.editor.model

import org.junit.Assert.*
import org.junit.Test

class LayersReplaceTest {
    private val photo=Source("a","a","a","image/png",10*SECOND,1080,1080)
    private val other=Source("b","b","b","image/png",10*SECOND,800,600)
    private val clip=Source("v","v","v","video/mp4",2*SECOND,1920,1080)
    private val styled=ImageLayer(id="L",sourceId=photo.id,startUs=SECOND,endUs=5*SECOND,x=.3f,y=.7f,width=.4f,opacity=.8f,rotation=5f,
        keys=listOf(MotionKey(0,scale=.9f),MotionKey(SECOND)),entrance=Animation("slide_up"),exit=Animation("fade"),
        effects=Grade(look="mono"),mask=Mask("rounded_rectangle",.97f),frame=PhotoFrame(border=9f,shadowOpacity=.6f),cutout=Cutout("people"))

    @Test fun the_new_picture_keeps_every_look_and_timing() {
        val p=Layers.replaceSource(Project(images=listOf(styled)),"L",other)
        val replaced=p.images.single()
        assertEquals("b",replaced.sourceId)
        assertEquals(styled.copy(sourceId="b"),replaced)
    }

    @Test fun a_short_video_ends_the_overlay_with_it() {
        val replaced=Layers.replaceSource(Project(images=listOf(styled)),"L",clip).images.single()
        assertEquals(3*SECOND,replaced.endUs);assertEquals(0L,replaced.inUs);assertNull(replaced.sourceOutUs)
        assertEquals(styled.effects,replaced.effects);assertEquals(styled.keys,replaced.keys)
    }

    @Test fun other_layers_are_untouched_and_audio_is_refused() {
        val second=styled.copy(id="M")
        assertEquals(second,Layers.replaceSource(Project(images=listOf(styled,second)),"L",other).images[1])
        assertThrows(IllegalArgumentException::class.java) {Layers.replaceSource(Project(images=listOf(styled)),"L",Source("m","m","m","audio/mp4",SECOND,0,0))}
    }
}
