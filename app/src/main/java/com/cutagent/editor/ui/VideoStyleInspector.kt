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

@Composable internal fun VideoStyleInspector(vm: EditorViewModel,section: String,onPointEffects: ()->Unit={}) {
    val clip=vm.selectedClip;val image=vm.project.images.firstOrNull {it.id==vm.selected}
    if(clip==null && image==null) return
    var grade by remember {mutableStateOf(image?.effects ?:clip!!.effects)}
    var opacity by remember {mutableFloatStateOf(image?.opacity ?:clip!!.opacity)}
    when(section) {
        "Filters" -> {
            var group by remember {mutableStateOf(VideoLooks.filter(grade.look).group)}
            Heading("Filters","24 offline looks. Choose a look, then adjust its strength. Your crop, mirror and mask stay intact.")
            Choice("Filter collection",VideoLooks.filters.map {it.group}.distinct(),group,{group=it})
            Text(VideoLooks.filter(grade.look).name+" selected",fontSize=11.sp,color=Muted)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                (listOf(VideoLooks.filters.first())+VideoLooks.filters.filter {it.group==group && it.id!="none"}).forEach {look ->
                    FilterChip(selected=grade.look==look.id,onClick={grade=grade.copy(look=look.id)},label={Text(look.name,fontSize=11.sp)})
                }
            }
            Adjust("Filter strength · %",grade.lookAmount*100,0f..100f,{grade=grade.copy(lookAmount=it/100)},grade.look!="none")
            Text("Open Color for manual adjustments. Original removes only this filter.",fontSize=11.sp,color=Muted)
        }
        "Effects" -> {
            var group by remember {mutableStateOf(VideoLooks.effects.first {it.id==grade.effect}.group)}
            Heading("Video effects","22 offline effects. Combine one effect with a filter. Use Point FX for a timed flash or shake without splitting.")
            OutlinedButton(onClick=onPointEffects) {Text("Timed flash / shake")}
            Choice("Effect collection",VideoLooks.effects.map {it.group}.distinct(),group,{group=it})
            Text(VideoLooks.effects.first {it.id==grade.effect}.name+" selected",fontSize=11.sp,color=Muted)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                (listOf(VideoLooks.effects.first())+VideoLooks.effects.filter {it.group==group && it.id!="none"}).forEach {effect ->
                    FilterChip(selected=grade.effect==effect.id,onClick={grade=grade.copy(effect=effect.id,clockOffsetUs=0)},label={Text(effect.name,fontSize=11.sp)})
                }
            }
            Adjust("Effect strength · %",grade.effectAmount*100,0f..100f,{grade=grade.copy(effectAmount=it/100)},grade.effect!="none")
            if(grade.effect in listOf("glitch","vhs","noise","shake","pulse","zoom","flash","glass","light_leak","snow","rain","confetti"))
                Adjust("Effect speed",grade.effectSpeed,.25f..3f,{grade=grade.copy(effectSpeed=it)})
            Text("Animated effects run during playback/export. Pulse is a regular rhythm, not automatic music-beat detection. Weather/confetti are simple procedural graphics.",fontSize=11.sp,color=Muted)
        }
        "Opacity" -> {
            Heading("Opacity","Make this clip or overlay transparent. Main clips reveal the canvas; overlays reveal the layers below.")
            Adjust("Opacity · %",opacity*100,0f..100f,{opacity=it/100})
            TextButton(onClick={opacity=1f}) {Text("Reset to 100%")}
        }
        "Color" -> {
            Heading("Adjust color","Manual color adjustments work together with the selected filter and effect.")
            Adjust("Brightness",grade.brightness,-1f..1f,{grade=grade.copy(brightness=it)})
            Adjust("Contrast",grade.contrast,.2f..3f,{grade=grade.copy(contrast=it)})
            Adjust("Saturation",grade.saturation,0f..3f,{grade=grade.copy(saturation=it)})
            Adjust("Gamma",grade.gamma,.3f..3f,{grade=grade.copy(gamma=it)})
            Adjust("Vignette",grade.vignette,0f..1f,{grade=grade.copy(vignette=it)})
            Adjust("Warmth",grade.warmth,-1f..1f,{grade=grade.copy(warmth=it)})
            Adjust("Tint",grade.tint,-1f..1f,{grade=grade.copy(tint=it)})
            Adjust("Fade",grade.fade,0f..1f,{grade=grade.copy(fade=it)})
        }
    }
    fun updated(g: Grade)=when(section) {
        "Filters" ->g.copy(look=grade.look,lookAmount=grade.lookAmount)
        "Effects" ->g.copy(effect=grade.effect,effectAmount=grade.effectAmount,effectSpeed=grade.effectSpeed,clockOffsetUs=grade.clockOffsetUs)
        "Color" ->g.copy(brightness=grade.brightness,contrast=grade.contrast,saturation=grade.saturation,gamma=grade.gamma,vignette=grade.vignette,warmth=grade.warmth,tint=grade.tint,fade=grade.fade)
        else ->g
    }
    AutoSave(vm) {p ->p.copy(
        clips=p.clips.map {if(it.id==clip?.id) it.copy(effects=updated(it.effects),opacity=if(section=="Opacity") opacity else it.opacity) else it},
        images=p.images.map {if(it.id==image?.id) it.copy(effects=updated(it.effects),opacity=if(section=="Opacity") opacity else it.opacity) else it})}
}
