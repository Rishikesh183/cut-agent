package com.cutagent.editor.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.model.*
import java.util.Locale
import kotlin.math.*

private fun decimal(value: Double)=String.format(Locale.US,"%.6f",value)
@Composable internal fun Heading(title: String,subtitle: String="") {
    Text(title,fontSize=17.sp,fontWeight=FontWeight.SemiBold)
    if(subtitle.isNotEmpty()) {Spacer(Modifier.height(4.dp));Text(subtitle,color=Muted,fontSize=11.sp)}
    Spacer(Modifier.height(14.dp))
}
@Composable internal fun NumberField(label: String,value: String,onChange: (String)->Unit,modifier: Modifier=Modifier) {
    OutlinedTextField(value,onChange,label={Text(label,fontSize=11.sp)},singleLine=true,
        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=modifier)
}
@Composable internal fun Adjust(label: String,value: Float,range: ClosedFloatingPointRange<Float>,onChange: (Float)->Unit,enabled: Boolean=true) {
    val interaction=LocalAutoSaveInteraction.current
    DisposableEffect(Unit) {onDispose {interaction?.dragging=false}}
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(label,fontSize=12.sp,color=Muted,modifier=Modifier.weight(1f));Text(String.format(Locale.US,"%.2f",value),fontSize=11.sp,color=if(enabled) Lime else Muted)
    }
    Slider(value.coerceIn(range.start,range.endInclusive),{interaction?.dragging=true;onChange(it)},
        onValueChangeFinished={interaction?.dragging=false},enabled=enabled,valueRange=range,modifier=Modifier.fillMaxWidth().height(32.dp))
}
@Composable internal fun Toggle(label: String,value: Boolean,onChange: (Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().toggleable(value=value,role=Role.Switch,onValueChange=onChange),verticalAlignment=Alignment.CenterVertically) {
        Text(label,fontSize=12.sp,modifier=Modifier.weight(1f));Switch(value,onCheckedChange=null)
    }
}
@Composable internal fun Choice(label: String,options: List<String>,value: String,onChange: (String)->Unit) {
    Text(label,color=Muted,fontSize=11.sp)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        options.forEach { option -> FilterChip(selected=value==option,onClick={onChange(option)},label={Text(option.replace('_',' ').replaceFirstChar {it.uppercase()},fontSize=11.sp)}) }
    }
    Spacer(Modifier.height(6.dp))
}
private fun parse(value: String): Long { val n=value.toDoubleOrNull(); require(n!=null&&n.isFinite()&&n>=0) { "Enter a valid nonnegative time in seconds" };return micros(n) }

@Composable fun ClipInspector(vm: EditorViewModel,clip: Clip) {
    val source=vm.sources[clip.sourceId]
    var from by remember {mutableStateOf(decimal(seconds(clip.inUs)))}
    var to by remember {mutableStateOf(decimal(seconds(clip.outUs)))}
    var speed by remember {mutableFloatStateOf(clip.speed)}
    var volume by remember {mutableFloatStateOf(clip.volume)}
    var mute by remember {mutableStateOf(clip.muted)}
    var grade by remember {mutableStateOf(clip.effects)}
    Heading("Clip settings",source?.name.orEmpty())
    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        NumberField("Source in · seconds",from,{from=it},Modifier.weight(1f))
        NumberField("Source out · seconds",to,{to=it},Modifier.weight(1f))
    }
    Spacer(Modifier.height(12.dp))
    Adjust("Speed · pitch follows speed",speed,.25f..4f,{speed=it})
    Choice("Quick speed",listOf("0.25","0.5","1.0","2.0","4.0"),speed.toString(),{speed=it.toFloat()})
    Adjust("Original sound",volume,0f..2f,{volume=it});Toggle("Mute clip",mute,{mute=it})
    Adjust("Rotation",grade.rotation,-180f..180f,{grade=grade.copy(rotation=it)})
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        FilterChip(selected=grade.flipX,onClick={grade=grade.copy(flipX=!grade.flipX)},label={Text("Flip horizontal",fontSize=11.sp)})
        FilterChip(selected=grade.flipY,onClick={grade=grade.copy(flipY=!grade.flipY)},label={Text("Flip vertical",fontSize=11.sp)})
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick={vm.edit("Clip moved") {Edits.reorder(it,clip.id,-1)}},enabled=!vm.busy,modifier=Modifier.weight(1f)) {Icon(Icons.Outlined.ArrowBack,null,Modifier.size(16.dp));Text("Earlier",fontSize=11.sp)}
        OutlinedButton(onClick={vm.edit("Clip moved") {Edits.reorder(it,clip.id,1)}},enabled=!vm.busy,modifier=Modifier.weight(1f)) {Text("Later",fontSize=11.sp);Icon(Icons.Outlined.ArrowForward,null,Modifier.size(16.dp))}
    }
    AutoSave(vm) { p ->
            val a=parse(from);val b=parse(to)
            val current=p.clips.first {it.id==clip.id}
            val trimmed=if(a!=current.inUs || b!=current.outUs) Edits.trim(p,clip.id,a,b) else p
            val timed=if(speed!=current.speed) Edits.speed(trimmed,clip.id,speed) else trimmed
            timed.copy(clips=timed.clips.map {if(it.id==clip.id) it.copy(volume=volume,muted=mute,
                effects=it.effects.copy(rotation=grade.rotation,flipX=grade.flipX,flipY=grade.flipY)) else it})
    }
}
@Composable fun ClipAnimationInspector(vm: EditorViewModel,clip: Clip) {
    var enter by remember {mutableStateOf(clip.entrance)}
    var exit by remember {mutableStateOf(clip.exit)}
    Heading("Clip animations","Animate this clip’s entrance or exit. For an effect between clips, tap + at their join.")
    AnimationFields("Entrance",enter,{enter=it},onPreview={vm.previewClipAnimation(clip.id,it,false)},previewEnabled=vm.player!=null && !vm.busy)
    AnimationFields("Exit",exit,{exit=it},onPreview={vm.previewClipAnimation(clip.id,it,true)},previewEnabled=vm.player!=null && !vm.busy)
    AutoSave(vm) {p ->p.copy(clips=p.clips.map {if(it.id==clip.id) it.copy(entrance=enter,exit=exit) else it})}
}
@Composable fun ColorInspector(vm: EditorViewModel,clip: Clip) {
    var g by remember {mutableStateOf(clip.effects)}
    Heading("Set the mood","Color adjustments are rendered into your exported video.")
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        listOf("Original","Vivid","Cinema","Mono","High contrast").forEach { preset ->
            OutlinedButton(onClick={g=when(preset) {
                "Vivid" -> g.copy(brightness=.03f,contrast=1.12f,saturation=1.4f,gamma=1f,vignette=0f)
                "Cinema" -> g.copy(brightness=-.03f,contrast=1.2f,saturation=.75f,gamma=1.05f,vignette=.3f)
                "Mono" -> g.copy(brightness=0f,contrast=1.12f,saturation=0f,gamma=1f,vignette=0f)
                "High contrast" -> g.copy(brightness=0f,contrast=1.6f,saturation=1.1f,gamma=1f,vignette=0f)
                else -> Grade(rotation=g.rotation,flipX=g.flipX,flipY=g.flipY,mirror=g.mirror)
            }}) {Text(preset,fontSize=11.sp)}
        }
    }
    Spacer(Modifier.height(12.dp));Adjust("Brightness",g.brightness,-1f..1f,{g=g.copy(brightness=it)})
    Adjust("Contrast",g.contrast,.2f..3f,{g=g.copy(contrast=it)})
    Adjust("Saturation",g.saturation,0f..3f,{g=g.copy(saturation=it)})
    Adjust("Gamma",g.gamma,.3f..3f,{g=g.copy(gamma=it)})
    Adjust("Vignette",g.vignette,0f..1f,{g=g.copy(vignette=it)})
    Adjust("Warmth",g.warmth,-1f..1f,{g=g.copy(warmth=it)})
    Adjust("Tint",g.tint,-1f..1f,{g=g.copy(tint=it)})
    Adjust("Fade",g.fade,0f..1f,{g=g.copy(fade=it)})
    Choice("Reflected half",listOf("none","left","right","top","bottom"),g.mirror,{g=g.copy(mirror=it)})
    AutoSave(vm) {p ->p.copy(clips=p.clips.map {if(it.id==clip.id) it.copy(effects=it.effects.copy(
        brightness=g.brightness,contrast=g.contrast,saturation=g.saturation,gamma=g.gamma,vignette=g.vignette,mirror=g.mirror,warmth=g.warmth,tint=g.tint,fade=g.fade)) else it})}
}
@Composable fun MaskInspector(vm: EditorViewModel,clip: Clip) {
    var mask by remember {mutableStateOf(clip.mask)}
    var local by remember {mutableStateOf(clip.maskLocal)}
    Heading("Shape mask",if(local) "Attached to this clip. Hidden areas show the canvas background color." else "Fixed to the output canvas. Hidden areas show the canvas background color.")
    MaskFields(mask) {mask=it}
    Toggle("Mask follows clip",local,{local=it})
    AutoSave(vm) {p ->p.copy(clips=p.clips.map {if(it.id==clip.id) it.copy(mask=mask,maskLocal=local) else it})}
    Spacer(Modifier.height(14.dp));Text("For automatic person cutout, select an imported clip and use Remove BG in the toolbar.",color=Muted,fontSize=11.sp)
}
@Composable fun MotionInspector(vm: EditorViewModel,clip: Clip) { LayerMotionInspector(vm) }
@Composable internal fun AnimationFields(label: String,value: Animation,onChange: (Animation)->Unit,onPreview: ((Animation)->Unit)?=null,previewEnabled: Boolean=true,textEntrance: Boolean=false) {
    Choice(label,listOf("none","fade","slide_left","slide_right","slide_up","slide_down","zoom_in","zoom_out","pop","bounce","spin_left","spin_right")+if(textEntrance) listOf("typewriter","word_reveal","slam","count_up") else emptyList(),value.preset,{
        val changed=value.copy(preset=it);onChange(changed)
        if(it!="none" && previewEnabled) onPreview?.invoke(changed)
    })
    if(value.preset!="none") Adjust("${label} seconds",seconds(value.durationUs).toFloat(),.05f..3f,{onChange(value.copy(durationUs=micros(it.toDouble())))})
    if(onPreview!=null) TextButton(onClick={onPreview(value)},enabled=previewEnabled && value.preset!="none") {
        Icon(Icons.Outlined.PlayArrow,null,Modifier.size(18.dp));Spacer(Modifier.width(6.dp));Text("Preview ${label.lowercase()}")
    }
}
@Composable fun CanvasInspector(vm: EditorViewModel) {
    var output by remember(vm.project.output) {mutableStateOf(vm.project.output)}
    var mute by remember(vm.project.muted) {mutableStateOf(vm.project.muted)}
    Heading("The canvas","1080p · up to 60 fps SDR. Export support depends on the device codec.")
    var quality by remember(vm.project.output) {mutableStateOf(if(min(output.width,output.height)>900) "1080p" else "720p")}
    var color by remember(vm.project.output) {mutableStateOf(output.background)}
    fun sized(q: String,r: String): Output {
        if(r=="original") return output.copy(ratio=r)
        val size=CanvasSize.preset(r,if(q=="1080p") 1080 else 720)
        return output.copy(ratio=r,width=size.width,height=size.height)
    }
    val selection=if(output.ratio=="original") "Default · first clip" else output.ratio
    Choice("Canvas ratio",listOf("Default · first clip")+CanvasSize.ratios.drop(1),selection,
        {output=sized(quality,if(it=="Default · first clip") "original" else it)})
    if(output.ratio=="original") {
        Text("Follows the first clip’s displayed dimensions, even after reordering. The video starts centered and fits inside the canvas.",color=Muted,fontSize=11.sp)
    } else {
        Choice("Short edge · pixels",listOf("720p","1080p"),quality,{quality=it;output=sized(it,output.ratio.takeIf {r -> r!="custom"} ?: "16:9")})
    }
    val dimensions=CanvasSize.resolve(vm.project.copy(output=output),vm.sources)
    Choice("Frame rate · fps",(listOf(24,25,30,50,60)+output.fps).distinct().sorted().map {it.toString()},output.fps.toString(),{output=output.copy(fps=it.toInt())})
    Text("Canvas: ${dimensions.width} × ${dimensions.height} · ${output.fps} fps",color=Lime,fontSize=12.sp,modifier=Modifier.padding(vertical=10.dp))
    Choice("Preview detail",listOf("Faster","Balanced","Sharper"),when(vm.previewEdge) {960 ->"Faster";1920 ->"Sharper";else ->"Balanced"},
        {vm.choosePreviewDetail(when(it) {"Faster" ->960;"Sharper" ->1920;else ->1280})})
    Text("Preview only. Faster reduces GPU work; export retains the selected full resolution and fps.",color=Muted,fontSize=11.sp)
    Choice("Fit video",listOf("Fit inside","Fill canvas"),if(output.cover) "Fill canvas" else "Fit inside",{output=output.copy(cover=it=="Fill canvas")})
    Choice("Canvas fill",listOf("Solid color","Blurred video"),if(output.fillMode=="blur") "Blurred video" else "Solid color",{output=output.copy(fillMode=if(it=="Blurred video") "blur" else "solid")})
    if(output.fillMode=="blur") {
        Adjust("Background blur",output.blurFill,0f..1f,{output=output.copy(blurFill=it)})
        Adjust("Background dim",output.blurFillDim,0f..1f,{output=output.copy(blurFillDim=it)})
    }
    Text("Position and size are independent for each clip in the Size tab.",color=Muted,fontSize=11.sp)
    Spacer(Modifier.height(10.dp))
    Choice("Background",listOf("Black","White","Gray","Navy"),when(color.uppercase()) {"#000000" -> "Black";"#FFFFFF" -> "White";"#404040" -> "Gray";"#101828" -> "Navy";else -> "Custom"},
        {color=when(it) {"White" -> "#FFFFFF";"Gray" -> "#404040";"Navy" -> "#101828";else -> "#000000"}})
    ColorWheelPicker(color) {color=it}
    Toggle("Mute entire edit",mute,{mute=it})
    OutlinedTextField(output.watermark,{output=output.copy(watermark=it.take(24))},
        label={Text("Video watermark")},placeholder={Text("Leave blank to hide")},singleLine=true,
        modifier=Modifier.fillMaxWidth())
    AutoSave(vm) {it.copy(output=output.copy(background=color),muted=mute)}
}

@Composable fun SizeInspector(vm: EditorViewModel,clip: Clip,cropOnly: Boolean=false) {
    val geometry=vm.geometryDraft?.takeIf {it.clipId==clip.id}?.geometry ?: clip.geometry
    val source=vm.sources[clip.sourceId]
    var scale by remember {mutableStateOf(String.format(Locale.US,"%.2f",clip.geometry.scale*100))}
    var left by remember {mutableStateOf(String.format(Locale.US,"%.2f",clip.geometry.crop.left*100))}
    var right by remember {mutableStateOf(String.format(Locale.US,"%.2f",clip.geometry.crop.right*100))}
    var top by remember {mutableStateOf(String.format(Locale.US,"%.2f",clip.geometry.crop.top*100))}
    var bottom by remember {mutableStateOf(String.format(Locale.US,"%.2f",clip.geometry.crop.bottom*100))}
    fun preview(g: ClipGeometry) {runCatching {vm.previewGeometry(clip,g)}}
    fun cropFromFields(): SourceCrop? {
        val values=listOf(left,right,top,bottom).map {it.toFloatOrNull()?.div(100)}
        if(values.any {it==null}) return null
        return SourceCrop(values[0]!!,values[1]!!,values[2]!!,values[3]!!)
    }
    fun syncCrop(crop: SourceCrop) {
        left=String.format(Locale.US,"%.2f",crop.left*100);right=String.format(Locale.US,"%.2f",crop.right*100)
        top=String.format(Locale.US,"%.2f",crop.top*100);bottom=String.format(Locale.US,"%.2f",crop.bottom*100)
    }
    Heading(if(cropOnly) "Crop clip" else "Move & resize",if(cropOnly) "Remove source edges without changing the canvas ratio. Changes save automatically." else "Pinch inward to shrink, pinch outward to enlarge, or drag the selected clip on the preview.")
    if(!cropOnly) {
    Text("Video size",color=Muted,fontSize=11.sp)
    NumberField("Size · % of fitted video",scale,{value -> scale=value;value.toFloatOrNull()?.let {preview(geometry.copy(scale=it/100))}},Modifier.fillMaxWidth())
    Adjust("Size",geometry.scale*100,10f..400f,{scale=String.format(Locale.US,"%.2f",it);preview(geometry.copy(scale=it/100))})
    Adjust("Horizontal position · %",geometry.x*100,0f..100f,{preview(geometry.copy(x=it/100))})
    Adjust("Vertical position · %",geometry.y*100,0f..100f,{preview(geometry.copy(y=it/100))})
    Choice("Quick size",listOf("25%","50%","100%"),"",{value ->val percent=value.removeSuffix("%").toFloat();scale=String.format(Locale.US,"%.2f",percent);preview(geometry.copy(scale=percent/100))})
    TextButton(onClick={preview(geometry.copy(x=.5f,y=.5f,scale=1f));scale="100.00"}) {Text("Center and fit")}
    Text("The canvas stays ${vm.canvas.width} × ${vm.canvas.height}. Size changes only this clip.",color=Muted,fontSize=11.sp)
    }
    if(cropOnly) {
    Text("Crop source",fontWeight=FontWeight.SemiBold)
    Text("Removes image edges before fitting into the canvas. Clip timing is preserved.",color=Muted,fontSize=11.sp)
    Choice("Center crop to ratio",listOf("original")+CanvasSize.ratios.drop(1),"",
        {ratio -> source?.let {s -> runCatching {CanvasGeometry.cropToRatio(s.displayWidth,s.displayHeight,ratio)}
            .onSuccess {crop -> syncCrop(crop);preview(geometry.copy(crop=crop))}.onFailure {vm.error="Source dimensions are unavailable. Use the crop percentage fields."}}})
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        NumberField("Left · %",left,{left=it;cropFromFields()?.let {c -> preview(geometry.copy(crop=c))}},Modifier.weight(1f))
        NumberField("Right · %",right,{right=it;cropFromFields()?.let {c -> preview(geometry.copy(crop=c))}},Modifier.weight(1f))
    }
    Spacer(Modifier.height(8.dp));Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        NumberField("Top · %",top,{top=it;cropFromFields()?.let {c -> preview(geometry.copy(crop=c))}},Modifier.weight(1f))
        NumberField("Bottom · %",bottom,{bottom=it;cropFromFields()?.let {c -> preview(geometry.copy(crop=c))}},Modifier.weight(1f))
    }
    TextButton(onClick={syncCrop(SourceCrop());preview(geometry.copy(crop=SourceCrop()))}) {Text("Reset crop")}
    }
    AutoSave(vm) {p ->
        if(cropOnly) CanvasGeometry.validate(ClipGeometry(crop=requireNotNull(cropFromFields()) {"Enter valid crop percentages"}))
        else CanvasGeometry.validate(ClipGeometry(scale=requireNotNull(scale.toFloatOrNull()) {"Enter a valid size percentage"}/100))
        if(cropOnly) CropEdits.apply(p,clip.id,requireNotNull(cropFromFields()),vm.sources)
        else p.copy(clips=p.clips.map {if(it.id==clip.id) it.copy(geometry=geometry) else it})
    }
}
@Composable fun TitleInspector(vm: EditorViewModel,title: Title,autoFocusText: Boolean=false,section: String="All",textFieldHeight: androidx.compose.ui.unit.Dp=144.dp,wholeCaptionGroup: Boolean=false) {
    var text by remember {mutableStateOf(title.text)}
    var start by remember {mutableStateOf(decimal(seconds(title.startUs)))}
    var end by remember {mutableStateOf(decimal(seconds(title.endUs)))}
    var x by remember {mutableFloatStateOf(title.x)};var y by remember {mutableFloatStateOf(title.y)}
    var size by remember {mutableFloatStateOf(title.size)};var bold by remember {mutableStateOf(title.bold)}
    var color by remember {mutableStateOf(title.color)}
    var decoration by remember {mutableStateOf(title.decoration)}
    var wordStyle by remember {mutableStateOf(title.wordStyle)}
    var capitalize by remember {mutableStateOf(title.capitalize)}
    var captionPresetPicked by remember {mutableStateOf(false)}
    var picked by remember {mutableStateOf<String?>(null)}
    var rotation by remember {mutableFloatStateOf(title.rotation)};var scale by remember {mutableFloatStateOf(title.scale)}
    var wrap by remember {mutableFloatStateOf(title.wrapWidth)}
    var alignment by remember {mutableStateOf(title.alignment)};var font by remember {mutableStateOf(title.font)}
    var enter by remember {mutableStateOf(title.entrance)};var exit by remember {mutableStateOf(title.exit)}
    var counterFrom by remember {mutableStateOf(title.counter.from.toString())}
    var counterTo by remember {mutableStateOf(title.counter.to.toString())}
    var counterDecimals by remember {mutableStateOf(title.counter.decimals.toString())}
    var counterPrefix by remember {mutableStateOf(title.counter.prefix)}
    var counterSuffix by remember {mutableStateOf(title.counter.suffix)}
    fun counter()=TextCounter(requireNotNull(counterFrom.toDoubleOrNull()),requireNotNull(counterTo.toDoubleOrNull()),requireNotNull(counterDecimals.toIntOrNull()),counterPrefix,counterSuffix)
    if(section in listOf("Text","All")) {
        TextEntryField(text,{text=it},requestKeyboard=autoFocusText,maxHeight=textFieldHeight)
    }
    if(section in listOf("Style","All")) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Caption presets",color=Muted,fontSize=11.sp,modifier=Modifier.weight(1f))
            TextButton(onClick={decoration=TextDecoration();wordStyle=CaptionWordStyle();picked=null}) {Text("Plain")}
        }
        CaptionPresetRow(picked) {choice ->
            val preset=com.cutagent.editor.captions.Captioning.preset(title,choice.id)
            color=preset.color;decoration=preset.decoration;wordStyle=preset.wordStyle;font=preset.font;bold=preset.bold
            if(choice.id in CaptionWords.animated) capitalize=choice.capitalize
            enter=preset.entrance;captionPresetPicked=true;picked=choice.id
        }
        Toggle("Capitalize · ALL CAPS",capitalize,{capitalize=it})
        FontPicker(vm,font,bold) {font=it}
        Toggle("Bold",bold,{bold=it})
        Adjust("Font size",size,12f..180f,{size=it})
        if(wordStyle.pattern=="none") ColorWheelPicker(color) {color=it}
        else CaptionStyleControls(color,wordStyle,{color=it},{wordStyle=it},capitalize=capitalize,font=font,bold=bold,decoration=decoration)
        Toggle("Text background",decoration.background.isNotEmpty(),{decoration=decoration.copy(background=if(it) "#000000" else "")})
        if(decoration.background.isNotEmpty()) {
            ColorWheelPicker(decoration.background) {decoration=decoration.copy(background=it)}
            Adjust("Background opacity",decoration.backgroundOpacity,0f..1f,{decoration=decoration.copy(backgroundOpacity=it)})
            Adjust("Background padding",decoration.padding,0f..48f,{decoration=decoration.copy(padding=it)})
            Choice("Background shape",listOf("One block","Each line"),if(decoration.backgroundMode=="lines") "Each line" else "One block",
                {decoration=decoration.copy(backgroundMode=if(it=="Each line") "lines" else "block")})
        }
        Adjust("Outline width",decoration.strokeWidth,0f..12f,{decoration=decoration.copy(strokeWidth=it)})
        if(decoration.strokeWidth>0) ColorWheelPicker(decoration.strokeColor) {decoration=decoration.copy(strokeColor=it)}
        Choice("Shadow",listOf("None","Soft","Hard","Glow"),decoration.shadow.replaceFirstChar {it.uppercase()},{decoration=decoration.copy(shadow=it.lowercase())})
        if(decoration.shadow in listOf("hard","glow")) {
            Text(if(decoration.shadow=="glow") "Glow color" else "Shadow color",color=Muted,fontSize=11.sp)
            ColorWheelPicker(decoration.shadowColor) {decoration=decoration.copy(shadowColor=it)}
        }
    }
    if(section in listOf("Layout","All")) {
        Choice("Alignment",listOf("left","center","right"),alignment,{alignment=it;if(wrap==0f) wrap=.85f})
        Adjust("Wrapping width · % of canvas",(wrap.takeIf {it>0f} ?: .85f)*100,4f..200f,{wrap=it/100})
        Text("Horizontal grips change the column width. Vertical grips add/remove lines by narrowing/widening it. Letters keep their proportions.",color=Muted,fontSize=11.sp)
        TextButton(onClick={wrap=0f}) {Text("Automatic width")}
    }
    if(section in listOf("Timing","All")) {
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            NumberField("Start · seconds",start,{start=it},Modifier.weight(1f));NumberField("End · seconds",end,{end=it},Modifier.weight(1f))
        }
    }
    if(section in listOf("Effects","All")) {
        Text("Animations run at the text layer’s start or end. Choosing a preset previews that boundary.",color=Muted,fontSize=11.sp)
        AnimationFields("Entrance",enter,{enter=it},onPreview={vm.previewTitleAnimation(title.id,it,false)},previewEnabled=vm.player!=null && !vm.busy,textEntrance=true)
        if(enter.preset=="count_up") {
            Text("Editable counter · these values control the displayed stat. Your original text is kept when you switch animation.",color=Muted,fontSize=11.sp)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                NumberField("Count from",counterFrom,{counterFrom=it},Modifier.weight(1f))
                NumberField("Count to",counterTo,{counterTo=it},Modifier.weight(1f))
            }
            Choice("Decimal places",listOf("0","1","2","3"),counterDecimals,{counterDecimals=it})
            OutlinedTextField(counterPrefix,{counterPrefix=it},label={Text("Counter prefix")},singleLine=true,modifier=Modifier.fillMaxWidth())
            OutlinedTextField(counterSuffix,{counterSuffix=it},label={Text("Counter suffix · runs, %, etc.")},singleLine=true,modifier=Modifier.fillMaxWidth())
        }
        AnimationFields("Exit",exit,{exit=it},onPreview={vm.previewTitleAnimation(title.id,it,true)},previewEnabled=vm.player!=null && !vm.busy)
        if(title.captionGroupId.isNotBlank()) TextButton(onClick={vm.animateCaptionGroup(title.id,enter,exit)},enabled=!vm.busy) {
            Text("Apply animations to this caption group")
        }
    }
    if(section in listOf("Position","All")) {
        Adjust("Size · %",scale*100,10f..800f,{scale=it/100})
        Adjust("Position X",x,0f..1f,{x=it});Adjust("Position Y",y,0f..1f,{y=it})
        Adjust("Rotation",rotation,-180f..180f,{rotation=it})
        TextButton(onClick={scale=1f;rotation=0f;x=.5f;y=.5f}) {Text("Center & reset size")}
    }
    if(!wholeCaptionGroup && title.captionGroupId.isNotBlank() && section in listOf("Style","Layout","Position","All")) {
        TextButton(onClick={
            val current=vm.project.titles.first {it.id==title.id}
            val template=when(section) {
                "Style" ->current.copy(size=size,bold=bold,color=color,font=font,decoration=decoration,wordStyle=wordStyle,capitalize=capitalize,entrance=enter)
                "Layout" ->current.copy(wrapWidth=wrap,alignment=alignment)
                "Position" ->current.copy(x=x,y=y,scale=scale,rotation=rotation)
                else ->current.copy(size=size,bold=bold,color=color,font=font,decoration=decoration,wordStyle=wordStyle,capitalize=capitalize,
                    wrapWidth=wrap,alignment=alignment,x=x,y=y,scale=scale,rotation=rotation)
            }
            vm.styleCaptionGroup(title.id,template,copyEntrance=captionPresetPicked)
        },enabled=!vm.busy) {Text("Apply style & position to this caption group")}
        if(vm.project.titles.any {it.captionGroupId==title.captionGroupId && it.customCaptionStyle})
            Text("Applying to the entire group also resets individual styles.",color=Muted,fontSize=11.sp)
    }
    // A new tab can mount while the previous tab's Room save is still in flight.
    // Save only this section's fields, so Style never restores an older text value.
    fun updated(current: Title): Title=when(section) {
        "Text" ->current.copy(text=text)
        "Style" ->current.copy(size=size,bold=bold,color=color,font=font,decoration=decoration,wordStyle=wordStyle,capitalize=capitalize,
            entrance=if(enter!=title.entrance) enter else current.entrance)
        "Layout" ->current.copy(wrapWidth=wrap,alignment=alignment)
        "Effects" ->current.copy(entrance=enter,exit=exit,counter=counter())
        "Timing" ->current.retimed(parse(start),parse(end))
        "Position" ->current.copy(x=x,y=y,scale=scale,rotation=rotation)
        else ->current.retimed(parse(start),parse(end)).copy(text=text,x=x,y=y,size=size,bold=bold,color=color,
            entrance=enter,exit=exit,rotation=rotation,scale=scale,wrapWidth=wrap,alignment=alignment,font=font,decoration=decoration,wordStyle=wordStyle,capitalize=capitalize,counter=counter())
    }
    AutoSave(vm) {p ->if(wholeCaptionGroup) CaptionStyleEdits.apply(p,title,updated(title),captionPresetPicked)
        else p.copy(titles=p.titles.map {if(it.id==title.id) CaptionStyleEdits.individual(it,updated(it)) else it})}
}
@Composable fun MusicInspector(vm: EditorViewModel,music: Music) {
    var start by remember {mutableStateOf(decimal(seconds(music.startUs)))}
    var end by remember {mutableStateOf(decimal(seconds(music.endUs)))}
    var sourceIn by remember {mutableStateOf(decimal(seconds(music.inUs)))}
    var volume by remember {mutableFloatStateOf(music.volume)};var mute by remember {mutableStateOf(music.muted)}
    var fadeIn by remember {mutableFloatStateOf(seconds(music.fadeInUs).toFloat())};var fadeOut by remember {mutableFloatStateOf(seconds(music.fadeOutUs).toFloat())}
    Heading("Soundtrack",vm.sources[music.sourceId]?.name.orEmpty())
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        NumberField("Start · seconds",start,{start=it},Modifier.weight(1f));NumberField("End · seconds",end,{end=it},Modifier.weight(1f))
    }
    Spacer(Modifier.height(8.dp));NumberField("Source in · seconds",sourceIn,{sourceIn=it},Modifier.fillMaxWidth())
    Spacer(Modifier.height(12.dp));Adjust("Volume",volume,0f..2f,{volume=it});Toggle("Mute track",mute,{mute=it})
    Adjust("Fade in · seconds",fadeIn,0f..5f,{fadeIn=it});Adjust("Fade out · seconds",fadeOut,0f..5f,{fadeOut=it})
    AutoSave(vm) {p -> val m=music.copy(startUs=parse(start),endUs=parse(end),inUs=parse(sourceIn),volume=volume,muted=mute,fadeInUs=micros(fadeIn.toDouble()),fadeOutUs=micros(fadeOut.toDouble()))
        p.copy(music=p.music.map {if(it.id==music.id) m else it})}
}

@Composable fun ImageInspector(vm: EditorViewModel,image: ImageLayer,section: String="All") {
    var start by remember {mutableStateOf(decimal(seconds(image.startUs)))}
    var end by remember {mutableStateOf(decimal(seconds(image.endUs)))}
    var draft by remember {mutableStateOf(image)}
    val video=vm.sources[image.sourceId]?.image==false
    var sourceIn by remember {mutableStateOf(decimal(seconds(image.inUs)))}
    var left by remember {mutableStateOf(decimal(image.crop.left.toDouble()*100))}
    var right by remember {mutableStateOf(decimal(image.crop.right.toDouble()*100))}
    var top by remember {mutableStateOf(decimal(image.crop.top.toDouble()*100))}
    var bottom by remember {mutableStateOf(decimal(image.crop.bottom.toDouble()*100))}
    fun cropFromFields(): SourceCrop? {
        val values=listOf(left,right,top,bottom).map {it.toFloatOrNull()?.div(100)}
        return if(values.any {it==null}) null else SourceCrop(values[0]!!,values[1]!!,values[2]!!,values[3]!!)
    }
    fun updateCropField() {cropFromFields()?.let {draft=draft.copy(crop=it)}}
    Heading(when(section) {"Crop" ->"Crop overlay";"Size" ->"Move & resize overlay";else ->if(video) "Video overlay" else "Photo overlay"},vm.sources[image.sourceId]?.name.orEmpty())
    if(section in listOf("All","Timing")) {
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        NumberField("Start · seconds",start,{start=it},Modifier.weight(1f));NumberField("End · seconds",end,{end=it},Modifier.weight(1f))
    }
    Spacer(Modifier.height(14.dp))
    if(video) {
        NumberField("Source in · seconds",sourceIn,{sourceIn=it},Modifier.fillMaxWidth())
        Adjust("Overlay audio",draft.volume,0f..2f,{draft=draft.copy(volume=it)})
        Toggle("Mute overlay",draft.muted,{draft=draft.copy(muted=it)})
    }
    }
    if(section in listOf("All","Size","Position")) {
    Adjust("Width · % of canvas",draft.width*100,1f..maxOf(150f,draft.width*100),{draft=draft.copy(width=it/100)})
    Adjust("Position X · %",draft.x*100,0f..100f,{draft=draft.copy(x=it/100)})
    Adjust("Position Y · %",draft.y*100,0f..100f,{draft=draft.copy(y=it/100)})

    Adjust("Rotation",draft.rotation,-180f..180f,{draft=draft.copy(rotation=it)})
    Adjust("Stretch width",draft.stretchX,.1f..8f,{draft=draft.copy(stretchX=it)})
    Adjust("Stretch height",draft.stretchY,.1f..8f,{draft=draft.copy(stretchY=it)})
    TextButton(onClick={draft=draft.copy(stretchX=1f,stretchY=1f,rotation=0f)}) {Text("Reset stretch & rotation")}
    TextButton(onClick={draft=draft.copy(x=.5f,y=.5f,width=.5f)}) {Text("Center · 50% canvas width")}
    Text("Drag to move. Corner grips resize together, side grips stretch, and the upper-right circular grip rotates.",color=Muted,fontSize=11.sp)
    }
    if(section in listOf("All","Crop")) {
    Choice("Crop overlay to ratio",listOf("original")+CanvasSize.ratios.drop(1),"",{ratio ->
        vm.sources[image.sourceId]?.let {s ->runCatching {CanvasGeometry.cropToRatio(s.displayWidth,s.displayHeight,ratio)}
            .onSuccess {draft=draft.copy(crop=it);left=decimal(it.left.toDouble()*100);right=decimal(it.right.toDouble()*100);top=decimal(it.top.toDouble()*100);bottom=decimal(it.bottom.toDouble()*100)}.onFailure {vm.error="Image dimensions are unavailable"}}
    })
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        NumberField("Left · %",left,{left=it;updateCropField()},Modifier.weight(1f));NumberField("Right · %",right,{right=it;updateCropField()},Modifier.weight(1f))
    }
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        NumberField("Top · %",top,{top=it;updateCropField()},Modifier.weight(1f));NumberField("Bottom · %",bottom,{bottom=it;updateCropField()},Modifier.weight(1f))
    }
    TextButton(onClick={left="0";right="0";top="0";bottom="0";draft=draft.copy(crop=SourceCrop())}) {Text("Reset crop")}
    }
    if(section in listOf("All","Style")) {
    Adjust("Opacity",draft.opacity,0f..1f,{draft=draft.copy(opacity=it)})
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick={vm.edit("Overlay moved backward") {p ->val list=p.images.toMutableList();val i=list.indexOfFirst {it.id==image.id};if(i>0) {val layer=list.removeAt(i);list.add(i-1,layer)};p.copy(images=list)}}) {Text("Backward",fontSize=11.sp)}
        OutlinedButton(onClick={vm.edit("Overlay moved forward") {p ->val list=p.images.toMutableList();val i=list.indexOfFirst {it.id==image.id};if(i in 0 until list.lastIndex) {val layer=list.removeAt(i);list.add(i+1,layer)};p.copy(images=list)}}) {Text("Forward",fontSize=11.sp)}
    }
    Text("Photos and videos share this overlay stack. Text appears above overlays. Use Remove BG in the toolbar for person cutout.",color=Muted,fontSize=11.sp)
    }
    AutoSave(vm) {p ->
        if(section in listOf("Crop","All")) CanvasGeometry.validate(ClipGeometry(crop=requireNotNull(cropFromFields())))
        p.copy(images=p.images.map {current ->if(current.id!=image.id) current else when(section) {
            "Style" ->current.copy(opacity=draft.opacity)
            "Timing" ->current.copy(startUs=parse(start),endUs=parse(end),inUs=if(video) parse(sourceIn) else current.inUs,volume=draft.volume,muted=draft.muted,
                keys=Motion.crop(current.keys,0,parse(end)-parse(start),current.mask),pointEffects=PointEffects.crop(current.pointEffects,0,parse(end)-parse(start)),
                sourceOutUs=if(parse(start)!=current.startUs || parse(end)!=current.endUs || video && parse(sourceIn)!=current.inUs) null else current.sourceOutUs)
            "Crop" ->current.copy(crop=draft.crop)
            "Position","Size" ->current.copy(x=draft.x,y=draft.y,width=draft.width,rotation=draft.rotation,stretchX=draft.stretchX,stretchY=draft.stretchY)
            else ->draft.copy(startUs=parse(start),endUs=parse(end),inUs=if(video) parse(sourceIn) else current.inUs,
                sourceOutUs=if(parse(start)!=current.startUs || parse(end)!=current.endUs || video && parse(sourceIn)!=current.inUs) null else current.sourceOutUs)
        }})}
}
