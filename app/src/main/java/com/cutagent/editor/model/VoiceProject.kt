package com.cutagent.editor.model

/** A voice video starts as the recording over a plain clip of the same length: captions and AI graphics both work
 * from it, and the imported edit replaces it with the generated picture. */
object VoiceProject {
    private val ground=Background(color="#17191D")
    fun start(voice: Source): Project {
        require(voice.hasAudio) {"That file has no audio"}
        val blank=Backgrounds.append(Project(),ground)
        val sized=Backgrounds.resize(blank,blank.clips.first().id,voice.durationUs)
        return sized.copy(music=listOf(Music(sourceId=voice.id,endUs=voice.durationUs,volume=1f)))
    }
}
