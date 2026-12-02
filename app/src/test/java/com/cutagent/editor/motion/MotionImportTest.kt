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
