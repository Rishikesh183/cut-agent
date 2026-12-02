package com.cutagent.editor.model

import kotlinx.serialization.Serializable

/** Neutral by default so existing text/captions retain their saved appearance.
 * Title.color is the primary text color; the pattern is independent of colors. */
@Serializable data class CaptionWordStyle(val pattern: String="none",
    val secondaryColor: String="#FFD34E",val emphasisScale: Float=1.14f,
    val highlightColor: String="#C52D48",val padding: Float=6f,val cornerRadius: Float=6f)

data class CaptionWord(val start: Int,val end: Int,val weight: Int)
object CaptionWords {
    private val token=Regex("\\S+")
    fun words(text: String): List<CaptionWord> =token.findAll(text).map {
        CaptionWord(it.range.first,it.range.last+1,it.value.codePointCount(0,it.value.length).coerceAtLeast(1))
    }.toList()
    /** Estimated word timing within a translated cue, not forced speech alignment.
     * Uses absolute timeline time, so seeking, export and preview agree. */
    fun active(title: Title,timeUs: Long,words: List<CaptionWord>): Int {
        if(title.wordStyle.pattern!="spotlight" || words.isEmpty() || timeUs<title.startUs || timeUs>=title.endUs) return -1
        val position=(timeUs-title.startUs).toDouble()/(title.endUs-title.startUs)*words.sumOf {it.weight}
        var end=0
        words.forEachIndexed {index,word ->end+=word.weight;if(position<end) return index}
        return words.lastIndex
    }
    fun validate(style: CaptionWordStyle) {
        val hex=Regex("#[0-9A-Fa-f]{6}")
        require(style.pattern in listOf("none","alternating","spotlight") && hex.matches(style.secondaryColor) && hex.matches(style.highlightColor) &&
            style.emphasisScale in 1f..1.5f && style.padding in 0f..24f && style.cornerRadius in 0f..24f) {"Invalid caption word style"}
    }
}
