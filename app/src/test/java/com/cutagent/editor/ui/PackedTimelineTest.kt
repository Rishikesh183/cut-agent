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
    @Test fun `join tap opens transitions and a drag at the same point restores trimmed source`() {
        val models=ViewModelStore();val vm=EditorViewModel(RuntimeEnvironment.getApplication());models.put("vm",vm)
        var join:String?=null
        try {
            vm.setForeground(false)
            compose.runOnIdle {vm.create("Join grips")};settle {vm.row!=null && !vm.busy}
            compose.runOnIdle {vm.addBackground(Background())};settle {vm.project.clips.isNotEmpty() && !vm.busy}
            compose.runOnIdle {vm.seek(SECOND);vm.splitAtCursor()};settle {vm.project.clips.size==2 && !vm.busy}
            val middle=vm.project.clips.last().id
            compose.runOnIdle {assertEquals(middle,vm.selected);vm.seek(2*SECOND);vm.splitAtCursor()}
            settle {vm.project.clips.size==3 && !vm.busy}
            compose.runOnIdle {vm.selected=middle;vm.deleteSelected()}
            settle {vm.project.clips.size==2 && !vm.busy}
            compose.runOnIdle {assertEquals(SECOND,vm.playhead.longValue);assertEquals(vm.project.clips.last().id,vm.selected)}
            compose.setContent {MaterialTheme {Column(Modifier.width(360.dp).height(300.dp)) {TimelinePanel(vm,onTransition={join=it})}}}
            val timeline=compose.onNodeWithContentDescription("Layer timeline")
            timeline.performTouchInput {click(Offset(width/2f,56.dp.toPx()))}
            compose.mainClock.advanceTimeBy(400)
            compose.runOnIdle {assertEquals(vm.project.clips.first().id,join);join=null}
            timeline.performTouchInput {
                swipe(Offset(width/2f,56.dp.toPx()),Offset(width/2f-72.dp.toPx(),56.dp.toPx()),durationMillis=300)
            }
            settle {!vm.busy && vm.project.durationUs==5*SECOND}
            compose.runOnIdle {
                assertNull(join);assertNull(vm.error)
                assertEquals(SECOND,vm.project.clips.last().inUs)
                assertEquals(SECOND,vm.playhead.longValue)
                vm.history(-1)
            }
            settle {!vm.busy && vm.project.durationUs==4*SECOND}
            compose.runOnIdle {vm.history(1)}
            settle {!vm.busy && vm.project.durationUs==5*SECOND}
        } finally {compose.runOnIdle {models.clear()}}
    }
    @Test fun `bottom toolbar splits deletes and pulls four seconds back into the project`() {
        val models=ViewModelStore();val vm=EditorViewModel(RuntimeEnvironment.getApplication());models.put("vm",vm)
        try {
            vm.setForeground(false)
            compose.runOnIdle {vm.create("Match review")};settle {vm.row!=null && !vm.busy}
            compose.runOnIdle {vm.edit(null) {Project(clips=listOf(Clip(outUs=24*SECOND,background=Background())))}}
            settle {!vm.busy && vm.project.durationUs==24*SECOND}
            compose.runOnIdle {vm.seek(8*SECOND)}
            compose.setContent { MaterialTheme {Box(Modifier.width(360.dp).height(740.dp)) { Editor(vm) }} }
            val timeline=compose.onNodeWithContentDescription("Layer timeline")
            val split=compose.onNodeWithText("Split").assertIsDisplayed()
            val delete=compose.onNodeWithText("Delete").assertIsDisplayed()
            assertTrue(split.getUnclippedBoundsInRoot().top>=timeline.getUnclippedBoundsInRoot().bottom)
            split.performClick()
            settle {!vm.busy && vm.project.clips.size==2}
            val middle=vm.project.clips.last().id
            split.assertIsNotEnabled()
            compose.runOnIdle {vm.seek(12*SECOND)}
            split.assertIsEnabled()
            split.performClick()
            settle {!vm.busy && vm.project.clips.size==3}
            timeline.performTouchInput {click(Offset(width/2f-72.dp.toPx(),56.dp.toPx()))}
            compose.runOnIdle {assertEquals(middle,vm.selected)}
            delete.performClick()
            settle {!vm.busy && vm.project.clips.size==2}
            compose.runOnIdle {assertEquals(8*SECOND,vm.playhead.longValue)}
            timeline.performTouchInput {
                swipe(Offset(width/2f,56.dp.toPx()),Offset(width/2f-144.dp.toPx(),56.dp.toPx()),durationMillis=260)
            }
            settle {!vm.busy && vm.project.durationUs==24*SECOND}
            compose.runOnIdle {
                assertEquals(8*SECOND,vm.project.clips.last().inUs)
                assertEquals(8*SECOND,vm.playhead.longValue)
                assertNull(vm.error)
            }
        } finally {compose.runOnIdle {models.clear()}}
    }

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
            // Ruler (28dp), video (56dp), then one 46dp text lane.
            timeline.performTouchInput {click(Offset(width/2f,107.dp.toPx()))}
            compose.mainClock.advanceTimeBy(400)
            compose.runOnIdle {assertEquals(second.id,vm.selected);assertEquals(first,vm.project.titles.first())}
            timeline.performTouchInput {
                down(Offset(width/2f,107.dp.toPx()));advanceEventTime(650)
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
                swipe(Offset(width/2f+72.dp.toPx(),107.dp.toPx()),Offset(width/2f+36.dp.toPx(),107.dp.toPx()),durationMillis=300)
            }
            settle {!vm.busy && vm.project.titles.last().endUs<3_500_000}
            compose.runOnIdle {
                assertEquals(first,vm.project.titles.first());assertEquals(1_500_000L,vm.project.titles.last().startUs)
                vm.seek(vm.project.titles.last().endUs)
            }
            timeline.performTouchInput {click(Offset(width/2f,107.dp.toPx()))}
            compose.mainClock.advanceTimeBy(400)
            compose.onNodeWithText("Video end").performClick()
            settle {!vm.busy && vm.project.titles.last().endUs==vm.project.durationUs}
            compose.runOnIdle {vm.seek(2*SECOND)}
            timeline.performTouchInput {doubleClick(Offset(width/2f,107.dp.toPx()))}
            compose.runOnIdle {assertTrue(edited);assertEquals(second.id,vm.selected);assertNull(vm.error)}
            compose.onNodeWithContentDescription("Collapse Text track 1").performClick()
            compose.onNodeWithContentDescription("Expand Text track 1").assertExists().performClick()
            compose.onAllNodesWithText("Text 1").assertCountEquals(1)
        } finally {compose.runOnIdle {models.clear()}}
    }
}
