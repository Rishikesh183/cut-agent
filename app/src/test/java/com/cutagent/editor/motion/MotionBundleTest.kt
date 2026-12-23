package com.cutagent.editor.motion

import com.cutagent.editor.model.*
import org.junit.Assert.*
import org.junit.Test

class MotionBundleTest {
    @Test fun goldFocusResetsOnSeek() {
        val style=CaptionWordStyle(pattern="gold_focus",highlightColor="#FFDA55")
        val mark=CaptionWords.mark("Chasing 53 runs")
        assertEquals(1,mark)
        assertEquals("#FFDA55",CaptionWords.look(style,1,2,mark).color)
        assertEquals(WordLook(alpha=.68f),CaptionWords.look(style,1,0,mark))
        assertEquals(WordLook(),CaptionWords.look(style,0,1,mark))
    }
    @Test fun `style picker accepts both PC versions and restores a jobs pace`() {
        val legacy=StyleCatalog.parse("""["half-screen","custom","match-desk","long-read"]""")
        assertEquals(listOf("half-screen","custom"),legacy.styles)
        assertTrue(legacy.paces.isEmpty())
        val current=StyleCatalog.parse("""{"styles":["match-desk"],"paces":["auto","quick"],"future":true}""")
        assertEquals(listOf("auto","quick"),current.paces)
        val job=motionJson.decodeFromString(MotionJob.serializer(),"""{"id":"1","status":"planned","style":"match-desk","pace":"quick"}""")
        assertTrue(job.style in current.styles && job.pace in current.paces)
        assertEquals("auto",motionJson.decodeFromString(MotionJob.serializer(),"""{"id":"2","status":"uploaded"}""").pace)
    }

    private val video=Source(id="rec",path="unused",name="rec.mp4",mime="video/mp4",durationUs=60*SECOND,hasAudio=true)
    private val photo=Source(id="pic",path="unused",name="p.png",mime="image/png",durationUs=5*SECOND)

    private fun caption(start: Long,end: Long,text: String)=
        Title(text=text,startUs=start,endUs=end,captionGroupId="g")

    @Test fun `captions are mapped from edit time back to recording time`() {
        // Photo first, then the recording trimmed to start at 10 s.
        val project=Project(
            clips=listOf(Clip(sourceId=photo.id,outUs=2*SECOND),Clip(sourceId=video.id,inUs=10*SECOND,outUs=20*SECOND)),
            titles=listOf(caption(3*SECOND,5*SECOND,"in recording"),caption(0,SECOND,"over the photo"),
                Title(text="not a caption",startUs=3*SECOND,endUs=4*SECOND)))
        val upload=MotionBundle.upload(project,mapOf(video.id to video,photo.id to photo))
        assertEquals(video,upload.video)
        assertEquals(1,upload.cueCount)
        val srt=upload.srt.decodeToString()
        assertTrue(srt,srt.contains("00:00:11,000 --> 00:00:13,000"))
        assertFalse(srt.contains("over the photo") || srt.contains("not a caption"))
    }

    @Test fun `a narration with captions uploads as a voice job in recording time`() {
        val voice=Source(id="vo",path="unused",name="vo.m4a",mime="audio/mp4",durationUs=30*SECOND,hasAudio=true)
        val start=VoiceProject.start(voice)
        val trimmed=start.copy(music=listOf(start.music.first().copy(inUs=2*SECOND,startUs=SECOND,endUs=20*SECOND)),
            titles=listOf(caption(3*SECOND,4*SECOND,"spoken"),caption(25*SECOND,26*SECOND,"after the narration")))
        val upload=MotionBundle.upload(trimmed,mapOf(voice.id to voice))
        assertTrue(upload.voice)
        assertEquals(voice,upload.video)
        assertEquals(1,upload.cueCount)
        assertTrue(upload.srt.decodeToString().contains("00:00:04,000 --> 00:00:05,000"))
    }

    @Test fun `a voice project is the recording over a plain clip of the same length`() {
        val voice=Source(id="vo",path="unused",name="vo.m4a",mime="audio/mp4",durationUs=30*SECOND,hasAudio=true)
        val project=VoiceProject.start(voice)
        assertEquals(30*SECOND,project.durationUs)
        assertEquals(voice.id,project.music.single().sourceId)
        assertEquals(30*SECOND,project.music.single().endUs)
        assertEquals(1f,project.music.single().volume)
        Validator.validate(project,mapOf(voice.id to voice))
    }

    @Test fun `a voice recording needs audio`() {
        val silent=Source(id="v",path="unused",name="v.mp4",mime="video/mp4",durationUs=SECOND)
        assertThrows(IllegalArgumentException::class.java) {VoiceProject.start(silent)}
    }

    @Test fun `projects without captions or a talking video are refused`() {
        val noCaptions=Project(clips=listOf(Clip(sourceId=video.id,outUs=10*SECOND)))
        assertTrue(runCatching {MotionBundle.upload(noCaptions,mapOf(video.id to video))}.exceptionOrNull()!!.message!!.contains("captions"))
        val photoOnly=Project(clips=listOf(Clip(sourceId=photo.id,outUs=2*SECOND)),titles=listOf(caption(0,SECOND,"x")))
        assertTrue(runCatching {MotionBundle.upload(photoOnly,mapOf(photo.id to photo))}.isFailure)
    }

    @Test fun `server address must be https without credentials`() {
        assertEquals("https://pc.tail.ts.net",MotionConfig.base(" https://pc.tail.ts.net/ "))
        assertTrue(runCatching {MotionConfig.base("http://192.168.1.5:8787")}.isFailure)
        assertTrue(runCatching {MotionConfig.base("https://user:pw@pc.tail.ts.net")}.isFailure)
    }

    @Test fun `server job json decodes leniently`() {
        val job=motionJson.decodeFromString(MotionJob.serializer(),"""{"id":"j1","status":"planned","video":{"file":"x"},
            "plan":{"scenes":[{"id":"s1","start":1.2,"end":5,"mode":"fullframe","template":"innings-compare",
            "data":{"left_runs":24},"needs_input":[],"reason":"stat","approved":true}],"assets_needed":[]},
            "assets":[{"slot":"naman_dhir","description":"photo","file":null,"in_library":true,"ready":true}],
            "missing_assets":[],"templates":["innings-compare"],"renders":[],"exports":{}}""")
        assertEquals("innings-compare",job.plan!!.scenes.single().template)
        assertTrue(job.assets.single().inLibrary)
        assertFalse(job.busy)
    }
}
