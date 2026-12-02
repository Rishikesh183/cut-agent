package com.cutagent.editor.model

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class TimelineFormatTest {
    private val root=generateSequence(File(requireNotNull(System.getProperty("user.dir"))).canonicalFile) {it.parentFile}
        .first {File(it,"docs/examples/native-timeline.json").isFile}

    @Test fun `documented native example validates and round trips with matching assets and placements`() {
        val project=decodeProject(File(root,"docs/examples/native-timeline.json").readText())
        val sources=projectJson.decodeFromString(ListSerializer(Source.serializer()),
            File(root,"docs/examples/native-assets.json").readText()).associateBy {it.id}
        Validator.validate(project,sources)
        assertEquals("cutagent-native",project.format);assertEquals(15,project.version)
        assertEquals(10*SECOND,project.durationUs)
        assertEquals(listOf(0L,5*SECOND),project.placements().map {it.startUs})
        assertEquals("clip-02",project.clips.first().transition.rightId)
        val audio=project.music.single()
        assertTrue(audio.inUs+audio.endUs-audio.startUs<=sources.getValue(audio.sourceId).durationUs)
        assertEquals(project,decodeProject(projectJson.encodeToString(Project.serializer(),project)))
        assertEquals(CanvasDimensions(1080,1920),CanvasSize.resolve(project,sources))
    }

    @Test fun `native decoder rejects external audio and assets wrapper keys`() {
        val json=File(root,"docs/examples/native-timeline.json").readText()
        val base=projectJson.parseToJsonElement(json).jsonObject
        for(key in listOf("audio","assets")) {
            val changed=kotlinx.serialization.json.JsonObject(base+(key to kotlinx.serialization.json.JsonArray(emptyList())))
            assertTrue(runCatching {decodeProject(changed.toString())}.isFailure)
        }
    }
    @Test fun `published library example validates against the actual native models`() {
        val p=decodeProject(File(root,"docs/examples/native-library.json").readText())
        val sources=projectJson.decodeFromString(ListSerializer(Source.serializer()),File(root,"docs/examples/native-assets.json").readText()).associateBy {it.id}
        Validator.validate(p,sources)
        assertEquals(15,p.version);assertEquals(10*SECOND,p.durationUs)
        assertEquals(1,PhotoCrossfades.overlays(p,sources).size)
        assertEquals(2,p.clips.first().pointEffects.size)
        assertEquals("blur",p.output.fillMode)
        assertEquals("123 runs",TextCounters.final(p.titles.first {it.id=="stat"}).text)
        assertEquals(p,decodeProject(projectJson.encodeToString(Project.serializer(),p)))
    }
}
