package com.cutagent.editor.model

import com.cutagent.editor.captions.CaptionCue
import com.cutagent.editor.captions.Captioning
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class CapitalizationTest {
    @Test fun `new captions are capitalized without changing recognition text or timing`() {
        val cue=CaptionCue(SECOND,3*SECOND,"Today it was great game")
        val title=Captioning.titles(listOf(cue),"alternating").single()
        assertTrue(title.capitalize);assertEquals(cue.text,title.text)
        assertEquals("TODAY IT WAS GREAT GAME",title.displayText)
        assertEquals(cue.startUs,title.startUs);assertEquals(cue.endUs,title.endUs)
        assertEquals(cue.text,title.copy(capitalize=false).displayText)
        assertFalse(Captioning.titles(listOf(cue),"box",capitalize=false).single().capitalize)
        val p=Project(titles=listOf(title))
        assertEquals(p,decodeProject(projectJson.encodeToString(Project.serializer(),p)))
    }
    @Test fun `case display is locale independent and old projects preserve original appearance`() {
        val locale=Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals("INDIA STRASSE",Title(text="india straße",endUs=SECOND,capitalize=true).displayText)
        } finally {Locale.setDefault(locale)}
        for(version in 1..11) {
            val p=decodeProject("""{"version":$version,"titles":[{"text":"Old Mixed case","endUs":1000000}]}""")
            assertEquals(15,p.version);assertFalse(p.titles.single().capitalize)
            assertEquals("Old Mixed case",p.titles.single().displayText)
        }
    }
    @Test fun `group style edits preserve words timing positions and unrelated titles including mixed styles on open`() {
        val a=Title(text="First words",endUs=SECOND,captionGroupId="group")
        val b=a.copy(id="second",startUs=SECOND,endUs=2*SECOND,color="#FF0000",font="inter",capitalize=true,x=.2f)
        val manual=Title(text="Manual",endUs=SECOND)
        val other=a.copy(id="other",captionGroupId="other")
        val p=Project(titles=listOf(a,b,manual,other))
        assertEquals(p,CaptionStyleEdits.apply(p,a,a))
        val next=CaptionStyleEdits.apply(p,a,a.copy(capitalize=true))
        assertTrue(next.titles.take(2).all {it.capitalize})
        assertEquals(b,next.titles[1]);assertEquals(manual,next.titles[2]);assertEquals(other,next.titles[3])
        val preset=Captioning.preset(a,"spotlight")
        val styled=CaptionStyleEdits.apply(p,a,preset,preset=true)
        assertTrue(styled.titles.take(2).all {it.wordStyle.pattern=="spotlight" && it.font=="poppins"})
        assertEquals(p.titles.map {it.text},styled.titles.map {it.text})
        assertEquals(p.titles.map {it.startUs to it.endUs},styled.titles.map {it.startUs to it.endUs})
        assertEquals(.2f,styled.titles[1].x,0f);assertEquals(manual,styled.titles[2])
    }
}
