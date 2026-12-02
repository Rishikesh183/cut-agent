package com.cutagent.editor.captions

import com.cutagent.editor.model.*
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class CaptionModelTest {
    @Test fun `auto routes never use OpenAI without its key and backup is only configured Gemini`() {
        assertEquals(listOf(CaptionProvider.GEMINI),CaptionConfig(geminiKey="gemini").routes())
        assertEquals(listOf(CaptionProvider.GEMINI),CaptionConfig(openAiKey="openai",geminiKey="gemini").routes())
        assertEquals(listOf(CaptionProvider.GROQ,CaptionProvider.GEMINI),CaptionConfig(groqKey="groq",openAiKey="openai",geminiKey="gemini").routes())
        assertEquals(listOf(CaptionProvider.GROQ),CaptionConfig(groqKey="groq").routes())
        assertEquals(listOf(CaptionProvider.HOSTED,CaptionProvider.GEMINI),CaptionConfig(hostedUrl="https://speech.example/v1/audio/translations",hostedToken="secret",openAiKey="openai",geminiKey="gemini").routes())
        assertEquals(listOf(CaptionProvider.OPENAI),CaptionConfig(preferred="openai",openAiKey="openai",geminiKey="gemini",geminiBackup=false).routes())
        assertTrue(runCatching {CaptionConfig(openAiKey="openai").routes()}.isFailure)
        assertTrue(runCatching {CaptionConfig().routes()}.isFailure)
        assertTrue(runCatching {CaptionConfig(preferred="openai",geminiKey="gemini").routes()}.isFailure)
        assertFalse(CaptionConfig(openAiKey="super-secret").toString().contains("super-secret"))
        assertFalse(CaptionConfig(groqKey="groq-secret").toString().contains("groq-secret"))
    }
    @Test fun `endpoint rejects insecure URLs credentials query keys and fragments`() {
        for(url in listOf("http://server/v1","https://user:secret@server/v1","https://server/v1?key=secret","https://server/v1#part","file:///tmp/speech","https://")) {
            assertTrue(url,runCatching {CaptionConfig.endpoint(url)}.isFailure)
        }
        assertEquals("https://server/v1/audio/translations",CaptionConfig.endpoint("https://server/v1/audio/translations/"))
    }
    @Test fun `speech source excludes soundtrack silent main clips and backgrounds but preserves time gaps and speed`() {
        val source=Source(id="speech",path="test",name="Speech",mime="video/mp4",durationUs=200*SECOND,hasAudio=true)
        val p=Project(clips=listOf(Clip(sourceId=source.id,inUs=10*SECOND,outUs=20*SECOND,speed=2f),
            Clip(outUs=5*SECOND,background=Background()),Clip(sourceId=source.id,outUs=3*SECOND,muted=true),
            Clip(sourceId=source.id,inUs=40*SECOND,outUs=45*SECOND)),music=listOf(Music(sourceId=source.id,endUs=SECOND)))
        val slices=Captioning.slices(p,mapOf(source.id to source),"main")
        assertEquals(2,slices.size);assertEquals(13*SECOND,slices[1].timelineStartUs)
        val cue=Captioning.chunks(slices).first().map(CaptionCue(2*SECOND,4*SECOND,"Translated"))!!
        assertEquals(SECOND,cue.startUs);assertEquals(2*SECOND,cue.endUs)
        assertEquals(listOf(SpeechSlice(source.id,0,SECOND,0)),Captioning.slices(p,mapOf(source.id to source),p.music.single().id))
    }
    @Test fun `overlap ownership offsets phrases and never removes silence from timeline`() {
        val chunks=Captioning.chunks(listOf(SpeechSlice("source",10*SECOND,135*SECOND,5*SECOND)))
        assertEquals(3,chunks.size);assertEquals(69*SECOND,chunks[1].fromUs)
        assertNull(chunks[1].map(CaptionCue(0,SECOND,"Previous chunk context")))
        val cue=chunks[1].map(CaptionCue(2*SECOND,4*SECOND,"After the join"))!!
        assertEquals(66*SECOND,cue.startUs);assertEquals(68*SECOND,cue.endUs)
    }
    @Test fun `caption styles persist as normal editable text and v8 titles keep their appearance`() {
        val cues=listOf(CaptionCue(SECOND,3*SECOND,"Hello world"),CaptionCue(4*SECOND,5*SECOND,"After a pause"))
        for(style in Captioning.styles.map {it.first}) {
            val titles=Captioning.titles(cues,style)
            assertEquals(1,titles.map {it.captionGroupId}.distinct().size)
            assertTrue(titles.all {it.x==.5f && it.y==.9f})
            val p=Project(clips=listOf(Clip(outUs=6*SECOND,background=Background())),titles=titles)
            Validator.validate(p,emptyMap());assertEquals(p,decodeProject(projectJson.encodeToString(p)))
            val rows=Layers.rows(p,emptyMap(),emptySet(),emptySet())
            val tracks=rows.filter {it.kind==LayerKind.TEXT && !it.header}
            assertEquals(1,tracks.size);assertEquals(titles.map {it.id},tracks.single().children.map {it.id})
            assertTrue(titles.all {it.capitalize})
        }
        val old=decodeProject("""{"version":8,"titles":[{"text":"Keep me","endUs":1000000}]}""")
        assertEquals(15,old.version);assertEquals(TextDecoration(),old.titles.single().decoration);assertEquals("",old.titles.single().captionGroupId)
    }
    @Test fun `normalization bounds timestamps and keeps gaps without inventing word timing`() {
        val result=Captioning.normalize(listOf(CaptionCue(0,SECOND,"  First   phrase "),CaptionCue(3*SECOND,5*SECOND,"Second")),5*SECOND)
        assertEquals("First phrase",result[0].text);assertEquals(3*SECOND,result[1].startUs)
        assertTrue(runCatching {Captioning.normalize(listOf(CaptionCue(-1,SECOND,"Bad")),SECOND)}.isFailure)
        assertTrue(runCatching {Captioning.normalize(listOf(CaptionCue(0,20*SECOND,"Bad")),SECOND)}.isFailure)
    }
    @Test fun `short captions preserve every word punctuation full phrase range and silence`() {
        val original=listOf(CaptionCue(SECOND,8*SECOND," One, two three four five six seven eight nine ten eleven! "),
            CaptionCue(10*SECOND,12*SECOND,"After\na pause."))
        val result=Captioning.shortCues(original)
        assertEquals(4,result.size)
        assertEquals(listOf(4,4,3),result.take(3).map {it.text.split(" ").size})
        assertEquals("One, two three four five six seven eight nine ten eleven! After a pause.",result.joinToString(" ") {it.text})
        assertEquals(SECOND,result.first().startUs);assertEquals(8*SECOND,result[2].endUs)
        assertEquals(10*SECOND,result.last().startUs);assertEquals(12*SECOND,result.last().endUs)
        assertTrue(result.all {it.endUs>it.startUs && it.text.split(" ").size<=5})
        assertTrue(result.take(3).zipWithNext().all {(a,b) ->a.endUs==b.startUs})
        assertEquals(result,Captioning.shortCues(result))
    }
    @Test fun `short caption timing weights word length and balances tiny tails`() {
        val result=Captioning.shortCues(listOf(CaptionCue(0,12*SECOND,"a b c longer words here")))
        assertEquals(listOf("a b c","longer words here"),result.map {it.text})
        assertTrue(result[0].endUs<6*SECOND)
        assertEquals(12*SECOND,result.last().endUs)
        val many=(1..100).joinToString(" ") {"word$it"}
        val captions=Captioning.shortCues(listOf(CaptionCue(0,20,many)))
        assertEquals(20,captions.size)
        assertTrue(captions.all {it.endUs-it.startUs==1L})
        assertTrue(runCatching {Captioning.shortCues(listOf(CaptionCue(0,1,"a b c d e f")))}.isFailure)
    }
    @Test fun `new captions get a short pop entrance even for very brief cues`() {
        val titles=Captioning.titles(listOf(CaptionCue(0,6*SECOND,"one two three four five six seven eight nine ten"),
            CaptionCue(7*SECOND,7*SECOND+10_000,"Brief")),"outline")
        assertEquals(3,titles.size)
        assertTrue(titles.all {it.entrance.preset=="pop" && it.entrance.durationUs in 50_000L..180_000L})
        assertEquals(50_000L,titles.last().entrance.durationUs)
        Validator.validate(Project(clips=listOf(Clip(outUs=8*SECOND,background=Background())),titles=titles),emptyMap())
    }
}
