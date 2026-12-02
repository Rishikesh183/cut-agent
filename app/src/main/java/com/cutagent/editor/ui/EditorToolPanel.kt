package com.cutagent.editor.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cutagent.editor.EditorViewModel
import kotlinx.coroutines.delay

/** Lives exclusively in the controls half of the editor, without a modal window/scrim. */
@Composable internal fun EditorToolPanel(vm: EditorViewModel,tool: String,availableHeight: Dp,requestTextFocus: Boolean=false,keyboardVisible: Boolean=false,
    transitionLeft: String?=null,onTab: (String)->Unit,onClose: ()->Unit) {
    val clip=vm.selectedClip
    val image=vm.project.images.firstOrNull {it.id==vm.selected}
    val title=vm.project.titles.firstOrNull {it.id==vm.selected}
    val audio=vm.project.music.firstOrNull {it.id==vm.selected}
    val tabs=when {
        tool=="Canvas" ->listOf("Canvas")
        tool=="Transitions" ->listOf("Transitions")
        tool=="Animations" ->if(title!=null) listOf("Effects") else listOf("Animations")
        tool=="Sounds" ->listOf("Sounds")
        tool in listOf("Captions","Caption styles","Generate captions","Downloads") ->listOf("Caption styles","Downloads","Generate captions")
        title!=null && tool!="Canvas" ->listOf("Text","Style","Layout","Effects","Timing","Position")
        image!=null && tool!="Canvas" ->listOf("Style","Frame","Animations","Filters","Effects","Point FX","Opacity","Color","Mirror","Mask","Motion","Timing","Cutout","Crop","Position")
        audio!=null && tool!="Canvas" ->listOf("Audio")
        clip?.background!=null ->listOf("Background","Filters","Effects","Point FX","Opacity","Color","Mirror","Mask","Motion","Position")
        else ->listOf("Clip","Frame","Filters","Effects","Point FX","Opacity","Color","Mirror","Mask","Motion","Cutout","Position")
    }
    val selected=when(tool) {"Size" ->"Position";"Captions" ->if(vm.project.titles.any {it.captionGroupId.isNotEmpty()}) "Caption styles" else "Generate captions";else ->tool}.takeIf {it in tabs} ?: tabs.first()
    EditorPanelFrame(tabs,selected,availableHeight,textEntry=title!=null && selected=="Text",onTab=onTab,onClose=onClose,keyboardVisible=keyboardVisible) {bodyHeight ->
        AutoSaveControls {
            key(vm.selected,selected,vm.inspectorEpoch) {
                when {
                    selected=="Sounds" ->SoundEffectsLibrary(vm)
                    selected=="Generate captions" ->CaptionPanel(vm) {onTab("Downloads")}
                    selected=="Downloads" ->CaptionDownloadsPanel(vm)
                    selected=="Caption styles" ->CaptionStylesPanel(vm,onDownloads={onTab("Downloads")}) {onTab("Generate captions")}
                    selected=="Canvas" ->CanvasInspector(vm)
                    selected=="Transitions" && transitionLeft!=null ->TransitionInspector(vm,transitionLeft)
                    selected=="Animations" && clip!=null ->ClipAnimationInspector(vm,clip)
                    selected=="Animations" && image!=null ->OverlayAnimationInspector(vm,image)
                    selected=="Frame" ->PhotoFrameInspector(vm)
                    selected=="Motion" && image!=null ->LayerMotionInspector(vm)
                    selected=="Point FX" ->PointEffectInspector(vm)
                    selected=="Cutout" && vm.selected!=null ->CutoutInspector(vm,vm.selected!!)
                    selected=="Mirror" ->MirrorInspector(vm)
                    selected=="Mask" && image!=null ->OverlayMaskInspector(vm,image)
                    title==null && (clip!=null || image!=null) && (selected in listOf("Filters","Effects","Opacity") || selected=="Color" && image!=null) ->VideoStyleInspector(vm,selected,onPointEffects={onTab("Point FX")})
                    title!=null ->TitleInspector(vm,title,autoFocusText=selected=="Text" && requestTextFocus,section=selected,textFieldHeight=bodyHeight)
                    image!=null ->ImageInspector(vm,image,section=selected)
                    audio!=null ->MusicInspector(vm,audio)
                    clip!=null ->when(selected) {
                        "Background" ->BackgroundInspector(vm,clip)
                        "Color" ->ColorInspector(vm,clip)
                        "Mask" ->MaskInspector(vm,clip)
                        "Motion" ->MotionInspector(vm,clip)
                        "Position" ->SizeInspector(vm,clip)
                        else ->ClipInspector(vm,clip)
                    }
                    else ->Text("Select a layer to edit.",color=Muted)
                }
            }
        }
    }
}

@Composable internal fun EditorPanelFrame(tabs: List<String>,selected: String,availableHeight: Dp,textEntry: Boolean,
    onTab: (String)->Unit,onClose: ()->Unit,keyboardVisible: Boolean=false,content: @Composable ColumnScope.(Dp)->Unit) {
    var fraction by remember {mutableFloatStateOf(1f)}
    val density=LocalDensity.current
    val keyboard=LocalSoftwareKeyboardController.current
    val focus=LocalFocusManager.current
    fun dismissKeyboard() {focus.clearFocus(force=true);keyboard?.hide()}
    val expanded=textEntry || keyboardVisible
    val panelHeight=if(expanded) availableHeight else availableHeight*fraction
    Surface(Modifier.fillMaxWidth().height(panelHeight),color=Panel,
        shape=RoundedCornerShape(topStart=18.dp,topEnd=18.dp),shadowElevation=12.dp) {
        Column {
            Box(Modifier.fillMaxWidth().height(16.dp).pointerInput(availableHeight,expanded) {
                if(!expanded) detectVerticalDragGestures {change,delta ->change.consume();fraction=(fraction-delta/with(density) {availableHeight.toPx()}.coerceAtLeast(1f)).coerceIn(.6f,1f)}
            },contentAlignment=Alignment.Center) {Box(Modifier.width(38.dp).height(4.dp).background(Muted,RoundedCornerShape(3.dp)))}
            Row(Modifier.fillMaxWidth().height(48.dp).padding(start=12.dp,end=4.dp),verticalAlignment=Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    tabs.forEach {tab ->
                        val bring=remember(tab) {BringIntoViewRequester()}
                        LaunchedEffect(selected,tab) {if(selected==tab) {delay(50);bring.bringIntoView()}}
                        FilterChip(selected=selected==tab,onClick={if(tab!="Text") dismissKeyboard();onTab(tab)},label={Text(tab,fontSize=11.sp)},modifier=Modifier.bringIntoViewRequester(bring))
                    }
                }
                TextButton(onClick={dismissKeyboard();onClose()}) {Text(if(textEntry) "Done" else "Close",fontSize=12.sp)}
            }
            key(selected) {
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal=14.dp,vertical=8.dp)) {
                    content((panelHeight-80.dp).coerceAtLeast(56.dp))
                }
            }
        }
    }
}
