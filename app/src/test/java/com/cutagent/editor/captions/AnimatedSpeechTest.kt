package com.cutagent.editor.captions

import com.cutagent.editor.model.*
import org.junit.Assert.*
import org.junit.Test

class AnimatedSpeechTest {
    @Test fun markAndTimingUseActualWords() {
        assertEquals(1,CaptionWords.mark("November 52 winners"))
        assertEquals(2,CaptionWords.mark("bat and run"))
        val t=Title(text="hit six",endUs=SECOND,wordStyle=CaptionWordStyle("signal_type"),wordStartsUs=listOf(100000,400000))
        fun visible(title: Title,time: Long): Int {
            val w=CaptionWords.words(title.text)
            return CaptionWords.frame(title,time,w,CaptionWords.active(title,time,w),TextReveal.boundaries(title.text)).visible
        }
        assertEquals(0,visible(t,99999))
        assertEquals(1,visible(t,100000))
        assertEquals(3,visible(t,399999))
        assertEquals(5,visible(t,400000))
        assertEquals(7,visible(t,950000))
        assertEquals(1,visible(t.copy(text="i love runs"),50000))
    }

    @Test fun groupsKeepCutsUnitsAndPauses() {
        val cues=listOf(CaptionCue(0,2*SECOND,"Go now. Hit 52 runs",listOf(0,200000,450000,620000,850000)),
            CaptionCue(3*SECOND,5*SECOND,"A pause",listOf(3000000,4000000)))
        val out=Captioning.groups(cues,"punch")
        assertEquals(listOf("Go now.","Hit 52 runs","A","pause"),out.map {it.text})
        assertEquals(cues.flatMap {it.words},out.flatMap {it.words})
        assertEquals(450000L,out.first().endUs)
    }

    @Test fun customCaptionsSurvivePresetChanges() {
        val a=Title(text="Go",captionGroupId="g",endUs=SECOND)
        val b=CaptionStyleEdits.individual(a,a.copy(id="b",font="mono"))
        val project=CaptionStyleEdits.apply(Project(titles=listOf(a,b)),a,Captioning.preset(a,"punch"),true)
        assertEquals(b,project.titles.last())
        assertEquals("punch",project.titles.first().wordStyle.pattern)
    }
}
