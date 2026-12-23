package com.cutagent.editor.ui

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w400dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VisualLibraryTest {
    @get:Rule val compose=createComposeRule()
    private fun settle(predicate: ()->Boolean) {compose.waitUntil(8000) {org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();predicate()}}
    private fun start(vm: EditorViewModel) {
        vm.setForeground(false);compose.runOnIdle {vm.create("Visual tools")};settle {vm.row!=null && !vm.busy}
        compose.runOnIdle {vm.addBackground(Background())};settle {vm.project.clips.isNotEmpty() && !vm.busy}
    }
    @Test fun `camera and reveal packs are selectable and retain the active preset when browsing packs`() {
        val models=ViewModelStore();val vm=EditorViewModel(RuntimeEnvironment.getApplication());models.put("vm",vm)
        try {
            start(vm);val left=vm.project.clips.single().id
            compose.runOnIdle {vm.edit(null) {Edits.split(it,left,2*SECOND)}};settle {vm.project.clips.size==2 && !vm.busy}
            compose.setContent {MaterialTheme {Column(Modifier.width(360.dp).height(700.dp)) {
                EditorToolPanel(vm,"Transitions",700.dp,transitionLeft=left,onTab={},onClose={})
            }}}
            compose.onNodeWithText("Camera").performClick()
            compose.onNodeWithText("Push left").performScrollTo().performClick()
            compose.runOnIdle {vm.flushAutoSave()};settle {vm.project.clips.first().transition.preset=="push_left" && !vm.busy}
            compose.onNodeWithText("Reveal").performClick()
            compose.onNodeWithText("Push left selected").assertExists()
            compose.onNodeWithText("Iris").performScrollTo().performClick()
            compose.runOnIdle {vm.flushAutoSave()};settle {vm.project.clips.first().transition.preset=="iris" && !vm.busy}
            compose.runOnIdle {assertEquals(5*SECOND,vm.project.durationUs);assertNull(vm.error)}
        } finally {compose.runOnIdle {models.clear()}}
    }
    @Test fun `overlay mirror and feather mask save live and survive tab switches and reopening`() {
        val models=ViewModelStore();val context=RuntimeEnvironment.getApplication();val vm=EditorViewModel(context);models.put("vm",vm)
        var tool by mutableStateOf("Mirror")
        try {
            start(vm)
            val source=Source(id=newId(),path=File.createTempFile("overlay",".png",context.cacheDir).path,name="Overlay",mime="image/png",durationUs=5*SECOND,width=1080,height=1080,metadataVersion=2)
            runBlocking {vm.store.dao.source(SourceRow(source.id,projectJson.encodeToString(Source.serializer(),source)))}
            compose.runOnIdle {vm.open(vm.row!!.id)};settle {source.id in vm.sources && !vm.busy}
            val layer=ImageLayer(sourceId=source.id,endUs=5*SECOND)
            compose.runOnIdle {vm.edit(null) {it.copy(images=listOf(layer))}};settle {vm.project.images.isNotEmpty() && !vm.busy}
            compose.runOnIdle {vm.selected=layer.id}
            compose.setContent {MaterialTheme {EditorToolPanel(vm,tool,700.dp,onTab={vm.flushAutoSave();tool=it},onClose={})}}
            compose.onNodeWithText("Flip horizontal").performClick()
            compose.runOnIdle {vm.flushAutoSave()};settle {vm.project.images.single().effects.flipX && !vm.busy}
            compose.onNodeWithText("Mask").performScrollTo().performClick()
            compose.onNodeWithText("Diamond").performScrollTo().performClick()
            compose.runOnIdle {vm.flushAutoSave()};settle {vm.project.images.single().mask.shape=="diamond" && !vm.busy}
            compose.onNodeWithText("Style").performScrollTo().performClick()
            compose.runOnIdle {vm.open(vm.row!!.id)};settle {!vm.busy}
            compose.runOnIdle {assertTrue(vm.project.images.single().effects.flipX);assertEquals("diamond",vm.project.images.single().mask.shape);assertNull(vm.error)}
        } finally {compose.runOnIdle {models.clear()}}
    }
    @Test fun `imported font appears under My fonts and can be saved on an editable title`() {
        val models=ViewModelStore();val context=RuntimeEnvironment.getApplication();val vm=EditorViewModel(context);models.put("vm",vm)
        try {
            start(vm);compose.runOnIdle {vm.addTitle()};settle {vm.project.titles.isNotEmpty() && !vm.busy}
            val file=File(context.cacheDir,"My Brand.ttf")
            context.assets.open("fonts/Poppins-Regular.ttf").use {input ->file.outputStream().use {input.copyTo(it)}}
            compose.runOnIdle {vm.importFont(Uri.fromFile(file)) {}}
            settle {(vm.importedFonts.isNotEmpty() || vm.error!=null) && !vm.busy}
            assertNull(vm.error)
            compose.setContent {MaterialTheme {EditorToolPanel(vm,"Style",700.dp,onTab={},onClose={})}}
            compose.onNodeWithText("+ Add custom font · TTF / OTF").performScrollTo().assertIsEnabled()
            compose.onNodeWithText("My Brand").performScrollTo().performClick()
            compose.runOnIdle {vm.flushAutoSave()};settle {TextStyle.customFont(vm.project.titles.single().font) && !vm.busy}
            compose.runOnIdle {vm.open(vm.row!!.id)};settle {!vm.busy}
            compose.runOnIdle {assertEquals(vm.importedFonts.single().id,vm.project.titles.single().font);assertNull(vm.error)}
        } finally {compose.runOnIdle {models.clear()}}
    }
    @Test fun `font categories expose new families and selection survives reopening`() {
        val models=ViewModelStore();val vm=EditorViewModel(RuntimeEnvironment.getApplication());models.put("vm",vm)
        try {
            start(vm);compose.runOnIdle {vm.addTitle()};settle {vm.project.titles.isNotEmpty() && !vm.busy}
            compose.setContent {MaterialTheme {EditorToolPanel(vm,"Style",700.dp,onTab={},onClose={})}}
            compose.onNodeWithText("Modern").performScrollTo().performClick()
            compose.onNodeWithTag("bundled-fonts").performScrollToNode(hasText("Space Grotesk"))
            compose.onNodeWithText("Space Grotesk").performClick()
            compose.runOnIdle {vm.flushAutoSave()};settle {vm.project.titles.single().font=="space_grotesk" && !vm.busy}
            compose.runOnIdle {vm.open(vm.row!!.id)};settle {!vm.busy}
            compose.runOnIdle {vm.selected=vm.project.titles.single().id}
            compose.onNodeWithText("Font · Space Grotesk").assertExists()
            compose.onNodeWithText("+ Add custom font · TTF / OTF").performScrollTo().assertIsEnabled()
            compose.runOnIdle {assertEquals("space_grotesk",vm.project.titles.single().font);assertNull(vm.error)}
        } finally {compose.runOnIdle {models.clear()}}
    }
}
