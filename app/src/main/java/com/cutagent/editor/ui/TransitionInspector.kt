package com.cutagent.editor.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.model.*

@Composable internal fun TransitionInspector(vm: EditorViewModel,leftId: String) {
    val join=ClipTransitions.join(vm.project,leftId)
    if(join==null) {Text("This clip join no longer exists.");return}
    val (left,right)=join
    var preset by remember(leftId,right.clip.id) {mutableStateOf(left.clip.transition.preset)}
    var duration by remember(leftId,right.clip.id) {mutableLongStateOf(left.clip.transition.durationUs)}
    var pack by remember(leftId,right.clip.id) {mutableStateOf(ClipTransitions.packs.firstOrNull {p ->p.presets.any {it.first==preset}}?.id ?: "classic")}
    Heading("Between clips","${ClipTransitions.presets.size-1} transitions, including true Photo crossfade. Clip, caption and audio timing stays unchanged.")
    Choice("Transition pack",ClipTransitions.packs.map {it.name},ClipTransitions.packs.first {it.id==pack}.name,{label ->pack=ClipTransitions.packs.first {it.name==label}.id})
    Text("${ClipTransitions.presets.first {it.first==preset}.second} selected",color=Muted,fontSize=11.sp)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        (listOf("none" to "None")+ClipTransitions.packs.first {it.id==pack}.presets).forEach {(id,label) ->FilterChip(selected=preset==id,onClick={
            preset=id;if(id!="none") vm.previewTransition(leftId,id,duration)
        },enabled=id!="photo_crossfade" || (vm.sources[left.clip.sourceId]?.image==true && vm.sources[right.clip.sourceId]?.image==true),label={Text(label,fontSize=11.sp)})}
    }
    Text(if(preset=="photo_crossfade") "The outgoing photo fades above the incoming photo after the cut. Text and overlays stay above both; total edit length stays unchanged. Photos only."
        else "Boundary effects pass through black/white or reveal the canvas. Photo crossfade is available when both neighboring clips are photos.",color=Muted,fontSize=11.sp)
    if(preset!="none") {
        Adjust("Duration · seconds",seconds(duration).toFloat(),.05f..2f,{duration=micros(it.toDouble())})
        val effective=minOf(duration,left.clip.durationUs,right.clip.durationUs)
        Text("${"%.2f".format(seconds(effective))}s total · "+if(preset=="photo_crossfade") "after the cut" else "half before the cut and half after",color=Muted,fontSize=11.sp)
        TextButton(onClick={vm.previewTransition(leftId,preset,duration)},enabled=vm.player!=null && !vm.busy) {Text("Preview transition")}
    }
    AutoSave(vm) {ClipTransitions.set(it,leftId,preset,duration)}
}
