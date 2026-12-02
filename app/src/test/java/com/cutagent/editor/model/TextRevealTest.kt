package com.cutagent.editor.model

import org.junit.Assert.*
import org.junit.Test

class TextRevealTest {
    @Test fun `typing is linear at the cue boundary completes quickly and leaves reading time`() {
        val title=Title(text="Hello",startUs=SECOND,endUs=3*SECOND,entrance=Animation("typewriter",300_000))
        val ends=TextReveal.boundaries(title.text)
        assertEquals(0,TextReveal.visibleEnd(title,SECOND-1,ends))
        assertEquals(1,TextReveal.visibleEnd(title,SECOND,ends))
        assertEquals(3,TextReveal.visibleEnd(title,SECOND+150_000,ends))
        assertEquals(5,TextReveal.visibleEnd(title,SECOND+300_000,ends))
        assertEquals(5,TextReveal.visibleEnd(title,3*SECOND-1,ends))
        assertEquals(0,TextReveal.visibleEnd(title,3*SECOND,ends))
        val brief=title.copy(endUs=SECOND+100_000)
        assertEquals(5,TextReveal.visibleEnd(brief,SECOND+50_000,ends))
        assertEquals(5,TextReveal.visibleEnd(title.copy(entrance=Animation()),SECOND,ends))
    }
    @Test fun `typing boundaries preserve surrogate emoji and combining accents`() {
        val text="A🥹e\u0301!"
        assertArrayEquals(intArrayOf(1,3,5,6),TextReveal.boundaries(text))
        val title=Title(text=text,endUs=SECOND,entrance=Animation("typewriter"))
        val ends=TextReveal.boundaries(text)
        for(time in 0L..400_000L step 10_000L) {
            assertTrue(TextReveal.visibleEnd(title,time,ends) in ends)
        }
    }
    @Test fun `typewriter persists only as a text entrance and old manual text stays unchanged`() {
        val title=Title(text="Text",endUs=SECOND,entrance=Animation("typewriter"))
        val project=Project(clips=listOf(Clip(outUs=SECOND,background=Background())),titles=listOf(title))
        Validator.validate(project,emptyMap())
        assertEquals(project,decodeProject(projectJson.encodeToString(Project.serializer(),project)))
        assertTrue(runCatching {Validator.validate(project.copy(titles=listOf(title.copy(exit=Animation("typewriter")))),emptyMap())}.isFailure)
        assertTrue(runCatching {Validator.validate(project.copy(clips=listOf(project.clips.single().copy(entrance=Animation("typewriter")))),emptyMap())}.isFailure)
        assertEquals("none",decodeProject("""{"version":9,"titles":[{"text":"Keep me","endUs":1000000}]}""").titles.single().entrance.preset)
    }
}
