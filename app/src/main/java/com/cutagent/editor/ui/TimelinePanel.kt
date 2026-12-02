@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.cutagent.editor.ui

import android.graphics.Paint
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.model.*
import kotlin.math.*
import kotlinx.coroutines.delay

private fun layerColor(kind: LayerKind)=when(kind) {
    LayerKind.VIDEO ->TrackGreen;LayerKind.MOTION ->TrackTeal;LayerKind.IMAGE ->TrackAmber;LayerKind.TEXT ->TrackPurple;LayerKind.AUDIO ->TrackBlue
}
private class TimelineGesture {var down=Offset.Zero}

@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class,androidx.media3.common.util.ExperimentalApi::class])
@Composable fun TimelinePanel(vm: EditorViewModel,onEdit: ()->Unit={},onTransition: (String)->Unit={}) {
    val p=vm.project;val fps=p.output.fps
    val places=remember(p.clips) {p.placements()}
    val items=remember(p,vm.sources) {Layers.items(p,vm.sources)}
    var collapsedGroups by rememberSaveable(vm.row?.id) {mutableStateOf(listOf(LayerKind.MOTION.name))}
    var collapsedTracks by rememberSaveable(vm.row?.id) {mutableStateOf(emptyList<String>())}
    var previousIds by rememberSaveable(vm.row?.id) {mutableStateOf(items.map {it.id})}
    val rows=remember(p,vm.sources,collapsedGroups,collapsedTracks) {Layers.rows(p,vm.sources,collapsedGroups.toSet(),collapsedTracks.toSet())}
    val positioned=remember(rows) {var top=28;rows.map {row -> (row to top).also {top+=row.height}}}
    val height=28+rows.sumOf {it.height}
    fun toggleGroup(kind: LayerKind) {collapsedGroups=if(kind.name in collapsedGroups) collapsedGroups-kind.name else collapsedGroups+kind.name}
    fun toggleTrack(key: String) {collapsedTracks=if(key in collapsedTracks) collapsedTracks-key else collapsedTracks+key}
    LaunchedEffect(items.map {it.id}) {
        val added=items.filter {it.id !in previousIds}
        collapsedGroups=collapsedGroups-added.map {it.kind.name}.toSet()
        collapsedTracks=collapsedTracks.filterNot {key ->added.any {key.startsWith("lane:${it.kind.name}:")}}
        previousIds=items.map {it.id}
    }
    val density=LocalDensity.current.density
    val gesture=remember {TimelineGesture()}
    var zoomLevel by rememberSaveable {mutableFloatStateOf(0f)}
    val width=remember {mutableFloatStateOf(1f)}
    var trimDraft by remember {mutableStateOf<Clip?>(null)}
    var layerDraft by remember {mutableStateOf<LayerItem?>(null)}
    var moveDraft by remember {mutableStateOf<LayerItem?>(null)}
    var movePoint by remember {mutableStateOf<Offset?>(null)}
    var dropKind by remember {mutableStateOf<LayerKind?>(null)}
    var endMenu by remember {mutableStateOf<String?>(null)}
    var endPoint by remember {mutableStateOf(Offset.Zero)}
    val maxZoom=log2(fps*96f/72f)
    val rate=72*density*2.0.pow(zoomLevel.toDouble())
    val grid=TimelineViewport.ruler(rate,fps,82*density)
    fun offset()=TimelineViewport.centeredStart(vm.playhead.longValue,width.floatValue,rate)
    val paint=remember(density) {Paint(Paint.ANTI_ALIAS_FLAG).apply {textSize=10*density}}
    fun zoom(amount: Float) {zoomLevel=amount.coerceIn(-3f,maxZoom)}
    val pinch by rememberUpdatedState<(Float)->Unit>({factor ->zoom(zoomLevel+log2(factor.coerceAtLeast(.01f)))})
    fun timeAt(x: Float): Long {
        val t=TimelineViewport.time(x,offset(),rate)
        return TimelineViewport.snap(t,fps).coerceIn(0,p.durationUs)
    }
    fun rowAt(y: Float)=positioned.firstOrNull {(row,top) -> y/density>=top && y/density<top+row.height}?.first
    fun select(item: LayerItem) {vm.selected=item.id;vm.seek(item.startUs)}
    fun hit(row: LayerRow?,x: Float,edges: Boolean=false): LayerItem? {
        if(row==null || row.header) return null
        if(edges && row.expanded) row.children.firstOrNull {it.id==vm.selected}?.let {
            if(abs(x-TimelineViewport.x(it.startUs,offset(),rate))<=12*density ||
                abs(x-TimelineViewport.x(it.endUs,offset(),rate))<=18*density) return it
        }
        val time=TimelineViewport.time(x,offset(),rate)
        return row.children.firstOrNull {time>=it.startUs && time<it.endUs}
    }
    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
        Text("LAYERS",fontSize=11.sp,fontWeight=FontWeight.Bold,color=Muted)
        TextButton(onClick={collapsedGroups=if(collapsedGroups.size==LayerKind.entries.size) emptyList() else LayerKind.entries.map {it.name}}) {Text(if(collapsedGroups.size==LayerKind.entries.size) "Open all" else "Fold all",fontSize=10.sp)}
        Spacer(Modifier.weight(1f))
        Text(if(moveDraft!=null) "Drop on Video / Overlay" else "Drag to scrub",color=Muted,fontSize=10.sp)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
        Text("Zoom",color=Muted,fontSize=11.sp)
        IconButton(onClick={zoom(zoomLevel-.5f)},modifier=Modifier.size(38.dp)) {Icon(Icons.Outlined.Remove,"Zoom out",Modifier.size(18.dp))}
        Slider(zoomLevel,{zoom(it)},valueRange=-3f..maxZoom,modifier=Modifier.weight(1f).height(36.dp))
        IconButton(onClick={zoom(zoomLevel+.5f)},modifier=Modifier.size(38.dp)) {Icon(Icons.Outlined.Add,"Zoom in",Modifier.size(18.dp))}
        Text(if(grid.frames) "$fps fps" else "Seconds",color=Muted,fontSize=10.sp,modifier=Modifier.width(48.dp))
    }
    Row(Modifier.fillMaxWidth().height(height.dp).background(Color(0xFF10131A))) {
        Column(Modifier.width(94.dp).fillMaxHeight().background(Panel)) {
            Text("TRACKS",fontSize=9.sp,color=Muted,modifier=Modifier.height(28.dp).padding(start=9.dp,top=7.dp))
            rows.forEach {row ->
                val selected=row.children.any {it.id==vm.selected} || (!row.header && row.kind==LayerKind.VIDEO && vm.selectedClip!=null)
                val bring=remember(row.key) {BringIntoViewRequester()}
                LaunchedEffect(vm.selected,row.expanded,row.key) {if(selected) {delay(80);bring.bringIntoView()}}
                Row(Modifier.fillMaxWidth().height(row.height.dp).bringIntoViewRequester(bring).background(if(selected) layerColor(row.kind).copy(alpha=.12f) else Color.Transparent)
                    .clickable {if(row.header) toggleGroup(row.kind) else toggleTrack(row.key)}
                    .padding(start=8.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if(row.header) row.kind.label.uppercase() else if(row.kind==LayerKind.VIDEO) "Main track" else "${row.kind.label} ${row.laneIndex+1}",maxLines=1,overflow=TextOverflow.Ellipsis,
                            fontSize=if(row.header) 10.sp else 10.sp,color=if(row.header) layerColor(row.kind) else Color.White,fontWeight=if(row.header) FontWeight.Bold else FontWeight.Normal)
                    }
                    if(row.header || row.children.isNotEmpty()) IconButton(onClick={if(row.header) toggleGroup(row.kind) else toggleTrack(row.key)},modifier=Modifier.size(30.dp)) {
                        Icon(if(row.expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            "${if(row.expanded) "Collapse" else "Expand"} ${row.kind.label} ${if(row.header) "tracks" else "track ${row.laneIndex+1}"}",Modifier.size(16.dp),tint=layerColor(row.kind))
                    }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
        Canvas(Modifier.fillMaxSize().semantics {contentDescription="Layer timeline"}.onSizeChanged {width.floatValue=it.width.toFloat()}
            .pointerInput(Unit) {
                awaitEachGesture {
                    gesture.down=awaitFirstDown(requireUnconsumed=false).position
                    do {
                        val event=awaitPointerEvent(PointerEventPass.Initial)
                        if(event.changes.count {it.pressed}>=2) {
                            pinch(event.calculateZoom());event.changes.forEach {it.consume()}
                        }
                    } while(event.changes.any {it.pressed})
                }
            }
            .pointerInput(p,rows,rate,grid) {
                detectTapGestures(onDoubleTap={point ->
                    val row=rowAt(point.y)
                    hit(row,point.x)?.let {select(it);onEdit()}
                },onTap={point ->
                    val row=rowAt(point.y);val t=timeAt(point.x)
                    when {
                        row?.header==true ->toggleGroup(row.kind)
                        row!=null && row.children.isNotEmpty() -> {
                            hit(row,point.x,edges=true)?.let {item ->
                                vm.selected=item.id
                                if(abs(point.x-TimelineViewport.x(item.endUs,offset(),rate))<=18*density) {endMenu=item.id;endPoint=point}
                            }
                            vm.seek(t)
                        }
                        row?.kind==LayerKind.VIDEO -> {places.firstOrNull {t>=it.startUs && t<it.endUs}?.let {vm.selected=it.clip.id};vm.seek(t)}
                        else ->vm.seek(t)
                    }
                })
            }
            .pointerInput(p,rows,rate,grid,vm.selected,vm.busy) {
                val scrubOwner = Any()
                var mode="scrub";var initial: Placement?=null;var original: LayerItem?=null;var distance=0f;var scrubStart=0L
                try {
                    detectHorizontalDragGestures(onDragStart={
                        // This callback runs after touch slop, which may already be outside
                        // a narrow trim grip. Hit-test where the finger actually went down.
                        val point=gesture.down
                        distance=0f;mode="scrub";initial=null;original=null;scrubStart=vm.playhead.longValue
                        val row=rowAt(point.y)
                        if(!vm.busy && row?.kind==LayerKind.VIDEO && !row.header) {
                            val selected=places.firstOrNull {it.clip.id==vm.selected}
                            selected?.let {
                                val left=TimelineViewport.x(it.startUs,offset(),rate);val right=TimelineViewport.x(it.endUs,offset(),rate)
                                mode=when {abs(point.x-left)<=12*density ->"left";abs(point.x-right)<=12*density ->"right";else ->mode};initial=it
                            }
                        }
                        if(!vm.busy && row?.expanded==true) hit(row,point.x,edges=true)?.takeIf {it.id==vm.selected}?.let {item ->
                            val left=TimelineViewport.x(item.startUs,offset(),rate);val right=TimelineViewport.x(item.endUs,offset(),rate)
                            mode=when {abs(point.x-left)<=12*density ->"layer-left";abs(point.x-right)<=12*density ->"layer-right";else ->mode}
                            original=item
                        }
                        if (mode != "scrub") vm.player?.pause()
                    },onDragCancel={vm.finishScrub(scrubOwner);trimDraft=null;layerDraft=null},onDragEnd={
                        vm.finishScrub(scrubOwner)
                        trimDraft?.let {draft ->vm.edit("Trim saved") {Edits.trim(it,draft.id,draft.inUs,draft.outUs)}}
                        layerDraft?.let {draft ->vm.edit("Layer timing saved") {Layers.trim(it,draft.id,draft.startUs,draft.endUs)}}
                        trimDraft=null;layerDraft=null
                    }) {event,amount ->
                        event.consume();distance+=amount
                        val delta=(distance*SECOND/rate).roundToLong()
                        when(mode) {
                            "scrub" ->vm.scrubTo(scrubOwner, TimelineViewport.scrub(scrubStart,distance,rate,p.durationUs,fps))
                            "left","right" ->initial?.let {place ->val c=place.clip;val change=(delta*c.speed).roundToLong()
                                trimDraft=if(mode=="left") c.copy(inUs=(c.inUs+change).coerceIn(0,c.outUs-MIN_CLIP))
                                    else c.copy(outUs=(c.outUs+change).coerceIn(c.inUs+MIN_CLIP,if(c.background!=null) Backgrounds.MAX_DURATION else vm.sources[c.sourceId]?.durationUs ?: c.outUs))}
                            "layer-left","layer-right" ->original?.let {old ->
                                val music=p.music.firstOrNull {it.id==old.id}
                                val overlay=p.images.firstOrNull {it.id==old.id}?.takeIf {vm.sources[it.sourceId]?.image==false}
                                val sourceIn=music?.inUs ?: overlay?.inUs
                                val sourceSpeed=overlay?.speed ?:1f
                                val sourceId=music?.sourceId ?: overlay?.sourceId
                                layerDraft=when(mode) {
                                    "layer-left" ->old.copy(startUs=(old.startUs+delta).coerceIn(max(0,old.startUs-((sourceIn ?: old.startUs)/sourceSpeed.toDouble()).toLong()),old.endUs-MIN_CLIP))
                                    else -> {val limit=if(sourceId==null) p.durationUs else min(p.durationUs,old.startUs+((vm.sources[sourceId]!!.durationUs-sourceIn!!)/sourceSpeed.toDouble()).toLong())
                                        old.copy(endUs=(old.endUs+delta).coerceIn(old.startUs+MIN_CLIP,limit))}
                                }
                            }
                        }
                    }
                } finally {
                    vm.finishScrub(scrubOwner)
                }
            }
            .pointerInput(p,rows,rate,vm.busy) {
                var original: LayerItem?=null;var distance=0f;var point=Offset.Zero
                detectDragGesturesAfterLongPress(onDragStart={point ->
                    distance=0f
                    val row=rowAt(point.y)
                    original=if(vm.busy) null else if(row?.kind==LayerKind.VIDEO && !row.header) {
                        val time=TimelineViewport.time(point.x,offset(),rate)
                        places.firstOrNull {time in it.startUs until it.endUs && it.clip.background==null}?.let {
                            LayerItem(it.clip.id,LayerKind.VIDEO,vm.sources[it.clip.sourceId]?.name.orEmpty(),it.startUs,it.endUs)
                        }
                    } else hit(row,point.x)
                    movePoint=point;dropKind=row?.kind
                    original?.let {vm.selected=it.id;vm.player?.pause()}
                },onDragCancel={moveDraft=null;movePoint=null;dropKind=null},onDragEnd={
                    val old=original;val draft=moveDraft
                    val target=dropKind
                    if(old!=null && draft!=null) vm.edit("Layer moved") {p ->when {
                        old.kind==LayerKind.VIDEO && target==LayerKind.IMAGE ->LayerTransfer.toOverlay(p,old.id,vm.sources,draft.startUs)
                        old.kind==LayerKind.IMAGE && target==LayerKind.VIDEO ->LayerTransfer.toMain(p,old.id,vm.sources,draft.startUs)
                        old.kind!=LayerKind.VIDEO ->Layers.shift(p,old.id,draft.startUs-old.startUs)
                        else ->p
                    }}
                    moveDraft=null;movePoint=null;dropKind=null;original=null
                }) {event,amount ->original?.let {old ->
                    event.consume();distance+=amount.x
                    point=(movePoint ?:Offset.Zero)+amount;movePoint=point;dropKind=rowAt(point.y)?.kind
                    val delta=(distance*SECOND/rate).roundToLong().coerceIn(-old.startUs,p.durationUs-old.endUs)
                    moveDraft=old.copy(startUs=old.startUs+delta,endUs=old.endUs+delta)
                }}
            }) {
            val offset=offset()
            val ticks=TimelineViewport.ticks(offset,size.width,rate,grid,fps,p.durationUs)
            fun px(time: Long)=TimelineViewport.x(time,offset,rate)
            fun label(text: String,x: Float,y: Float,color: Color) {paint.color=color.toArgb();drawContext.canvas.nativeCanvas.drawText(text,x,y,paint)}
            fun strip(text: String,id: String,from: Long,to: Long,y: Float,h: Float,color: Color) {
                val a=px(from);val b=px(to);if(b<0 || a>size.width || b<=a) return
                val left=max(a,-8*density);val right=min(b,size.width+8*density);val selected=vm.selected==id
                drawRoundRect(color.copy(alpha=if(selected) .95f else .55f),Offset(left,y),Size(right-left,h),CornerRadius(5*density))
                ticks.forEach {tick ->val x=px(tick.timeUs)
                    if(x>left+6*density && x<right-6*density) drawLine(Color.White.copy(alpha=.18f),Offset(x,y+4*density),Offset(x,y+h-4*density),density)}
                if(selected) {
                    drawRoundRect(Color.White,Offset(left,y),Size(right-left,h),CornerRadius(5*density),style=Stroke(density))
                    listOf(a,b-6*density).forEach {x ->if(x>=-6*density && x<=size.width) drawRoundRect(Color.White.copy(alpha=.8f),Offset(x,y),Size(6*density,h),CornerRadius(2*density))}
                }
                if(right-left>18*density) clipRect(max(0f,left)+8*density,y,min(size.width,right)-8*density,y+h) {
                    label(text,a+9*density,y+17*density,Ink)
                    if(h>=38*density) label("${timecode(from)} – ${timecode(to)}",a+9*density,y+32*density,Ink.copy(alpha=.7f))
                }
            }
            clipRect {
                ticks.forEach {tick ->val x=px(tick.timeUs)
                    drawLine(Muted.copy(alpha=.5f),Offset(x,20*density),Offset(x,26*density),density);label(tick.label,x+3*density,14*density,Muted)}
                positioned.forEach {(row,top) ->
                    val y=top*density;val h=row.height*density
                    if(moveDraft!=null && dropKind==row.kind && row.kind in listOf(LayerKind.VIDEO,LayerKind.IMAGE))
                        drawRect(Lime.copy(alpha=.12f),Offset(0f,y),Size(size.width,h))
                    drawLine(Panel,Offset(0f,y+h),Offset(size.width,y+h),density)
                    when {
                        row.header -> {
                            drawRect(layerColor(row.kind).copy(alpha=.045f),Offset(0f,y),Size(size.width,h))
                            if(row.count==0) label("+ Layer to add ${row.kind.label.lowercase()}",9*density,y+23*density,Muted)
                            else if(!row.expanded && row.kind==LayerKind.VIDEO) places.forEach {place ->
                                strip("",place.clip.id,place.startUs,place.endUs,y+8*density,h-16*density,layerColor(row.kind))}
                            else if(!row.expanded) items.filter {it.kind==row.kind}.forEach {item ->
                                strip("",item.id,item.startUs,item.endUs,y+8*density,h-16*density,layerColor(row.kind))}
                        }
                        row.kind==LayerKind.VIDEO ->places.forEachIndexed {i,place ->
                            val c=trimDraft?.takeIf {it.id==place.clip.id} ?: place.clip
                            val from=if(trimDraft?.id==c.id) place.startUs+(c.inUs-place.clip.inUs).div(c.speed).toLong() else place.startUs
                            strip("${i+1} ${c.background?.let {Backgrounds.label(it)} ?: vm.sources[c.sourceId]?.name.orEmpty()}",c.id,from,from+c.durationUs,y+3*density,h-6*density,TrackGreen)
                        }
                        row.kind==LayerKind.MOTION ->places.forEach {place ->
                            place.clip.keys.forEach {k ->val x=px(place.startUs+k.timeUs);if(x in 0f..size.width) label("◆",x-4*density,y+20*density,TrackTeal)}
                            place.clip.pointEffects.forEach {e ->strip(e.preset.uppercase(),place.clip.id,place.startUs+e.timeUs,place.startUs+e.timeUs+e.durationUs,y+3*density,h-6*density,TrackAmber)}
                            if(place.clip.entrance.preset!="none") strip("IN",place.clip.id,place.startUs,place.startUs+min(place.clip.entrance.durationUs,place.clip.durationUs/2),y+3*density,h-6*density,TrackTeal)
                            if(place.clip.exit.preset!="none") strip("OUT",place.clip.id,place.endUs-min(place.clip.exit.durationUs,place.clip.durationUs/2),place.endUs,y+3*density,h-6*density,TrackTeal)
                        }
                        row.children.isNotEmpty() ->row.children.forEach {saved ->
                            val item=moveDraft?.takeIf {it.id==saved.id} ?:layerDraft?.takeIf {it.id==saved.id} ?:saved
                            strip(if(row.expanded) item.label else "",item.id,item.startUs,item.endUs,y+3*density,h-6*density,layerColor(row.kind))
                        }
                    }
                }
                val playhead=size.width*.5f
                drawLine(Lime,Offset(playhead,0f),Offset(playhead,size.height),2*density);drawCircle(Lime,3*density,Offset(playhead,4*density))
                moveDraft?.let {moving ->movePoint?.let {point ->
                    val y=(point.y-16*density).coerceIn(28*density,(size.height-32*density).coerceAtLeast(28*density))
                    strip(moving.label,moving.id,moving.startUs,moving.endUs,y,30*density,layerColor(moving.kind))
                }}
            }
        }
        val mainRow=positioned.firstOrNull {(row,_) ->row.kind==LayerKind.VIDEO && !row.header}
        mainRow?.let {(row,top) ->
            places.dropLast(1).forEachIndexed {index,place ->
                val x=TimelineViewport.x(place.endUs,offset(),rate)/density
                if(x>=-18f && x<=width.floatValue/density+18f) {
                    val active=place.clip.transition.preset!="none"
                    IconButton(onClick={if(!vm.busy) onTransition(place.clip.id)},enabled=!vm.busy,
                        modifier=Modifier.offset(x=(x-18).dp,y=(top+row.height/2f-18).dp).size(36.dp)
                            .background(if(active) TrackPurple else Panel,androidx.compose.foundation.shape.RoundedCornerShape(9.dp))
                            .border(1.dp,if(active) Lime else Muted,androidx.compose.foundation.shape.RoundedCornerShape(9.dp))) {
                        Icon(Icons.Outlined.Add,"${if(active) "Edit" else "Add"} transition between clips ${index+1} and ${index+2}",Modifier.size(21.dp),tint=if(active) Lime else Color.White)
                    }
                }
            }
        }
        Box(Modifier.offset(x=(endPoint.x/density).dp,y=(endPoint.y/density).dp).size(1.dp)) {
            DropdownMenu(expanded=endMenu!=null,onDismissRequest={endMenu=null}) {
                val id=endMenu
                if(id!=null && items.any {it.id==id}) LayerEnds.options(p,id,vm.sources).forEach {option ->
                    DropdownMenuItem(text={Column {
                        Text(option.label)
                        Text("${timecode(option.endUs)}"+if(option.sourceLimited) " · source limit" else "",fontSize=10.sp,color=Muted)
                    }},onClick={
                        endMenu=null;vm.edit(null) {LayerEnds.apply(it,id,option,vm.sources)}
                    })
                }
            }
        }
        }
    }
    Text("Pinch to zoom · hold media and drag between Video / Overlay · drag edges to trim · tap right edge for end options",fontSize=9.sp,color=Muted,modifier=Modifier.padding(horizontal=14.dp,vertical=8.dp))
}
