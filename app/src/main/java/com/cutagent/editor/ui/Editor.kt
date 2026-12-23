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
    fun addText() { vm.player?.pause();tab="Clip";detailsExpanded=true;vm.addTitle() }
    fun addOverlay() { vm.player?.pause();overlays.launch(arrayOf("image/*","video/*")) }
    fun addAudio() { vm.player?.pause();audio.launch(arrayOf("audio/*")) }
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
                if(!compact && (vm.busy || vm.autoSavePending)) Text("Saving…",fontSize=10.sp,color=Muted)
            }
            if(!compact) Button(onClick={exporting=true},enabled=vm.project.clips.isNotEmpty()&&!vm.busy&&!export.busy,
                contentPadding=PaddingValues(horizontal=14.dp),shape=RoundedCornerShape(12.dp)) {
                Icon(Icons.Outlined.FileUpload,null,Modifier.size(17.dp)); Spacer(Modifier.width(6.dp));Text("Export",fontSize=12.sp)
            }
        }
        },preview={previewHeight ->
            EditorPreview(vm,!imeVisible && shownTool!="Text",export.busy,previewHeight,onBackground={addBackground=true},onEditText={openTool("Text")}) {media.launch(arrayOf("video/*","image/*"))}
        },transport={compact ->Transport(vm,compact) {vm.flushAutoSave();fullscreen=true}},toolbar={
            val tools = rememberScrollState()
            LaunchedEffect(vm.selected) { tools.scrollTo(0) }
            val hasMedia = vm.project.durationUs > 0
            Row(Modifier.fillMaxSize().background(Panel),verticalAlignment=Alignment.CenterVertically) {
                Box {
                    Column(Modifier.width(58.dp).fillMaxHeight().clickable(enabled=!vm.busy) {addLayer=true},
                        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                        Icon(Icons.Outlined.Add,null,Modifier.size(28.dp).background(Lime,RoundedCornerShape(9.dp)).padding(3.dp),tint=Ink)
                        Text("Add",fontSize=11.sp,fontWeight=FontWeight.SemiBold,color=Lime)
                    }
                    DropdownMenu(addLayer,{addLayer=false}) {
                        DropdownMenuItem(text={Text("Clips · video or photo")},leadingIcon={Icon(Icons.Outlined.Movie,null)},onClick={addLayer=false;media.launch(arrayOf("video/*","image/*"))})
                        DropdownMenuItem(text={Text("Background")},leadingIcon={Icon(Icons.Outlined.Wallpaper,null)},onClick={addLayer=false;addBackground=true})
                        if (hasMedia) {
                            DropdownMenuItem(text={Text("Text layer · 5 seconds")},leadingIcon={Icon(Icons.Outlined.TextFields,null)},onClick={addLayer=false;addText()})
                            DropdownMenuItem(text={Text("Overlay · photo or video · 5 seconds")},leadingIcon={Icon(Icons.Outlined.VideoLibrary,null)},onClick={addLayer=false;addOverlay()})
                            DropdownMenuItem(text={Text("Audio layer · 5 seconds")},leadingIcon={Icon(Icons.Outlined.MusicNote,null)},onClick={addLayer=false;addAudio()})
                            DropdownMenuItem(text={Text("Sound effects")},leadingIcon={Icon(Icons.Outlined.GraphicEq,null)},onClick={addLayer=false;vm.player?.pause();openTool("Sounds")})
                            DropdownMenuItem(text={Text("Generate English captions")},leadingIcon={Icon(Icons.Outlined.Subtitles,null)},onClick={addLayer=false;vm.player?.pause();openTool("Generate captions")})
                        }
                    }
                }
                VerticalDivider(Modifier.height(32.dp),color=Muted.copy(alpha=.2f))
                Row(Modifier.weight(1f).horizontalScroll(tools),verticalAlignment=Alignment.CenterVertically) {
                    if (!hasMedia) {
                        Tool(Icons.Outlined.Movie,"Clips",!vm.busy) { media.launch(arrayOf("video/*","image/*")) }
                        Tool(Icons.Outlined.Wallpaper,"Background",!vm.busy) {addBackground=true}
                    } else {
                        if(vm.selectedClip!=null || selectedImage!=null) {
                            val canSplit by remember(vm) { derivedStateOf {
                                TimelineCut.canSplit(vm.project,vm.selected,vm.playhead.longValue)
                            } }
                            Tool(Icons.Outlined.ContentCut,"Split",!vm.busy && canSplit) {vm.splitAtCursor()}
                        }
                        if(selectedTitle!=null) Tool(Icons.Outlined.Edit,"Edit text",!vm.busy) {openTool("Text")}
                        Tool(Icons.Outlined.DeleteOutline,"Delete",vm.selected!=null && !vm.busy) {vm.deleteSelected()}
                        if(selectedTitle==null) Tool(Icons.Outlined.Tune,"Edit",vm.selected!=null && !vm.busy) {detailsExpanded=true;quickTool=null}
                        Tool(Icons.Outlined.Subtitles,"Captions",!vm.busy) {vm.player?.pause();openTool("Captions")}
                        Tool(Icons.Outlined.AutoAwesome,"AI graphics",!vm.busy) {vm.player?.pause();vm.flushAutoSave();motionOpen=true}
                        if(backgroundSelected) Tool(Icons.Outlined.Palette,"Edit BG",!vm.busy) {openTool("Background")}
                        val selectedMuted=Edits.muted(vm.project,vm.sources,vm.selected)
                        if(selectedMuted!=null) Tool(if(selectedMuted==true) Icons.Outlined.VolumeUp else Icons.Outlined.VolumeOff,if(selectedMuted==true) "Unmute" else "Mute",
                            !vm.busy) {
                            val id=vm.selected!!;val mute=selectedMuted!=true
                            vm.edit(if(mute) "Sound muted" else "Sound on") {Edits.setMuted(it,id,mute)}
                        }
                        if(selectedImage!=null) Tool(Icons.Outlined.SwapHoriz,"Replace",!vm.busy) {vm.player?.pause();replacement.launch(arrayOf("image/*","video/*"))}
                        if(raster) {
                            Tool(Icons.Outlined.PersonOutline,"Remove BG",!vm.busy) {openTool("Cutout")}
                            Tool(Icons.Outlined.Crop,"Crop",!vm.busy) {openTool("Crop")}
                            Tool(Icons.Outlined.Flip,"Mirror",!vm.busy) {openTool("Mirror")}
                            Tool(Icons.Outlined.Tonality,"Mask",!vm.busy) {openTool("Mask")}
                            Tool(Icons.Outlined.FilterVintage,"Filters",!vm.busy) {openTool("Filters")}
                            Tool(Icons.Outlined.AutoAwesome,"Effects",!vm.busy) {openTool("Effects")}
                            Tool(Icons.Outlined.Opacity,"Opacity",!vm.busy) {openTool("Opacity")}
                            Tool(Icons.Outlined.SwapVert,if(selectedImage!=null) "To video" else "To overlay",!vm.busy) {
                                val id=vm.selected!!
                                vm.edit("Media moved to ${if(selectedImage!=null) "Video" else "Overlay"}") {p ->
                                    if(selectedImage!=null) LayerTransfer.toMain(p,id,vm.sources) else LayerTransfer.toOverlay(p,id,vm.sources)
                                }
                            }
                        }
                        if(transformable) Tool(Icons.Outlined.OpenWith,"Size",!vm.busy) {openTool("Size")}
                        if(vm.selectedClip!=null || selectedTitle!=null) Tool(Icons.Outlined.Animation,"Animations",!vm.busy) {openTool("Animations")}
                        Tool(Icons.Outlined.ContentCopy,"Copy",vm.selected!=null&&!vm.busy) {
                            val id=vm.selected!!;vm.edit("Layer duplicated") {p ->p.copy(
                                clips=p.clips.flatMap {if(it.id==id) listOf(it,it.copy(id=newId())) else listOf(it)},
                                titles=p.titles+p.titles.filter {it.id==id}.map {it.copy(id=newId())},
                                images=p.images+p.images.filter {it.id==id}.map {it.copy(id=newId())},
                                music=p.music+p.music.filter {it.id==id}.map {it.copy(id=newId())})}
                        }
                        Tool(Icons.Outlined.AspectRatio,"Canvas",!vm.busy) {tab="Canvas";detailsExpanded=true}
                    }
                }
            }
        },controls={availableHeight ->
        if(!panelOpen) timelineState.SaveableStateProvider(vm.row!!.id) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            TimelinePanel(vm,onEdit={detailsExpanded=true;tab="Clip"},onTransition={left ->
                vm.player?.pause();vm.selected=left;vm.seek(ClipTransitions.join(vm.project,left)?.first?.endUs ?:vm.playhead.longValue)
                transitionLeft=left;openTool("Transitions")
            })
            if(vm.project.clips.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=6.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    listOf("Text" to Icons.Outlined.TextFields, "Overlay" to Icons.Outlined.Layers, "Audio" to Icons.Outlined.MusicNote).forEach { (name,icon) ->
                        Row(Modifier.weight(1f).height(40.dp).background(Panel,RoundedCornerShape(10.dp))
                            .clickable(enabled=!vm.busy) { when(name) { "Text" -> addText(); "Overlay" -> addOverlay(); else -> addAudio() } },
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
                            Icon(icon,null,Modifier.size(16.dp),tint=when(name) { "Text" -> TrackPurple; "Overlay" -> TrackAmber; else -> TrackBlue })
                            Spacer(Modifier.width(5.dp))
                            Text("+ $name",fontSize=11.sp,maxLines=1)
                        }
                    }
                }
            }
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
    var seekBar by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().padding(horizontal=4.dp),contentAlignment=Alignment.Center) {
        val trim=vm.trimFrame
        if(trim!=null) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.ContentCut,null,Modifier.size(18.dp),tint=Lime)
                Text(if(trim.left) "First frame" else "Last frame",fontSize=12.sp,color=Muted)
                Text(trimTime(trim.sourceUs ?: trim.timelineUs),fontSize=13.sp,color=Lime,fontWeight=FontWeight.Bold)
            }
        } else if(seekBar && !compact) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(timecode(vm.playhead.longValue),fontSize=11.sp,color=Lime)
                PreviewSeekSlider(vm,Modifier.weight(1f).padding(horizontal=8.dp))
                IconButton(onClick={seekBar=false}) {Icon(Icons.Outlined.Done,"Close seek bar")}
            }
        } else {
            Row(Modifier.align(Alignment.CenterStart),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.clickable(enabled=!compact) {seekBar=true}.padding(horizontal=6.dp),
                    verticalArrangement=Arrangement.Center) {
                    Text(timecode(vm.playhead.longValue),fontSize=12.sp,lineHeight=15.sp,fontWeight=FontWeight.Bold,color=Lime)
                    Text(timecode(vm.project.durationUs),fontSize=10.sp,lineHeight=13.sp,color=Muted)
                }
                IconButton(onClick={vm.navigateTo(0)},modifier=Modifier.size(36.dp)) {Icon(Icons.Outlined.SkipPrevious,"Go to start",Modifier.size(19.dp))}
                val muted=vm.project.muted
                IconButton(onClick={vm.edit(null) {it.copy(muted=!muted)}},enabled=!vm.busy && vm.project.clips.isNotEmpty(),modifier=Modifier.size(36.dp)) {
                    Icon(if(muted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp,if(muted) "Unmute whole edit" else "Mute whole edit",
                        Modifier.size(19.dp),tint=if(muted) MaterialTheme.colorScheme.error else LocalContentColor.current)
                }
            }
            FilledIconButton(onClick={vm.togglePlay()},enabled=vm.player!=null,modifier=Modifier.size(if(compact) 36.dp else 40.dp)) {
                Icon(if(vm.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,if(vm.playing) "Pause" else "Play")
            }
            Row(Modifier.align(Alignment.CenterEnd),verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick={vm.history(-1)},enabled=!vm.busy && (vm.row?.cursor ?: 0)>0,modifier=Modifier.size(38.dp)) {Icon(Icons.Outlined.Undo,"Undo",Modifier.size(20.dp))}
                IconButton(onClick={vm.history(1)},enabled=!vm.busy,modifier=Modifier.size(38.dp)) {Icon(Icons.Outlined.Redo,"Redo",Modifier.size(20.dp))}
                IconButton(onClick=onFullscreen,enabled=vm.player!=null,modifier=Modifier.size(38.dp)) {Icon(Icons.Outlined.Fullscreen,"Full screen preview")}
            }
        }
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
        onValueChangeFinished = { vm.finishScrub(owner); if(vm.selectedClip!=null) vm.selectAtPlayhead() },
        valueRange = 0f..vm.project.durationUs.coerceAtLeast(1).toFloat(),
        enabled = vm.project.durationUs > 0,
        modifier = modifier,
    )
}

