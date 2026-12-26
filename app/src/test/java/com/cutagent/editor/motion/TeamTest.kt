package com.cutagent.editor.motion

import com.cutagent.editor.data.CustomFonts
import com.cutagent.editor.data.SourceRow
import com.cutagent.editor.data.Store
import com.cutagent.editor.model.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.net.URLEncoder

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class TeamTest {
    private val app get()=RuntimeEnvironment.getApplication()
    private val token="a".repeat(43)
    private val link="https://pc.example.ts.net/join#n=Ravi%20K&t=$token"

    @Test fun `an invite reads the same from the page button and from a pasted link`() {
        val expected=MotionConfig("https://pc.example.ts.net",token,"Ravi K")
        assertEquals(expected,TeamInvite.parse(" $link\n"))
        assertEquals(expected,TeamInvite.parse("cutagent://join?link="+URLEncoder.encode(link,"UTF-8").replace("+","%20")))
        assertFalse(expected.toString().contains(token))
    }
    @Test fun `unsafe or partial invites are refused`() {
        for(bad in listOf("","https://pc.example.ts.net",link.replace("https","http"),link.substringBefore("&t"),link.replace("/join","/other"),
            "https://user:pw@pc.example.ts.net/join#n=R&t=$token","cutagent://join","cutagent://other?link="+URLEncoder.encode(link,"UTF-8"),
            "https://pc.example.ts.net/join#n=R&t=short")) assertNull(bad,TeamInvite.parse(bad))
    }
    @Test fun `settings saved before teams still load as the creator`() {
        val old=kotlinx.serialization.json.Json.decodeFromString<MotionConfig>("""{"serverUrl":"https://pc.example.ts.net","token":"x"}""")
        assertEquals("",old.member);assertTrue(old.configured)
    }
    @Test fun `a job waiting for the creator is not busy and keeps its request`() {
        val job=motionJson.decodeFromString<MotionJob>("""{"id":"a","status":"uploaded","request":{"kind":"plan","by":"Ravi","at":"t","args":{"notes":""}},"request_note":""}""")
        assertEquals("plan",job.request?.kind);assertFalse(job.busy)
        assertNull(motionJson.decodeFromString<MotionJob>("""{"id":"a","status":"planned","request":null}""").request)
    }

    @Test fun `a shared project opens on another phone with its media fonts and watermark`()=runBlocking {
        val store=Store.get(app)
        val media=File(app.cacheDir,"photo").apply {writeBytes(ByteArray(300_000) {(it*7).toByte()})}
        val digest=java.security.MessageDigest.getInstance("SHA-256").digest(media.readBytes()).joinToString("") {"%02x".format(it)}
        val photo=Source(path=media.path,name="Dhoni.jpg",mime="image/jpeg",durationUs=5*SECOND,width=100,height=100,digest=digest,metadataVersion=2)
        val unused=photo.copy(id=newId(),name="Private.jpg")
        for(s in listOf(photo,unused)) store.dao.source(SourceRow(s.id,projectJson.encodeToString(s)))
        val font=app.assets.open("fonts/Poppins-Regular.ttf").use {input -> CustomFonts.install(app,"Team font") {input}}
        val project=Project(clips=listOf(Clip(sourceId=photo.id,outUs=5*SECOND)),images=listOf(ImageLayer(sourceId=photo.id,endUs=SECOND)),
            titles=listOf(Title(text="Hi",font=font.id,endUs=SECOND)),output=Output(ratio="original",watermark="CRICMAWA"))
        val zip=File(app.cacheDir,"shared.zip")
        zip.outputStream().use {MotionBundle.export(app,project,store.sources(),"Match day",it)}
        java.util.zip.ZipFile(zip).use {z ->
            val names=z.entries().toList().map {it.name}
            assertEquals(1,names.count {it.startsWith("media/")})  // other projects' media stays on the phone
            assertFalse(z.getInputStream(z.getEntry("sources.json")).reader().readText().contains(media.path))
        }
        // The other phone has neither the font nor the original file.
        CustomFonts.directory(app).listFiles().orEmpty().forEach {it.delete()};media.delete()
        val row=requireNotNull(store.dao.project(MotionBundle.import(app,store,zip,"",null)))
        val opened=decodeProject(row.json)
        assertEquals("Match day",row.name);assertEquals("CRICMAWA",opened.output.watermark)
        assertNotEquals(photo.id,opened.clips.single().sourceId)
        assertEquals(opened.clips.single().sourceId,opened.images.single().sourceId)
        assertEquals(300_000L,File(store.sources().getValue(opened.clips.single().sourceId).path).length())
        assertEquals("Team font",CustomFonts.list(app).single {it.id==font.id}.name)
    }
    @Test fun `sharing stops when media is missing`()=runBlocking {
        val gone=Source(path=File(app.cacheDir,"gone").path,name="Gone.mp4",mime="video/mp4",durationUs=SECOND)
        val result=runCatching {MotionBundle.export(app,Project(clips=listOf(Clip(sourceId=gone.id,outUs=SECOND))),mapOf(gone.id to gone),"x",java.io.ByteArrayOutputStream())}
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("Gone.mp4"))
    }
}
