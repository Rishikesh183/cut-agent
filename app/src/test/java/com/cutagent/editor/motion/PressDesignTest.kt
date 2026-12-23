package com.cutagent.editor.motion

import org.junit.Assert.*
import org.junit.Test

class PressDesignTest {
    @Test fun editorialChoicesSurviveEditsAndOldDesignsDefaultToClassic() {
        val old=motionJson.decodeFromString(PressDesign.serializer(),"""{"layout":"news"}""")
        assertEquals("classic",old.variant)
        for(layout in PressDesign.layouts) {
            val result=old.copy(layout=layout,variant="alternate",headline="Update").copy(credit="Club")
            assertEquals(result,motionJson.decodeFromString(PressDesign.serializer(),result.encode()))
        }
    }

    @Test fun oldJobsAndNewCoversDecode() {
        assertNull(motionJson.decodeFromString(MotionSeo.serializer(),"""{"youtube":{"title":"Title"}}""").thumbnail)
        val result=motionJson.decodeFromString(MotionJob.serializer(),
            """{"id":"a","status":"rendered","seo":{"thumbnail":{"layout":"split","theme":"navy","ratio":"9:16","hasPhoto":true,"headline":"India","slot":"india"}}}""")
        val design=requireNotNull(result.seo?.thumbnail)
        assertTrue(design.hasPhoto)
        assertEquals("9:16",design.ratio)
        assertEquals(design,motionJson.decodeFromString(PressDesign.serializer(),design.encode()))
    }

    @Test fun quoteAndRosterHaveRequiredFields() {
        val quote=PressDesign(layout="quote",headline="Captain",detail="We can chase this.")
        assertNotNull(quote.issue())
        assertNull(quote.copy(credit="Captain").issue())
        val squad=PressDesign(layout="squad",headline="Australia",names=List(15) {"Name $it"})
        assertNull(squad.issue())
        assertNotNull(squad.copy(layout="news").issue())
        assertNotNull(squad.copy(names=List(25) {"Name $it"}).issue())
    }
}
