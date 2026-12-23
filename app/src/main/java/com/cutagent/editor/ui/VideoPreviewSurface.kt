@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.ui

import android.view.LayoutInflater
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.R

@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class,androidx.media3.common.util.ExperimentalApi::class])
@Composable internal fun VideoPreviewSurface(vm: EditorViewModel,modifier: Modifier=Modifier) {
    AndroidView(factory={context ->(LayoutInflater.from(context).inflate(R.layout.editor_player,null) as PlayerView).apply {
        setShutterBackgroundColor(android.graphics.Color.BLACK)
        // Keep the last trim frame visible as the committed composition prepares.
        setKeepContentOnPlayerReset(true)
    }},update={view ->
        if(view.player!==vm.player) view.player=vm.player
        vm.attachPreviewSurface(view) {(view.videoSurfaceView as? SurfaceView)?.holder?.surface?.isValid==true}
    },onRelease={view ->view.player=null;vm.detachPreviewSurface(view)},modifier=modifier)
}
