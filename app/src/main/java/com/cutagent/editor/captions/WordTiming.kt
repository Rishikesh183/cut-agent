package com.cutagent.editor.captions

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** Places each English caption word on the speech clock.
 *
 * Captions are English translations, while word timestamps come from transcribing what was actually said (often
 * Telugu mixed with English). The two word lists therefore differ. Words spoken in English ("six", "Virat") match
 * their transcribed twin exactly and take its timestamp. Translated words between two such anchors are spread over
 * the time in between in proportion to their length, counting only time when someone is speaking, so pauses never
 * hold a highlight on the wrong word. */
object WordTiming {
    /** How far apart (as a share of the phrase) a match may sit; translation reorders words only locally. */
    private const val MAX_DRIFT=.35
    private val space=Regex("\\s+")

    private fun token(word: String)=word.lowercase(Locale.ROOT).filter {it.isLetterOrDigit()}
    private fun weight(word: String)=word.codePointCount(0,word.length).coerceAtLeast(1)

    /** Adds word starts to every phrase that has transcribed speech inside it; other phrases keep estimated timing. */
    fun align(phrases: List<CaptionCue>,spoken: List<CaptionCue>): List<CaptionCue> {
        val speech=spoken.filter {it.endUs>it.startUs}.sortedBy {it.startUs}
        return phrases.map {cue ->
            val words=cue.text.trim().split(space).filter {it.isNotBlank()}
            val inside=speech.filter {val middle=it.startUs+(it.endUs-it.startUs)/2;middle>=cue.startUs && middle<cue.endUs}
            if(words.isEmpty() || inside.isEmpty()) cue else cue.copy(words=starts(cue,words,inside))
        }
    }

    /** Longest in-order run of identical words, restricted to pairs at similar positions in the phrase. */
    private fun anchors(words: List<String>,spoken: List<CaptionCue>): List<Pair<Int,Int>> {
        val a=words.map(::token);val b=spoken.map {token(it.text)}
        fun near(i: Int,j: Int)=abs((i+.5)/a.size-(j+.5)/b.size)<=MAX_DRIFT
        val best=Array(a.size+1) {IntArray(b.size+1)}
        for(i in a.indices.reversed()) for(j in b.indices.reversed()) {
            best[i][j]=if(a[i].isNotEmpty() && a[i]==b[j] && near(i,j)) best[i+1][j+1]+1 else maxOf(best[i+1][j],best[i][j+1])
        }
        val pairs=mutableListOf<Pair<Int,Int>>()
        var i=0;var j=0
        while(i<a.size && j<b.size) {
            when {
                a[i].isNotEmpty() && a[i]==b[j] && near(i,j) && best[i][j]==best[i+1][j+1]+1 ->{pairs+=i to j;i++;j++}
                best[i+1][j]>=best[i][j+1] ->i++
                else ->j++
            }
        }
        return pairs
    }

    private fun starts(cue: CaptionCue,words: List<String>,spoken: List<CaptionCue>): List<Long> {
        val result=LongArray(words.size)
        // Virtual anchors at both ends: before the first word and after the last one.
        val fixed=listOf(-1 to -1)+anchors(words,spoken)+(words.size to spoken.size)
        for((left,right) in fixed.zipWithNext()) {
            val (wordA,spokenA)=left;val (wordB,spokenB)=right
            if(wordA>=0) result[wordA]=spoken[spokenA].startUs
            val free=(wordA+1 until wordB).toList()
            if(free.isEmpty()) continue
            // Speech heard between the two anchors; if none, the silent gap between them.
            val from=if(spokenA>=0) spoken[spokenA].endUs else cue.startUs
            val to=if(spokenB<spoken.size) spoken[spokenB].startUs else cue.endUs
            var spans=spoken.subList(spokenA+1,spokenB).map {it.startUs to it.endUs}
            // Without an anchor before them, the first translated words begin with the first speech in the gap.
            if(spans.isEmpty()) spans=listOf(minOf(from,to) to maxOf(from,to))
            val total=spans.sumOf {(s,e) ->e-s}.coerceAtLeast(1)
            val weights=free.map {weight(words[it])};val sum=weights.sum().toDouble()
            var before=0
            free.forEachIndexed {k,index ->
                var offset=(total*before/sum).roundToLong()
                var time=spans.last().second
                for((s,e) in spans) {if(offset<e-s) {time=s+offset;break};offset-=e-s}
                result[index]=time
                before+=weights[k]
            }
        }
        // Keep starts inside the phrase and in reading order.
        var last=cue.startUs
        return result.map {maxOf(last,it.coerceIn(cue.startUs,cue.endUs-1)).also {v ->last=v}}
    }
}
