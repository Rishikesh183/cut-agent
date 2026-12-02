@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.cutagent.editor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.model.*
import java.util.Locale
import kotlin.math.*

private fun backgroundColor(hex: String)=Color(0xFF000000 or hex.removePrefix("#").toLong(16))

@Composable private fun BackgroundSwatch(background: Background,modifier: Modifier=Modifier) {
    Canvas(modifier.clip(RoundedCornerShape(10.dp))) {
        val first=backgroundColor(background.color)
        if(background.style=="solid") drawRect(first) else {
            // Match the shader's normalized-source projection on any thumbnail aspect.
            val angle=background.angle*PI.toFloat()/180
            val dx=cos(angle);val dy=sin(angle)
            val gradient=Offset(dx/size.width,dy/size.height)
            val distance=(abs(dx)+abs(dy))/(2*(gradient.x*gradient.x+gradient.y*gradient.y))
            val offset=gradient*distance
            drawRect(Brush.linearGradient(listOf(first,backgroundColor(background.secondColor)),center-offset,center+offset))
        }
    }
}

@Composable fun BackgroundPicker(vm: EditorViewModel,onDismiss: ()->Unit) {
    ModalBottomSheet(onDismissRequest=onDismiss,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),containerColor=Panel) {
        Text("Add background",fontSize=21.sp,modifier=Modifier.padding(horizontal=20.dp))
        Text("Adds 5 seconds at the end of Video. Edit duration and colors later.",color=Muted,fontSize=12.sp,modifier=Modifier.padding(horizontal=20.dp,vertical=8.dp))
        LazyVerticalGrid(columns=GridCells.Adaptive(76.dp),contentPadding=PaddingValues(16.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(16.dp),modifier=Modifier.fillMaxWidth().heightIn(max=440.dp)) {
            items(Backgrounds.presets,key={it.name}) {preset ->
                Column(Modifier.clickable(enabled=!vm.busy) {onDismiss();vm.addBackground(preset.background)},horizontalAlignment=Alignment.CenterHorizontally) {
                    BackgroundSwatch(preset.background,Modifier.fillMaxWidth().aspectRatio(9f/16f))
                    Text(preset.name,fontSize=12.sp,modifier=Modifier.padding(top=6.dp))
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable fun BackgroundInspector(vm: EditorViewModel,clip: Clip) {
    val saved=clip.background ?: return
    var background by remember {mutableStateOf(saved)}
    var duration by remember {mutableStateOf(String.format(Locale.US,"%.6f",seconds(clip.durationUs)).trimEnd('0').trimEnd('.'))}
    var ratio by remember {mutableStateOf(vm.project.output.ratio)}
    val preview=background.takeIf {runCatching {Backgrounds.validate(it)}.isSuccess} ?: saved
    Text("Background clip",fontSize=19.sp)
    Text("On the main Video track. Text and overlays appear above it.",color=Muted,fontSize=12.sp)
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(duration,{duration=it},label={Text("Duration · seconds")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.fillMaxWidth())
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Backgrounds.presets.forEach {preset ->
            Column(Modifier.width(72.dp).clickable {background=preset.background},horizontalAlignment=Alignment.CenterHorizontally) {
                BackgroundSwatch(preset.background,Modifier.fillMaxWidth().height(44.dp))
                Text(preset.name,fontSize=10.sp,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.padding(top=4.dp))
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        FilterChip(selected=background.style=="solid",onClick={background=background.copy(style="solid")},label={Text("Solid")})
        FilterChip(selected=background.style=="linear",onClick={background=background.copy(style="linear")},label={Text("Gradient")})
    }
    BackgroundSwatch(preview,Modifier.fillMaxWidth().height(64.dp))
    Spacer(Modifier.height(12.dp))
    var editingEnd by remember {mutableStateOf(false)}
    if(background.style=="linear") Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        FilterChip(selected=!editingEnd,onClick={editingEnd=false},label={Text("Start color")})
        FilterChip(selected=editingEnd,onClick={editingEnd=true},label={Text("End color")})
    }
    ColorWheelPicker(if(editingEnd && background.style=="linear") background.secondColor else background.color) {hex ->
        background=if(editingEnd && background.style=="linear") background.copy(secondColor=hex) else background.copy(color=hex)
    }
    if(background.style=="linear") {
        Spacer(Modifier.height(8.dp))
        Spacer(Modifier.height(12.dp))
        Adjust("Gradient direction · degrees",background.angle,0f..360f,{background=background.copy(angle=it)})
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf("Horizontal" to 0f,"Vertical" to 90f,"Diagonal" to 45f).forEach {(label,angle) ->
                FilterChip(selected=background.angle==angle,onClick={background=background.copy(angle=angle)},label={Text(label,fontSize=11.sp)})
            }
        }
        TextButton(onClick={background=background.copy(color=background.secondColor,secondColor=background.color)}) {Text("Swap colors")}
    }
    Spacer(Modifier.height(12.dp))
    Text("Canvas ratio · applies to the whole edit",color=Muted,fontSize=12.sp)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        (CanvasSize.ratios+if(ratio=="custom") listOf("custom") else emptyList()).forEach {value ->
            FilterChip(selected=ratio==value,onClick={ratio=value},label={Text(if(value=="original") "Default" else value,fontSize=12.sp)})
        }
    }
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick={vm.edit("Background moved") {Edits.reorder(it,clip.id,-1)}},enabled=!vm.busy,modifier=Modifier.weight(1f)) {Icon(Icons.Outlined.ArrowBack,null,Modifier.size(16.dp));Text("Earlier",fontSize=11.sp)}
        OutlinedButton(onClick={vm.edit("Background moved") {Edits.reorder(it,clip.id,1)}},enabled=!vm.busy,modifier=Modifier.weight(1f)) {Text("Later",fontSize=11.sp);Icon(Icons.Outlined.ArrowForward,null,Modifier.size(16.dp))}
    }
    AutoSave(vm) {p ->
        Backgrounds.validate(background)
        val number=requireNotNull(duration.toDoubleOrNull()) {"Enter a duration in seconds"}
        val span=micros(number)
        val current=p.clips.first {it.id==clip.id}
        val timed=if(span!=current.durationUs) Backgrounds.resize(p,clip.id,span) else p
        val output=if(ratio==p.output.ratio || ratio=="custom") p.output else if(ratio=="original") p.output.copy(ratio=ratio) else {
            val size=CanvasSize.preset(ratio,if(min(p.output.width,p.output.height)>900) 1080 else 720)
            p.output.copy(ratio=ratio,width=size.width,height=size.height)
        }
        timed.copy(clips=timed.clips.map {if(it.id==clip.id) it.copy(background=background) else it},output=output)
    }
}
