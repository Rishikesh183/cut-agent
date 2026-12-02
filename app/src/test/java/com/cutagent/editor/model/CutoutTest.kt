package com.cutagent.editor.model

import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class CutoutTest {
    @Test fun `older native documents open with background removal off`() {
        for(version in 1..5) {
            val p=decodeProject("""{"version":$version,"clips":[{"sourceId":"v","outUs":5000000}],"images":[{"sourceId":"i","endUs":5000000}]}""")
            assertEquals(15,p.version);assertEquals(Cutout(),p.clips.single().cutout);assertEquals(Cutout(),p.images.single().cutout)
            assertEquals(0L,p.images.single().inUs);assertFalse(p.images.single().muted)
        }
    }
    @Test fun `soft person and background coverage complement each other`() {
        val keep=Cutout("people");val remove=keep.copy(mode="background")
        for(p in listOf(0f,.1f,.4f,.5f,.6f,.8f,1f)) assertEquals(1f,Cutouts.coverage(p,keep)+Cutouts.coverage(p,remove),.00001f)
        assertEquals(0f,Cutouts.coverage(0f,keep),0f);assertEquals(1f,Cutouts.coverage(1f,keep),0f)
        assertEquals(.5f,Cutouts.coverage(.5f,keep),.00001f)
    }
    @Test fun `off bypasses semantic coverage while keeping editable edge settings`() {
        val off=Cutout("people",.7f,.2f).copy(mode="off")
        assertEquals(.7f,off.threshold,0f);assertEquals(.2f,off.softness,0f)
        for(p in listOf(0f,.5f,1f)) assertEquals(1f,Cutouts.coverage(p,off),0f)
    }
    @Test fun `confidence quantization retains grayscale endpoints and soft alpha`() {
        assertEquals(0,Cutouts.maskByte(0f).toInt() and 255)
        assertEquals(128,Cutouts.maskByte(.5f).toInt() and 255)
        assertEquals(255,Cutouts.maskByte(1f).toInt() and 255)
        assertEquals(0,Cutouts.maskByte(Float.NaN).toInt() and 255)
        assertEquals(255,Cutouts.maskByte(2f).toInt() and 255)
    }
    @Test fun `GL pixel conversion flips rows once and preserves colors and source alpha`() {
        // GL order: bottom red/green, top blue/half-alpha yellow.
        val rgba=byteArrayOf(-1,0,0,-1,0,-1,0,-1,0,0,-1,-1,-1,-1,0,127)
        val argb=Cutouts.rgbaToArgb(rgba,2,2)
        assertArrayEquals(intArrayOf(0xff0000ff.toInt(),0x7fffff00,0xffff0000.toInt(),0xff00ff00.toInt()),argb)
    }
    @Test fun `cutout settings survive reopen split and history without changing other work`() {
        val clip=Clip(sourceId="v",outUs=10*SECOND,cutout=Cutout("people",.6f,.1f),effects=Grade(brightness=.2f),mask=Mask("circle"),geometry=ClipGeometry(scale=.5f,crop=SourceCrop(left=.1f)))
        val p=Project(clips=listOf(clip),images=listOf(ImageLayer(sourceId="i",endUs=5*SECOND,cutout=Cutout("background"))))
        assertEquals(p,decodeProject(projectJson.encodeToString(p)))
        val split=Edits.split(p,clip.id,5*SECOND)
        assertTrue(split.clips.all {it.cutout==clip.cutout && it.mask==clip.mask && it.geometry==clip.geometry && it.effects==clip.effects})
        val disabled=p.copy(clips=listOf(clip.copy(cutout=clip.cutout.copy(mode="off"))))
        assertEquals(clip,disabled.clips.single().copy(cutout=clip.cutout))
        assertEquals(p,decodeProject(projectJson.encodeToString(p)))
    }
    @Test fun `independent cutout auto save merges with later geometry changes`() {
        val p=Project(clips=listOf(Clip(sourceId="v",outUs=5*SECOND)))
        val changed=p.copy(clips=p.clips.map {it.copy(cutout=Cutout("people"))})
        val current=p.copy(clips=p.clips.map {it.copy(geometry=ClipGeometry(scale=.5f))})
        val merged=AutoEditPatch(p,changed).apply(current)
        assertEquals("people",merged.clips.single().cutout.mode);assertEquals(.5f,merged.clips.single().geometry.scale,0f)
    }
    @Test(expected=IllegalArgumentException::class) fun `reject unsupported cutout modes`() {Cutouts.validate(Cutout("object"))}
    @Test(expected=IllegalArgumentException::class) fun `reject invalid confidence threshold`() {Cutouts.validate(Cutout(threshold=Float.NaN))}
    @Test(expected=IllegalArgumentException::class) fun `reject zero feather division`() {Cutouts.validate(Cutout(softness=0f))}
}
