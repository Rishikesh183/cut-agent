@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.cutagent.editor.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.model.*
import kotlin.math.min

@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class,androidx.media3.common.util.ExperimentalApi::class])
@Composable fun EditorPreview(vm: EditorViewModel,arrange: Boolean,exporting: Boolean,previewHeight: Dp=240.dp,onBackground: ()->Unit={},onEditText: ()->Unit={},onImport: ()->Unit) {
    // Extremely short windows can devote all space to input. Detach a surface
    // instead of asking Android/Media3 to display one with zero dimensions.
    if(previewHeight<=0.dp) {Spacer(Modifier.height(0.dp));return}
    val canvas=vm.canvas
    val ratio=canvas.width.toFloat()/canvas.height
    // The actual video surface has the canvas ratio. Gesture coordinates exclude its outer gutters.
    BoxWithConstraints(Modifier.fillMaxWidth().height(previewHeight),contentAlignment=Alignment.Center) {
        val width=min(maxWidth.value,maxHeight.value*ratio).dp
        val height=width/ratio
        Box(Modifier.size(width,height).background(Color.Black,RoundedCornerShape(8.dp))) {
            if(vm.project.clips.isNotEmpty() && !exporting) {
                VideoPreviewSurface(vm,Modifier.fillMaxSize())
            } else Column(Modifier.align(Alignment.Center),horizontalAlignment=Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.Movie,null,tint=Muted);Spacer(Modifier.height(8.dp))
                Text(if(exporting) "Preview paused during export" else "Add a clip or background",color=Muted,fontSize=11.sp)
                if(vm.project.clips.isEmpty()) Row {
                    TextButton(onClick=onImport) {Text("Import footage")}
                    TextButton(onClick=onBackground) {Text("Add background")}
                }
            }
            if(arrange && !exporting && vm.trimFrame==null && vm.project.clips.isNotEmpty()) PreviewSelection(vm,onEditText,Modifier.matchParentSize())
        }
    }
}
