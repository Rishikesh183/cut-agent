@file:Suppress("UnstableApiUsage")
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class,androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.cutagent.editor.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.engine.ExportService
import com.cutagent.editor.captions.Captioning
import com.cutagent.editor.model.*
import kotlinx.coroutines.delay
import kotlin.math.*

private const val PLAYING_CLOCK_MS=40L

@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class,androidx.media3.common.util.ExperimentalApi::class])
@Composable fun Editor(vm: EditorViewModel) {
    val context=LocalContext.current
    val keyboard=LocalSoftwareKeyboardController.current
    val focus=LocalFocusManager.current
    val imeVisible=WindowInsets.isImeVisible
    val export by ExportService.state.collectAsState()
    val media=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if(it.isNotEmpty()) vm.import(it) }
    val audio=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if(it.isNotEmpty()) vm.import(it,true) }
    val overlays=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {if(it.isNotEmpty()) vm.import(it,asImageLayer=true)}
    val replacement=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {if(it!=null) vm.replaceLayer(it)}
    val notification=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.export() }
    var exporting by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    var motionOpen by remember { mutableStateOf(false) }
    if(motionOpen) MotionScreen(vm) {motionOpen=false}
    var tab by remember { mutableStateOf("Clip") }
    var detailsExpanded by rememberSaveable {mutableStateOf(false)}
    var addLayer by remember {mutableStateOf(false)}
    var addBackground by remember {mutableStateOf(false)}
    var quickTool by remember {mutableStateOf<String?>(null)}
    var transitionLeft by remember {mutableStateOf<String?>(null)}
    var cropTarget by rememberSaveable {mutableStateOf<String?>(null)}
    var fullscreen by rememberSaveable {mutableStateOf(false)}
    val selectedImage=vm.project.images.firstOrNull {it.id==vm.selected}
    val selectedTitle=vm.project.titles.firstOrNull {it.id==vm.selected}
    val backgroundSelected=vm.selectedClip?.background!=null
    val transformable=(vm.selectedClip!=null && !backgroundSelected) || selectedImage!=null || selectedTitle!=null
    val raster=(vm.selectedClip!=null && !backgroundSelected) || selectedImage!=null
    fun openTool(name: String) {
        if(name=="Crop" && !raster) return
        if(name=="Text") vm.player?.pause()
        vm.flushAutoSave();detailsExpanded=false
        if(name=="Crop") {quickTool=null;vm.setCropWorkspaceActive(true);cropTarget=vm.selected} else quickTool=name
    }
    // Voice videos: captions start by themselves, and the AI screen opens as soon as they are added.
    val hasCaptions=vm.project.titles.any {it.captionGroupId.isNotEmpty()}
    LaunchedEffect(vm.voiceSetup,vm.captionSettingsReady) {
        if(vm.voiceSetup && vm.captionSettingsReady) {
            openTool("Generate captions")
            if(runCatching {vm.captionConfig.routes()}.isSuccess) vm.generateCaptions(vm.captionAudioTarget)
        }
    }
    LaunchedEffect(vm.voiceSetup,hasCaptions) {
        if(vm.voiceSetup && hasCaptions) {vm.voiceSetup=false;quickTool=null;vm.player?.pause();vm.flushAutoSave();motionOpen=true}
    }
    LaunchedEffect(vm.selected) {
        if(backgroundSelected) tab="Background" else if(vm.selected!=null && tab in listOf("Canvas","Background")) tab="Clip"
        if(quickTool!="Transitions" || transitionLeft!=vm.selected) quickTool=null
    }
    fun closeTools() {focus.clearFocus(force=true);keyboard?.hide();vm.flushAutoSave();quickTool=null;detailsExpanded=false}
    BackHandler {
        if(imeVisible) {focus.clearFocus(force=true);keyboard?.hide()}
        else if(quickTool!=null || detailsExpanded) closeTools() else vm.home()
    }
    LaunchedEffect(vm.player,vm.playing) {
        // The clock drives the whole editor UI. At the display's 90-120 Hz it recomposed the screen and redrew every
        // timeline label each frame, pegging the main thread and the GPU the preview needs. 25 Hz is smooth enough to
        // follow and leaves the phone to the picture.
        while(vm.player!=null && vm.playing) { withFrameNanos { vm.updateClock() };kotlinx.coroutines.delay(PLAYING_CLOCK_MS) }
    }
    cropTarget?.let {target ->CropWorkspace(vm,target) {vm.flushAutoSave();cropTarget=null};return}
    if(fullscreen) {FullscreenPreview(vm) {fullscreen=false};return}
    val shownTool=quickTool ?: if(detailsExpanded) {
        if(tab=="Canvas") "Canvas" else when {
            selectedTitle!=null ->"Text";selectedImage!=null ->"Style"
            vm.project.music.any {it.id==vm.selected} ->"Audio"
            backgroundSelected ->"Background";else ->"Clip"
        }
    } else null
    LaunchedEffect(shownTool) {if(shownTool=="Text") vm.player?.pause()}
    val panelOpen=shownTool!=null
    val timelineState=rememberSaveableStateHolder()
    val panelTransition=remember {MutableTransitionState(false)}
    SideEffect {panelTransition.targetState=panelOpen}
    EditorWorkspaceLayout(panelOpen=panelOpen,textEntry=selectedTitle!=null && shownTool=="Text",keyboardVisible=imeVisible,
        header={compact ->
        Row(Modifier.fillMaxSize().padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick={if(panelOpen) closeTools() else vm.home()},modifier=Modifier.size(if(compact) 40.dp else 48.dp)) {
                Icon(Icons.Outlined.ArrowBack,if(panelOpen) "Back to timeline" else "Projects")
            }
            Column(Modifier.weight(1f).clickable { rename=true }) {
                Text(vm.row?.name.orEmpty(),fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=15.sp)
                if(!compact) Text(if(vm.busy || vm.autoSavePending) "Saving…" else "Saved on device · r${vm.row?.revision}",fontSize=10.sp,color=Muted)
            }
            if(!compact) FilledTonalButton(onClick={exporting=true},enabled=vm.project.clips.isNotEmpty()&&!vm.busy&&!export.busy,
                contentPadding=PaddingValues(horizontal=14.dp),shape=RoundedCornerShape(12.dp)) {
                Icon(Icons.Outlined.FileUpload,null,Modifier.size(17.dp)); Spacer(Modifier.width(6.dp));Text("Export",fontSize=12.sp)
            }
        }
        },preview={previewHeight ->
            EditorPreview(vm,!imeVisible && shownTool!="Text",export.busy,previewHeight,onBackground={addBackground=true},onEditText={openTool("Text")}) {media.launch(arrayOf("video/*","image/*"))}
        },transport={compact ->Transport(vm,compact) {vm.flushAutoSave();fullscreen=true}},toolbar={
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).background(Panel)) {
                Tool(Icons.Outlined.Movie,"Clips",!vm.busy) { media.launch(arrayOf("video/*","image/*")) }
                Tool(Icons.Outlined.Wallpaper,"Background",!vm.busy) {addBackground=true}
                if(backgroundSelected) Tool(Icons.Outlined.Palette,"Edit BG",!vm.busy) {openTool("Background")}
                Box {
                    Tool(Icons.Outlined.Add,"Layer",!vm.busy && vm.project.durationUs>0) {addLayer=true}
                    DropdownMenu(addLayer,{addLayer=false}) {
                        DropdownMenuItem(text={Text("Text layer · 5 seconds")},leadingIcon={Icon(Icons.Outlined.TextFields,null)},onClick={addLayer=false;tab="Clip";detailsExpanded=true;vm.addTitle()})
                        DropdownMenuItem(text={Text("Overlay · photo or video · 5 seconds")},leadingIcon={Icon(Icons.Outlined.VideoLibrary,null)},onClick={addLayer=false;tab="Clip";detailsExpanded=true;overlays.launch(arrayOf("image/*","video/*"))})
                        DropdownMenuItem(text={Text("Audio layer · 5 seconds")},leadingIcon={Icon(Icons.Outlined.MusicNote,null)},onClick={addLayer=false;tab="Clip";detailsExpanded=true;audio.launch(arrayOf("audio/*"))})
                        DropdownMenuItem(text={Text("Sound effects")},leadingIcon={Icon(Icons.Outlined.GraphicEq,null)},onClick={addLayer=false;vm.player?.pause();openTool("Sounds")})
                        DropdownMenuItem(text={Text("Generate English captions")},leadingIcon={Icon(Icons.Outlined.Subtitles,null)},onClick={addLayer=false;vm.player?.pause();openTool("Generate captions")})
                    }
                }
                Tool(Icons.Outlined.Subtitles,"Captions",!vm.busy && vm.project.durationUs>0) {vm.player?.pause();openTool("Captions")}
                Tool(Icons.Outlined.AutoAwesome,"AI graphics",!vm.busy && vm.project.durationUs>0) {vm.player?.pause();vm.flushAutoSave();motionOpen=true}
                Tool(Icons.Outlined.ContentCut,"Split",(vm.selectedClip!=null || selectedImage!=null)&&!vm.busy) { val id=vm.selected!!;val t=vm.playhead.longValue;vm.edit("Layer split") {if(it.clips.any {c ->c.id==id}) Edits.split(it,id,t) else Layers.split(it,id,t)} }
                Tool(Icons.Outlined.Tune,"Edit",vm.selected!=null && !vm.busy) {detailsExpanded=true;quickTool=null}
                val selectedMuted=Edits.muted(vm.project,vm.sources,vm.selected)
                Tool(if(selectedMuted==true) Icons.Outlined.VolumeUp else Icons.Outlined.VolumeOff,if(selectedMuted==true) "Unmute" else "Mute",
                    selectedMuted!=null && !vm.busy) {
                    val id=vm.selected!!;val mute=selectedMuted!=true
                    vm.edit(if(mute) "Sound muted" else "Sound on") {Edits.setMuted(it,id,mute)}
                }
                if(selectedTitle!=null) Tool(Icons.Outlined.Edit,"Edit text",!vm.busy) {openTool("Text")}
                if(selectedImage!=null) Tool(Icons.Outlined.SwapHoriz,"Replace",!vm.busy) {vm.player?.pause();replacement.launch(arrayOf("image/*","video/*"))}
                Tool(Icons.Outlined.PersonOutline,"Remove BG",raster&&!vm.busy) {openTool("Cutout")}
                Tool(Icons.Outlined.Crop,"Crop",raster&&!vm.busy) {openTool("Crop")}
                Tool(Icons.Outlined.Flip,"Mirror",raster&&!vm.busy) {openTool("Mirror")}
                Tool(Icons.Outlined.Tonality,"Mask",raster&&!vm.busy) {openTool("Mask")}
                Tool(Icons.Outlined.FilterVintage,"Filters",raster&&!vm.busy) {openTool("Filters")}
                Tool(Icons.Outlined.AutoAwesome,"Effects",raster&&!vm.busy) {openTool("Effects")}
                Tool(Icons.Outlined.Opacity,"Opacity",raster&&!vm.busy) {openTool("Opacity")}
                if(raster && !backgroundSelected) Tool(Icons.Outlined.SwapVert,if(selectedImage!=null) "To video" else "To overlay",!vm.busy) {
                    val id=vm.selected!!
                    vm.edit("Media moved to ${if(selectedImage!=null) "Video" else "Overlay"}") {p ->
                        if(selectedImage!=null) LayerTransfer.toMain(p,id,vm.sources) else LayerTransfer.toOverlay(p,id,vm.sources)
                    }
                }
                Tool(Icons.Outlined.OpenWith,"Size",transformable&&!vm.busy) {openTool("Size")}
                Tool(Icons.Outlined.Animation,"Animations",(vm.selectedClip!=null || selectedTitle!=null)&&!vm.busy) {openTool("Animations")}
                Tool(Icons.Outlined.ContentCopy,"Copy",vm.selected!=null&&!vm.busy) {
                    val id=vm.selected!!;vm.edit("Layer duplicated") {p ->p.copy(
                        clips=p.clips.flatMap {if(it.id==id) listOf(it,it.copy(id=newId())) else listOf(it)},
                        titles=p.titles+p.titles.filter {it.id==id}.map {it.copy(id=newId())},
                        images=p.images+p.images.filter {it.id==id}.map {it.copy(id=newId())},
                        music=p.music+p.music.filter {it.id==id}.map {it.copy(id=newId())})}
                }
                Tool(Icons.Outlined.AspectRatio,"Canvas",!vm.busy) {tab="Canvas";detailsExpanded=true}
                Tool(Icons.Outlined.DeleteOutline,"Delete",vm.selected!=null&&!vm.busy) { val id=vm.selected!!;vm.edit("Layer deleted") { Edits.delete(it,id) } }
            }
        },controls={availableHeight ->
        if(!panelOpen) timelineState.SaveableStateProvider(vm.row!!.id) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            TimelinePanel(vm,onEdit={if(backgroundSelected) openTool("Background") else {detailsExpanded=true;tab="Clip"}},onTransition={left ->
                vm.player?.pause();vm.selected=left;vm.seek(ClipTransitions.join(vm.project,left)?.first?.endUs ?:vm.playhead.longValue)
                transitionLeft=left;openTool("Transitions")
            })
            if(export.busy || export.message.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().padding(16.dp).background(Panel,RoundedCornerShape(12.dp)).padding(14.dp)) {
                    Text(export.message,fontSize=12.sp,color=if(export.failed) MaterialTheme.colorScheme.error else Lime)
                    if(export.busy) {
                        Spacer(Modifier.height(8.dp)); val progress=export.progress  // read once: the lambda runs later, after a failure may have cleared it
                        if(progress!=null) LinearProgressIndicator(progress={progress/100f},modifier=Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
                        TextButton(onClick={context.startService(Intent(context,ExportService::class.java).setAction("cancel"))}) {Text("Cancel export")}
                    }
                    if(export.uri.isNotEmpty()) ShareButton(export.uri)
                }
            }
            val owner=Layers.items(vm.project,vm.sources).firstOrNull {it.id==vm.selected}
            val caption=if(tab=="Canvas") "Canvas settings" else owner?.let {"${it.kind.label} · ${it.label}"}
                ?:vm.selectedClip?.let {it.background?.let {b ->Backgrounds.label(b)} ?: "Video · ${vm.sources[it.sourceId]?.name.orEmpty()}"} ?: "Select a clip or layer"
            Row(Modifier.fillMaxWidth().padding(12.dp).background(Panel,RoundedCornerShape(12.dp)).clickable {
                detailsExpanded=!detailsExpanded;if(!detailsExpanded) vm.discardGeometry()
            }.padding(horizontal=14.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(caption,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=13.sp,fontWeight=FontWeight.SemiBold)
                    Text(if(detailsExpanded) "Tap to close controls" else "Tap to edit · timing, style and more",fontSize=10.sp,color=Muted)
                }
                Icon(if(detailsExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,"${if(detailsExpanded) "Close" else "Open"} layer controls",tint=Lime)
            }
            Spacer(Modifier.height(24.dp))
        }
        }
        var lastTool by remember {mutableStateOf("Clip")}
        SideEffect {if(shownTool!=null) lastTool=shownTool}
        androidx.compose.animation.AnimatedVisibility(visibleState=panelTransition,modifier=Modifier.align(Alignment.BottomCenter),
            enter=androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(180)) {it},
            exit=androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(150)) {it}) {
            EditorToolPanel(vm,shownTool ?: lastTool,availableHeight,
                transitionLeft=transitionLeft,
                requestTextFocus=panelOpen && panelTransition.isIdle && panelTransition.currentState,keyboardVisible=imeVisible,onTab={name ->
                vm.flushAutoSave()
                if(name=="Crop") openTool(name) else {quickTool=name;detailsExpanded=false}
            },onClose={closeTools()})
        }
    })
    if(addBackground) BackgroundPicker(vm) {addBackground=false}
    if(rename) NameDialog("Rename project",vm.row!!.name,{rename=false}) { name -> rename=false;vm.rename(vm.row!!,name) }
    if(exporting) AlertDialog(onDismissRequest={exporting=false},title={Text("Ready for the big screen?")},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {Text("${timecode(vm.project.durationUs)} · ${vm.canvas.width} × ${vm.canvas.height} · ${vm.project.output.fps} fps\nH.264 video + AAC audio · MP4\n\nYour saved edit will export to Movies/CutAgent. You can leave the app while export continues. Device codecs may reject unsupported sizes or frame rates.")
            OutlinedButton(onClick={exporting=false;vm.downloadAudio()},enabled=!vm.busy && runCatching {Captioning.slices(vm.project,vm.sources,vm.captionAudioTarget)}.isSuccess,modifier=Modifier.fillMaxWidth()) {Text("Download audio")}
            OutlinedButton(onClick={exporting=false;vm.downloadCaptions()},enabled=!vm.busy && vm.canDownloadCaptions,modifier=Modifier.fillMaxWidth()) {Text("Download captions")}
            Text(if(vm.canDownloadCaptions) "Audio and caption files save to Downloads/CutAgent." else "Generate captions first to enable caption download.",fontSize=11.sp,color=Muted)
            TextButton(onClick={exporting=false;openTool("Downloads")}) {Text("Audio source & caption download options")}
        }},
        confirmButton={TextButton(onClick={exporting=false;if(Build.VERSION.SDK_INT>=33) notification.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.export()}) {Text("Export video")}},
        dismissButton={TextButton(onClick={exporting=false}) {Text("Keep editing")}})
}

@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class,androidx.media3.common.util.ExperimentalApi::class])
@Composable private fun Transport(vm: EditorViewModel,compact: Boolean=false,onFullscreen: ()->Unit) {
    Column {
    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
        IconButton(onClick={vm.history(-1)},enabled=!vm.busy && (vm.row?.cursor ?: 0)>0,modifier=Modifier.size(36.dp)) {Icon(Icons.Outlined.Undo,"Undo",Modifier.size(20.dp))}
        IconButton(onClick={vm.history(1)},enabled=!vm.busy,modifier=Modifier.size(36.dp)) {Icon(Icons.Outlined.Redo,"Redo",Modifier.size(20.dp))}
        Spacer(Modifier.weight(1f))
        IconButton(onClick={vm.seek(0)},modifier=Modifier.size(36.dp)) {Icon(Icons.Outlined.SkipPrevious,"Go to start")}
        FilledIconButton(onClick={vm.togglePlay()},enabled=vm.player!=null,modifier=Modifier.size(if(compact) 36.dp else 42.dp)) {Icon(if(vm.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,if(vm.playing) "Pause" else "Play")}
        Spacer(Modifier.weight(1f))
        Text("${timecode(vm.playhead.longValue)} / ${timecode(vm.project.durationUs)}",fontSize=10.sp,color=Muted)
        val allMuted=vm.project.muted
        IconButton(onClick={vm.edit(if(allMuted) "Whole edit sound on" else "Whole edit muted") {it.copy(muted=!allMuted)}},
            enabled=!vm.busy && vm.project.clips.isNotEmpty(),modifier=Modifier.size(36.dp)) {
            Icon(if(allMuted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp,if(allMuted) "Unmute whole edit" else "Mute whole edit",
                Modifier.size(20.dp),tint=if(allMuted) MaterialTheme.colorScheme.error else LocalContentColor.current)
        }
        IconButton(onClick=onFullscreen,enabled=vm.player!=null,modifier=Modifier.size(40.dp)) {Icon(Icons.Outlined.Fullscreen,"Full screen preview")}
    }
    if (!compact) PreviewSeekSlider(vm, Modifier.fillMaxWidth().padding(horizontal=16.dp).height(25.dp))
    }
}

@Composable
internal fun PreviewSeekSlider(vm: EditorViewModel, modifier: Modifier = Modifier) {
    val owner = remember(vm) { Any() }
    DisposableEffect(vm, owner) {
        onDispose { vm.finishScrub(owner) }
    }
    Slider(
        value = vm.playhead.longValue.toFloat(),
        onValueChange = { vm.scrubTo(owner, it.toLong()) },
        onValueChangeFinished = { vm.finishScrub(owner) },
        valueRange = 0f..vm.project.durationUs.coerceAtLeast(1).toFloat(),
        enabled = vm.project.durationUs > 0,
        modifier = modifier,
    )
}

