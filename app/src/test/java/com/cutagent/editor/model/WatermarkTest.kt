package com.cutagent.editor.model

import org.junit.Assert.*
import org.junit.Test

class WatermarkTest {
    @Test fun disabledAndOldProjectsStayUnbranded() {
        assertNull(Output().watermarkTitle(SECOND))
        assertNull(Output(watermark="  ").watermarkTitle(SECOND))
    }
    @Test fun markSurvivesSaveAndCoversTheEditedDuration() {
        val p=Project(output=Output(watermark="My Cricket"))
        val restored=decodeProject(projectJson.encodeToString(Project.serializer(),p))
        val mark=requireNotNull(restored.output.watermarkTitle(7*SECOND))
        assertEquals("My Cricket",mark.text)
        assertEquals(0L,mark.startUs)
        assertEquals(7*SECOND,mark.endUs)
        assertTrue(restored.titles.isEmpty())
    }
}
