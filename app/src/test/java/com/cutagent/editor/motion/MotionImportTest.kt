package com.cutagent.editor.motion

import com.cutagent.editor.data.Store
import com.cutagent.editor.model.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** Imports a real bundle produced by the PC server (skipped when the sample bundle is absent). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],manifest=Config.NONE)
class MotionImportTest {
    @Test fun `daily cricket bundles keep editable headlines and photos in both formats`()=runBlocking {
        val folder=System.getenv("DAILY_EXPORTS")
        assumeTrue("set DAILY_EXPORTS to the five-story sample export directory",folder!=null)
        val app=RuntimeEnvironment.getApplication()
        val store=Store.get(app)
        for (format in listOf("portrait","landscape")) {
            val file=File(folder,"dailytest-$format.zip")
            val id=MotionBundle.import(app,store,file,"Daily $format")
            val project=decodeProject(requireNotNull(store.dao.project(id)).json)
            Validator.validate(project,store.sources())
            val titles=project.titles.filter { it.id.startsWith("sg-news-") }
            assertTrue(titles.any { it.text=="05 / 05" })
            assertEquals(5,titles.count { it.id.endsWith("-detail") })
            assertEquals(4,project.images.count { it.id.endsWith("-shot") })
        }
    }

    @Test fun `native editions import with one camera stream and editable reveals`()=runBlocking {
        val folder=System.getenv("MOTION_EDITIONS")
        assumeTrue("set MOTION_EDITIONS to the directory with both sample exports",folder!=null)
        val app=RuntimeEnvironment.getApplication()
        val store=Store.get(app)
        for((style,title) in listOf("match-desk" to "sg-value1-", "long-read" to "sg-turn-")) {
            val id=MotionBundle.import(app,store,File(folder,"$style-portrait.zip"),style)
            val project=decodeProject(requireNotNull(store.dao.project(id)).json)
            val sources=store.sources()
            Validator.validate(project,sources)
            assertEquals(1,project.clips.map {it.sourceId}.distinct().size)
            assertTrue(project.images.all {sources.getValue(it.sourceId).image})
            assertTrue(project.images.any {it.id=="stage-bg"})
            assertTrue(project.titles.any {it.id.startsWith(title) && it.startUs>0L})
        }
    }

    @Test fun `server bundle imports with graphics on the main track`()=runBlocking {
        val path=System.getProperty("motionBundle") ?: System.getenv("MOTION_BUNDLE")
        assumeTrue("set MOTION_BUNDLE to a server export zip",path!=null && File(path).exists())
        val app=RuntimeEnvironment.getApplication()
        val store=Store.get(app)
        val id=MotionBundle.import(app,store,File(path!!),"Imported")
        val project=decodeProject(requireNotNull(store.dao.project(id)).json)
        val sources=store.sources()
        Validator.validate(project,sources)
        val clipSources=project.clips.map {sources.getValue(it.sourceId)}
        clipSources.forEach {println("clip ${it.name} ${it.mime} ${it.width}x${it.height} audio=${it.hasAudio} ${File(it.path).length()} bytes")}
        val face=clipSources.first()
        assertTrue("graphics present",clipSources.any {it.id!=face.id && !it.hasAudio && it.mime.startsWith("video/")})
        assertTrue("all media copied",clipSources.all {File(it.path).length()>0})
        println("titles=${project.titles.size} images=${project.images.size} music=${project.music.size}")
    }
}
