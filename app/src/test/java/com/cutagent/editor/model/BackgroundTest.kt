package com.cutagent.editor.model

import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.InflaterInputStream

class BackgroundTest {
    private val video=Source("video","/video","Video","video/mp4",20*SECOND,1920,1080)
    private val sources=mapOf(video.id to video)
    private fun background()=Backgrounds.append(Project(),Backgrounds.presets[0].background)
    @Test fun `empty project can start with a five second portrait background without media`() {
        val p=background();Validator.validate(p,emptyMap())
        assertEquals(5*SECOND,p.durationUs);assertEquals("9:16",p.output.ratio)
        assertEquals(CanvasDimensions(720,1280),CanvasSize.resolve(p,emptyMap()))
        assertEquals("",p.clips.single().sourceId);assertNotNull(p.clips.single().background)
    }
    @Test fun `background appends after footage without changing existing canvas and layer timing`() {
        val clip=Clip(sourceId=video.id,outUs=5*SECOND)
        val p=Project(clips=listOf(clip),titles=listOf(Title(startUs=SECOND,endUs=4*SECOND)),output=Output(1920,1080,ratio="16:9"))
        val result=Backgrounds.append(p,Background(color="#FFFFFF"))
        assertEquals(clip,result.clips[0]);assertEquals(5*SECOND,result.placements()[1].startUs)
        assertEquals(10*SECOND,result.durationUs);assertEquals(p.output,result.output);assertEquals(p.titles,result.titles)
        Validator.validate(result,sources)
    }
    @Test fun `explicit canvas choice in an empty project is preserved`() {
        val output=Output(1080,1080,ratio="1:1",background="#123456")
        val p=Backgrounds.append(Project(output=output),Background())
        assertEquals(output,p.output);Validator.validate(p,emptyMap())
    }
    @Test fun `default first clip dimensions resolve a generated background as portrait`() {
        val p=background().copy(output=Output(ratio="original"))
        assertEquals(Backgrounds.defaultCanvas,CanvasSize.resolve(p,emptyMap()))
    }
    @Test fun `background remains a main Video clip instead of creating an overlay track`() {
        val p=background();val rows=Layers.rows(p,emptyMap(),emptySet(),emptySet())
        assertEquals(1,rows.first {it.header && it.kind==LayerKind.VIDEO}.count)
        assertTrue(p.images.isEmpty());assertTrue(Layers.items(p,emptyMap()).isEmpty())
    }
    @Test fun `text and a landscape video overlay can be added above a portrait background`() {
        val p=background().let {it.copy(titles=listOf(Title(endUs=5*SECOND)),images=listOf(ImageLayer(sourceId=video.id,endUs=5*SECOND)))}
        Validator.validate(p,sources)
        assertEquals(CanvasDimensions(720,1280),CanvasSize.resolve(p,sources))
        assertEquals(5*SECOND,p.durationUs)
    }
    @Test fun `every explicit canvas ratio remains selectable with background content`() {
        for(ratio in CanvasSize.ratios.drop(1)) {
            val size=CanvasSize.preset(ratio,720)
            val p=background().copy(output=Output(size.width,size.height,ratio=ratio))
            Validator.validate(p,emptyMap());assertEquals(size,CanvasSize.resolve(p,emptyMap()))
        }
    }
    @Test fun `background can be extended beyond its initial five seconds`() {
        val p=background();val result=Backgrounds.resize(p,p.clips.single().id,20*SECOND)
        assertEquals(20*SECOND,result.durationUs);assertEquals(p.clips.single().background,result.clips.single().background)
        Validator.validate(result,emptyMap())
    }
    @Test fun `shortening a background keeps independent layers inside the new timeline`() {
        val p=background().let {it.copy(titles=listOf(Title(startUs=SECOND,endUs=5*SECOND),Title(startUs=4*SECOND,endUs=5*SECOND)))}
        val result=Backgrounds.resize(p,p.clips.single().id,3*SECOND)
        assertEquals(1,result.titles.size);assertEquals(3*SECOND,result.titles.single().endUs)
        Validator.validate(result,emptyMap())
    }
    @Test fun `background split preserves the style and both halves can be extended`() {
        val p=Backgrounds.append(Project(),Backgrounds.presets[4].background)
        val split=Edits.split(p,p.clips.single().id,2*SECOND)
        assertEquals(listOf(2*SECOND,3*SECOND),split.clips.map {it.durationUs})
        assertTrue(split.clips.all {it.background==p.clips.single().background})
        val resized=Backgrounds.resize(split,split.clips[1].id,8*SECOND)
        assertEquals(10*SECOND,resized.durationUs);Validator.validate(resized,emptyMap())
    }
    @Test fun `reorder duplicate and delete treat backgrounds as normal main clips`() {
        val p=Backgrounds.append(Project(clips=listOf(Clip(sourceId=video.id,outUs=5*SECOND))),Background())
        val bg=p.clips.last();val moved=Edits.reorder(p,bg.id,-1)
        assertEquals(bg.id,moved.clips.first().id)
        val copied=moved.copy(clips=moved.clips+bg.copy(id=newId()))
        Validator.validate(copied,sources)
        assertEquals(2,Edits.delete(copied,bg.id).clips.size)
    }
    @Test fun `all supplied solid and gradient presets validate and have visible labels`() {
        Backgrounds.presets.forEach {preset ->
            Backgrounds.validate(preset.background);assertTrue(Backgrounds.label(preset.background).contains("background"))
            Validator.validate(Backgrounds.append(Project(),preset.background),emptyMap())
        }
    }
    @Test fun `gradient projection has exact cardinal endpoints and midpoint`() {
        assertEquals(0f,Backgrounds.progress(0f,.5f,0f),.00001f)
        assertEquals(1f,Backgrounds.progress(1f,.5f,0f),.00001f)
        assertEquals(0f,Backgrounds.progress(.5f,0f,90f),.00001f)
        assertEquals(1f,Backgrounds.progress(.5f,1f,90f),.00001f)
        assertEquals(1f,Backgrounds.progress(0f,.5f,180f),.00001f)
        for(angle in listOf(0f,45f,90f,135f,180f,270f,360f)) assertEquals(.5f,Backgrounds.progress(.5f,.5f,angle),.00001f)
    }
    @Test fun `diagonal gradient reaches both corners and remains bounded on rotation`() {
        assertEquals(0f,Backgrounds.progress(0f,0f,45f),.00001f)
        assertEquals(1f,Backgrounds.progress(1f,1f,45f),.00001f)
        for(angle in 0..360 step 5) for(x in listOf(0f,.3f,1f)) for(y in listOf(0f,.7f,1f)) {
            assertTrue(Backgrounds.progress(x,y,angle.toFloat()) in 0f..1f)
        }
    }
    @Test fun `colors direction and timing survive reopening and undo snapshots`() {
        val p=background();val before=projectJson.encodeToString(p)
        val b=Background("linear","#FF9933","#112233",135f)
        val changed=Backgrounds.resize(p,p.clips.single().id,12*SECOND).let {it.copy(clips=it.clips.map {c ->c.copy(background=b)})}
        assertEquals(changed,decodeProject(projectJson.encodeToString(changed)))
        assertEquals(p,decodeProject(before))
    }
    @Test fun `background style auto save does not overwrite independent text edits`() {
        val p=background().copy(titles=listOf(Title(text="Before",endUs=5*SECOND)))
        val after=p.copy(clips=p.clips.map {it.copy(background=Background(color="#FFFFFF"))})
        val current=p.copy(titles=p.titles.map {it.copy(text="After")})
        val merged=AutoEditPatch(p,after).apply(current)
        assertEquals("After",merged.titles.single().text);assertEquals("#FFFFFF",merged.clips.single().background!!.color)
    }
    @Test fun `old schema versions keep existing video and photo clips as media`() {
        for(version in 1..5) {
            val p=decodeProject("""{"version":$version,"clips":[{"sourceId":"video","outUs":5000000}]}""")
            assertEquals(15,p.version);assertNull(p.clips.single().background);Validator.validate(p,sources)
        }
    }
    @Test(expected=IllegalArgumentException::class) fun `reject invalid background color`() {Backgrounds.validate(Background(color="transparent"))}
    @Test(expected=IllegalArgumentException::class) fun `reject unknown gradient type`() {Backgrounds.validate(Background(style="radial"))}
    @Test(expected=IllegalArgumentException::class) fun `reject nonfinite gradient direction`() {Backgrounds.validate(Background(angle=Float.NaN))}
    @Test(expected=IllegalArgumentException::class) fun `reject zero background duration`() {val p=background();Backgrounds.resize(p,p.clips.single().id,0)}
    @Test(expected=IllegalArgumentException::class) fun `reject overflowing background duration`() {val p=background();Backgrounds.resize(p,p.clips.single().id,Long.MAX_VALUE)}
    @Test(expected=IllegalArgumentException::class) fun `reject background with an external source`() {
        val p=background();Validator.validate(p.copy(clips=p.clips.map {it.copy(sourceId="video")}),sources)
    }
    @Test(expected=IllegalArgumentException::class) fun `reject person cutout on generated colors`() {
        val p=background();Validator.validate(p.copy(clips=p.clips.map {it.copy(cutout=Cutout("people"))}),emptyMap())
    }
    @Test fun `bundled clock image is a valid opaque one pixel PNG with correct chunk checksums`() {
        val path="src/main/assets/background-seed.png"
        val file=File(path).takeIf {it.isFile} ?: File("app/$path")
        val compressed=ByteArrayOutputStream()
        var width=0;var height=0
        DataInputStream(file.inputStream()).use {input ->
            val signature=ByteArray(8);input.readFully(signature)
            assertArrayEquals(byteArrayOf(137.toByte(),80,78,71,13,10,26,10),signature)
            while(input.available()>0) {
                val length=input.readInt();require(length in 0..4096)
                val type=ByteArray(4);input.readFully(type)
                val bytes=ByteArray(length);input.readFully(bytes)
                val crc=CRC32().apply {update(type);update(bytes)}
                assertEquals(crc.value,input.readInt().toLong() and 0xFFFFFFFFL)
                when(String(type,Charsets.US_ASCII)) {
                    "IHDR" ->DataInputStream(ByteArrayInputStream(bytes)).use {width=it.readInt();height=it.readInt();assertEquals(8,it.readUnsignedByte());assertEquals(6,it.readUnsignedByte())}
                    "IDAT" ->compressed.write(bytes)
                }
            }
        }
        assertEquals(1,width);assertEquals(1,height)
        val pixels=InflaterInputStream(ByteArrayInputStream(compressed.toByteArray())).use {it.readBytes()}
        assertEquals(5,pixels.size);assertEquals(255,pixels.last().toInt() and 255)
    }
}
