@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.engine.TitleRaster
import com.cutagent.editor.model.*
import kotlinx.coroutines.CancellationException

private data class Selectable(val id: String,val startUs: Long,val endUs: Long,val box: SelectionBox,
    val image: ImageLayer?=null,val title: Title?=null)

/** One stable input receiver: updates to a draft never cancel the active drag. */
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class,androidx.media3.common.util.ExperimentalApi::class])
@Composable internal fun PreviewSelection(vm: EditorViewModel,onEditText: ()->Unit,modifier: Modifier=Modifier) {
    var viewSize by remember {mutableStateOf(IntSize.Zero)}
    val canvas=vm.canvas
    val pixels=LocalDensity.current
    val radius=with(pixels) {22.dp.toPx()}
    val grip=with(pixels) {5.dp.toPx()}
    val items=remember(vm.project,vm.overlayDraft,vm.sources,canvas,viewSize,vm.previewEdge) {
        if(viewSize.width==0 || viewSize.height==0) emptyList() else buildList {
            val w=viewSize.width.toFloat();val h=viewSize.height.toFloat()
            vm.project.images.forEach {saved ->
                val layer=vm.overlayDraft?.image?.takeIf {it.id==saved.id} ?: saved
                vm.sources[layer.sourceId]?.let {source ->add(Selectable(layer.id,layer.startUs,layer.endUs,
                    SelectionTransform.imageBox(layer,source,canvas,w,h),image=layer))}
            }
            val preview=CanvasSize.preview(canvas,vm.previewEdge)
            vm.project.titles.forEach {saved ->
                val layer=vm.overlayDraft?.title?.takeIf {it.id==saved.id} ?: saved
                add(Selectable(layer.id,layer.startUs,layer.endUs,TitleRaster.box(layer,preview,w,h),title=layer))
            }
        }
    }
    val latestItems by rememberUpdatedState(items)
    val editText by rememberUpdatedState(onEditText)
    val active=items.firstOrNull {!vm.playing && it.id==vm.selected && vm.playhead.longValue in it.startUs until it.endUs}
    Canvas(modifier.onSizeChanged {viewSize=it}.pointerInput(vm,canvas) {
        var lastTapId: String?=null;var lastTapTime=0L
        awaitEachGesture {
            val down=awaitFirstDown(requireUnconsumed=false)
            val point=CanvasPoint(down.position.x,down.position.y)
            val visible=latestItems.filter {vm.playhead.longValue in it.startUs until it.endUs}
            val selected=visible.firstOrNull {it.id==vm.selected}
            val selectedHandle=selected?.box?.hit(point,radius)
            val target=if(selectedHandle!=null) selected else visible.asReversed().firstOrNull {it.box.contains(point)}
            val handle=if(target==selected) selectedHandle ?: TransformHandle.MOVE else TransformHandle.MOVE
            val wasSelected=target?.id==vm.selected
            if(target!=null) vm.player?.pause()
            val clip=if(target==null) vm.project.placements().firstOrNull {vm.playhead.longValue in it.startUs until it.endUs}?.clip?.takeIf {it.background==null} else null
            if(target!=null && !wasSelected) vm.selected=target.id
            else if(clip!=null && vm.selected!=clip.id) vm.selected=clip.id
            var picture=target?.image
            var text=target?.title
            var geometry=clip?.let {vm.geometryDraft?.takeIf {d ->d.clipId==it.id}?.geometry ?: it.geometry}
            var moved=false
            try {
                do {
                    val event=awaitPointerEvent()
                    val change=event.changes.firstOrNull {it.id==down.id} ?: event.changes.first()
                    val current=CanvasPoint(change.position.x,change.position.y)
                    val pan=event.calculatePan();val zoom=event.calculateZoom()
                    if(event.changes.any {it.pressed} && (moved || current.distance(point)>viewConfiguration.touchSlop || zoom!=1f)) {
                        if(!moved) {vm.geometryGestureActive=true;vm.player?.pause();vm.player?.setScrubbingModeEnabled(true)}
                        val dx=pan.x/size.width;val dy=pan.y/size.height
                        when {
                            picture!=null -> {
                                picture=if(handle==TransformHandle.MOVE) CanvasManipulation.image(picture!!,dx,dy,zoom)
                                    else SelectionTransform.image(target!!.image!!,SelectionTransform.delta(target.box,handle,point,current))
                                vm.previewOverlay(OverlayDraft(image=picture))
                            }
                            text!=null -> {
                                text=if(handle==TransformHandle.MOVE) CanvasManipulation.title(text!!,dx,dy,zoom)
                                    else {
                                        val delta=SelectionTransform.delta(target!!.box,handle,point,current)
                                        if(handle in listOf(TransformHandle.LEFT,TransformHandle.RIGHT,TransformHandle.TOP,TransformHandle.BOTTOM))
                                            TextStyle.reflow(target.title!!,target.box,delta,size.width.toFloat())
                                        else SelectionTransform.title(target.title!!,delta)
                                    }
                                vm.previewOverlay(OverlayDraft(title=text))
                            }
                            clip!=null && geometry!=null -> {
                                geometry=CanvasManipulation.clip(geometry!!,dx,dy,zoom);vm.previewGeometry(clip,geometry!!)
                            }
                        }
                        moved=true;event.changes.forEach {it.consume()}
                    }
                } while(event.changes.any {it.pressed})
                if(moved) {
                    if(clip!=null && geometry!=null) vm.applyGeometry(clip.id,geometry!!)
                    else if(picture!=null || text!=null) vm.applyOverlay(OverlayDraft(picture,text))
                } else {
                    if(target?.title!=null && target.id==lastTapId && down.uptimeMillis-lastTapTime<350) editText()
                    lastTapId=target?.id;lastTapTime=down.uptimeMillis
                }
            } catch(e: CancellationException) {if(moved) vm.discardGeometry();throw e}
            finally {vm.geometryGestureActive=false;vm.player?.setScrubbingModeEnabled(false)}
        }
    }) {
        clipRect {active?.box?.let {box ->
            fun CanvasPoint.offset()=Offset(x,y)
            val nw=box.point(-1f,-1f).offset();val ne=box.point(1f,-1f).offset()
            val se=box.point(1f,1f).offset();val sw=box.point(-1f,1f).offset()
            drawLine(Lime,nw,ne,2f);drawLine(Lime,ne,se,2f);drawLine(Lime,se,sw,2f);drawLine(Lime,sw,nw,2f)
            box.handles().forEach {(handle,point) ->
                val p=point.offset()
                drawCircle(Color(0xFF141820),grip+2,p);drawCircle(Lime,grip,p)
                if(handle==TransformHandle.ROTATE) {
                    drawCircle(Color.Black,grip*.65f,p,style=Stroke(2f))
                    drawLine(Color.Black,p+Offset(grip*.45f,-grip*.65f),p+Offset(grip*.65f,grip*.15f),2f)
                }
            }
        }}
    }
}
