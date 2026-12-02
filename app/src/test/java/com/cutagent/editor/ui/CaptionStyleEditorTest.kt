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
import com.cutagent.editor.captions.*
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
class CaptionStyleEditorTest {
    @get:Rule val compose=createComposeRule()
    @Test fun `color controls edit the chosen word color without changing the alternating pattern`() {
        var color by mutableStateOf("#FFFFFF")
        var style by mutableStateOf(CaptionWordStyle(pattern="alternating"))
        compose.setContent {MaterialTheme {Column(Modifier.width(360.dp).height(760.dp).verticalScroll(rememberScrollState())) {
            CaptionStyleControls(color,style,{color=it},{style=it})
        }}}
        compose.onNodeWithText("Customize caption colors").performClick()
        compose.onNodeWithText("Color 2 · even words").performClick()
        compose.onNodeWithContentDescription("Choose color #FF4266").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals("#FFFFFF",color);assertEquals("#FF4266",style.secondaryColor);assertEquals("alternating",style.pattern)
            style=CaptionWordStyle(pattern="spotlight")
        }
        compose.onNodeWithText("Customize caption colors").performScrollTo().performClick()
        compose.onNodeWithText("Word box color").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Choose color #00D4FF").performScrollTo().performClick()
        compose.runOnIdle {assertEquals("#FFFFFF",color);assertEquals("#00D4FF",style.highlightColor);assertEquals("spotlight",style.pattern)}
    }
    @Test fun `existing caption group can switch from typing to spotlight without changing words timing or manual text`() {
        val models=ViewModelStore()
        val vm=EditorViewModel(RuntimeEnvironment.getApplication());models.put("editor",vm)
        val captions=Captioning.titles(listOf(CaptionCue(0,2*SECOND,"Today it was great game"),CaptionCue(2*SECOND,4*SECOND,"One more great moment")),"box")
            .map {it.copy(entrance=Animation("typewriter"))}
        val manual=Title(text="Keep manual title",endUs=SECOND)
        fun settle(predicate: ()->Boolean) {compose.waitUntil(8000) {org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); predicate()}}
        try {
            vm.setForeground(false)
            compose.runOnIdle {vm.create("Caption presets")}
            settle {vm.row!=null && !vm.busy}
            compose.runOnIdle {vm.addBackground(Background())}
            settle {vm.project.clips.isNotEmpty() && !vm.busy}
            compose.runOnIdle {vm.edit(null) {it.copy(titles=captions+manual)}}
            settle {vm.project.titles.size==3 && !vm.busy}
            compose.runOnIdle {vm.selected=captions.first().id}
            compose.setContent {MaterialTheme {Box(Modifier.width(360.dp).height(600.dp)) {
                EditorToolPanel(vm,"Style",600.dp,onTab={},onClose={})
            }}}
            compose.onNodeWithText("Word spotlight").performScrollTo().performClick()
            compose.onNodeWithText("Apply style & position to this caption group").performScrollTo().performClick()
            settle {vm.project.titles.take(2).all {it.wordStyle.pattern=="spotlight" && it.entrance.preset=="pop"} && !vm.busy}
            compose.runOnIdle {
                assertNull(vm.error)
                val saved=decodeProject(vm.row!!.json)
                assertEquals(captions.map {it.text},saved.titles.take(2).map {it.text})
                assertEquals(captions.map {it.startUs to it.endUs},saved.titles.take(2).map {it.startUs to it.endUs})
                assertTrue(saved.titles.take(2).all {it.bold && it.font=="poppins"})
                assertEquals(manual,saved.titles.last())
            }
        } finally {compose.runOnIdle {models.clear()}}
    }
    @Test fun `Captions opens existing styles and applies preset and capitalization to the group automatically`() {
        val models=ViewModelStore();val vm=EditorViewModel(RuntimeEnvironment.getApplication());models.put("editor",vm)
        val captions=Captioning.titles(listOf(CaptionCue(0,2*SECOND,"Keep these words"),CaptionCue(2*SECOND,4*SECOND,"And this next phrase")),"box",capitalize=false)
        val manual=Title(text="Leave manual title",endUs=SECOND)
        var tool by mutableStateOf("Captions")
        fun settle(predicate: ()->Boolean) {compose.waitUntil(8000) {org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();predicate()}}
        try {
            vm.setForeground(false)
            compose.runOnIdle {vm.create("Caption style entry")};settle {vm.row!=null && !vm.busy}
            compose.runOnIdle {vm.addBackground(Background())};settle {vm.project.clips.isNotEmpty() && !vm.busy}
            compose.runOnIdle {vm.edit(null) {it.copy(titles=captions+manual)}};settle {vm.project.titles.size==3 && !vm.busy}
            compose.runOnIdle {vm.selected=captions.last().id}
            compose.setContent {MaterialTheme {Box(Modifier.width(360.dp).height(600.dp)) {
                EditorToolPanel(vm,tool,600.dp,onTab={vm.flushAutoSave();tool=it},onClose={})
            }}}
            compose.onNodeWithText("Word spotlight").assertExists().performScrollTo().performClick()
            compose.runOnIdle {
                assertNull(vm.error)
                assertEquals("spotlight",vm.overlayDraft?.title?.wordStyle?.pattern)
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
            }
            try {settle {vm.project.titles.take(2).all {it.wordStyle.pattern=="spotlight"} && !vm.busy}}
            catch(e: Throwable) {throw AssertionError("Style save failed: patterns=${vm.project.titles.map {it.wordStyle.pattern}} draft=${vm.overlayDraft?.title?.wordStyle} error=${vm.error} busy=${vm.busy} pending=${vm.autoSavePending}",e)}
            compose.onNodeWithText("Capitalize · ALL CAPS").performScrollTo().performClick()
            compose.runOnIdle {
                assertEquals(true,vm.overlayDraft?.title?.capitalize)
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
            }
            settle {vm.project.titles.take(2).all {it.capitalize} && !vm.busy}
            compose.onNodeWithText("Apply style & position to this caption group").assertDoesNotExist()
            compose.runOnIdle {
                assertEquals(captions.map {it.text},vm.project.titles.take(2).map {it.text})
                assertEquals(manual,vm.project.titles.last());assertNull(vm.error)
                vm.history(-1)
            }
            settle {!vm.busy && vm.project.titles.take(2).none {it.capitalize}}
            compose.runOnIdle {assertTrue(vm.project.titles.take(2).all {it.wordStyle.pattern=="spotlight"})}
            compose.onNodeWithText("Generate captions").performClick()
            compose.onNodeWithText("Generate English captions").assertExists()
        } finally {compose.runOnIdle {models.clear()}}
    }

}
