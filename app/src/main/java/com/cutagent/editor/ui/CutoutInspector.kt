package com.cutagent.editor.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.model.*

@Composable fun CutoutInspector(vm: EditorViewModel,id: String) {
    val saved=vm.project.clips.firstOrNull {it.id==id}?.cutout ?: vm.project.images.firstOrNull {it.id==id}?.cutout ?: return
    var cutout by remember(id) {mutableStateOf(saved)}
    Text("Background removal",fontSize=19.sp)
    Spacer(Modifier.height(8.dp))
    Text("Automatically separates people from the background. Works on video clips, video overlays and photos.",color=Muted,fontSize=12.sp)
    Spacer(Modifier.height(12.dp))
    val labels=mapOf("off" to "Off","people" to "Remove background","background" to "Remove people")
    labels.forEach {(mode,label) ->
        FilterChip(selected=cutout.mode==mode,onClick={cutout=cutout.copy(mode=mode)},label={Text(label)},modifier=Modifier.fillMaxWidth())
    }
    if(cutout.mode!="off") {
        Adjust("Edge strength",cutout.threshold,.1f.. .9f,{cutout=cutout.copy(threshold=it)})
        Adjust("Soft edges",cutout.softness,.01f.. .4f,{cutout=cutout.copy(softness=it)})
        Text("Processes frames on your device during playback and export. First playback may be slower; cached masks are reused. Off cancels further cutout processing when the preview reloads.",color=Muted,fontSize=11.sp)
        Spacer(Modifier.height(8.dp))
        Text("Main clips reveal the canvas color; overlays reveal the layers underneath. This model targets people; it may miss objects or fine hair. Remove people leaves a transparent hole without rebuilding the background.",color=Muted,fontSize=11.sp)
        TextButton(onClick={cutout=cutout.copy(threshold=.5f,softness=.15f)}) {Text("Reset edges")}
    }
    AutoSave(vm) {p ->
        Cutouts.validate(cutout)
        p.copy(clips=p.clips.map {if(it.id==id) it.copy(cutout=cutout) else it},images=p.images.map {if(it.id==id) it.copy(cutout=cutout) else it})
    }
}
