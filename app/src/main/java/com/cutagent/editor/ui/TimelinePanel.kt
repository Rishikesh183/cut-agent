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
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.core.graphics.toColorInt
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.model.*
import kotlin.math.*
import kotlinx.coroutines.*

private fun layerColor(kind: LayerKind)=when(kind) {
    LayerKind.VIDEO ->TrackGreen;LayerKind.MOTION ->TrackTeal;LayerKind.IMAGE ->TrackAmber;LayerKind.TEXT ->TrackPurple;LayerKind.AUDIO ->TrackBlue
}
private class TimelineGesture {
    var down=Offset.Zero
    var downTime=0L
}

@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class,androidx.media3.common.util.ExperimentalApi::class])
@Composable fun TimelinePanel(vm: EditorViewModel,onEdit: ()->Unit={},onTransition: (String)->Unit={}) {
    val p=vm.project;val fps=p.output.fps
    val places=remember(p.clips) {p.placements()}
    val items=remember(p,vm.sources) {Layers.items(p,vm.sources)}
    var collapsedGroups by rememberSaveable(vm.row?.id) {mutableStateOf(emptyList<String>())}
    var collapsedTracks by rememberSaveable(vm.row?.id) {mutableStateOf(emptyList<String>())}
    var previousIds by rememberSaveable(vm.row?.id) {mutableStateOf(items.map {it.id})}
    var moveDraft by remember {mutableStateOf<LayerItem?>(null)}
    val showDropTarget = moveDraft?.kind == LayerKind.VIDEO
    val rows=remember(p,vm.sources,collapsedGroups,collapsedTracks,showDropTarget) {
        Layers.rows(p,vm.sources,collapsedGroups.toSet(),collapsedTracks.toSet()).filter { row ->
            !row.header || (!row.expanded && row.count>0) || (showDropTarget && row.kind==LayerKind.IMAGE && row.count==0)
        }
    }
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
    var zoomLevel by rememberSaveable {mutableFloatStateOf(if(p.durationUs>=12*SECOND) -1f else 0f)}
    var zoomMenu by remember { mutableStateOf(false) }
    var trimPan by remember { mutableFloatStateOf(0f) }
    var trimmingLeft by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val width=remember {mutableFloatStateOf(1f)}
    var trimDraft by remember {mutableStateOf<Clip?>(null)}
    var layerDraft by remember {mutableStateOf<LayerItem?>(null)}
    var movePoint by remember {mutableStateOf<Offset?>(null)}
    var dropKind by remember {mutableStateOf<LayerKind?>(null)}
    var endMenu by remember {mutableStateOf<String?>(null)}
    var endPoint by remember {mutableStateOf(Offset.Zero)}
    val maxZoom=log2(fps*96f/72f)
    val rate=72*density*2.0.pow(zoomLevel.toDouble())
    val grid=TimelineViewport.ruler(rate,fps,82*density)
    fun offset()=TimelineViewport.centeredStart(vm.playhead.longValue,width.floatValue,rate)+trimPan*SECOND/rate
    // Hold the opposite end still while trimming. Move the neighbors with the dragged edge.
    val draftPlaces = remember(places,trimDraft,trimmingLeft) {
        val draft=trimDraft
        if(draft==null) places else {
            val index=places.indexOfFirst {it.clip.id==draft.id}
            if(index<0) places else {
                val change=draft.durationUs-places[index].clip.durationUs
                places.mapIndexed {i,place ->
                    val shift=when {
                        trimmingLeft && i<=index -> -change
                        !trimmingLeft && i>index -> change
                        else -> 0L
                    }
                    Placement(if(i==index) draft else place.clip,place.startUs+shift)
                }
            }
        }
    }
    val sources=vm.sources
    val visiblePlaces by rememberUpdatedState(draftPlaces)
    val cells=remember(places,sources,rate,density) { derivedStateOf {
        filmTiles(visiblePlaces,sources,offset(),rate,width.floatValue+4*48*density,48*density,
            trimDraft?.let { draft -> places.find {it.clip.id==draft.id} })
    } }
    val filmstrip=rememberFilmstrip(sources,vm.playing || trimDraft!=null || layerDraft!=null,cells)
    val paint=remember(density) {Paint(Paint.ANTI_ALIAS_FLAG).apply {textSize=10*density}}
    fun zoom(amount: Float) {zoomLevel=amount.coerceIn(-3f,maxZoom)}
    val pinch by rememberUpdatedState<(Float)->Unit>({factor ->zoom(zoomLevel+log2(factor.coerceAtLeast(.01f)))})
    fun timeAt(x: Float): Long {
        val t=TimelineViewport.time(x,offset(),rate)
        return TimelineViewport.snap(t,fps).coerceIn(0,p.durationUs)
    }
    fun rowAt(y: Float)=positioned.firstOrNull {(row,top) -> y/density>=top && y/density<top+row.height}?.first
    val liveRowAt by rememberUpdatedState<(Float)->LayerRow?>({rowAt(it)})
    fun select(id: String, start: Long, end: Long) {
        vm.player?.pause()
        vm.selected=id
        if(vm.playhead.longValue !in start until end) vm.seek(start)
    }
    fun clipAt(x: Float): Placement? {
        if(x<TimelineViewport.x(0,offset(),rate)) return null
        val time = TimelineViewport.time(x,offset(),rate)
        return places.firstOrNull {time in it.startUs until it.endUs}
    }
    fun hit(row: LayerRow?,x: Float,edges: Boolean=false): LayerItem? {
        if(row==null || row.header) return null
        if(edges && row.expanded) row.children.firstOrNull {it.id==vm.selected}?.let {
            if(abs(x-TimelineViewport.x(it.startUs,offset(),rate))<=12*density ||
                abs(x-TimelineViewport.x(it.endUs,offset(),rate))<=18*density) return it
        }
        if(x<TimelineViewport.x(0,offset(),rate)) return null
        val time=TimelineViewport.time(x,offset(),rate)
        return row.children.firstOrNull {time>=it.startUs && time<it.endUs}
    }
    // Give a selected edge priority over long-press moves, even if the finger
    // rests on the grip for a moment before starting the drag.
    fun grip(row: LayerRow?, x: Float): Boolean? {
        if (row == null || row.header || !row.expanded) return null
        val main = if (row.kind == LayerKind.VIDEO) places.find { it.clip.id == vm.selected } else null
        val layer = row.children.find { it.id == vm.selected }
        val start = main?.startUs ?: layer?.startUs ?: return null
        val end = main?.endUs ?: layer?.endUs ?: return null
        val dl = abs(x - TimelineViewport.x(start, offset(), rate))
        val dr = abs(x - TimelineViewport.x(end, offset(), rate))
        return if (min(dl, dr) <= (if (main != null) 17 else 12) * density) dl <= dr else null
    }
    val liveGrip by rememberUpdatedState<(Offset)->Boolean?>({grip(rowAt(it.y),it.x)})
    // The rail takes one icon's width. The timeline has no empty group rows.
    Row(Modifier.fillMaxWidth().height(height.dp).background(Color(0xFF10131A))) {
        Column(Modifier.width(54.dp).fillMaxHeight().background(Panel)) {
            Box(Modifier.fillMaxWidth().height(28.dp).clickable { zoomMenu=true },contentAlignment=Alignment.Center) {
                Icon(Icons.Outlined.ZoomIn,"Timeline zoom",Modifier.size(19.dp),tint=Muted)
                DropdownMenu(zoomMenu,{zoomMenu=false}) {
                    Row(Modifier.width(264.dp).padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(if(grid.frames) "Frames · $fps fps" else "Seconds",color=Lime,fontSize=12.sp)
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick={
                            collapsedGroups=if(collapsedGroups.isEmpty()) LayerKind.entries.map {it.name} else emptyList()
                            zoomMenu=false
                        }) {Text(if(collapsedGroups.isEmpty()) "Fold all" else "Open all")}
                    }
                    Row(Modifier.width(264.dp),verticalAlignment=Alignment.CenterVertically) {
                        IconButton(onClick={zoom(zoomLevel-.5f)}) {Icon(Icons.Outlined.Remove,"Zoom out")}
                        Slider(zoomLevel,{zoom(it)},valueRange=-3f..maxZoom,modifier=Modifier.weight(1f))
                        IconButton(onClick={zoom(zoomLevel+.5f)}) {Icon(Icons.Outlined.Add,"Zoom in")}
                    }
                }
            }
            rows.forEach {row ->
                val selected=row.children.any {it.id==vm.selected} || (!row.header && row.kind==LayerKind.VIDEO && vm.selectedClip!=null)
                val bring=remember(row.key) {BringIntoViewRequester()}
                LaunchedEffect(vm.selected,row.expanded,row.key) {if(selected) {delay(80);bring.bringIntoView()}}
                val group = row.header || row.children.isEmpty()
                val name = if(group) row.kind.label else "${row.kind.label} ${row.laneIndex+1}"
                val icon = when(row.kind) {
                    LayerKind.VIDEO -> Icons.Outlined.Movie
                    LayerKind.IMAGE -> Icons.Outlined.Layers
                    LayerKind.MOTION -> Icons.Outlined.Animation
                    LayerKind.TEXT -> Icons.Outlined.TextFields
                    LayerKind.AUDIO -> Icons.Outlined.MusicNote
                }
                Column(Modifier.fillMaxWidth().height(row.height.dp).bringIntoViewRequester(bring)
                    .background(if(selected) layerColor(row.kind).copy(alpha=.12f) else Color.Transparent)
                    .clickable {if(group) toggleGroup(row.kind) else toggleTrack(row.key)}
                    .semantics {contentDescription="${if(row.expanded) "Collapse" else "Expand"} ${row.kind.label} ${if(group) "tracks" else "track ${row.laneIndex+1}"}"},
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                    Icon(if(row.expanded) icon else Icons.Outlined.ExpandMore,null,Modifier.size(16.dp),tint=layerColor(row.kind))
                    Text(name,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=9.sp,lineHeight=11.sp,color=if(selected) Color.White else Muted)
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
        Canvas(Modifier.fillMaxSize().semantics {contentDescription="Layer timeline"}.onSizeChanged {width.floatValue=it.width.toFloat()}
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down=awaitFirstDown(requireUnconsumed=false)
                    gesture.down=down.position
                    gesture.downTime=down.uptimeMillis
                    if(!vm.busy && liveGrip(down.position)!=null) vm.player?.pause()
                    do {
                        val event=awaitPointerEvent(PointerEventPass.Initial)
                        if(event.changes.count {it.pressed}>=2) {
                            pinch(event.calculateZoom());event.changes.forEach {it.consume()}
                        }
                    } while(event.changes.any {it.pressed})
                }
            }
            .pointerInput(p,rows,rate,grid) {
                var lastId: String?=null
                var lastPoint=Offset.Zero
                var lastTime=0L
                // Act on release without waiting through the double-tap timeout.
                detectTapGestures(onTap={point ->
                    val row=rowAt(point.y)
                    fun choose(id: String,start: Long,end: Long) {
                        val edit=lastId==id && gesture.downTime-lastTime in 1..viewConfiguration.doubleTapTimeoutMillis &&
                            (lastPoint-point).getDistance()<24*density
                        select(id,start,end)
                        lastId=if(edit) null else id
                        lastTime=gesture.downTime
                        lastPoint=point
                        if(edit) onEdit()
                    }
                    val t=timeAt(point.x)
                    val edge=if(row?.kind==LayerKind.VIDEO && !row.header) places.dropLast(1).minByOrNull {
                        abs(point.x-TimelineViewport.x(it.endUs,offset(),rate))
                    } else null
                    val videoTop = positioned.firstOrNull { it.first==row }?.second ?: 0
                    when {
                        row?.header==true ->toggleGroup(row.kind)
                        edge!=null && abs(point.x-TimelineViewport.x(edge.endUs,offset(),rate))<=14*density &&
                            abs(point.y-(videoTop+(row?.height ?: 0)/2f)*density)<=14*density -> if(!vm.busy) onTransition(edge.clip.id)
                        row?.kind==LayerKind.VIDEO ->clipAt(point.x)?.let {
                            choose(it.clip.id,it.startUs,it.endUs)
                        } ?: vm.navigateTo(t)
                        row!=null && row.children.isNotEmpty() -> {
                            val item=hit(row,point.x,edges=true)
                            if(item==null) vm.navigateTo(t) else {
                                // Evaluate the edge before a selection can recenter the viewport.
                                val onEnd=abs(point.x-TimelineViewport.x(item.endUs,offset(),rate))<=14*density
                                if(onEnd) {
                                    vm.player?.pause()
                                    vm.selected=item.id
                                    endMenu=item.id;endPoint=point
                                } else choose(item.id,item.startUs,item.endUs)
                            }
                        }
                        else ->vm.navigateTo(t)
                    }
                })
            }
            .pointerInput(p,rows,rate,grid,vm.selected,vm.busy) {
                val scrubOwner = Any()
                var mode="scrub";var initial: Placement?=null;var original: LayerItem?=null;var distance=0f;var scrubStart=0L
                var panJob: Job?=null
                var panSpeed=0f
                fun updateEdge() {
                    val saved=initial ?: return
                    val c=saved.clip
                    val index=p.clips.indexOf(c)
                    val neighbor=p.clips.getOrNull(index+if(trimmingLeft) -1 else 1)
                    val limit=if(c.background!=null) Backgrounds.MAX_DURATION else vm.sources[c.sourceId]?.durationUs ?: c.outUs
                    val delta=TimelineViewport.snap(((distance+trimPan)*SECOND/rate).roundToLong(),fps)
                    val draft=TimelineCut.edge(c,trimmingLeft,delta,limit,neighbor,minOf(160_000L,(9*density*SECOND/rate).roundToLong()))
                    if (draft != trimDraft) {
                        trimDraft=draft
                        vm.previewTrim(scrubOwner,TrimFrame.main(saved,draft,trimmingLeft,fps))
                    }
                }
                fun reset() {
                    panJob?.cancel();panJob=null;panSpeed=0f;trimPan=0f;trimDraft=null;layerDraft=null
                }
                try {
                    detectHorizontalDragGestures(onDragStart={
                        // This callback runs after touch slop, which may already be outside
                        // a narrow trim grip. Hit-test where the finger actually went down.
                        val point=gesture.down
                        distance=0f;mode="scrub";initial=null;original=null;scrubStart=vm.playhead.longValue
                        val row=rowAt(point.y)
                        val left=grip(row,point.x)
                        if (!vm.busy && left!=null) {
                            trimmingLeft=left
                            if(row?.kind==LayerKind.VIDEO) {
                                initial=places.find {it.clip.id==vm.selected}
                                mode=if(left) "left" else "right"
                            } else {
                                original=row?.children?.find {it.id==vm.selected}
                                mode=if(left) "layer-left" else "layer-right"
                            }
                        }
                    },onDragCancel={vm.cancelTrim(scrubOwner);vm.finishScrub(scrubOwner);reset()},onDragEnd={
                        if(mode=="scrub") {
                            vm.finishScrub(scrubOwner)
                            if(vm.selectedClip!=null) vm.selectAtPlayhead()
                        } else vm.commitTrim(scrubOwner,trimDraft?.takeIf {it!=initial?.clip},layerDraft?.takeIf {it!=original})
                        reset()
                    }) {event,_ ->
                        event.consume()
                        distance=event.position.x-gesture.down.x
                        val delta=(distance*SECOND/rate).roundToLong()
                        when(mode) {
                            "scrub" ->vm.scrubTo(scrubOwner, TimelineViewport.scrub(scrubStart,distance,rate,p.durationUs,fps))
                            "left","right" -> {
                                updateEdge()
                                val margin=26*density
                                val x=event.position.x
                                panSpeed=when {
                                    x<margin -> x-margin
                                    x>width.floatValue-margin -> x-width.floatValue+margin
                                    else -> 0f
                                }.coerceIn(-margin,margin)*.22f
                                if(panSpeed!=0f && panJob==null) panJob=scope.launch {
                                    delay(180)
                                    while(isActive) {
                                        val before=trimDraft
                                        val previous=trimPan
                                        if(panSpeed!=0f) {
                                            trimPan+=panSpeed
                                            updateEdge()
                                            val c=trimDraft!!
                                            val i=p.clips.indexOfFirst {it.id==c.id}
                                            val neighbor=p.clips.getOrNull(i+if(trimmingLeft) -1 else 1)
                                            val aligned=c.sourceId.isNotEmpty() && neighbor?.sourceId==c.sourceId &&
                                                (if(trimmingLeft) c.inUs==neighbor.outUs else c.outUs==neighbor.inUs)
                                            if(aligned && c!=initial?.clip) panSpeed=0f
                                            if(before==c && (c.inUs==0L && trimmingLeft && panSpeed<0 ||
                                                c.outUs-c.inUs==MIN_CLIP ||
                                                !trimmingLeft && panSpeed>0 && c.outUs==(vm.sources[c.sourceId]?.durationUs ?: Backgrounds.MAX_DURATION))) {
                                                trimPan=previous
                                            }
                                        }
                                        delay(24)
                                    }
                                }
                            }
                            "layer-left","layer-right" ->original?.let {old ->
                                val music=p.music.firstOrNull {it.id==old.id}
                                val overlay=p.images.firstOrNull {it.id==old.id}?.takeIf {vm.sources[it.sourceId]?.image==false}
                                val sourceIn=music?.inUs ?: overlay?.inUs
                                val sourceSpeed=overlay?.speed ?:1f
                                val sourceId=music?.sourceId ?: overlay?.sourceId
                                // Imported cues can be shorter than the normal minimum grip span.
                                val minimum=minOf(MIN_CLIP,old.endUs-old.startUs)
                                val draft=when(mode) {
                                    "layer-left" ->old.copy(startUs=(old.startUs+delta).coerceIn(max(0,old.startUs-((sourceIn ?: old.startUs)/sourceSpeed.toDouble()).toLong()),old.endUs-minimum))
                                    else -> {val limit=if(sourceId==null) p.durationUs else min(p.durationUs,old.startUs+((vm.sources[sourceId]!!.durationUs-sourceIn!!)/sourceSpeed.toDouble()).toLong())
                                        old.copy(endUs=(old.endUs+delta).coerceIn(old.startUs+minimum,max(old.endUs,limit)))}
                                }
                                if (draft!=layerDraft) {
                                    layerDraft=draft
                                    vm.previewTrim(scrubOwner,TrimFrame.layer(old,draft,trimmingLeft,fps,overlay))
                                }
                            }
                        }
                    }
                } finally {
                    vm.cancelTrim(scrubOwner);vm.finishScrub(scrubOwner);reset()
                }
            }
            .pointerInput(p,rate,vm.busy) {
                awaitEachGesture {
                    val down=awaitFirstDown(requireUnconsumed=false)
                    if(vm.busy || grip(liveRowAt(down.position.y),down.position.x)!=null) return@awaitEachGesture
                    val point=awaitLongPressOrCancellation(down.id)?.position ?: return@awaitEachGesture
                    val row=liveRowAt(point.y)
                    val old=if(row?.kind==LayerKind.VIDEO && !row.header) {
                        clipAt(point.x)?.takeIf {it.clip.background==null}?.let {
                            LayerItem(it.clip.id,LayerKind.VIDEO,vm.sources[it.clip.sourceId]?.name.orEmpty(),it.startUs,it.endUs)
                        }
                    } else hit(row,point.x)
                    if(old==null) return@awaitEachGesture
                    var distance=0f
                    movePoint=point;dropKind=row?.kind;moveDraft=old
                    vm.selected=old.id;vm.player?.pause()
                    try {
                        val released=drag(down.id) {event ->
                            val amount=event.positionChange()
                            event.consume();distance+=amount.x
                            movePoint=event.position;dropKind=liveRowAt(event.position.y)?.kind
                            val delta=(distance*SECOND/rate).roundToLong().coerceIn(-old.startUs,p.durationUs-old.endUs)
                            moveDraft=old.copy(startUs=old.startUs+delta,endUs=old.endUs+delta)
                        }
                        val draft=moveDraft
                        val target=dropKind
                        if(released && draft!=null) vm.edit(null) {p ->when {
                            old.kind==LayerKind.VIDEO && target==LayerKind.IMAGE ->LayerTransfer.toOverlay(p,old.id,vm.sources,draft.startUs)
                            old.kind==LayerKind.IMAGE && target==LayerKind.VIDEO ->LayerTransfer.toMain(p,old.id,vm.sources,draft.startUs)
                            old.kind!=LayerKind.VIDEO ->Layers.shift(p,old.id,draft.startUs-old.startUs)
                            else ->p
                        }}
                    } finally {
                        moveDraft=null;movePoint=null;dropKind=null
                    }
                }
            }) {
            val offset=offset()
            val ticks=TimelineViewport.ticks(offset,size.width,rate,grid,fps,p.durationUs)
            fun px(time: Long)=TimelineViewport.x(time,offset,rate)
            fun label(text: String,x: Float,y: Float,color: Color) {paint.color=color.toArgb();drawContext.canvas.nativeCanvas.drawText(text,x,y,paint)}
            val tiles=cells.value
            fun strip(text: String,id: String,from: Long,to: Long,y: Float,h: Float,color: Color,clip: Clip?=null) {
                val a=px(from);val b=px(to);if(b<0 || a>size.width || b<=a) return
                val left=max(a,-8*density);val right=min(b,size.width+8*density);val selected=vm.selected==id
                val corner=CornerRadius(5*density)
                val bg=clip?.background
                val fill=if(bg!=null) Color(bg.color.toColorInt()) else color.copy(alpha=if(selected) .95f else .66f)
                drawRoundRect(fill,Offset(left,y),Size(right-left,h),corner)
                if(clip!=null && bg==null) {
                    clipRect(left,y,right,y+h) {
                        for(tile in tiles) {
                            if(tile.clipId!=clip.id || tile.x+tile.width<=a || tile.x>=b) continue
                            val picture=filmstrip[tile.key] ?: continue
                            val side=min(picture.width,picture.height)
                            drawImage(picture,srcOffset=IntOffset((picture.width-side)/2,(picture.height-side)/2),srcSize=IntSize(side,side),
                                dstOffset=IntOffset(tile.x.roundToInt(),y.roundToInt()),dstSize=IntSize(ceil(tile.width).toInt(),h.roundToInt()))
                        }
                    }
                }
                if(selected) {
                    val grip=min(11*density,(b-a)*.45f)
                    drawRoundRect(Color.White,Offset(left,y),Size(right-left,h),corner,style=Stroke(2*density))
                    listOf(a,b-grip).forEach {x ->if(x>=-grip && x<=size.width) {
                        drawRoundRect(Color.White,Offset(x,y),Size(grip,h),CornerRadius(3*density))
                        if(grip>=5*density) drawLine(Ink,Offset(x+grip/2,y+h*.32f),Offset(x+grip/2,y+h*.68f),1.6f*density)
                    }}
                }
                val labelStart=max(0f,a)+if(selected) 14*density else 6*density
                val labelEnd=min(size.width,b)-if(selected) 13*density else 3*density
                if(labelEnd>labelStart && text.isNotBlank()) clipRect(labelStart,y,labelEnd,y+h) {
                    if(clip!=null) {
                        drawRoundRect(Ink.copy(alpha=.76f),Offset(labelStart,y+4*density),Size(paint.measureText(text)+10*density,16*density),CornerRadius(4*density))
                        label(text,labelStart+5*density,y+16*density,Color.White)
                    } else label(text,labelStart,y+h/2+3*density,Ink)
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
                            if(row.count==0) label("Drop here to make an overlay",9*density,y+23*density,Lime)
                            else if(!row.expanded && row.kind==LayerKind.VIDEO) places.forEach {place ->
                                strip("",place.clip.id,place.startUs,place.endUs,y+8*density,h-16*density,layerColor(row.kind))}
                            else if(!row.expanded) items.filter {it.kind==row.kind}.forEach {item ->
                                strip("",item.id,item.startUs,item.endUs,y+8*density,h-16*density,layerColor(row.kind))}
                        }
                        row.kind==LayerKind.VIDEO -> {
                            draftPlaces.forEach {place ->
                                val c=place.clip
                                if(px(place.endUs)>=0 && px(place.startUs)<=size.width) {
                                    val badge=if(trimDraft?.id==c.id) {
                                        (if(trimmingLeft) "In " else "Out ")+timecode(if(trimmingLeft) c.inUs else c.outUs)
                                    } else timecode(c.durationUs)+(if(c.speed!=1f) "  ${c.speed}×" else "")
                                    strip(badge,c.id,place.startUs,place.endUs,y+3*density,h-6*density,TrackGreen,c)
                                }
                            }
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
                val edge=trimDraft?.let {draftPlaces.firstOrNull {place -> place.clip.id==it.id} }?.let {
                    if(trimmingLeft) it.startUs else it.endUs
                } ?: layerDraft?.let {if(trimmingLeft) it.startUs else it.endUs}
                val marker=edge?.let {px(it).coerceIn(0f,size.width)} ?: playhead
                drawLine(Lime,Offset(marker,0f),Offset(marker,size.height),2*density)
                drawCircle(Lime,3*density,Offset(marker,4*density))
                // Draw joins in the same gesture surface as the grips. A tap opens transitions,
                // a horizontal drag at exactly the same point still reaches the selected edge.
                val main=positioned.firstOrNull {it.first.kind==LayerKind.VIDEO && !it.first.header}
                if(main!=null && trimDraft==null) {
                    val cy=(main.second+main.first.height/2f)*density
                    places.forEachIndexed { i,place ->
                        val x=px(place.endUs)
                        if(i<places.lastIndex && x>=-12*density && x<size.width+12*density) {
                            val active=place.clip.transition.preset!="none"
                            val d=11*density
                            drawRoundRect(if(active) TrackPurple else Color.White,Offset(x-d,cy-d),Size(2*d,2*d),CornerRadius(6*density))
                            drawLine(Ink,Offset(x-d/2,cy),Offset(x+d/2,cy),2*density)
                            drawLine(Ink,Offset(x,cy-d/2),Offset(x,cy+d/2),2*density)
                        }
                    }
                }
                vm.trimFrame?.let { frame ->
                    val duration=trimDraft?.durationUs ?: layerDraft?.let {it.endUs-it.startUs} ?: 0L
                    val value=(if(frame.left) "In  " else "Out  ")+trimTime(frame.boundaryUs)+"   ·   "+trimTime(duration)
                    val w=paint.measureText(value)+20*density
                    drawRoundRect(Lime,Offset(playhead-w/2,2*density),Size(w,22*density),CornerRadius(8*density))
                    label(value,playhead-w/2+10*density,17*density,Ink)
                }
                moveDraft?.let {moving ->movePoint?.let {point ->
                    val y=(point.y-16*density).coerceIn(28*density,(size.height-32*density).coerceAtLeast(28*density))
                    strip(moving.label,moving.id,moving.startUs,moving.endUs,y,30*density,layerColor(moving.kind))
                }}
            }
        }
        // Semantic targets have no pointer handler. All touch input goes through the canvas,
        // so the same spot supports a transition tap and a trim drag.
        val mainRow=positioned.firstOrNull {it.first.kind==LayerKind.VIDEO && !it.first.header}
        if(mainRow!=null && trimDraft==null && !vm.playing) {
            places.forEachIndexed {i,place ->
                val x=TimelineViewport.x(place.endUs,offset(),rate)/density
                if(i<places.lastIndex && x in 0f..width.floatValue/density) {
                    val action=if(place.clip.transition.preset=="none") "Add" else "Edit"
                    Box(Modifier.offset(x=(x-14).dp,y=(mainRow.second+mainRow.first.height/2-14).dp)
                        .size(28.dp).semantics {
                            role=Role.Button
                            contentDescription="$action transition between clips ${i+1} and ${i+2}"
                            onClick { if(!vm.busy) onTransition(place.clip.id);!vm.busy }
                        })
                }
            }
        }
        Box(Modifier.offset { IntOffset(endPoint.x.roundToInt(),endPoint.y.roundToInt()) }.size(1.dp)) {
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

}

internal fun trimTime(us: Long): String {
    val ms=(us+500)/1000
    return "%02d:%02d.%03d".format(java.util.Locale.US,ms/60000,(ms/1000)%60,ms%1000)
}
