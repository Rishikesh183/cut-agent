package com.cutagent.editor.captions

import com.cutagent.editor.model.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class CaptionFilesTest {
    @Test fun `caption downloads stay unavailable for empty projects and ordinary manual text`() {
        assertTrue(CaptionFiles.sets(Project(),null,"p").isEmpty())
        assertTrue(CaptionFiles.sets(Project(titles=listOf(Title(text="Manual",endUs=SECOND))),null,"p").isEmpty())
        val review=CaptionReview("other",1,listOf(CaptionCue(0,SECOND,"Other project")),emptyList(),0)
        assertTrue(CaptionFiles.sets(Project(),review,"p").isEmpty())
    }
    @Test fun `generation enables review download before insertion and saved edits survive reopen`() {
        val review=CaptionReview("p",1,listOf(CaptionCue(SECOND,2*SECOND,"Generated words")),listOf("test"),0)
        val available=CaptionFiles.sets(Project(),review,"p")
        assertEquals("review",available.single().id);assertEquals(review.cues,available.single().cues)
        val title=Title(text="Edited words",startUs=3*SECOND,endUs=4*SECOND,captionGroupId="a",capitalize=true)
        val other=title.copy(id="other",text="Other group",captionGroupId="b",capitalize=false)
        val p=Project(titles=listOf(title,other,Title(text="Exclude manual",endUs=SECOND)))
        val saved=decodeProject(projectJson.encodeToString(Project.serializer(),p))
        val sets=CaptionFiles.sets(saved,null,"p")
        assertEquals(3,sets.size)
        assertEquals(listOf("EDITED WORDS","Other group"),sets.first().cues.map {it.text})
        assertEquals(3*SECOND,sets.first {it.id=="group:a"}.cues.single().startUs)
        assertEquals(p,saved)
    }
    @Test fun `SRT orders cues preserves Unicode and project gaps and prevents empty or zero length entries`() {
        val old=Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar"))
            val cues=listOf(CaptionCue(3_661_002_001L,3_661_002_100L," \r\nHello\r\n\r\nతెలుగు 🎉  "),CaptionCue(1_234_567,2_345_001,"First"))
            val srt=CaptionFiles.encode(cues,"srt").toString(Charsets.UTF_8)
            assertEquals("1\n00:00:01,234 --> 00:00:02,346\nFirst\n\n2\n01:01:01,002 --> 01:01:01,003\nHello\nతెలుగు 🎉\n\n",srt)
            val text=CaptionFiles.encode(cues,"txt").toString(Charsets.UTF_8)
            assertEquals("First\nHello\nతెలుగు 🎉\n",text)
            assertFalse(text.contains("-->"))
        } finally {Locale.setDefault(old)}
        assertTrue(runCatching {CaptionFiles.encode(emptyList(),"srt")}.isFailure)
        assertTrue(runCatching {CaptionFiles.encode(listOf(CaptionCue(SECOND,0,"Bad")),"srt")}.isFailure)
        assertTrue(runCatching {CaptionFiles.encode(listOf(CaptionCue(0,SECOND,"Word")),"json")}.isFailure)
    }
}
