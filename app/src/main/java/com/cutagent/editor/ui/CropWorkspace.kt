@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.ColorSpace
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.*

@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
@Composable fun CropWorkspace(vm: EditorViewModel,targetId: String,onClose: ()->Unit) {
    val clip=vm.project.clips.firstOrNull {it.id==targetId}
    val image=vm.project.images.firstOrNull {it.id==targetId}
    val source=vm.sources[clip?.sourceId ?: image?.sourceId]
    BackHandler(onBack=onClose)
    DisposableEffect(targetId) {vm.setCropWorkspaceActive(true);onDispose {vm.geometryGestureActive=false;vm.setCropWorkspaceActive(false)}}
    if(source==null) {TextButton(onClick=onClose) {Text("Back to editor")};return}
    val saved=clip?.geometry?.crop ?: image?.crop ?: SourceCrop()
    var crop by remember(targetId) {mutableStateOf(saved)}
    var selectedRatio by remember(targetId) {mutableStateOf("Free")}
    var manual by remember {mutableStateOf(false)}
    var manualEpoch by remember {mutableIntStateOf(0)}
    var valid by remember {mutableStateOf(true)}
    var edited by remember(targetId) {mutableStateOf(false)}
    var lastSaved by remember(targetId) {mutableStateOf(saved)}
    LaunchedEffect(saved) {
        if(saved!=lastSaved) {
            if(valid && crop==lastSaved && !vm.geometryGestureActive) {crop=saved;manualEpoch++}
            lastSaved=saved
        }
    }
    val aspect=source.displayWidth.toFloat().coerceAtLeast(1f)/source.displayHeight.coerceAtLeast(1)
    val lock=when(selectedRatio) {"Free" ->null;"Original" ->aspect;else ->selectedRatio.split(':').let {it[0].toFloat()/it[1].toFloat()}}
    fun setCrop(value: SourceCrop) {crop=value;valid=true;edited=true;manualEpoch++}
    val sourceTime=clip?.let {c ->
        val start=vm.project.placements().first {it.clip.id==c.id}.startUs
        (c.inUs+((vm.playhead.longValue-start).coerceIn(0,c.durationUs)*c.speed).toLong()).coerceIn(c.inUs,(c.outUs-1000).coerceAtLeast(c.inUs))
    } ?: image?.let {it.inUs+((vm.playhead.longValue-it.startUs).coerceIn(0,(it.endUs-it.startUs-1000).coerceAtLeast(0))*it.speed).toLong()} ?: 0L
    Column(Modifier.fillMaxSize().background(Ink)) {
        Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick=onClose) {Icon(Icons.Outlined.ArrowBack,"Close crop")}
            Column(Modifier.weight(1f)) {
                Text(if(clip!=null) "Crop clip" else "Crop overlay",fontSize=17.sp)
                Text(if(vm.autoSavePending || vm.busy) "Saving…" else "Saved automatically",color=Muted,fontSize=10.sp)
            }
            TextButton(onClick={selectedRatio="Free";setCrop(SourceCrop())}) {Text("Reset")}
            TextButton(onClick=onClose) {Text("Close")}
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(24.dp),contentAlignment=Alignment.Center) {
            val width=min(maxWidth.value,maxHeight.value*aspect).dp
            Box(Modifier.size(width,width/aspect).background(Color.Black)) {
                CropSourcePreview(source,sourceTime)
                CropHandles(crop,aspect,lock,{setCrop(it)},{vm.geometryGestureActive=it})
            }
        }
        Text("Drag an edge or corner to crop · drag inside to reposition",color=Muted,fontSize=11.sp,modifier=Modifier.padding(horizontal=16.dp,vertical=6.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=12.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            (listOf("Free","Original")+CanvasSize.ratios.drop(1)).forEach {ratio ->
                FilterChip(selected=selectedRatio==ratio,onClick={
                    selectedRatio=ratio
                    if(ratio!="Free") runCatching {CanvasGeometry.cropToRatio(source.displayWidth,source.displayHeight,if(ratio=="Original") "original" else ratio)}
                        .onSuccess {setCrop(it)}.onFailure {selectedRatio="Free";vm.error="Source dimensions are unavailable. Use manual crop."}
                },label={Text(ratio,fontSize=12.sp)})
            }
        }
        Row(Modifier.fillMaxWidth().clickable {manual=!manual;manualEpoch++}.padding(horizontal=16.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
            Text("Manual edge percentages",fontSize=12.sp,modifier=Modifier.weight(1f))
            Icon(if(manual) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,if(manual) "Close manual crop" else "Open manual crop")
        }
        if(manual) Column(Modifier.fillMaxWidth().heightIn(max=180.dp).verticalScroll(rememberScrollState()).padding(horizontal=16.dp)) {
            key(manualEpoch) {CropManualFields(crop) {value ->
                valid=value!=null
                if(value!=null) {crop=value;selectedRatio="Free";edited=true}
            }}
        }
        AutoSave(vm) {p ->
            require(valid) {"Finish the crop percentages"}
            if(edited) CropEdits.apply(p,targetId,crop,vm.sources) else p
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable private fun CropManualFields(initial: SourceCrop,onChange: (SourceCrop?)->Unit) {
    fun formatted(f: Float)=String.format(Locale.US,"%.4f",f*100)
    var left by remember {mutableStateOf(formatted(initial.left))};var right by remember {mutableStateOf(formatted(initial.right))}
    var top by remember {mutableStateOf(formatted(initial.top))};var bottom by remember {mutableStateOf(formatted(initial.bottom))}
    fun emit() {
        val numbers=listOf(left,right,top,bottom).map {it.toFloatOrNull()?.div(100)}
        val candidate=if(numbers.any {it==null}) null else SourceCrop(numbers[0]!!,numbers[1]!!,numbers[2]!!,numbers[3]!!)
        onChange(candidate?.takeIf {runCatching {CanvasGeometry.validate(ClipGeometry(crop=it))}.isSuccess})
    }
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(left,{left=it;emit()},label={Text("Left · %")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.weight(1f))
        OutlinedTextField(right,{right=it;emit()},label={Text("Right · %")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.weight(1f))
    }
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(top,{top=it;emit()},label={Text("Top · %")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.weight(1f))
        OutlinedTextField(bottom,{bottom=it;emit()},label={Text("Bottom · %")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.weight(1f))
    }
    Spacer(Modifier.height(8.dp))
}

@Composable private fun CropHandles(crop: SourceCrop,aspect: Float,lockedAspect: Float?,onChange: (SourceCrop)->Unit,onDragging: (Boolean)->Unit) {
    val latest by rememberUpdatedState(crop)
    Canvas(Modifier.fillMaxSize().pointerInput(aspect,lockedAspect) {
        var original=latest;var draft=latest;var handle=CropHandle.NONE
        detectDragGestures(onDragStart={point ->
            original=latest;draft=original
            handle=CropGeometry.hit(original,point.x/size.width,point.y/size.height,24.dp.toPx()/size.width,24.dp.toPx()/size.height)
            if(handle!=CropHandle.NONE) onDragging(true)
        },onDragCancel={if(handle!=CropHandle.NONE) onChange(original);onDragging(false)},onDragEnd={onDragging(false)}) {change,delta ->
            if(handle!=CropHandle.NONE) {change.consume();draft=CropGeometry.drag(draft,handle,delta.x/size.width,delta.y/size.height,aspect,lockedAspect);onChange(draft)}
        }
    }) {
        val l=crop.left*size.width;val r=(1-crop.right)*size.width;val t=crop.top*size.height;val b=(1-crop.bottom)*size.height
        val shade=Color.Black.copy(alpha=.58f)
        drawRect(shade,Offset.Zero,Size(size.width,t));drawRect(shade,Offset(0f,b),Size(size.width,size.height-b))
        drawRect(shade,Offset(0f,t),Size(l,b-t));drawRect(shade,Offset(r,t),Size(size.width-r,b-t))
        drawRect(Color.White,Offset(l,t),Size(r-l,b-t),style=Stroke(1.dp.toPx()))
        for(i in 1..2) {
            val x=l+(r-l)*i/3;val y=t+(b-t)*i/3
            drawLine(Color.White.copy(alpha=.35f),Offset(x,t),Offset(x,b),1.dp.toPx())
            drawLine(Color.White.copy(alpha=.35f),Offset(l,y),Offset(r,y),1.dp.toPx())
        }
        val corner=minOf(18.dp.toPx(),(r-l)/3,(b-t)/3);val stroke=3.dp.toPx()
        for(x in listOf(l,r)) for(y in listOf(t,b)) {
            drawLine(Color.White,Offset(x,y),Offset(x+if(x==l) corner else -corner,y),stroke)
            drawLine(Color.White,Offset(x,y),Offset(x,y+if(y==t) corner else -corner),stroke)
        }
        val midX=(l+r)/2;val midY=(t+b)/2;val gripX=min(28.dp.toPx(),(r-l)/2);val gripY=min(28.dp.toPx(),(b-t)/2)
        for(y in listOf(t,b)) drawLine(Color.White,Offset(midX-gripX/2,y),Offset(midX+gripX/2,y),4.dp.toPx())
        for(x in listOf(l,r)) drawLine(Color.White,Offset(x,midY-gripY/2),Offset(x,midY+gripY/2),4.dp.toPx())
    }
}

@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
@Composable private fun CropSourcePreview(source: Source,timeUs: Long) {
    val context=LocalContext.current
    var error by remember(source.id) {mutableStateOf<String?>(null)}
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var active by remember {mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))}
    DisposableEffect(lifecycle) {
        val observer=LifecycleEventObserver {_,event ->if(event==Lifecycle.Event.ON_START) active=true else if(event==Lifecycle.Event.ON_STOP) active=false}
        lifecycle.addObserver(observer);onDispose {lifecycle.removeObserver(observer)}
    }
    if(source.image) {
        val bitmap by produceState<Bitmap?>(null,source.id) {
            val decoded=withContext(Dispatchers.IO) {runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(File(source.path))) {decoder,info,_ ->
                    decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE;decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                    val factor=min(1.0,sqrt(2_097_152.0/(info.size.width.toDouble()*info.size.height)))
                    decoder.setTargetSize(max(1,(info.size.width*factor).roundToInt()),max(1,(info.size.height*factor).roundToInt()))
                }
            }}
            value=decoded.getOrNull();error=decoded.exceptionOrNull()?.message
        }
        bitmap?.let {Image(it.asImageBitmap(),"Source image",contentScale=ContentScale.Fit,modifier=Modifier.fillMaxSize())}
    } else {
        val player=remember(source.id,active) {if(!active) null else ExoPlayer.Builder(context).build().also {
            it.volume=0f;it.addListener(object: Player.Listener {override fun onPlayerError(e: PlaybackException) {error=e.message}})
            it.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(File(source.path))));it.prepare();it.seekTo(timeUs/1000)
        }}
        DisposableEffect(player) {onDispose {player?.release()}}
        AndroidView(factory={PlayerView(it).apply {useController=false;resizeMode=AspectRatioFrameLayout.RESIZE_MODE_FIT;setShutterBackgroundColor(android.graphics.Color.BLACK)}},update={it.player=player},modifier=Modifier.fillMaxSize())
    }
    error?.let {Text("Source preview unavailable: $it",color=MaterialTheme.colorScheme.error,modifier=Modifier.padding(12.dp))}
}
