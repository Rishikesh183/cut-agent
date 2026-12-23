package com.cutagent.editor.model

import kotlinx.serialization.Serializable

/** Neutral by default so existing text/captions retain their saved appearance.
 * Title.color is the primary text color; the pattern is independent of colors.
 * emphasisScale is the even-word size for "alternating" and the pop size of the spoken word for "karaoke" and "reveal". */
@Serializable data class CaptionWordStyle(val pattern: String="none",
    val secondaryColor: String="#FFD34E",val emphasisScale: Float=1.14f,
    val highlightColor: String="#C52D48",val padding: Float=6f,val cornerRadius: Float=6f)

data class CaptionWord(val start: Int,val end: Int,val weight: Int)

/** How one word is drawn at a given moment. */
data class WordLook(val color: String?=null,val alpha: Float=1f,val scale: Float=1f)

object CaptionWords {
    /** none: one color. alternating: odd/even colors. Spoken-word patterns follow the estimated voice:
     * spotlight: box behind the spoken word. karaoke: spoken word recolored and popped larger.
     * progress: spoken words fill with the highlight color. reveal: words appear as spoken, latest popped.
     * focus: spoken word bright, the rest dimmed. */
    val animated=setOf("paper_mark","signal_type","punch","soft_rise")
    val patterns=listOf("none","alternating","spotlight","karaoke","progress","reveal","focus","gold_focus")+animated
    private val timedPatterns=setOf("spotlight","karaoke","progress","reveal","focus","gold_focus")+animated
    fun timed(pattern: String)=pattern in timedPatterns
    /** Patterns that draw the spoken word larger than its laid-out size. */
    fun pops(style: CaptionWordStyle)=style.pattern in listOf("punch","soft_rise") ||
        (style.pattern in listOf("karaoke","reveal") && style.emphasisScale>1f)
    const val DIM_ALPHA=.42f

    private val token=Regex("\\S+")
    fun words(text: String): List<CaptionWord> =token.findAll(text).map {
        CaptionWord(it.range.first,it.range.last+1,it.value.codePointCount(0,it.value.length).coerceAtLeast(1))
    }.toList()
    /** Speech-synced when the caption carries word starts for its current words; otherwise estimated from letter
     * counts across the cue. Uses absolute timeline time, so seeking, export and preview agree. */
    fun active(title: Title,timeUs: Long,words: List<CaptionWord>): Int {
        if(!timed(title.wordStyle.pattern) || words.isEmpty() || timeUs<title.startUs || timeUs>=title.endUs) return -1
        if(title.wordStartsUs.size==words.size) {
            val local=timeUs-title.startUs
            var index=if(title.wordStyle.pattern in animated) -1 else 0
            title.wordStartsUs.forEachIndexed {i,start ->if(start<=local) index=i}
            return index
        }
        val position=(timeUs-title.startUs).toDouble()/(title.endUs-title.startUs)*words.sumOf {it.weight}
        var end=0
        words.forEachIndexed {index,word ->end+=word.weight;if(position<end) return index}
        return words.lastIndex
    }
    /** Prefer a figure, then length, then the last equally long word. */
    fun mark(text: String,words: List<CaptionWord> = words(text)): Int =
        words.indices.maxWithOrNull(compareBy<Int> {i ->text.substring(words[i].start,words[i].end).any(Char::isDigit)}
            .thenBy {words[it].weight}.thenBy {it}) ?: -1

    data class Frame(val visible: Int,val phase: Int=6)
    /** Absolute cue clock for both playback and random access. Six steps cap bitmap churn on mobile. */
    fun frame(title: Title,us: Long,words: List<CaptionWord>,active: Int,ends: IntArray): Frame {
        val pattern=title.wordStyle.pattern
        if(pattern !in animated) return Frame(title.text.length)
        val word=words.getOrNull(active) ?:return Frame(0)
        if(pattern=="paper_mark") return Frame(word.end)
        val duration=title.endUs-title.startUs
        val timed=title.wordStartsUs.size==words.size
        val total=words.sumOf {it.weight}
        fun at(i: Int)=when {
            i==words.size ->duration
            timed ->title.wordStartsUs[i]
            else ->duration*words.take(i).sumOf {it.weight}/total
        }
        val start=at(active)
        val interval=(at(active+1)-start).coerceAtLeast(1L)
        val elapsed=(us-title.startUs-start).coerceAtLeast(0L)
        if(pattern=="signal_type") {
            val first=ends.indexOfFirst {it>word.start}
            val last=ends.indexOfLast {it<=word.end}
            if(first<0 || last<first) return Frame(word.end)
            return Frame(ends[first+((last-first+1)*elapsed/interval).toInt().coerceIn(0,last-first)])
        }
        val span=minOf(interval,if(pattern=="punch") 150_000L else 200_000L)
        return Frame(word.end,(elapsed*6/span).toInt().coerceIn(0,6))
    }
    /** Look of word [index] while word [active] is spoken; null color keeps the title color. */
    fun look(style: CaptionWordStyle,index: Int,active: Int,marked: Int=-1): WordLook=when(style.pattern) {
        "gold_focus" ->when {
            index>active ->WordLook(alpha=.68f)
            index==marked ->WordLook(style.highlightColor)
            else ->WordLook()
        }
        "alternating" ->if(index%2==1) WordLook(style.secondaryColor,scale=style.emphasisScale) else WordLook()
        "karaoke" ->if(index==active) WordLook(style.highlightColor,scale=style.emphasisScale) else WordLook()
        "progress" ->if(index<=active) WordLook(style.highlightColor) else WordLook()
        "reveal" ->when {index>active ->WordLook(alpha=0f);index==active ->WordLook(style.highlightColor,scale=style.emphasisScale);else ->WordLook()}
        "focus" ->if(index==active) WordLook(style.highlightColor) else WordLook(alpha=DIM_ALPHA)
        in animated ->when {
            index>active ->WordLook(alpha=0f)
            index==active && style.pattern!="paper_mark" ->WordLook(style.highlightColor)
            else ->WordLook()
        }
        else ->WordLook()
    }
    fun validate(style: CaptionWordStyle) {
        val hex=Regex("#[0-9A-Fa-f]{6}")
        require(style.pattern in patterns && hex.matches(style.secondaryColor) && hex.matches(style.highlightColor) &&
            style.emphasisScale in 1f..1.5f && style.padding in 0f..24f && style.cornerRadius in 0f..24f) {"Invalid caption word style"}
    }
}
