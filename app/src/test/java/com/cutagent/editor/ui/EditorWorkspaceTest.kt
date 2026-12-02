package com.cutagent.editor.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.model.Background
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
class EditorWorkspaceTest {
    @get:Rule val compose=createComposeRule()
    @Test fun `keyboard floats controls over a fixed video without resizing preview and caret survives`() {
        val height=740.dp
        var keyboard by mutableStateOf(false)
        var keyboardHeight by mutableStateOf(0.dp)
        var value by mutableStateOf("Hello")
        var closed=false
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(360.dp).height(height).testTag("workspace")) {
                    EditorWorkspaceLayout(panelOpen=true,textEntry=true,keyboardVisible=keyboard,keyboardInsets=WindowInsets(bottom=keyboardHeight),
                        header={Text("Project")},preview={Box(Modifier.fillMaxWidth().height(it).testTag("preview"))},
                        transport={Text("Play")},toolbar={Text("General tools",Modifier.testTag("general-tools"))},
                        controls={available ->EditorPanelFrame(listOf("Text","Style","Layout"),"Text",available,true,{}, {closed=true}) {bodyHeight ->
                            TextEntryField(value,{value=it},requestKeyboard=false,maxHeight=bodyHeight)
                        }})
                }
            }
        }
        compose.onNodeWithText("Your text").performClick()
        compose.onNode(hasSetTextAction()).performTextInput(" world")
        val videoBefore=compose.onNodeWithTag("preview").getUnclippedBoundsInRoot()
        compose.runOnIdle {keyboardHeight=380.dp;keyboard=true}
        val videoDuring=compose.onNodeWithTag("preview").getUnclippedBoundsInRoot()
        assertEquals("Keyboard must not move or resize the video",videoBefore,videoDuring)
        compose.onNode(hasSetTextAction()).assertIsDisplayed().assertIsFocused()
        compose.onNodeWithText("Done").assertIsDisplayed()
        compose.onNodeWithTag("general-tools").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performTextInput("\nLine two\nLine three\nLine four\nLine five")
        val root=compose.onNodeWithTag("workspace").getUnclippedBoundsInRoot()
        val field=compose.onNode(hasSetTextAction()).getUnclippedBoundsInRoot()
        assertTrue("Field must stay wholly above the simulated keyboard",field.bottom<=root.bottom-380.dp)
        compose.onNode(hasSetTextAction()).performTextInput("!")
        compose.runOnIdle {assertTrue(value.contains("world"));assertTrue(value.contains("!"));keyboardHeight=0.dp;keyboard=false}
        assertEquals(videoBefore,compose.onNodeWithTag("preview").getUnclippedBoundsInRoot())
        compose.onNode(hasSetTextAction()).assertIsDisplayed().assertIsFocused()
        compose.onNodeWithText("Done").performClick()
        compose.runOnIdle {assertTrue(closed)}
    }
    @Test fun `text field scrolls into view on short landscape viewport and accepts line breaks`() {
        var value by mutableStateOf("One")
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(360.dp).height(260.dp)) {
                    EditorWorkspaceLayout(true,true,true,header={Text("Project")},preview={Box(Modifier.height(it))},
                        transport={Text("Play")},toolbar={},controls={available ->
                            EditorPanelFrame(listOf("Text","Style"),"Text",available,true,{}, {}) {bodyHeight ->
                                TextEntryField(value,{value=it},requestKeyboard=false,maxHeight=bodyHeight)
                            }
                        })
                }
            }
        }
        compose.onNode(hasSetTextAction()).performClick().performTextInput("\nTwo")
        compose.onNode(hasSetTextAction()).assertIsDisplayed().assertIsFocused()
        compose.onNodeWithText("Done").assertIsDisplayed()
        compose.runOnIdle {assertTrue(value.contains("\nTwo"))}
    }
    @Test fun `workspace reserves input room through keyboard animation sizes without negative or overflowing areas`() {
        for(height in 0..900) for(panel in listOf(false,true)) {
            val result=EditorWorkspaceSizing.resolve(height.toFloat(),panel,panel)
            assertEquals(height.toFloat(),result.header+result.preview+result.transport+result.toolbar+result.controls,.01f)
            assertTrue(listOf(result.header,result.preview,result.transport,result.toolbar,result.controls).all {it>=0})
            if(panel && height>=268) assertTrue(result.controls>=184f)
            if(panel) assertEquals(0f,result.toolbar,0f)
        }
        val normal=EditorWorkspaceSizing.resolve(800f,false,false)
        assertEquals((800f-normal.header)*.5f,normal.preview,0f)
    }
    @Test fun `switching from text to style while auto saving does not restore the previous words`() {
        val models=ViewModelStore()
        val vm=EditorViewModel(RuntimeEnvironment.getApplication())
        models.put("editor",vm)
        var tool by mutableStateOf("Text")
        try {
            vm.setForeground(false)
            compose.runOnIdle {vm.create("Typing regression")}
            compose.waitUntil(5000) {org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); (vm.row!=null && !vm.busy) || vm.error!=null}
            compose.runOnIdle {assertNull(vm.error)}
            compose.runOnIdle {vm.addBackground(Background())}
            compose.waitUntil(5000) {org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); vm.project.clips.isNotEmpty() && !vm.busy}
            compose.runOnIdle {vm.addTitle()}
            compose.waitUntil(5000) {org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); vm.project.titles.isNotEmpty() && !vm.busy}
            compose.setContent {
                MaterialTheme {Box(Modifier.width(360.dp).height(300.dp)) {
                    EditorToolPanel(vm,tool,300.dp,onTab={vm.flushAutoSave();tool=it},onClose={})
                }}
            }
            compose.onNode(hasSetTextAction()).performTextReplacement("These words must stay")
            compose.runOnIdle {vm.flushAutoSave();tool="Style"}
            compose.waitUntil(5000) {org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); vm.project.titles.single().text=="These words must stay" && !vm.busy}
            compose.mainClock.advanceTimeBy(1200)
            compose.waitForIdle()
            compose.runOnIdle {assertEquals("These words must stay",vm.project.titles.single().text);assertNull(vm.error)}
            compose.runOnIdle {vm.flushAutoSave();tool="Effects"}
            compose.onAllNodesWithText("Fade")[0].performScrollTo().performClick()
            compose.runOnIdle {vm.flushAutoSave()}
            compose.waitUntil(5000) {org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); vm.project.titles.single().entrance.preset=="fade" && !vm.busy}
            compose.onAllNodesWithText("Slide left")[0].performScrollTo().performClick()
            compose.runOnIdle {vm.flushAutoSave()}
            compose.waitUntil(5000) {org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); vm.project.titles.single().entrance.preset=="slide_left" && !vm.busy}
            compose.runOnIdle {
                val saved=com.cutagent.editor.model.decodeProject(vm.row!!.json).titles.single()
                assertEquals("slide_left",saved.entrance.preset);assertEquals("These words must stay",saved.text);assertNull(vm.error)
            }
        } finally {compose.runOnIdle {models.clear()}}
    }
}
