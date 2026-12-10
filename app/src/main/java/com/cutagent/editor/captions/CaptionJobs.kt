package com.cutagent.editor.captions

import android.content.Context
import android.util.AtomicFile
import com.cutagent.editor.model.*
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

data class CaptionProgress(val message: String,val completed: Int=0,val total: Int=1)
data class CaptionReview(val projectId: String,val revision: Long,val cues: List<CaptionCue>,val providers: List<String>,val cachedChunks: Int,
    val timedChunks: Int=0,val totalChunks: Int=0)
/** timedChunks: audio chunks whose words were placed on transcribed speech; the rest use estimated word timing. */
data class CaptionRun(val cues: List<CaptionCue>,val providers: List<String>,val cachedChunks: Int,val timedChunks: Int,val totalChunks: Int)

internal fun sha256(bytes: ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {"%02x".format(it)}

/** Text-only cache; no API keys, URLs, video frames or extracted audio are retained. */
class CaptionCache(context: Context) {
    private val directory=File(context.cacheDir,"captions").apply {mkdirs()}
    suspend fun clear()=withContext(Dispatchers.IO) {directory.listFiles()?.filter {it.isFile}?.forEach {it.delete()};Unit}
    suspend fun get(hash: String,provider: CaptionProvider,model: String,timing: String="phrase"): CaptionResult?=withContext(Dispatchers.IO) {
        val file=file(hash,provider,model)
        runCatching {
            if(!file.exists() || file.length()>1_048_576) null else Json.decodeFromString<CaptionResult>(file.readText()).takeIf {
                it.schemaVersion==1 && it.audioHash==hash && it.model==model && it.provider==provider.name && it.targetLanguage=="en" && it.timing==timing
            }
        }.getOrNull()
    }
    suspend fun put(result: CaptionResult)=withContext(Dispatchers.IO) {
        val atomic=AtomicFile(file(result.audioHash,CaptionProvider.valueOf(result.provider),result.model))
        val output=atomic.startWrite()
        try {output.write(Json.encodeToString(result).toByteArray());atomic.finishWrite(output)} catch(e: Exception) {atomic.failWrite(output);throw e}
        // Bound cached text to 8 MiB. Removing a cache never changes saved captions.
        val files=directory.listFiles()?.sortedByDescending {it.lastModified()}.orEmpty()
        var size=0L
        files.forEach {size+=it.length();if(size>8*1024*1024) it.delete()}
    }
    private fun file(hash: String,provider: CaptionProvider,model: String): File {
        val key=sha256("caption-v1|$hash|${provider.name}|$model|en".toByteArray())
        return File(directory,"$key.json")
    }
}

class CaptionJobs(private val cache: CaptionCache,private val api: CaptionApi=CaptionApi(),
    private val extract: suspend (Source,SpeechChunk)->ByteArray=CaptionAudio::extract) {
    suspend fun generate(project: Project,sources: Map<String,Source>,target: String,config: CaptionConfig,
        progress: (CaptionProgress)->Unit): CaptionRun {
        val routes=config.routes()
        val timing=config.timingProvider()
        val spoken=mutableListOf<CaptionCue>();var timed=0
        val chunks=Captioning.chunks(Captioning.slices(project,sources,target))
        val all=mutableListOf<CaptionCue>();val used=linkedSetOf<String>();var cached=0
        var primaryUnavailable=false
        var lastGroqCall=0L
        for((index,chunk) in chunks.withIndex()) {
            currentCoroutineContext().ensureActive()
            progress(CaptionProgress("Extracting audio · ${index+1}/${chunks.size}",index,chunks.size))
            val wav=extract(sources.getValue(chunk.slice.sourceId),chunk)
            val hash=sha256(wav)
            var result: CaptionResult?=null
            var lastFailure: Exception?=null
            fun model(provider: CaptionProvider)=when(provider) {
                CaptionProvider.GROQ ->"whisper-large-v3"
                CaptionProvider.GEMINI ->config.geminiModel
                CaptionProvider.OPENAI ->"whisper-1"
                CaptionProvider.HOSTED ->"hosted-${sha256(config.hostedUrl.toByteArray()).take(16)}"
            }
            // Reuse a successful backup before retrying an unavailable primary.
            for(provider in routes) {
                val hit=cache.get(hash,provider,model(provider))
                if(hit!=null) {
                    val normalized=runCatching {Captioning.normalize(hit.cues,chunk.durationUs)}.getOrNull()
                    if(normalized!=null) {result=hit.copy(cues=normalized);cached++;break}
                }
            }
            for((routeIndex,provider) in routes.withIndex()) {
                if(result!=null) break
                if(routeIndex==0 && primaryUnavailable && routes.size>1) continue
                currentCoroutineContext().ensureActive()
                // Include endpoint identity; changing models at the same URL needs Clear cache.
                val model=model(provider)
                progress(CaptionProgress((if(routeIndex>0) "${routes.first().label} unavailable · using Gemini backup" else "${provider.label} · translating speech")+" · ${index+1}/${chunks.size}",index,chunks.size))
                try {
                    if(provider==CaptionProvider.GROQ) {
                        // Space requests for the published 20 RPM free-plan ceiling.
                        val waitMs=if(lastGroqCall==0L) 0L else 3100-(System.nanoTime()-lastGroqCall)/1_000_000
                        if(waitMs>0) delay(waitMs)
                        lastGroqCall=System.nanoTime()
                    }
                    val cues=api.recognize(provider,config,wav,chunk.durationUs)
                    result=CaptionResult(provider=provider.name,model=model,audioHash=hash,cues=cues)
                    try {cache.put(result)} catch(e: CancellationException) {throw e} catch(e: Exception) { /* A full/evicted cache must not fail a successful recognition. */ }
                    break
                } catch(e: CancellationException) {throw e}
                catch(e: Exception) {lastFailure=e;if(routeIndex==0 && routes.size>1) primaryUnavailable=true}
            }
            val completed=result ?:throw (lastFailure ?:IllegalStateException("No caption service is configured"))
            used+=CaptionProvider.valueOf(completed.provider).label
            all+=completed.cues.mapNotNull(chunk::map)
            // Word timestamps: a transcription of the same audio by the service that translated it. Optional; any
            // failure keeps estimated timing. Chunks translated by the backup are not timed.
            if(timing!=null && completed.provider==timing.name) {
                val wordsModel="words-${model(timing)}"
                var words=cache.get(hash,timing,wordsModel,"word")?.cues?.let {runCatching {Captioning.normalize(it,chunk.durationUs)}.getOrNull()}
                if(words==null) {
                    currentCoroutineContext().ensureActive()
                    progress(CaptionProgress("${timing.label} · timing each word · ${index+1}/${chunks.size}",index,chunks.size))
                    try {
                        if(timing==CaptionProvider.GROQ) {
                            val waitMs=if(lastGroqCall==0L) 0L else 3100-(System.nanoTime()-lastGroqCall)/1_000_000
                            if(waitMs>0) delay(waitMs)
                            lastGroqCall=System.nanoTime()
                        }
                        words=api.speechWords(timing,config,wav,chunk.durationUs)
                        val stored=CaptionResult(provider=timing.name,model=wordsModel,audioHash=hash,timing="word",cues=words)
                        try {cache.put(stored)} catch(e: CancellationException) {throw e} catch(e: Exception) { /* cache is optional */ }
                    } catch(e: CancellationException) {throw e} catch(e: Exception) {words=null}
                }
                if(!words.isNullOrEmpty()) {timed++;spoken+=words.mapNotNull(chunk::map)}
            }
        }
        val phrases=Captioning.normalize(all,project.durationUs)
        val aligned=if(spoken.isEmpty()) phrases else WordTiming.align(phrases,Captioning.normalize(spoken,project.durationUs))
        return CaptionRun(Captioning.shortCues(aligned),used.toList(),cached,timed,chunks.size)
    }
}
