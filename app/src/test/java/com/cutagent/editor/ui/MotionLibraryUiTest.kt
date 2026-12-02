package com.cutagent.editor.ui

import android.os.Looper
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.data.SourceRow
import com.cutagent.editor.model.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w400dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MotionLibraryUiTest {
    @get:Rule val compose=createComposeRule()
    private fun settle(predicate: ()->Boolean)=compose.waitUntil(8000) {Shadows.shadowOf(Looper.getMainLooper()).idle();predicate()}
    private fun start(vm: EditorViewModel) {
        vm.setForeground(false);compose.runOnIdle {vm.create("Motion library")};settle {vm.row!=null && !vm.busy}
        compose.runOnIdle {vm.addBackground(Background())};settle {vm.project.clips.isNotEmpty() && !vm.busy}
    }

    @Test fun `fade keys point effects and blur fill are reachable and persist through tab changes`() {
        val models=ViewModelStore();val vm=EditorViewModel(RuntimeEnvironment.getApplication());models.put("vm",vm)
        var tool by mutableStateOf("Motion")
        try {
            start(vm)
            compose.setContent {MaterialTheme {EditorToolPanel(vm,tool,700.dp,onTab={vm.flushAutoSave();tool=it},onClose={})}}
            compose.onNodeWithText("Add fade in / out keys").performScrollTo().performClick()
            settle {vm.project.clips.single().keys.size==4 && !vm.busy}
            compose.runOnIdle {assertEquals(0f,vm.project.clips.single().keys.first().opacity,0f)}
            compose.onNodeWithText("Point FX").performScrollTo().performClick()
            compose.onNodeWithText("Add point effect").performScrollTo().performClick()
            settle {vm.project.clips.single().pointEffects.size==1 && !vm.busy}
            compose.runOnIdle {vm.flushAutoSave();tool="Canvas"}
            compose.onNodeWithText("Blurred video").performScrollTo().performClick()
            compose.runOnIdle {vm.flushAutoSave()};settle {vm.project.output.fillMode=="blur" && !vm.busy}
            compose.runOnIdle {vm.open(vm.row!!.id)};settle {!vm.busy}
            compose.runOnIdle {assertEquals(4,vm.project.clips.single().keys.size);assertEquals(1,vm.project.clips.single().pointEffects.size);assertEquals("blur",vm.project.output.fillMode);assertNull(vm.error)}
        } finally {compose.runOnIdle {models.clear()}}
    }

    @Test fun `polaroid overlay frame saves automatically and new motion tab supports Back easing`() {
        val models=ViewModelStore();val context=RuntimeEnvironment.getApplication();val vm=EditorViewModel(context);models.put("vm",vm)
        var tool by mutableStateOf("Frame")
        try {
            start(vm)
            val source=Source(id=newId(),path=File.createTempFile("photo",".png",context.cacheDir).path,name="Photo",mime="image/png",durationUs=5*SECOND,width=1080,height=1080,metadataVersion=2)
            runBlocking {vm.store.dao.source(SourceRow(source.id,projectJson.encodeToString(Source.serializer(),source)))}
            compose.runOnIdle {vm.open(vm.row!!.id)};settle {source.id in vm.sources && !vm.busy}
            val layer=ImageLayer(sourceId=source.id,endUs=5*SECOND)
            compose.runOnIdle {vm.edit(null) {it.copy(images=listOf(layer))}};settle {vm.project.images.isNotEmpty() && !vm.busy}
            compose.runOnIdle {vm.selected=layer.id}
            compose.setContent {MaterialTheme {EditorToolPanel(vm,tool,700.dp,onTab={vm.flushAutoSave();tool=it},onClose={})}}
            compose.onNodeWithText("Polaroid").performScrollTo().performClick()
            compose.runOnIdle {vm.flushAutoSave()};settle {vm.project.images.single().frame==PhotoFrames.polaroid && !vm.busy}
            compose.onNodeWithText("Motion").performScrollTo().performClick()
            compose.onNodeWithText("Back out").performScrollTo().performClick()
            compose.onNodeWithText("Add / update key").performScrollTo().performClick()
            settle {vm.project.images.single().keys.isNotEmpty() && !vm.busy}
            compose.runOnIdle {assertEquals("back_out",vm.project.images.single().keys.single().easing);assertEquals(PhotoFrames.polaroid,vm.project.images.single().frame);assertNull(vm.error)}
        } finally {compose.runOnIdle {models.clear()}}
    }

    @Test fun `count up can be chosen and edited in the existing text effects panel`() {
        val models=ViewModelStore();val vm=EditorViewModel(RuntimeEnvironment.getApplication());models.put("vm",vm)
        try {
            start(vm);compose.runOnIdle {vm.addTitle()};settle {vm.project.titles.isNotEmpty() && !vm.busy}
            compose.setContent {MaterialTheme {EditorToolPanel(vm,"Effects",700.dp,onTab={},onClose={})}}
            compose.onNodeWithText("Count up").performScrollTo().performClick()
            compose.onNode(hasSetTextAction() and hasText("Count to")).performScrollTo().performTextReplacement("250")
            compose.runOnIdle {vm.flushAutoSave()};settle {vm.project.titles.single().counter.to==250.0 && !vm.busy}
            compose.runOnIdle {assertEquals("count_up",vm.project.titles.single().entrance.preset);assertEquals("250",TextCounters.final(vm.project.titles.single()).text);assertNull(vm.error)}
        } finally {compose.runOnIdle {models.clear()}}
    }
}
