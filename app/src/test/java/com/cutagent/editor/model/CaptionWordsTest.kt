package com.cutagent.editor.model

import com.cutagent.editor.captions.*
import org.junit.Assert.*
import org.junit.Test

class CaptionWordsTest {
    @Test fun `presets use bold Poppins and a quick pop with independently editable colors`() {
        for(style in listOf("alternating","spotlight")) {
            val titles=Captioning.titles(listOf(CaptionCue(0,3*SECOND,"Today it was great game")),style,
                color="#E7F0FF",wordStyle=CaptionWordStyle(pattern=style,secondaryColor="#39E5CE",highlightColor="#3159BD"))
            val title=titles.single()
            assertTrue(title.bold);assertEquals("poppins",title.font);assertEquals("pop",title.entrance.preset)
            assertEquals(style,title.wordStyle.pattern);assertEquals("#E7F0FF",title.color)
            assertEquals("#39E5CE",title.wordStyle.secondaryColor);assertEquals("#3159BD",title.wordStyle.highlightColor)
            val p=Project(clips=listOf(Clip(outUs=3*SECOND,background=Background())),titles=titles)
            Validator.validate(p,emptyMap());assertEquals(p,decodeProject(projectJson.encodeToString(Project.serializer(),p)))
        }
    }
    @Test fun `word highlights use absolute time preserve punctuation and can seek backwards`() {
        val title=Title(text="  Today,\nit was great game!  ",startUs=2*SECOND,endUs=14*SECOND,
            wordStyle=CaptionWordStyle(pattern="spotlight"))
        val words=CaptionWords.words(title.text)
        assertEquals(listOf("Today,","it","was","great","game!"),words.map {title.text.substring(it.start,it.end)})
        assertEquals(-1,CaptionWords.active(title,2*SECOND-1,words))
        assertEquals(0,CaptionWords.active(title,2*SECOND,words))
        assertEquals(4,CaptionWords.active(title,14*SECOND-1,words))
        assertEquals(-1,CaptionWords.active(title,14*SECOND,words))
        val exact=title.copy(text="aa bb cc dd ee",startUs=SECOND,endUs=6*SECOND)
        val tokens=CaptionWords.words(exact.text)
        assertEquals(listOf(0,1,2,3,4,0),listOf(SECOND,2*SECOND,3*SECOND,4*SECOND,5*SECOND,SECOND).map {CaptionWords.active(exact,it,tokens)})
        assertEquals(-1,CaptionWords.active(exact.copy(wordStyle=CaptionWordStyle(pattern="alternating")),SECOND,tokens))
    }
    @Test fun `v9 captions keep old colors and typing while v10 defaults are neutral`() {
        val old=decodeProject("""{"version":9,"titles":[{"text":"Old words","endUs":1000000,"color":"#AAFFEE","entrance":{"preset":"typewriter","durationUs":200000},"captionGroupId":"old"}]}""")
        assertEquals(15,old.version)
        assertEquals(CaptionWordStyle(),old.titles.single().wordStyle)
        assertEquals("#AAFFEE",old.titles.single().color);assertEquals("typewriter",old.titles.single().entrance.preset)
        assertTrue(runCatching {decodeProject("""{"version":16}""")}.isFailure)
    }
    @Test fun `invalid word styling cannot enter project storage`() {
        val styles=listOf(CaptionWordStyle(pattern="unknown"),CaptionWordStyle(secondaryColor="yellow"),
            CaptionWordStyle(highlightColor="bad"),CaptionWordStyle(emphasisScale=Float.NaN),
            CaptionWordStyle(emphasisScale=2f),CaptionWordStyle(padding=-1f),CaptionWordStyle(cornerRadius=25f))
        styles.forEach {assertTrue(runCatching {CaptionWords.validate(it)}.isFailure)}
    }
}
