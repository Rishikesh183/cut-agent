package com.cutagent.editor.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.captions.*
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w400dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CaptionDownloadsTest {
    @get:Rule val compose=createComposeRule()
    private fun settle(predicate: ()->Boolean) {compose.waitUntil(8000) {org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();predicate()}}
    @Test fun `audio download needs no provider key and caption download unlocks only for generated saved captions`() {
        val models=ViewModelStore();val vm=EditorViewModel(RuntimeEnvironment.getApplication());models.put("vm",vm)
        var tool by mutableStateOf("Downloads")
        val context=RuntimeEnvironment.getApplication()
        val source=Source(newId(),java.io.File.createTempFile("speech", ".mp4",context.cacheDir).path,"Speech","video/mp4",5*SECOND,1920,1080,hasAudio=true,metadataVersion=2)
        try {
            vm.setForeground(false)
            compose.runOnIdle {vm.create("Download controls")};settle {vm.row!=null && !vm.busy}
            runBlocking {
                vm.store.dao.source(SourceRow(source.id,projectJson.encodeToString(Source.serializer(),source)))
                val row=vm.row!!
                vm.store.commit(row.id,row.revision,Project(clips=listOf(Clip(sourceId=source.id,outUs=5*SECOND))))
            }
            compose.runOnIdle {vm.open(vm.row!!.id)};settle {vm.sources.containsKey(source.id) && !vm.busy}
            compose.setContent {MaterialTheme {Box(Modifier.width(360.dp).height(700.dp)) {
                EditorToolPanel(vm,tool,700.dp,onTab={tool=it},onClose={})
            }}}
            compose.onNodeWithText("Download audio").assertIsEnabled()
            compose.onNodeWithText("Download captions").assertIsNotEnabled()
            compose.onNodeWithText("Generate captions first to enable caption download.").assertExists()
            compose.runOnIdle {vm.edit(null) {it.copy(titles=listOf(Title(text="Manual words",endUs=SECOND)))}}
            settle {!vm.busy && vm.project.titles.isNotEmpty()}
            compose.onNodeWithText("Download captions").assertIsNotEnabled()
            val captions=Captioning.titles(listOf(CaptionCue(0,SECOND,"Recognized words")),"box")
            compose.runOnIdle {vm.edit(null) {it.copy(titles=it.titles+captions)}}
            settle {!vm.busy && vm.canDownloadCaptions}
            compose.onNodeWithText("Download captions").assertIsEnabled()
            compose.onNodeWithText("TXT · text only").performScrollTo().performClick()
            compose.runOnIdle {assertEquals("txt",vm.captionDownloadFormat);assertNull(vm.error)}
        } finally {compose.runOnIdle {models.clear()}}
    }
}
