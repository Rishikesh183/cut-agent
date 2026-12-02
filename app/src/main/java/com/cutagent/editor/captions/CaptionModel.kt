package com.cutagent.editor.captions

import com.cutagent.editor.model.*
import kotlinx.serialization.Serializable
import java.net.URI
import kotlin.math.roundToLong

@Serializable data class CaptionCue(val startUs: Long,val endUs: Long,val text: String)
@Serializable data class CaptionResult(val schemaVersion: Int=1,val provider: String,val model: String,
    val audioHash: String,val sourceLanguage: String="auto",val targetLanguage: String="en",
    val timing: String="phrase",val cues: List<CaptionCue>)

enum class CaptionProvider(val label: String) {GROQ("Groq"),HOSTED("Hosted Whisper"),OPENAI("OpenAI Whisper"),GEMINI("Gemini")}

/** Kept out of project/history/export JSON. toString never prints credentials. */
@Serializable data class CaptionConfig(val preferred: String="auto",val hostedUrl: String="",val hostedToken: String="",
    val openAiKey: String="",val geminiKey: String="",val geminiModel: String="gemini-3.1-flash-lite",val geminiBackup: Boolean=true,
    val groqKey: String="") {
    override fun toString()="CaptionConfig(preferred=$preferred, credentials=redacted)"
    fun validate() {
        require(preferred in listOf("auto","groq","hosted","openai","gemini"))
        if(hostedUrl.isNotBlank()) endpoint(hostedUrl)
        require(listOf(hostedToken,openAiKey,geminiKey,groqKey).all {it.length<=4096 && it.none {c ->c=='\r' || c=='\n'}}) {"Enter a valid API key"}
        require(Regex("gemini-[a-zA-Z0-9.-]+").matches(geminiModel)) {"Enter a Gemini model ID"}
    }
    fun routes(): List<CaptionProvider> {
        validate()
        fun configured(p: CaptionProvider)=when(p) {
            CaptionProvider.GROQ ->groqKey.isNotBlank()
            CaptionProvider.HOSTED ->hostedUrl.isNotBlank() && hostedToken.isNotBlank()
            CaptionProvider.OPENAI ->openAiKey.isNotBlank()
            CaptionProvider.GEMINI ->geminiKey.isNotBlank()
        }
        val primary=when(preferred) {
            "groq" ->CaptionProvider.GROQ;"hosted" ->CaptionProvider.HOSTED;"openai" ->CaptionProvider.OPENAI;"gemini" ->CaptionProvider.GEMINI
            // Free-first Auto never spends OpenAI credits; that service requires explicit selection.
            else ->listOf(CaptionProvider.GROQ,CaptionProvider.HOSTED,CaptionProvider.GEMINI).firstOrNull(::configured)
        } ?: error("Add a Groq key, Whisper server token or Gemini key in Caption settings. Select OpenAI explicitly to use its paid API.")
        require(configured(primary)) {"Configure ${primary.label} in Caption settings first."}
        return listOf(primary)+if(geminiBackup && primary!=CaptionProvider.GEMINI && configured(CaptionProvider.GEMINI)) listOf(CaptionProvider.GEMINI) else emptyList()
    }
    companion object {
        /** A full HTTPS endpoint; never put a key in the URL or follow redirects. */
        fun endpoint(value: String): String {
            val uri=runCatching {URI(value.trim())}.getOrElse {error("Enter a valid HTTPS Whisper endpoint")}
            require(uri.scheme=="https" && !uri.host.isNullOrBlank() && uri.userInfo==null && uri.query==null && uri.fragment==null) {
                "Use an HTTPS endpoint without credentials, query parameters or fragments."
            }
            return uri.toASCIIString().trimEnd('/')
        }
    }
}

data class SpeechSlice(val sourceId: String,val inUs: Long,val outUs: Long,val timelineStartUs: Long,val speed: Float=1f)
data class SpeechChunk(val slice: SpeechSlice,val coreStartUs: Long,val coreEndUs: Long,val fromUs: Long,val toUs: Long) {
    val durationUs get()=toUs-fromUs
    fun map(cue: CaptionCue): CaptionCue? {
        val middle=fromUs+cue.startUs+(cue.endUs-cue.startUs)/2
        if(middle<coreStartUs || middle>=coreEndUs) return null
        val start=maxOf(coreStartUs,fromUs+cue.startUs)
        val end=minOf(coreEndUs,fromUs+cue.endUs)
        if(end<=start) return null
        fun time(us: Long)=slice.timelineStartUs+((us-slice.inUs)/slice.speed.toDouble()).roundToLong()
        return cue.copy(startUs=time(start),endUs=time(end))
    }
}
object Captioning {
    const val CHUNK_US=60*SECOND
    const val CONTEXT_US=SECOND
    val styles=listOf("alternating" to "Alternating words","spotlight" to "Word spotlight",
        "box" to "White on black","outline" to "White outline","yellow" to "Yellow highlight")
    fun slices(p: Project,sources: Map<String,Source>,target: String): List<SpeechSlice> {
        val result=when(target) {
            "main" ->p.placements().mapNotNull {place ->val c=place.clip
                if(c.background!=null || c.muted || c.volume==0f || sources[c.sourceId]?.hasAudio!=true) null
                else SpeechSlice(c.sourceId,c.inUs,c.outUs,place.startUs,c.speed)}
            else ->p.placements().firstOrNull {"clip:${it.clip.id}"==target}?.let {listOf(SpeechSlice(it.clip.sourceId,it.clip.inUs,it.clip.outUs,it.startUs,it.clip.speed))}
                ?:p.images.firstOrNull {it.id==target}?.let {listOf(SpeechSlice(it.sourceId,it.inUs,it.inUs+it.sourceSpanUs,it.startUs,it.speed))}
                ?:p.music.firstOrNull {it.id==target}?.let {listOf(SpeechSlice(it.sourceId,it.inUs,it.inUs+it.endUs-it.startUs,it.startUs))}
                ?:error("Choose the main track or a narration layer")
        }
        require(result.isNotEmpty() && result.all {sources[it.sourceId]?.hasAudio==true}) {"No speech audio in this track. Choose a video overlay or imported narration."}
        return result
    }
    fun chunks(slices: List<SpeechSlice>): List<SpeechChunk> =slices.flatMap {slice ->buildList {
        var start=slice.inUs
        while(start<slice.outUs) {
            val end=minOf(start+CHUNK_US,slice.outUs)
            add(SpeechChunk(slice,start,end,maxOf(slice.inUs,start-CONTEXT_US),minOf(slice.outUs,end+CONTEXT_US)))
            start=end
        }
    }}
    fun normalize(cues: List<CaptionCue>,durationUs: Long): List<CaptionCue> {
        var previousEnd=0L
        return cues.sortedBy {it.startUs}.mapNotNull {cue ->
            require(cue.startUs>=0 && cue.endUs>cue.startUs && cue.endUs<=durationUs+SECOND/2) {"The caption service returned invalid timestamps. Try another provider."}
            val text=cue.text.replace(Regex("\\s+")," ").trim()
            require(text.length<=1000) {"A caption is too long. Try a shorter source or another provider."}
            val start=maxOf(previousEnd,cue.startUs);val end=minOf(durationUs,cue.endUs)
            if(text.isBlank() || end<=start) null else CaptionCue(start,end,text).also {previousEnd=end}
        }
    }
    /** Local presentation groups, independent of provider/cache phrase boundaries.
     * English translation has phrase timing, so inner boundaries are estimates. */
    fun shortCues(cues: List<CaptionCue>): List<CaptionCue> =cues.flatMap {cue ->
        val words=cue.text.trim().split(Regex("\\s+")).filter {it.isNotBlank()}
        if(words.isEmpty()) emptyList() else {
            val count=(words.size+4)/5
            require(cue.endUs-cue.startUs>=count) {"Caption timing is too short. Regenerate this phrase."}
            // Balance groups so a six-word phrase becomes 3 + 3 rather than 5 + 1.
            val groups=buildList {
                var index=0
                repeat(count) {group ->
                    val size=(words.size-index+count-group-1)/(count-group)
                    add(words.subList(index,index+size));index+=size
                }
            }
            val weights=groups.map {group ->group.sumOf {it.codePointCount(0,it.length)}}
            val total=weights.sum()
            var elapsed=0;var start=cue.startUs
            groups.mapIndexed {index,group ->
                elapsed+=weights[index]
                val end=if(index==groups.lastIndex) cue.endUs else
                    (cue.startUs+((cue.endUs-cue.startUs).toDouble()*elapsed/total).roundToLong())
                        .coerceIn(start+1,cue.endUs-(groups.lastIndex-index))
                CaptionCue(start,end,group.joinToString(" ")).also {start=end}
            }
        }
    }
    fun preset(title: Title,style: String): Title {
        require(style in styles.map {it.first})
        return title.copy(font="poppins",bold=true,color=if(style=="yellow") "#FFE55B" else "#FFFFFF",
            entrance=Animation("pop",minOf(180_000L,(title.endUs-title.startUs)/4).coerceAtLeast(50_000)),
            wordStyle=CaptionWordStyle(pattern=style.takeIf {it in listOf("alternating","spotlight")} ?: "none"),
            decoration=when(style) {"box" ->TextDecoration(background="#000000",padding=10f)
                "spotlight" ->TextDecoration(strokeWidth=1f)
                else ->TextDecoration(strokeWidth=2f)})
    }
    fun titles(cues: List<CaptionCue>,style: String,group: String=newId(),color: String?=null,wordStyle: CaptionWordStyle?=null,capitalize: Boolean=true): List<Title> {
        require(style in styles.map {it.first})
        return shortCues(cues).map {cue ->
            val title=preset(Title(text=cue.text,startUs=cue.startUs,endUs=cue.endUs,x=.5f,y=.9f,size=36f,wrapWidth=.85f,captionGroupId=group),style)
            title.copy(color=color ?:title.color,wordStyle=wordStyle ?:title.wordStyle,capitalize=capitalize)
        }
    }
}
