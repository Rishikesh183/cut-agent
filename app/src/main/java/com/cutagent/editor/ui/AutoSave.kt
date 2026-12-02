package com.cutagent.editor.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.unit.sp
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.model.*

class AutoSaveInteraction {var dragging by mutableStateOf(false)}
val LocalAutoSaveInteraction=staticCompositionLocalOf<AutoSaveInteraction?> {null}

@Composable fun AutoSaveControls(content: @Composable ()->Unit) {
    val interaction=remember {AutoSaveInteraction()}
    CompositionLocalProvider(LocalAutoSaveInteraction provides interaction,content=content)
}

/** Freeze the current valid field values; a view-model timer survives closing the inspector. */
@Composable fun AutoSave(vm: EditorViewModel,change: (Project)->Project) {
    val owner=remember {newId()}
    val base=vm.project
    val dragging=LocalAutoSaveInteraction.current?.dragging==true || vm.geometryGestureActive
    val candidate=runCatching {change(base).also {if(!dragging) Validator.validate(it,vm.sources)}}
    val initial=remember {candidate.getOrNull()}
    val initialBase=remember {base}
    val patch=candidate.getOrNull()?.takeUnless {base==initialBase && it==initial}?.let {AutoEditPatch(base,it)}
    val preview=candidate.getOrNull()?.clips?.firstOrNull {it.id==vm.selected}
    val overlay=candidate.getOrNull()?.let {p ->
        val image=p.images.firstOrNull {it.id==vm.selected};val title=p.titles.firstOrNull {it.id==vm.selected}
        if(image!=null || title!=null) OverlayDraft(image,title) else null
    }
    val canQueue=!vm.busy
    val canvasColor=candidate.getOrNull()?.output?.background?.takeIf {it!=base.output.background}
    val output=candidate.getOrNull()?.output?.takeIf {it!=base.output}
    SideEffect {if(canQueue) vm.queueAutoSave(owner,patch,dragging,preview,overlay,canvasColor,output)}
    val latestPatch by rememberUpdatedState(patch)
    val epoch=remember {vm.inspectorEpoch}
    val projectId=remember {vm.row?.id}
    DisposableEffect(owner) {onDispose {vm.finishAutoSave(owner,latestPatch,epoch,projectId)}}
    if(candidate.isFailure) Text("Finish entering valid values. Your last saved settings stay active.",color=Muted,fontSize=11.sp)
}
