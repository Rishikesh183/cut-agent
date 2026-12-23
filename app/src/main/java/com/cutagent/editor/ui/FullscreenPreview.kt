@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.cutagent.editor.EditorViewModel

@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class,androidx.media3.common.util.ExperimentalApi::class])
@Composable fun FullscreenPreview(vm: EditorViewModel,onClose: ()->Unit) {
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        val view=LocalView.current
        DisposableEffect(view) {
            val window=(view.parent as? DialogWindowProvider)?.window
            val controller=window?.let {WindowCompat.getInsetsController(it,view)}
            controller?.systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
            onDispose {controller?.show(WindowInsetsCompat.Type.systemBars())}
        }
        Column(Modifier.fillMaxSize().background(Color.Black).displayCutoutPadding()) {
            VideoPreviewSurface(vm,Modifier.weight(1f).fillMaxWidth())
            Row(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick=onClose) {Icon(Icons.Outlined.FullscreenExit,"Exit full screen",tint=Color.White)}
                IconButton(onClick={vm.navigateTo(0)}) {Icon(Icons.Outlined.SkipPrevious,"Go to start",tint=Color.White)}
                IconButton(onClick={vm.togglePlay()},enabled=vm.player!=null) {Icon(if(vm.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,if(vm.playing) "Pause" else "Play",tint=Color.White)}
                PreviewSeekSlider(vm, Modifier.weight(1f))
                Text(timecode(vm.playhead.longValue),color=Color.White,fontSize=11.sp,modifier=Modifier.padding(horizontal=8.dp))
            }
        }
    }
}
