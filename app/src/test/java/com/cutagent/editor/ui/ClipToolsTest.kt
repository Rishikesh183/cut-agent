package com.cutagent.editor.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.model.*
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
class ClipToolsTest {
    @get:Rule val compose=createComposeRule()
    private fun waitFor(predicate: ()->Boolean) {compose.waitUntil(8000) {org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();predicate()}}
    private fun setup(vm: EditorViewModel) {
        vm.setForeground(false);compose.runOnIdle {vm.create("Clip controls")};waitFor {vm.row!=null && !vm.busy}
        compose.runOnIdle {vm.addBackground(Background())};waitFor {vm.project.clips.isNotEmpty() && !vm.busy}
    }
    @Test fun `color and mask update the live clip before closing and clip settings have no duplicated tools`() {
        val models=ViewModelStore();val vm=EditorViewModel(RuntimeEnvironment.getApplication());models.put("vm",vm)
        var tool by mutableStateOf("Color")
        try {
            setup(vm)
            val id=vm.project.clips.first().id
            compose.setContent {MaterialTheme {Box(Modifier.width(360.dp).height(600.dp)) {
                EditorToolPanel(vm,tool,600.dp,onTab={vm.flushAutoSave();tool=it},onClose={error("Must not close to apply")})
            }}}
            compose.onNodeWithText("Vivid").performClick()
            waitFor {vm.clipPreview(id)?.effects?.saturation==1.4f}
            compose.onNodeWithText("Set the mood").assertExists()
            compose.onNodeWithText("Mask").performScrollTo().performClick()
            compose.onNodeWithText("Circle").performClick()
            waitFor {vm.clipPreview(id)?.mask?.shape=="circle"}
            compose.onNodeWithText("Shape mask").assertExists()
            compose.runOnIdle {vm.flushAutoSave();tool="Animations"}
            waitFor {!vm.busy && vm.project.clips.first().mask.shape=="circle"}
            compose.onNodeWithText("Clip animations").assertExists()
            compose.onNodeWithText("Entrance").assertExists();compose.onNodeWithText("Exit").assertExists()
            compose.onNodeWithText("Canvas").assertDoesNotExist();compose.onNodeWithText("Crop").assertDoesNotExist()
            compose.runOnIdle {tool="Background"}
            compose.onNodeWithText("Entrance").assertDoesNotExist();compose.onNodeWithText("Exit").assertDoesNotExist()
            compose.onNodeWithText("Canvas").assertDoesNotExist();compose.onNodeWithText("Crop").assertDoesNotExist()
            compose.runOnIdle {assertNull(vm.error);assertEquals(1.4f,vm.project.clips.first().effects.saturation,0f)}
        } finally {compose.runOnIdle {models.clear()}}
    }
    @Test fun `split timeline join plus opens a transition picker and saves the chosen effect`() {
        val models=ViewModelStore();val vm=EditorViewModel(RuntimeEnvironment.getApplication());models.put("vm",vm)
        try {
            setup(vm)
            val id=vm.project.clips.first().id
            compose.runOnIdle {vm.edit(null) {Edits.split(it,id,2*SECOND)}};waitFor {vm.project.clips.size==2 && !vm.busy}
            compose.runOnIdle {vm.selected=vm.project.clips.last().id;vm.seek(2*SECOND)}
            compose.setContent {MaterialTheme {Box(Modifier.width(360.dp).height(900.dp)) {Editor(vm)}}}
            compose.onNodeWithContentDescription("Add transition between clips 1 and 2").performScrollTo().performClick()
            compose.onNodeWithText("Between clips").assertExists()
            compose.onNodeWithText("Flash white").performScrollTo().performClick()
            waitFor {vm.clipPreview(id)?.transition?.preset=="flash_white"}
            compose.runOnIdle {vm.flushAutoSave()};waitFor {vm.project.clips.first().transition.preset=="flash_white" && !vm.busy}
            compose.runOnIdle {assertEquals(5*SECOND,vm.project.durationUs);assertNull(vm.error)}
        } finally {compose.runOnIdle {models.clear()}}
    }
}
