package com.cutagent.editor.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.model.*

@Composable internal fun MirrorInspector(vm: EditorViewModel) {
    val clip=vm.selectedClip
    val image=vm.project.images.firstOrNull {it.id==vm.selected}
    if(clip==null && image==null) return
    var grade by remember {mutableStateOf(image?.effects ?:clip!!.effects)}
    Heading("Flip & mirror","Flip the whole image, or reflect one half for a symmetrical look.")
    Toggle("Flip horizontal",grade.flipX,{grade=grade.copy(flipX=it)})
    Toggle("Flip vertical",grade.flipY,{grade=grade.copy(flipY=it)})
    Choice("Reflected half",VisualTools.mirrors,grade.mirror,{grade=grade.copy(mirror=it)})
    TextButton(onClick={grade=grade.copy(flipX=false,flipY=false,mirror="none")}) {Text("Reset flip & mirror")}
    AutoSave(vm) {p ->
        fun changed(g: Grade)=g.copy(flipX=grade.flipX,flipY=grade.flipY,mirror=grade.mirror)
        p.copy(clips=p.clips.map {if(it.id==clip?.id) it.copy(effects=changed(it.effects)) else it},
            images=p.images.map {if(it.id==image?.id) it.copy(effects=changed(it.effects)) else it})
    }
}

@Composable internal fun MaskFields(mask: Mask,onChange: (Mask)->Unit) {
    Choice("Shape",VisualTools.shapes,mask.shape,{onChange(mask.copy(shape=it))})
    Adjust("Size",mask.size,.05f..1f,{onChange(mask.copy(size=it))},mask.shape!="none"&&mask.shape!="linear")
    Adjust("Center X",mask.x,0f..1f,{onChange(mask.copy(x=it))},mask.shape!="none")
    Adjust("Center Y",mask.y,0f..1f,{onChange(mask.copy(y=it))},mask.shape!="none")
    Adjust("Feather",mask.feather,0f..0.25f,{onChange(mask.copy(feather=it))},mask.shape!="none")
    Adjust("Angle",mask.angle,-180f..180f,{onChange(mask.copy(angle=it))},mask.shape!="none"&&mask.shape!="circle")
    Toggle("Invert coverage",mask.invert,{onChange(mask.copy(invert=it))})
    Adjust("Ring",mask.stroke,0f..20f,{onChange(mask.copy(stroke=it))},mask.shape!="none"&&mask.shape!="linear")
    if(mask.stroke>0f) ColorWheelPicker(mask.strokeColor) {onChange(mask.copy(strokeColor=it))}
    TextButton(onClick={onChange(Mask())}) {Text("Remove shape mask")}
}

@Composable internal fun OverlayMaskInspector(vm: EditorViewModel,image: ImageLayer) {
    var mask by remember {mutableStateOf(image.mask)}
    var canvasSpace by remember {mutableStateOf(image.maskCanvas)}
    Heading("Overlay mask",if(canvasSpace) "This mask is fixed to the canvas. Turn on Mask follows overlay to attach it to the image." else "Cut a shape out of this overlay. The layers underneath show through; the mask moves with it.")
    MaskFields(mask) {if(mask.shape=="none") canvasSpace=false;mask=it}
    Toggle("Mask follows overlay",!canvasSpace,{canvasSpace=!it})
    Text("Animate Center X/Y in the Motion tab using Keyframe mask position.",color=Muted,fontSize=11.sp)
    Text("Position is relative to the overlay. Feather softens its edge. Invert swaps the visible and hidden areas.",color=Muted,fontSize=11.sp)
    AutoSave(vm) {p ->p.copy(images=p.images.map {if(it.id==image.id) it.copy(mask=mask,maskCanvas=canvasSpace) else it})}
}
