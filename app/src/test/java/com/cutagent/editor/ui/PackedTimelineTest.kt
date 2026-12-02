package com.cutagent.editor.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
class PackedTimelineTest {
    @get:Rule val compose=createComposeRule()
    private fun settle(predicate: ()->Boolean) {compose.waitUntil(8000) {org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();predicate()}}
    @Test fun `packed row selects and moves a later text without touching its earlier neighbor`() {
        val models=ViewModelStore();val vm=EditorViewModel(RuntimeEnvironment.getApplication());models.put("vm",vm)
        val first=Title(text="First",endUs=SECOND)
        val second=Title(text="Second",startUs=SECOND,endUs=3*SECOND)
        var edited=false
        try {
            vm.setForeground(false)
            compose.runOnIdle {vm.create("Packed tracks")};settle {vm.row!=null && !vm.busy}
            compose.runOnIdle {vm.addBackground(Background())};settle {vm.project.clips.isNotEmpty() && !vm.busy}
            compose.runOnIdle {vm.edit(null) {it.copy(titles=listOf(first,second))}};settle {vm.project.titles.size==2 && !vm.busy}
            compose.runOnIdle {vm.seek(2*SECOND);vm.selected=null}
            compose.setContent {MaterialTheme {Box(Modifier.width(360.dp).height(500.dp)) {TimelinePanel(vm,onEdit={edited=true})}}}
            compose.onAllNodesWithText("Text 1").assertCountEquals(1)
            val timeline=compose.onNodeWithContentDescription("Layer timeline")
            // Rows have one common ruler (28dp), then video header/track, overlay header,
            // text header, and exactly one 46dp text lane containing both items.
            timeline.performTouchInput {click(Offset(width/2f,221.dp.toPx()))}
            compose.mainClock.advanceTimeBy(400)
            compose.runOnIdle {assertEquals(second.id,vm.selected);assertEquals(first,vm.project.titles.first())}
            timeline.performTouchInput {
                down(Offset(width/2f,221.dp.toPx()));advanceEventTime(650)
                moveBy(Offset(36.dp.toPx(),0f),delayMillis=100);up()
            }
            settle {!vm.busy && vm.project.titles.last().startUs>SECOND}
            compose.runOnIdle {
                assertEquals(first,vm.project.titles.first())
                assertEquals(2*SECOND,vm.project.titles.last().endUs-vm.project.titles.last().startUs)
                assertEquals(1_500_000L,vm.project.titles.last().startUs)
                vm.seek(2_500_000)
            }
            timeline.performTouchInput {
                swipe(Offset(width/2f+72.dp.toPx(),221.dp.toPx()),Offset(width/2f+36.dp.toPx(),221.dp.toPx()),durationMillis=300)
            }
            settle {!vm.busy && vm.project.titles.last().endUs<3_500_000}
            compose.runOnIdle {
                assertEquals(first,vm.project.titles.first());assertEquals(1_500_000L,vm.project.titles.last().startUs)
                vm.seek(vm.project.titles.last().endUs)
            }
            timeline.performTouchInput {click(Offset(width/2f,221.dp.toPx()))}
            compose.mainClock.advanceTimeBy(400)
            compose.onNodeWithText("Video end").performClick()
            settle {!vm.busy && vm.project.titles.last().endUs==vm.project.durationUs}
            compose.runOnIdle {vm.seek(2*SECOND)}
            timeline.performTouchInput {doubleClick(Offset(width/2f,221.dp.toPx()))}
            compose.runOnIdle {assertTrue(edited);assertEquals(second.id,vm.selected);assertNull(vm.error)}
            compose.onNodeWithContentDescription("Collapse Text track 1").performClick()
            compose.onNodeWithContentDescription("Expand Text track 1").assertExists().performClick()
            compose.onAllNodesWithText("Text 1").assertCountEquals(1)
        } finally {compose.runOnIdle {models.clear()}}
    }
}
