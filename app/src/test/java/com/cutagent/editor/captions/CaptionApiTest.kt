package com.cutagent.editor.captions

import com.cutagent.editor.model.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],manifest=Config.NONE)
class CaptionApiTest {
    @Test fun `cached long phrases become short captions after source speed mapping without a new call`()=runBlocking {
        val source=Source(id="speech",path="unused",name="Speech",mime="video/mp4",durationUs=12*SECOND,hasAudio=true)
        val project=Project(clips=listOf(Clip(sourceId=source.id,outUs=12*SECOND,speed=2f)))
        val wav=newId().toByteArray()
        val cache=CaptionCache(RuntimeEnvironment.getApplication())
        val text="One two three four five six seven eight nine ten eleven twelve"
        cache.put(CaptionResult(provider="GROQ",model="whisper-large-v3",audioHash=sha256(wav),
            cues=listOf(CaptionCue(SECOND,11*SECOND,text))))
        val jobs=CaptionJobs(cache,CaptionApi {_,_,_,_ ->error("Cached speech must not call a provider")}) {_,_ ->wav}
        val result=jobs.generate(project,mapOf(source.id to source),"main",CaptionConfig(groqKey="test",wordTiming=false)) {}
        assertEquals(1,result.cachedChunks);assertEquals(3,result.cues.size)
        assertTrue(result.cues.all {it.text.split(" ").size<=5})
        assertEquals(text,result.cues.joinToString(" ") {it.text})
        assertEquals(500_000L,result.cues.first().startUs);assertEquals(5_500_000L,result.cues.last().endUs)
        assertEquals(1,cache.get(sha256(wav),CaptionProvider.GROQ,"whisper-large-v3")!!.cues.size)
    }
    @Test fun `Whisper request sends only correctly named WAV and requests translated timed segments`()=runBlocking {
        val api=CaptionApi {url,headers,type,body ->
            assertEquals("https://api.openai.com/v1/audio/translations",url)
            assertEquals("Bearer test-key",headers["Authorization"]);assertTrue(type.contains("multipart/form-data"))
            val wire=body.toString(Charsets.ISO_8859_1)
            assertTrue(wire.contains("filename=\"speech.wav\""));assertTrue(wire.contains("Content-Type: audio/wav"))
            assertTrue(wire.contains("verbose_json"));assertTrue(wire.contains("whisper-1"))
            assertFalse(wire.contains("test-key"));assertFalse(wire.contains("video/mp4"))
            CaptionHttpResponse(200,"""{"segments":[{"start":0.25,"end":1.5,"text":"English phrase"}]}""")
        }
        val cues=api.recognize(CaptionProvider.OPENAI,CaptionConfig(openAiKey="test-key"),byteArrayOf(1,2),2*SECOND)
        assertEquals(listOf(CaptionCue(250_000,1_500_000,"English phrase")),cues)
    }
    @Test fun `Gemini uses header authentication audio and constrained JSON instead of chat-only text`()=runBlocking {
        val api=CaptionApi {url,headers,_,body ->
            assertTrue(url.endsWith("gemini-3.1-flash-lite:generateContent"));assertFalse(url.contains("secret"))
            assertEquals("secret",headers["x-goog-api-key"])
            val json=Json.parseToJsonElement(body.decodeToString()).jsonObject
            assertEquals("application/json",json.getValue("generationConfig").jsonObject.getValue("responseMimeType").jsonPrimitive.content)
            assertTrue(json.toString().contains("audio/wav"));assertFalse(json.toString().contains("secret"))
            CaptionHttpResponse(200,gemini("STOP","""{"segments":[{"start":0,"end":1,"text":"Translated"}]}"""))
        }
        assertEquals("Translated",api.recognize(CaptionProvider.GEMINI,CaptionConfig(geminiKey="secret"),byteArrayOf(1),SECOND).single().text)
    }
    @Test fun `incomplete plain or invalid provider output cannot silently become captions`() {
        for(body in listOf(gemini("MAX_TOKENS","{}"),gemini("STOP","{}"),gemini("STOP","""{"segments":[{"start":0,"end":9000,"text":"Wrong"}]}"""))) {
            assertTrue(runCatching {CaptionApi.parseGemini(body,SECOND)}.isFailure)
        }
        assertTrue(runCatching {CaptionApi.parseSegments(Json.parseToJsonElement("""{"text":"No stamps"}""").jsonObject,SECOND)}.isFailure)
        assertFalse(CaptionHttpException(401,"Whisper").message!!.contains("Bearer"))
    }
    @Test fun `Whisper quota failure uses Gemini backup and cache prevents all second-run calls`()=runBlocking {
        var calls=0
        val context=RuntimeEnvironment.getApplication()
        val cache=CaptionCache(context)
        val api=CaptionApi {url,_,_,_ ->
            calls++
            if(url.contains("openai.com")) CaptionHttpResponse(429,"secret provider body is never shown")
            else CaptionHttpResponse(200,gemini("STOP","""{"segments":[{"start":1,"end":2,"text":"Cached English"}]}"""))
        }
        val source=Source(id="speech",path="unused",name="Speech",mime="video/mp4",durationUs=4*SECOND,hasAudio=true)
        val project=Project(clips=listOf(Clip(sourceId=source.id,outUs=4*SECOND)))
        val config=CaptionConfig(preferred="openai",openAiKey="openai",geminiKey="gemini",geminiModel="gemini-cache-test")
        val wav=newId().toByteArray()
        val jobs=CaptionJobs(cache,api) {_,_ ->wav}
        val first=jobs.generate(project,mapOf(source.id to source),"main",config) {}
        assertEquals(2,calls);assertEquals("Cached English",first.cues.single().text)
        val second=jobs.generate(project,mapOf(source.id to source),"main",config) {}
        assertEquals(2,calls);assertEquals(1,second.cachedChunks)
        context.cacheDir.resolve("captions").listFiles()!!.forEach {assertFalse(it.readText().contains("openaiKey"));assertFalse(it.readText().contains("geminiKey"))}
    }
    @Test fun `cancellation never triggers backup or a partial project mutation`()=runBlocking {
        var calls=0
        val source=Source(id="s",path="unused",name="Speech",mime="video/mp4",durationUs=SECOND,hasAudio=true)
        val jobs=CaptionJobs(CaptionCache(RuntimeEnvironment.getApplication()),CaptionApi {_,_,_,_ ->calls++;throw CancellationException("cancelled")}) {_,_ ->newId().toByteArray()}
        val p=Project(clips=listOf(Clip(sourceId="s",outUs=SECOND)))
        val result=runCatching {jobs.generate(p,mapOf("s" to source),"main",CaptionConfig(groqKey="a",geminiKey="g")) {}}
        assertTrue(result.exceptionOrNull() is CancellationException);assertEquals(1,calls);assertTrue(p.titles.isEmpty())
    }
    @Test fun `Groq uses Large V3 translation and parses phrase timestamps without OpenAI credentials`()=runBlocking {
        val api=CaptionApi {url,headers,type,body ->
            assertEquals("https://api.groq.com/openai/v1/audio/translations",url)
            assertEquals("Bearer groq-test",headers["Authorization"])
            assertTrue(type.startsWith("multipart/form-data"))
            val wire=body.toString(Charsets.ISO_8859_1)
            assertTrue(wire.contains("\r\nwhisper-large-v3\r\n"));assertFalse(wire.contains("turbo"));assertFalse(wire.contains("whisper-1"))
            assertTrue(wire.contains("verbose_json"));assertTrue(wire.contains("speech.wav"));assertFalse(wire.contains("groq-test"))
            CaptionHttpResponse(200,"""{"segments":[{"start":0.1,"end":0.9,"text":"English translation"}]}""")
        }
        assertEquals(CaptionCue(100_000,900_000,"English translation"),api.recognize(CaptionProvider.GROQ,CaptionConfig(groqKey="groq-test"),byteArrayOf(1),SECOND).single())
    }
    @Test fun `Groq failure sticks to Gemini for remaining chunks never calls paid OpenAI and reuses backup cache`()=runBlocking {
        val calls=mutableListOf<String>()
        val api=CaptionApi {url,_,_,_ ->
            calls+=url
            if(url.contains("groq.com")) CaptionHttpResponse(429,"Quota exceeded")
            else {assertTrue(url.contains("googleapis.com"));CaptionHttpResponse(200,gemini("STOP","""{"segments":[{"start":0,"end":1,"text":"Backup"}]}"""))}
        }
        val a=Source(id="a",path="unused",name="a",mime="video/mp4",durationUs=SECOND,hasAudio=true)
        val b=a.copy(id="b")
        val p=Project(clips=listOf(Clip(sourceId="a",outUs=SECOND),Clip(sourceId="b",outUs=SECOND)))
        val salt=newId()
        val jobs=CaptionJobs(CaptionCache(RuntimeEnvironment.getApplication()),api) {s,_ ->(salt+s.id).toByteArray()}
        val config=CaptionConfig(groqKey="groq",openAiKey="not-used",geminiKey="gemini")
        val first=jobs.generate(p,mapOf("a" to a,"b" to b),"main",config) {}
        assertEquals(3,calls.size);assertEquals(1,calls.count {it.contains("groq.com")});assertEquals(listOf("Gemini"),first.providers)
        assertEquals(listOf(0L,SECOND),first.cues.map {it.startUs})
        val second=jobs.generate(p,mapOf("a" to a,"b" to b),"main",config) {}
        assertEquals(3,calls.size);assertEquals(2,second.cachedChunks)
    }
    @Test fun `Groq error with backup disabled does not contact another configured provider`()=runBlocking {
        var calls=0
        val api=CaptionApi {url,_,_,_ ->calls++;assertTrue(url.contains("groq.com"));CaptionHttpResponse(503,"Down")}
        val source=Source(id="s",path="unused",name="s",mime="video/mp4",durationUs=SECOND,hasAudio=true)
        val jobs=CaptionJobs(CaptionCache(RuntimeEnvironment.getApplication()),api) {_,_ ->newId().toByteArray()}
        val result=runCatching {jobs.generate(Project(clips=listOf(Clip(sourceId="s",outUs=SECOND))),mapOf("s" to source),"main",CaptionConfig(groqKey="g",geminiKey="m",openAiKey="o",geminiBackup=false)) {}}
        assertEquals(1,calls);assertTrue(result.exceptionOrNull() is CaptionHttpException)
    }
    @Test fun `odd Whisper segments are dropped without losing the good captions`() {
        val body="""{"segments":[
            {"start":0.0,"end":2.0,"text":" Good first line ","no_speech_prob":0.01,"avg_logprob":-0.2,"compression_ratio":1.3},
            {"start":2.0,"end":2.0,"text":"Zero length"},
            {"start":2.5,"end":4.0,"text":"Music hum","no_speech_prob":0.9,"avg_logprob":-1.4},
            {"start":4.0,"end":6.0,"text":"the the the the the the the the","compression_ratio":3.1},
            {"start":6.0,"end":10.4,"text":"Last line runs past the end"},
            {"start":10.2,"end":12.0,"text":"Thank you."}
        ]}"""
        val cues=CaptionApi.parseSegments(Json.parseToJsonElement(body).jsonObject,10*SECOND)
        assertEquals(listOf("Good first line","Last line runs past the end"),cues.map {it.text})
        assertEquals(10*SECOND,cues.last().endUs)
    }
    @Test fun `silence only returns no captions rather than an error`() {
        val body="""{"segments":[{"start":0.0,"end":3.0,"text":"Thanks for watching!","no_speech_prob":0.95,"avg_logprob":-1.6}]}"""
        assertTrue(CaptionApi.parseSegments(Json.parseToJsonElement(body).jsonObject,10*SECOND).isEmpty())
    }
    @Test fun `word timing transcribes the same audio with word timestamps and is cached`()=runBlocking {
        val calls=mutableListOf<String>()
        val api=CaptionApi {url,headers,_,body ->
            calls+=url;assertEquals("Bearer groq-key",headers["Authorization"])
            val wire=body.toString(Charsets.ISO_8859_1)
            if(url.endsWith("/audio/transcriptions")) {
                assertTrue(wire.contains("name=\"timestamp_granularities[]\"\r\n\r\nword\r\n"));assertTrue(wire.contains("verbose_json"))
                CaptionHttpResponse(200,"""{"text":"Virat six","words":[{"word":"Virat","start":0.5,"end":0.9},{"word":"కొట్టాడు","start":1.0,"end":1.6},{"word":"six","start":2.0,"end":2.0}]}""")
            } else {
                assertFalse(wire.contains("timestamp_granularities"))
                CaptionHttpResponse(200,"""{"segments":[{"start":0.2,"end":2.8,"text":"Virat hit six"}]}""")
            }
        }
        val source=Source(id="speech",path="unused",name="Speech",mime="video/mp4",durationUs=3*SECOND,hasAudio=true)
        val project=Project(clips=listOf(Clip(sourceId=source.id,outUs=3*SECOND)))
        val wav=newId().toByteArray()
        val jobs=CaptionJobs(CaptionCache(RuntimeEnvironment.getApplication()),api) {_,_ ->wav}
        val first=jobs.generate(project,mapOf(source.id to source),"main",CaptionConfig(groqKey="groq-key")) {}
        assertEquals(listOf("https://api.groq.com/openai/v1/audio/translations","https://api.groq.com/openai/v1/audio/transcriptions"),calls)
        assertEquals(1,first.timedChunks);assertEquals(1,first.totalChunks)
        val cue=first.cues.single()
        assertEquals(listOf(500_000L,1_000_000L,2_000_000L),cue.words)
        val second=jobs.generate(project,mapOf(source.id to source),"main",CaptionConfig(groqKey="groq-key")) {}
        assertEquals(2,calls.size);assertEquals(first.cues,second.cues);assertEquals(1,second.timedChunks)
    }
    @Test fun `word timing failure keeps captions with estimated timing and can be turned off`()=runBlocking {
        var transcriptions=0
        val api=CaptionApi {url,_,_,_ ->
            if(url.endsWith("/audio/transcriptions")) {transcriptions++;CaptionHttpResponse(500,"down")}
            else CaptionHttpResponse(200,"""{"segments":[{"start":0.2,"end":1.8,"text":"Still captioned"}]}""")
        }
        val source=Source(id="s",path="unused",name="s",mime="video/mp4",durationUs=2*SECOND,hasAudio=true)
        val project=Project(clips=listOf(Clip(sourceId="s",outUs=2*SECOND)))
        val jobs=CaptionJobs(CaptionCache(RuntimeEnvironment.getApplication()),api) {_,_ ->newId().toByteArray()}
        val failed=jobs.generate(project,mapOf("s" to source),"main",CaptionConfig(groqKey="g")) {}
        assertEquals("Still captioned",failed.cues.single().text);assertTrue(failed.cues.single().words.isEmpty())
        assertEquals(0,failed.timedChunks);assertEquals(1,transcriptions)
        jobs.generate(project,mapOf("s" to source),"main",CaptionConfig(groqKey="g",wordTiming=false)) {}
        assertEquals(1,transcriptions)
    }
    @Test fun `word timing uses only the chosen Whisper service`() {
        assertEquals(CaptionProvider.GROQ,CaptionConfig(groqKey="g",geminiKey="m").timingProvider())
        assertNull(CaptionConfig(preferred="gemini",groqKey="g",geminiKey="m").timingProvider())
        assertEquals(CaptionProvider.OPENAI,CaptionConfig(preferred="openai",openAiKey="o").timingProvider())
        assertEquals("https://whisper.example/v1/audio/transcriptions",
            CaptionConfig(preferred="hosted",hostedUrl="https://whisper.example/v1/audio/translations",hostedToken="t").hostedTranscriptionUrl())
        assertNull(CaptionConfig(preferred="hosted",hostedUrl="https://whisper.example/translate",hostedToken="t").timingProvider())
    }
    private fun gemini(reason: String,text: String)=buildJsonObject {
        putJsonArray("candidates") {add(buildJsonObject {put("finishReason",reason);putJsonObject("content") {putJsonArray("parts") {add(buildJsonObject {put("text",text)})}}})}
    }.toString()
}
