package com.cutagent.editor.captions

import com.cutagent.editor.model.*
import kotlinx.serialization.Serializable
import java.net.URI
import kotlin.math.roundToLong

/** words: optional start time of each word of [text], on the same clock as startUs; empty when only phrase timing is known. */
@Serializable data class CaptionCue(val startUs: Long,val endUs: Long,val text: String,val words: List<Long> =emptyList())
@Serializable data class CaptionResult(val schemaVersion: Int=1,val provider: String,val model: String,
    val audioHash: String,val sourceLanguage: String="auto",val targetLanguage: String="en",
    val timing: String="phrase",val cues: List<CaptionCue>)

enum class CaptionProvider(val label: String) {GROQ("Groq"),HOSTED("Hosted Whisper"),OPENAI("OpenAI Whisper"),GEMINI("Gemini")}

/** Kept out of project/history/export JSON. toString never prints credentials. */
@Serializable data class CaptionConfig(val preferred: String="auto",val hostedUrl: String="",val hostedToken: String="",
    val openAiKey: String="",val geminiKey: String="",val geminiModel: String="gemini-3.1-flash-lite",val geminiBackup: Boolean=true,
    val groqKey: String="",val wordTiming: Boolean=true) {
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
    /** Word timestamps come only from Whisper transcription, never from translation, so speech-synced highlights cost
     * one extra transcription request per chunk. Only the primary service is used: audio never goes to a service
     * the creator did not choose, and Gemini has no word timestamps. */
    fun timingProvider(): CaptionProvider? {
        if(!wordTiming) return null
        return when(val primary=routes().first()) {
            CaptionProvider.GROQ,CaptionProvider.OPENAI ->primary
            CaptionProvider.HOSTED ->primary.takeIf {hostedTranscriptionUrl()!=null}
            CaptionProvider.GEMINI ->null
        }
    }
    /** A hosted OpenAI-compatible server's transcription endpoint, derived from its translation endpoint. */
    fun hostedTranscriptionUrl(): String?=endpoint(hostedUrl).takeIf {it.endsWith("/audio/translations")}
        ?.removeSuffix("/audio/translations")?.plus("/audio/transcriptions")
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

/** One caption look: font, colors, word pattern and plate/outline/shadow. capitalize is the suggested ALL CAPS default. */
data class CaptionPreset(val id: String,val label: String,val font: String,val bold: Boolean,val color: String,
    val wordStyle: CaptionWordStyle,val decoration: TextDecoration,val entrance: String="pop",val capitalize: Boolean=true)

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
        return cue.copy(startUs=time(start),endUs=time(end),words=cue.words.map {time(fromUs+it)})
    }
}
object Captioning {
    const val CHUNK_US=60*SECOND
    const val CONTEXT_US=SECOND
    /** Trending looks first (word-by-word, heavy display faces), then the original classics. */
    val presets=listOf(
        CaptionPreset("bold_pop","Bold pop","montserrat_black",true,"#FFFFFF",
            CaptionWordStyle(pattern="karaoke",highlightColor="#F7C204",emphasisScale=1.15f),TextDecoration(strokeWidth=3f,shadow="hard")),
        CaptionPreset("paper_mark","Paper Mark","playfair",true,"#FFF9ED",
            CaptionWordStyle(pattern="paper_mark",highlightColor="#BD1B32",padding=3f,cornerRadius=0f),
            TextDecoration(shadow="hard",strokeWidth=1f),entrance="none",capitalize=false),
        CaptionPreset("signal_type","Signal Type","mono",true,"#FFFFFF",
            CaptionWordStyle(pattern="signal_type",highlightColor="#FFC257"),
            TextDecoration(background="#09131C",backgroundOpacity=.9f,padding=2f,cornerRadius=0f,shadow="none",backgroundMode="lines"),entrance="none"),
        CaptionPreset("punch","Punch","anton",false,"#FFFFFF",
            CaptionWordStyle(pattern="punch",highlightColor="#BCFF54"),
            TextDecoration(strokeWidth=2f,shadow="hard"),entrance="none"),
        CaptionPreset("soft_rise","Soft Rise","montserrat",true,"#FFFFFF",
            CaptionWordStyle(pattern="soft_rise",highlightColor="#BEE6FF",emphasisScale=1f),
            TextDecoration(strokeWidth=1.5f,shadow="hard"),entrance="none"),
        CaptionPreset("boxed","Boxed","montserrat",true,"#FFFFFF",CaptionWordStyle(),
            TextDecoration(background="#101820",backgroundOpacity=.92f,padding=2f,cornerRadius=2f,shadow="none",backgroundMode="lines"),entrance="none"),
        CaptionPreset("word_build","Word by word","montserrat_black",true,"#FFFFFF",
            CaptionWordStyle(pattern="reveal",highlightColor="#3DFF8B",emphasisScale=1.12f),TextDecoration(strokeWidth=3f,shadow="hard"),entrance="none"),
        CaptionPreset("beast","Beast","luckiest_guy",false,"#FFFFFF",
            CaptionWordStyle(pattern="karaoke",highlightColor="#FFE14D",emphasisScale=1.2f),TextDecoration(strokeWidth=5f,shadow="hard")),
        CaptionPreset("karaoke","Karaoke fill","poppins",true,"#FFFFFF",
            CaptionWordStyle(pattern="progress",highlightColor="#FFD60A"),TextDecoration(strokeWidth=2.5f,shadow="hard")),
        CaptionPreset("neon","Neon glow","lilita_one",false,"#FFFFFF",
            CaptionWordStyle(pattern="focus",highlightColor="#FFFFFF"),TextDecoration(shadow="glow",shadowColor="#00D9FF")),
        CaptionPreset("line_box","Line boxes","poppins",true,"#111111",
            CaptionWordStyle(pattern="karaoke",highlightColor="#E5243B",emphasisScale=1f),
            TextDecoration(background="#FFFFFF",backgroundOpacity=1f,padding=2f,cornerRadius=10f,shadow="none",backgroundMode="lines")),
        CaptionPreset("sport","Sport","kanit_italic",true,"#FFFFFF",
            CaptionWordStyle(pattern="spotlight",highlightColor="#1D4ED8",padding=5f,cornerRadius=4f),TextDecoration(strokeWidth=1.5f)),
        CaptionPreset("comic","Comic","bangers",false,"#FFFFFF",
            CaptionWordStyle(pattern="alternating",secondaryColor="#FFD60A",emphasisScale=1.2f),TextDecoration(strokeWidth=4f,shadow="hard")),
        CaptionPreset("clean","Clean","bricolage",true,"#FFFFFF",
            CaptionWordStyle(pattern="focus",highlightColor="#FFFFFF"),
            TextDecoration(background="#000000",backgroundOpacity=.55f,padding=2f,cornerRadius=12f,shadow="none",backgroundMode="lines"),capitalize=false),
        CaptionPreset("alternating","Alternating words","poppins",true,"#FFFFFF",CaptionWordStyle(pattern="alternating"),TextDecoration(strokeWidth=2f)),
        CaptionPreset("spotlight","Word spotlight","poppins",true,"#FFFFFF",CaptionWordStyle(pattern="spotlight"),TextDecoration(strokeWidth=1f)),
        CaptionPreset("box","White on black","poppins",true,"#FFFFFF",CaptionWordStyle(),TextDecoration(background="#000000",padding=10f)),
        CaptionPreset("outline","White outline","poppins",true,"#FFFFFF",CaptionWordStyle(),TextDecoration(strokeWidth=2f)),
        CaptionPreset("yellow","Yellow highlight","poppins",true,"#FFE55B",CaptionWordStyle(),TextDecoration(strokeWidth=2f)))
    val styles=presets.map {it.id to it.label}
    const val DEFAULT_STYLE="bold_pop"
    fun preset(id: String)=presets.firstOrNull {it.id==id} ?: throw IllegalArgumentException("Unknown caption style")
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
            // Word starts survive only while they still describe this text and lie inside the cue.
            val words=cue.words.takeIf {end>start && it.size==wordCount(text)}?.map {it.coerceIn(start,end-1)}?.let(::nondecreasing).orEmpty()
            if(text.isBlank() || end<=start) null else CaptionCue(start,end,text,words).also {previousEnd=end}
        }
    }
    fun wordCount(text: String)=text.trim().split(Regex("\\s+")).count {it.isNotBlank()}
    private fun nondecreasing(values: List<Long>): List<Long> {var last=Long.MIN_VALUE;return values.map {maxOf(it,last).also {v ->last=v}}}
    /** Local presentation groups, independent of provider/cache phrase boundaries. With word timing a group ends where
     * the next group's first word is spoken; without it, boundaries are estimated from letter counts. */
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
            val timed=cue.words.size==words.size
            var elapsed=0;var start=cue.startUs;var first=0
            groups.mapIndexed {index,group ->
                elapsed+=weights[index]
                val next=first+group.size
                val end=if(index==groups.lastIndex) cue.endUs else
                    (if(timed) cue.words[next] else cue.startUs+((cue.endUs-cue.startUs).toDouble()*elapsed/total).roundToLong())
                        .coerceIn(start+1,cue.endUs-(groups.lastIndex-index))
                val starts=if(timed) cue.words.subList(first,next).map {it.coerceIn(start,end-1)} else emptyList()
                CaptionCue(start,end,group.joinToString(" "),starts).also {start=end;first=next}
            }
        }
    }
    /** Keep cue boundaries (including edits and pauses). Split only inside a cue. */
    fun groups(cues: List<CaptionCue>,pattern: String): List<CaptionCue> {
        if(pattern !in CaptionWords.animated) return shortCues(cues)
        val target=if(pattern=="punch") 2 else 3
        return cues.flatMap {cue ->
            val parts=CaptionWords.words(cue.text)
            val words=parts.map {cue.text.substring(it.start,it.end)}
            val timed=cue.words.size==words.size
            val weight=parts.sumOf {it.weight}
            val groups=mutableListOf<CaptionCue>()
            var first=0
            var start=cue.startUs
            while(first<words.size) {
                var next=first+1
                while(next<words.size && next-first<=target) {
                    val previous=words[next-1]
                    if(previous.last() in ".!?…" || (timed && cue.words[next]-cue.words[next-1]>600_000L)) break
                    val figure=previous.last().isDigit() && words[next].trimEnd('.',',','!','?').lowercase() in units
                    if(next-first==target && !figure && words.size-next!=1) break
                    if(!figure && words.subList(first,next+1).joinToString(" ").length>19) break
                    if(!figure && next-first==target-1 && words[next].last().isDigit() && next+1<words.size &&
                        words.subList(first,next+2).joinToString(" ").length>19) break
                    next++
                }
                val boundary=when {
                    next==words.size ->cue.endUs
                    timed ->cue.words[next]
                    else ->cue.startUs+(cue.endUs-cue.startUs)*parts.take(next).sumOf {it.weight}/weight
                }
                val latest=cue.endUs-(words.size-next)
                require(latest>start) {"Caption timing is too short. Regenerate this phrase."}
                val end=boundary.coerceIn(start+1,latest)
                val starts=if(timed) cue.words.subList(first,next).map {it.coerceIn(start,end-1)} else emptyList()
                groups.add(CaptionCue(start,end,words.subList(first,next).joinToString(" "),starts))
                first=next
                start=end
            }
            groups
        }
    }
    private val units=setOf("runs","run","overs","over","wickets","wicket","balls","ball","crore","cr","lakh",
        "km/h","kph","mph","years","days","seconds","minutes","points","%")
    fun preset(title: Title,style: String): Title {
        val p=preset(style)
        return title.copy(font=p.font,bold=p.bold,color=p.color,wordStyle=p.wordStyle,decoration=p.decoration,
            entrance=if(p.entrance=="none") Animation() else Animation(p.entrance,minOf(180_000L,(title.endUs-title.startUs)/4).coerceAtLeast(50_000)))
    }
    fun titles(cues: List<CaptionCue>,style: String,group: String=newId(),color: String?=null,wordStyle: CaptionWordStyle?=null,capitalize: Boolean=true): List<Title> {
        val pattern=wordStyle?.pattern ?:preset(style).wordStyle.pattern
        return groups(cues,pattern).map {cue ->
            val title=preset(Title(text=cue.text,startUs=cue.startUs,endUs=cue.endUs,x=.5f,y=.9f,
                size=when(pattern) {"signal_type","soft_rise" ->29f;"paper_mark" ->32f;else ->36f},wrapWidth=.85f,captionGroupId=group,
                wordStartsUs=cue.words.map {it-cue.startUs}),style)
            title.copy(color=color ?:title.color,wordStyle=wordStyle ?:title.wordStyle,capitalize=capitalize)
        }
    }
}
