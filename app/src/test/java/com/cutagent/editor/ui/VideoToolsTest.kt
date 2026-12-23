package com.cutagent.editor.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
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
class VideoToolsTest {
    @get:Rule val compose=createComposeRule()
    private fun settle(predicate: ()->Boolean) {compose.waitUntil(8000) {org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();predicate()}}
    private fun setup(vm: EditorViewModel) {
        vm.setForeground(false);compose.runOnIdle {vm.create("Video tools")};settle {vm.row!=null && !vm.busy}
        val context=RuntimeEnvironment.getApplication()
        val s=Source(newId(),File.createTempFile("test-video",".mp4",context.cacheDir).path,"Video","video/mp4",10*SECOND,1920,1080,hasAudio=true,metadataVersion=2)
        runBlocking {vm.store.dao.source(SourceRow(s.id,projectJson.encodeToString(Source.serializer(),s)))
            vm.store.commit(vm.row!!.id,vm.row!!.revision,Project(clips=listOf(Clip(id="clip",sourceId=s.id,outUs=5*SECOND,
                effects=Grade(flipX=true),mask=Mask("circle"))),titles=listOf(Title(text="Caption",endUs=SECOND))))}
        compose.runOnIdle {vm.open(vm.row!!.id)};settle {!vm.busy && vm.project.clips.firstOrNull()?.id=="clip"}
    }
    @Test fun `trim updates while finger stays down and cancel preserves selection clock and history`() {
        val models=ViewModelStore();val vm=EditorViewModel(RuntimeEnvironment.getApplication());models.put("vm",vm)
        try {
            setup(vm)
            val original=vm.project
            val cursor=vm.row!!.cursor
            compose.runOnIdle {vm.seek(SECOND)}
            compose.setContent {MaterialTheme {Box(Modifier.width(360.dp).height(360.dp)) {TimelinePanel(vm)}}}
            val timeline=compose.onNodeWithContentDescription("Layer timeline")
            timeline.performTouchInput {
                down(Offset(width/2f-72.dp.toPx(),56.dp.toPx()))
                advanceEventTime(650)
                moveBy(Offset(72.dp.toPx(),0f))
            }
            compose.runOnIdle {
                assertEquals(SECOND,vm.trimFrame?.sourceUs)
                assertEquals(original,vm.project)
                assertEquals(cursor,vm.row!!.cursor)
            }
            timeline.performTouchInput {moveBy(Offset(-36.dp.toPx(),0f))}
            compose.runOnIdle {
                assertEquals(500_000L,vm.trimFrame?.sourceUs)
                assertEquals(SECOND,vm.playhead.longValue)
            }
            timeline.performTouchInput {cancel()}
            compose.runOnIdle {
                assertNull(vm.trimFrame)
                assertEquals(original,vm.project)
                assertEquals(cursor,vm.row!!.cursor)
                assertEquals(SECOND,vm.playhead.longValue)
                vm.seek(4*SECOND)
            }
            timeline.performTouchInput {
                down(Offset(width/2f+72.dp.toPx(),56.dp.toPx()))
                moveBy(Offset(36.dp.toPx(),0f))
            }
            compose.runOnIdle {
                assertTrue(vm.trimFrame!!.outside)
                assertEquals(5_500_000L,vm.trimFrame!!.boundaryUs)
                assertEquals(cursor,vm.row!!.cursor)
            }
            timeline.performTouchInput {moveBy(Offset(-72.dp.toPx(),0f))}
            compose.runOnIdle {
                assertFalse(vm.trimFrame!!.outside)
                assertEquals(4_500_000L-33_333,vm.trimFrame!!.timelineUs)
            }
            timeline.performTouchInput {up()}
            settle {!vm.busy && vm.project.durationUs==4_500_000L}
            compose.runOnIdle {
                assertNull(vm.trimFrame)
                assertEquals(cursor+1,vm.row!!.cursor)
                assertEquals(4_500_000L-33_333,vm.playhead.longValue)
                assertNull(vm.error)
            }
        } finally {compose.runOnIdle {models.clear()}}
    }
    @Test fun `filters effects and opacity save without closing or replacing mirror and mask settings`() {
        val models=ViewModelStore();val vm=EditorViewModel(RuntimeEnvironment.getApplication());models.put("vm",vm)
        var tool by mutableStateOf("Filters")
        try {
            setup(vm)
            compose.setContent {MaterialTheme {EditorToolPanel(vm,tool,700.dp,onTab={vm.flushAutoSave();tool=it},onClose={})}}
            compose.onNodeWithText("B&W").performClick()
            compose.onNodeWithText("Black & white").performScrollTo().performClick()
            compose.runOnIdle {vm.flushAutoSave()};settle {!vm.busy && vm.project.clips.single().effects.look=="mono"}
            compose.runOnIdle {tool="Effects"}
            compose.onNodeWithText("Retro").performClick()
            compose.onNodeWithText("Retro DV / VHS").performScrollTo().performClick()
            compose.runOnIdle {vm.flushAutoSave()};settle {!vm.busy && vm.project.clips.single().effects.effect=="vhs"}
            compose.runOnIdle {tool="Opacity"}
            compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).performSemanticsAction(SemanticsActions.SetProgress) {it(25f)}
            compose.runOnIdle {vm.flushAutoSave()};settle {!vm.busy && vm.project.clips.single().opacity==.25f}
            compose.runOnIdle {vm.open(vm.row!!.id)};settle {!vm.busy}
            compose.runOnIdle {
                val c=vm.project.clips.single();assertEquals("mono",c.effects.look);assertEquals("vhs",c.effects.effect)
                assertTrue(c.effects.flipX);assertEquals("circle",c.mask.shape);assertEquals(.25f,c.opacity,0f);assertNull(vm.error)
            }
        } finally {compose.runOnIdle {models.clear()}}
    }
    @Test fun `long drag moves main video to overlay and back with undo and caption timings intact`() {
        val models=ViewModelStore();val vm=EditorViewModel(RuntimeEnvironment.getApplication());models.put("vm",vm)
        try {
            setup(vm);val original=vm.project
            compose.runOnIdle {vm.seek(SECOND)}
            compose.setContent {MaterialTheme {Box(Modifier.width(360.dp).height(700.dp)) {TimelinePanel(vm)}}}
            val timeline=compose.onNodeWithContentDescription("Layer timeline")
            timeline.performTouchInput {
                down(Offset(width/2f,56.dp.toPx()));advanceEventTime(650)
                moveBy(Offset(0f,52.dp.toPx()),delayMillis=100);up()
            }
            settle {!vm.busy && vm.project.images.any {it.id=="clip"}}
            compose.runOnIdle {assertEquals(original.durationUs,vm.project.durationUs);assertEquals(original.titles,vm.project.titles);assertNotNull(vm.project.clips.single().background)}
            timeline.performTouchInput {
                down(Offset(width/2f,107.dp.toPx()));advanceEventTime(650)
                moveBy(Offset(0f,-51.dp.toPx()),delayMillis=100);up()
            }
            settle {!vm.busy && vm.project.images.isEmpty() && vm.project.clips.any {it.id=="clip"}}
            compose.runOnIdle {assertEquals(original.titles,vm.project.titles);assertEquals(5*SECOND,vm.project.durationUs);assertNull(vm.error);vm.history(-1)}
            settle {!vm.busy && vm.project.images.any {it.id=="clip"}}
        } finally {compose.runOnIdle {models.clear()}}
    }
}
