package com.cutagent.editor.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.min

internal data class EditorWorkspaceSize(val header: Float,val transport: Float,val toolbar: Float,val preview: Float,val controls: Float,val compact: Boolean)

internal object EditorWorkspaceSizing {
    fun resolve(height: Float,panelOpen: Boolean,textEntry: Boolean): EditorWorkspaceSize {
        val total=height.coerceAtLeast(0f)
        val compact=textEntry
        val header=min(total,if(compact) 40f else 48f)
        val transport=min((total-header).coerceAtLeast(0f),if(compact) 40f else 46f)
        val toolbar=if(panelOpen) 0f else min(64f,(total-header-transport).coerceAtLeast(0f))
        val available=(total-header-transport-toolbar).coerceAtLeast(0f)
        // Independent of IME visibility. The video always keeps these bounds;
        // controls may float over it when there is little room above the keyboard.
        val minimumControls=if(panelOpen) 184f else 112f
        val preview=min((total-header)*.5f,(available-minimumControls).coerceAtLeast(0f))
        return EditorWorkspaceSize(header,transport,toolbar,preview,available-preview,compact)
    }
}

/** Only the control overlay consumes IME insets; the video never remeasures for them. */
@Composable internal fun EditorWorkspaceLayout(panelOpen: Boolean,textEntry: Boolean,keyboardVisible: Boolean,
    modifier: Modifier=Modifier,keyboardInsets: WindowInsets=WindowInsets.ime,header: @Composable (Boolean)->Unit,preview: @Composable (Dp)->Unit,
    transport: @Composable (Boolean)->Unit,toolbar: @Composable ()->Unit,controls: @Composable BoxScope.(Dp)->Unit) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val sizes=EditorWorkspaceSizing.resolve(maxHeight.value,panelOpen,textEntry)
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(sizes.header.dp)) {header(sizes.compact)}
            preview(sizes.preview.dp)
            Box(Modifier.fillMaxWidth().height(sizes.transport.dp)) {transport(sizes.compact)}
            Spacer(Modifier.height(sizes.controls.dp))
            if(sizes.toolbar>0f) Box(Modifier.fillMaxWidth().height(sizes.toolbar.dp)) {toolbar()}
        }
        BoxWithConstraints(Modifier.matchParentSize().windowInsetsPadding(keyboardInsets.only(WindowInsetsSides.Bottom))) {
            val controlsHeight=minOf(maxHeight,if(keyboardVisible && panelOpen) 184.dp else sizes.controls.dp)
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom=sizes.toolbar.dp).height(controlsHeight)) {controls(controlsHeight)}
        }
    }
}
