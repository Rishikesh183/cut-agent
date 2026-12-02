package com.cutagent.editor.engine

import com.cutagent.editor.model.*
import org.junit.Assert.*
import org.junit.Test

class LightPreviewTest {
    private fun layer(id: String,start: Long,end: Long)=ImageLayer(id=id,sourceId="s",startUs=start,endUs=end)
    private val heavy={l: ImageLayer ->!l.id.startsWith("video")}

    @Test fun stills_above_or_apart_from_a_video_layer_can_move_to_the_overlay_pass() {
        val below=layer("below",0,100);val video=layer("video",50,150);val above=layer("above",60,90);val apart=layer("apart",200,300)
        assertEquals(listOf("above","apart"),RenderTracks.liftable(listOf(below,video,above,apart),heavy).map {it.id})
    }

    @Test fun a_still_keeps_its_place_when_nothing_heavier_touches_it() {
        val a=layer("a",0,100);val b=layer("b",0,100)
        assertEquals(listOf("a","b"),RenderTracks.liftable(listOf(a,b),heavy).map {it.id})
    }

    @Test fun moving_cards_stay_light_but_shaders_and_blur_do_not() {
        val plain=layer("p",0,100)
        val key=MotionKey(0,y=1.1f,opacity=0f)
        assertTrue(VideoLooks.photoCacheEligible(plain.copy(keys=listOf(key),exit=Animation("slide_down",350_000))))
        assertTrue(VideoLooks.photoCacheEligible(plain.copy(mask=Mask(shape="rounded_rectangle",size=.97f))))
        assertTrue(VideoLooks.photoCacheEligible(plain.copy(mask=Mask(shape="circle",invert=true,stroke=7f))))  // the speaking-circle window bakes once
        assertFalse(VideoLooks.photoCacheEligible(plain.copy(mask=Mask(shape="circle",feather=.1f))))
        assertFalse(VideoLooks.photoCacheEligible(plain.copy(keys=listOf(key.copy(blur=.5f)))))
        assertFalse(VideoLooks.photoCacheEligible(plain.copy(effects=Grade(effect=VideoLooks.effects.last().id))))
    }

    @Test fun an_anchor_inside_the_frame_is_used_directly() {
        assertEquals(PhotoAnchor(.4f,0f),PhotoAnchor.of(.4f,.5f))
    }

    @Test fun a_layer_below_the_frame_keeps_its_offset_through_its_own_anchor() {
        val anchor=PhotoAnchor.of(-1.2f,.5f)
        assertEquals(-1f,anchor.background,1e-5f)
        assertEquals(.4f,anchor.overlay,1e-5f)  // the layer's upper part sits on the bottom edge, so it hangs below it
    }

    @Test fun anchors_never_leave_what_media3_accepts() {
        val anchor=PhotoAnchor.of(3f,.1f)
        assertTrue(anchor.background in -1f..1f && anchor.overlay in -1f..1f)
    }

    @Test fun only_silent_moving_cut_outs_become_stills() {
        val video=Source(id="s",name="v",path="v",mime="video/mp4",durationUs=1,width=1,height=1,hasAudio=true)
        val cut=layer("c",0,100).copy(cutout=Cutout(mode="people"),muted=true)
        assertTrue(CutoutStill.stands(cut,video))
        assertFalse(CutoutStill.stands(cut.copy(muted=false),video))
        assertFalse(CutoutStill.stands(cut.copy(cutout=Cutout()),video))
    }

    @Test fun a_neutral_grade_leaves_pixels_alone_and_a_look_changes_them() {
        val pixels=intArrayOf(0xFF336699.toInt(),0x80FF0000.toInt(),0x00000000)
        assertFalse(PhotoBake.grades(Grade(flipX=true,rotation=12f)))
        val looked=pixels.copyOf();PhotoBake.grade(looked,3,1,Grade(look="mono"))
        assertNotEquals(pixels[0],looked[0])
        assertEquals(0x80,looked[1] ushr 24);assertEquals(0,looked[2])
        val same=pixels.copyOf();PhotoBake.grade(same,3,1,Grade())
        for(i in 0..1) for(shift in listOf(0,8,16)) assertTrue(kotlin.math.abs((same[i] shr shift and 255)-(pixels[i] shr shift and 255))<=1)
    }

    @Test fun a_frame_and_its_shadow_get_room_around_the_photo() {
        val m=PhotoBake.margins(PhotoFrame(border=9f,bottom=9f,shadowOpacity=.6f,shadowBlur=18f,shadowY=10f),2f)
        assertEquals(18f+36f,m.left,1e-4f);assertEquals(18f+16f,m.top,1e-4f)
        assertEquals(18f+18f+56f,m.bottom,1e-4f)
        assertFalse(PhotoBake.frames(PhotoFrame()))
    }
}
