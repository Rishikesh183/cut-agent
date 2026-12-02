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
import java.util.Locale
import kotlin.math.abs

private fun number(v: Long)=String.format(Locale.US,"%.6f",seconds(v))
private fun us(value: String): Long {val n=value.toDoubleOrNull();require(n!=null && n.isFinite() && n>=0);return micros(n)}

@Composable internal fun LayerMotionInspector(vm: EditorViewModel) {
    val clip=vm.selectedClip;val image=vm.project.images.firstOrNull {it.id==vm.selected}
    if(clip==null && image==null) return
    val id=image?.id ?:clip!!.id
    val keys=image?.keys ?:clip!!.keys;val mask=image?.mask ?:clip!!.mask
    val duration=image?.let {it.endUs-it.startUs} ?:clip!!.durationUs
    val start=image?.startUs ?:vm.project.placements().first {it.clip.id==id}.startUs
    val current=(vm.playhead.longValue-start).coerceIn(0,duration)
    var key by remember {mutableStateOf(Motion.at(keys,current,mask).copy(timeUs=current))}
    var time by remember {mutableStateOf(number(current))}
    var selectedTime by remember {mutableStateOf(keys.firstOrNull {abs(it.timeUs-current)<1000}?.timeUs)}
    var maskKeys by remember {mutableStateOf(keys.any {it.maskX!=null || it.maskY!=null})}
    fun draft()=key.copy(timeUs=us(time),maskX=if(maskKeys) key.maskX ?:mask.x else null,maskY=if(maskKeys) key.maskY ?:mask.y else null)
    fun changed(p: Project,remove: Long?=null,clear: Boolean=false): Project {
        val value=if(remove==null && !clear) draft() else null
        require(value==null || value.timeUs<=duration) {"Keep key time inside the layer"}
        fun updated(old: List<MotionKey>)=if(clear) emptyList() else (old.filterNot {
            abs(it.timeUs-(remove ?:selectedTime ?:value!!.timeUs))<1000 || value!=null && abs(it.timeUs-value.timeUs)<1000
        }+listOfNotNull(value)).sortedBy {it.timeUs}
        return p.copy(clips=p.clips.map {if(it.id==id) it.copy(keys=updated(it.keys)) else it},images=p.images.map {if(it.id==id) it.copy(keys=updated(it.keys)) else it})
    }
    Heading("Motion keys","Layer-local time. Opacity and blur animate independently of the base layer settings. Back easing adds overshoot.")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        keys.forEach {k ->InputChip(selected=selectedTime==k.timeUs,onClick={selectedTime=k.timeUs;key=Motion.at(keys,k.timeUs,mask);time=number(k.timeUs);maskKeys=k.maskX!=null || k.maskY!=null;vm.seek(start+k.timeUs)},label={Text("◆ ${timecode(k.timeUs)}",fontSize=11.sp)})}
    }
    NumberField("Key time · seconds",time,{time=it},Modifier.fillMaxWidth())
    TextButton(onClick={val t=(vm.playhead.longValue-start).coerceIn(0,duration);time=number(t);key=Motion.at(keys,t,mask);selectedTime=keys.firstOrNull {abs(it.timeUs-t)<1000}?.timeUs}) {Text("Use playhead time")}
    Adjust("Scale · 0.5 = 50%",key.scale,.1f..4f,{key=key.copy(scale=it)})
    Adjust("Pan X",key.x,0f..1f,{key=key.copy(x=it)});Adjust("Pan Y",key.y,0f..1f,{key=key.copy(y=it)})
    Adjust("Rotation",key.rotation,-180f..180f,{key=key.copy(rotation=it)})
    Adjust("Key opacity · %",key.opacity*100,0f..100f,{key=key.copy(opacity=it/100)})
    Adjust("Key blur · %",key.blur*100,0f..100f,{key=key.copy(blur=it/100)})
    Toggle("Keyframe mask position",maskKeys,{maskKeys=it})
    if(maskKeys) {
        Text("Choose a mask in Mask first. A Linear mask moving from X 0 to 1 makes a wipe reveal.",color=Muted,fontSize=11.sp)
        Adjust("Mask X",key.maskX ?:mask.x,0f..1f,{key=key.copy(maskX=it)})
        Adjust("Mask Y",key.maskY ?:mask.y,0f..1f,{key=key.copy(maskY=it)})
    }
    Choice("Easing to next key",Motion.easings,key.easing,{key=key.copy(easing=it,easeStart=0f,easeEnd=1f)})
    Text(if(selectedTime==null) "Add a keyframe to record this pose." else "Selected keyframe changes save automatically.",color=Muted,fontSize=11.sp)
    Button(onClick={vm.edit(null) {changed(it)};selectedTime=runCatching {us(time)}.getOrNull()},enabled=!vm.busy,modifier=Modifier.fillMaxWidth()) {Text("Add / update key")}
    TextButton(onClick={vm.edit(null) {changed(it,remove=us(time))};selectedTime=null},enabled=!vm.busy) {Text("Remove selected key")}
    TextButton(onClick={vm.edit(null) {changed(it,clear=true)};selectedTime=null},enabled=!vm.busy) {Text("Remove all")}
    OutlinedButton(onClick={vm.edit(null) {p ->p.copy(clips=p.clips.map {if(it.id==id) it.copy(keys=MotionPresets.fade(it.keys,duration,it.mask)) else it},images=p.images.map {if(it.id==id) it.copy(keys=MotionPresets.fade(it.keys,duration,it.mask)) else it})};selectedTime=null},enabled=!vm.busy) {Text("Add fade in / out keys")}
    Text("For consecutive main-track photos, tap the + between them and choose Photo crossfade.",color=Muted,fontSize=11.sp)
    AutoSave(vm) {p ->if(selectedTime==null) p else changed(p)}
}

@Composable internal fun PointEffectInspector(vm: EditorViewModel) {
    val clip=vm.selectedClip;val image=vm.project.images.firstOrNull {it.id==vm.selected}
    if(clip==null && image==null) return
    val id=image?.id ?:clip!!.id;val events=image?.pointEffects ?:clip!!.pointEffects
    val start=image?.startUs ?:vm.project.placements().first {it.clip.id==id}.startUs
    val duration=image?.let {it.endUs-it.startUs} ?:clip!!.durationUs
    var preset by remember {mutableStateOf("flash")}
    var time by remember {mutableStateOf(number((vm.playhead.longValue-start).coerceIn(0,duration)))}
    var length by remember {mutableFloatStateOf(.3f)}
    var amount by remember {mutableFloatStateOf(.7f)}
    var editing by remember {mutableStateOf<String?>(null)}
    fun event(): PointEffect {
        val at=us(time);require(at<duration) {"Choose a time before the layer ends"}
        val base=events.firstOrNull {it.id==editing} ?:PointEffect(id=editing ?:newId())
        return base.copy(preset=preset,timeUs=at,durationUs=minOf(micros(length.toDouble()),duration-at),amount=amount)
    }
    fun update(p: Project,e: PointEffect?) : Project {
        fun changed(old: List<PointEffect>)=(old.filterNot {it.id==(e?.id ?:editing)}+listOfNotNull(e)).sortedBy {it.timeUs}
        return p.copy(clips=p.clips.map {if(it.id==id) it.copy(pointEffects=changed(it.pointEffects)) else it},images=p.images.map {if(it.id==id) it.copy(pointEffects=changed(it.pointEffects)) else it})
    }
    Heading("Point effects","Flash or shake at a chosen layer-local time, without splitting. These combine with the full-clip effect.")
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {events.forEach {e ->
        InputChip(selected=editing==e.id,onClick={editing=e.id;preset=e.preset;time=number(e.timeUs);length=seconds(e.durationUs).toFloat();amount=e.amount;vm.seek(start+e.timeUs)},label={Text("${e.preset} · ${timecode(e.timeUs)}",fontSize=11.sp)})
    }}
    Choice("Point effect",listOf("flash","shake"),preset,{preset=it})
    NumberField("Effect time · seconds",time,{time=it},Modifier.fillMaxWidth())
    TextButton(onClick={time=number((vm.playhead.longValue-start).coerceIn(0,duration))}) {Text("Use playhead time")}
    Adjust("Point duration · seconds",length,.05f..2f,{length=it})
    Choice("Quick duration",listOf("0.2","0.3","0.4"),length.toString(),{length=it.toFloat()})
    Adjust("Point strength · %",amount*100,0f..100f,{amount=it/100})
    Button(onClick={val e=runCatching {event()}.getOrElse {vm.error=it.message;return@Button};vm.edit(null) {update(it,e)};editing=e.id},enabled=!vm.busy) {Text(if(editing==null) "Add point effect" else "Update point effect")}
    if(editing!=null) {
        TextButton(onClick={editing=null}) {Text("New point effect")}
        TextButton(onClick={vm.edit(null) {update(it,null)};editing=null},enabled=!vm.busy) {Text("Remove point effect")}
    }
    AutoSave(vm) {p ->if(editing==null) p else update(p,event())}
}

@Composable internal fun PhotoFrameInspector(vm: EditorViewModel) {
    val clip=vm.selectedClip;val image=vm.project.images.firstOrNull {it.id==vm.selected}
    val id=image?.id ?:clip?.id ?:return
    var frame by remember {mutableStateOf(image?.frame ?:clip!!.frame)}
    Heading("Border & shadow","Design a white polaroid card or add a border and soft drop shadow. The frame follows the layer and fades with it.")
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        listOf("None","White border","Polaroid","Shadow").forEach {name ->OutlinedButton(onClick={frame=when(name) {
            "White border" ->PhotoFrame(border=8f);"Polaroid" ->PhotoFrames.polaroid;"Shadow" ->PhotoFrame(shadowOpacity=.5f);else ->PhotoFrame()
        }}) {Text(name,fontSize=11.sp)}}
    }
    Adjust("Border width",frame.border,0f..80f,{frame=frame.copy(border=it)})
    Adjust("Extra bottom padding",frame.bottom,0f..160f,{frame=frame.copy(bottom=it)})
    ColorWheelPicker(frame.color) {frame=frame.copy(color=it)}
    Adjust("Shadow opacity · %",frame.shadowOpacity*100,0f..100f,{frame=frame.copy(shadowOpacity=it/100)})
    Adjust("Shadow softness",frame.shadowBlur,0f..80f,{frame=frame.copy(shadowBlur=it)})
    Adjust("Shadow offset X",frame.shadowX,-80f..80f,{frame=frame.copy(shadowX=it)})
    Adjust("Shadow offset Y",frame.shadowY,-80f..80f,{frame=frame.copy(shadowY=it)})
    if(frame.shadowOpacity>0) ColorWheelPicker(frame.shadowColor) {frame=frame.copy(shadowColor=it)}
    AutoSave(vm) {p ->p.copy(images=p.images.map {if(it.id==id) it.copy(frame=frame) else it},clips=p.clips.map {if(it.id==id) it.copy(frame=frame) else it})}
}

@Composable internal fun OverlayAnimationInspector(vm: EditorViewModel,image: ImageLayer) {
    var enter by remember {mutableStateOf(image.entrance)};var exit by remember {mutableStateOf(image.exit)}
    Heading("Overlay animations","Animate the layer at its start/end. Motion also offers per-key opacity, blur and mask position.")
    AnimationFields("Entrance",enter,{enter=it},onPreview={vm.previewClipAnimation(image.id,it,false)},previewEnabled=vm.player!=null && !vm.busy)
    AnimationFields("Exit",exit,{exit=it},onPreview={vm.previewClipAnimation(image.id,it,true)},previewEnabled=vm.player!=null && !vm.busy)
    AutoSave(vm) {p ->p.copy(images=p.images.map {if(it.id==image.id) it.copy(entrance=enter,exit=exit) else it})}
}
