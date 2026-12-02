package com.cutagent.editor.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cutagent.editor.model.WheelColor
import kotlin.math.*

@Composable fun ColorWheelPicker(value: String,onChange: (String)->Unit) {
    var hsv by remember {mutableStateOf(runCatching {WheelColor.parse(value)}.getOrDefault(WheelColor(0f,0f,1f)))}
    LaunchedEffect(value) {if(value.uppercase()!=hsv.hex()) runCatching {WheelColor.parse(value)}.onSuccess {hsv=it}}
    val latest by rememberUpdatedState(hsv)
    val change by rememberUpdatedState(onChange)
    val interaction=LocalAutoSaveInteraction.current
    DisposableEffect(Unit) {onDispose {interaction?.dragging=false}}
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(18.dp)) {
        Canvas(Modifier.size(156.dp).pointerInput(Unit) {
            awaitEachGesture {
                val down=awaitFirstDown();interaction?.dragging=true
                fun update(point: Offset) {
                    val radius=min(size.width,size.height)/2f
                    hsv=latest.at(point.x-size.width/2f,point.y-size.height/2f,radius)
                    // Picking a hue from black should produce a visible color immediately.
                    if(hsv.value==0f) hsv=hsv.copy(value=1f)
                    change(hsv.hex())
                }
                try {update(down.position);down.consume();do {
                    val event=awaitPointerEvent();event.changes.firstOrNull {it.pressed}?.let {update(it.position)}
                    event.changes.forEach {it.consume()}
                } while(event.changes.any {it.pressed})} finally {interaction?.dragging=false}
            }
        }) {
            val radius=size.minDimension/2
            drawCircle(Brush.sweepGradient(listOf(Color.Red,Color.Yellow,Color.Green,Color.Cyan,Color.Blue,Color.Magenta,Color.Red)))
            drawCircle(Brush.radialGradient(listOf(Color.White,Color.Transparent),radius=radius))
            val r=hsv.hue*PI.toFloat()/180
            val point=center+Offset(cos(r),sin(r))*radius*hsv.saturation
            drawCircle(Color.Black,7.dp.toPx(),point,style=Stroke(3.dp.toPx()));drawCircle(Color.White,7.dp.toPx(),point,style=Stroke(1.5.dp.toPx()))
        }
        Column(Modifier.weight(1f)) {
            Box(Modifier.size(42.dp).background(runCatching {Color(android.graphics.Color.parseColor(value))}.getOrDefault(Color.White),CircleShape).border(1.dp,Muted,CircleShape))
            Text(hsv.hex(),fontSize=12.sp,modifier=Modifier.padding(top=8.dp))
            Text("Hue & saturation",color=Muted,fontSize=10.sp)
        }
    }
    Text("Brightness",color=Muted,fontSize=11.sp)
    Slider(hsv.value,{interaction?.dragging=true;hsv=hsv.copy(value=it);onChange(hsv.hex())},onValueChangeFinished={interaction?.dragging=false})
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        listOf("#FFFFFF","#000000","#FFE135","#FF4266","#00D4FF","#B8F36B","#A78BFA","#FF8A3D").forEach {hex ->
            Box(Modifier.size(30.dp).background(Color(android.graphics.Color.parseColor(hex)),CircleShape).border(1.dp,Muted,CircleShape).semantics {contentDescription="Choose color $hex"}.clickable {
                hsv=WheelColor.parse(hex);onChange(hex)
            })
        }
    }
}
