package com.cutagent.editor.model

/** Animations run at layer boundaries, independently from the current playhead. */
object AnimationPreview {
    fun localTime(clip: Clip,presentationTimeUs: Long,project: Project?): Long {
        val start=project?.placements()?.firstOrNull {it.clip.id==clip.id}?.startUs ?:project?.images?.firstOrNull {it.id==clip.id}?.startUs ?:0L
        return (presentationTimeUs-start).coerceIn(0,clip.durationUs)
    }
    fun range(clip: Clip,startUs: Long,exit: Boolean): LayerRange =range(
        Title(startUs=startUs,endUs=startUs+clip.durationUs,entrance=clip.entrance,exit=clip.exit),exit)
    fun range(title: Title,exit: Boolean): LayerRange {
        val duration=title.endUs-title.startUs
        require(duration>0)
        val animation=if(exit) title.exit else title.entrance
        val span=minOf(animation.durationUs,duration/2).coerceAtLeast(1)
        return if(exit) LayerRange(maxOf(title.startUs,title.endUs-span-150_000),title.endUs)
            else LayerRange(title.startUs,minOf(title.endUs,title.startUs+span+350_000))
    }
}
