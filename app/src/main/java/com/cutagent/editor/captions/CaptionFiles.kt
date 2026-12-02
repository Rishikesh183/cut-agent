package com.cutagent.editor.captions

import com.cutagent.editor.model.*
import java.util.Locale

data class CaptionFileSet(val id: String,val label: String,val cues: List<CaptionCue>)

/** Download only recognized captions, never unrelated manual titles or credentials. */
object CaptionFiles {
    fun sets(p: Project,review: CaptionReview?,projectId: String?): List<CaptionFileSet> =buildList {
        review?.takeIf {it.projectId==projectId}?.let {value ->
            val cues=value.cues.filter {it.text.isNotBlank()}
            if(cues.isNotEmpty()) add(CaptionFileSet("review","Generated review",cues))
        }
        val titles=p.titles.filter {it.captionGroupId.isNotEmpty() && it.text.isNotBlank()}
        if(titles.isNotEmpty()) {
            fun cues(items: List<Title>)=items.map {CaptionCue(it.startUs,it.endUs,it.displayText)}
            add(CaptionFileSet("saved","All saved captions",cues(titles)))
            val groups=titles.groupBy {it.captionGroupId}
            if(groups.size>1) groups.entries.forEachIndexed {index,(id,group) ->
                add(CaptionFileSet("group:$id","Caption group ${index+1}",cues(group)))
            }
        }
    }
    fun encode(cues: List<CaptionCue>,format: String): ByteArray {
        require(format in listOf("srt","txt")) {"Choose SRT or text captions"}
        val entries=cues.filter {it.text.isNotBlank()}.sortedWith(compareBy<CaptionCue> {it.startUs}.thenBy {it.endUs})
        require(entries.isNotEmpty()) {"Generate captions first"}
        fun text(value: String)=value.replace("\r\n","\n").replace('\r','\n').lineSequence().map {it.trim()}.filter {it.isNotEmpty()}.joinToString("\n")
        val result=if(format=="txt") entries.joinToString("\n",postfix="\n") {text(it.text)} else entries.mapIndexed {index,cue ->
            require(cue.startUs>=0 && cue.endUs>cue.startUs) {"Caption timing is invalid"}
            val start=cue.startUs/1000
            val end=maxOf(start+1,cue.endUs/1000+if(cue.endUs%1000==0L) 0 else 1)
            "${index+1}\n${timestamp(start)} --> ${timestamp(end)}\n${text(cue.text)}\n\n"
        }.joinToString("")
        return result.toByteArray(Charsets.UTF_8)
    }
    private fun timestamp(ms: Long)=String.format(Locale.ROOT,"%02d:%02d:%02d,%03d",ms/3_600_000,(ms/60_000)%60,(ms/1000)%60,ms%1000)
}
