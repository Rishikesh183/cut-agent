package com.cutagent.editor.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.captions.*
import com.cutagent.editor.model.*
import java.util.Locale

/** Existing captions are editable without another recognition request. */
@Composable internal fun CaptionStylesPanel(vm: EditorViewModel,onDownloads: ()->Unit={},onGenerate: ()->Unit) {
    val groups=vm.project.titles.filter {it.captionGroupId.isNotEmpty()}.groupBy {it.captionGroupId}
    Heading("Caption styles","Changes apply to the group. Individually styled captions keep their look until reset.")
    if(groups.isEmpty()) {
        Text("Generate captions first to choose their style here.",color=Muted,fontSize=12.sp)
        Button(onClick=onGenerate) {Text("Generate captions")}
        return
    }
    var confirmDelete by remember {mutableStateOf(false)}
    Row {
        TextButton(onClick=onDownloads) {Text("Download captions")}
        TextButton(onClick={confirmDelete=true},enabled=!vm.busy) {Text("Delete all captions",color=MaterialTheme.colorScheme.error)}
    }
    if(confirmDelete) {
        val count=groups.values.sumOf {it.size}
        AlertDialog(onDismissRequest={confirmDelete=false},title={Text("Delete all $count captions?")},
            text={Text("Every caption group is removed. Your other text stays. Undo brings them back.")},
            confirmButton={TextButton(onClick={confirmDelete=false;vm.flushAutoSave();vm.deleteAllCaptions()}) {Text("Delete",color=MaterialTheme.colorScheme.error)}},
            dismissButton={TextButton(onClick={confirmDelete=false}) {Text("Cancel")}})
    }
    val selected=vm.project.titles.firstOrNull {it.id==vm.selected}?.captionGroupId
    var groupId by remember(vm.row?.id) {mutableStateOf(selected?.takeIf {it in groups} ?:groups.keys.first())}
    val current=groupId.takeIf {it in groups} ?:groups.keys.first()
    val labels=groups.entries.mapIndexed {i,(id,titles) ->id to "Group ${i+1} · ${titles.size} captions · ${timecode(titles.minOf {it.startUs})}"}
    if(labels.size>1) Choice("Caption group",labels.map {it.second},labels.first {it.first==current}.second,{label ->
        vm.flushAutoSave();groupId=labels.first {it.second==label}.first
        val cue=groups.getValue(groupId).minBy {it.startUs};vm.selected=cue.id;vm.seek(cue.startUs)
    })
    val titles=groups.getValue(current)
    val referenceId=remember(current) {(titles.firstOrNull {it.id==vm.selected} ?:titles.firstOrNull {vm.playhead.longValue in it.startUs until it.endUs} ?:titles.first()).id}
    val custom=titles.count {it.customCaptionStyle}
    if(custom>0) TextButton(onClick={vm.flushAutoSave();vm.resetCaptionOverrides(current)},enabled=!vm.busy) {
        Text("Reset $custom custom captions to group style")
    }
    if(custom==titles.size) return
    val reference=titles.firstOrNull {it.id==referenceId && !it.customCaptionStyle} ?:titles.first {!it.customCaptionStyle}
    key(current,reference.id,vm.inspectorEpoch) {TitleInspector(vm,reference,section="Style",wholeCaptionGroup=true)}
}

@Composable internal fun CaptionPanel(vm: EditorViewModel,onDownloads: ()->Unit={}) {
    var settings by remember {mutableStateOf(false)}
    val target=vm.captionAudioTarget
    val initial=remember {Captioning.preset(Captioning.DEFAULT_STYLE)}
    var style by remember {mutableStateOf(initial.id)}
    var capitalize by remember {mutableStateOf(initial.capitalize)}
    var color by remember {mutableStateOf(initial.color)}
    var wordStyle by remember {mutableStateOf(initial.wordStyle)}
    val chosen=Captioning.preset(style)
    val choices=buildList {
        add("main" to "Main track · speech audio")
        vm.project.placements().filter {vm.sources[it.clip.sourceId]?.hasAudio==true}.forEachIndexed {index,place ->
            add("clip:${place.clip.id}" to "Clip ${index+1} · ${vm.sources[place.clip.sourceId]?.name}")
        }
        vm.project.images.filter {vm.sources[it.sourceId]?.hasAudio==true}.forEach {add(it.id to "Overlay · ${vm.sources[it.sourceId]?.name}")}
        vm.project.music.forEach {add(it.id to "Audio · ${vm.sources[it.sourceId]?.name}")}
    }
    Heading("English captions","Choose speech audio. Added music and sound effects are excluded unless selected as the source.")
    TextButton(onClick=onDownloads) {Text("Download audio / captions")}
    TextButton(onClick={settings=true},enabled=vm.captionSettingsReady && !vm.busy) {Text("Caption settings · keys & hosted server")}
    val routes=runCatching {vm.captionConfig.routes()}
    Text(routes.getOrNull()?.joinToString(" → ") {it.label} ?: "Configure a caption service to begin",color=Muted,fontSize=11.sp)
    if(vm.captionReview==null) {
        Spacer(Modifier.height(10.dp))
        Text("Speech source",fontWeight=FontWeight.SemiBold)
        choices.forEach {(id,label) ->
            Row(Modifier.fillMaxWidth().clickable(enabled=!vm.busy) {vm.captionAudioTarget=id},verticalAlignment=Alignment.CenterVertically) {
                RadioButton(selected=target==id,onClick={vm.captionAudioTarget=id},enabled=!vm.busy)
                Text(label,fontSize=12.sp,modifier=Modifier.weight(1f))
            }
        }
        val slices=runCatching {Captioning.slices(vm.project,vm.sources,target)}
        val chunks=slices.getOrNull()?.let(Captioning::chunks).orEmpty()
        val minutes=chunks.sumOf {it.durationUs}/60_000_000.0
        if(routes.getOrNull()?.firstOrNull()==CaptionProvider.OPENAI) Text(
            "Estimated Whisper cost: $"+String.format(Locale.US,"%.3f",minutes*.006)+" · includes chunk context; retries add usage.",color=Muted,fontSize=11.sp)
        Text("Generate sends only this source's audio to the configured service, and to Gemini if backup is enabled. Provider quota/billing applies. No speech model is downloaded to your phone.",color=Muted,fontSize=11.sp)
        Text("English phrase timings remain editable. Words spoken in English get their exact time; translated words are spread over the speech around them.",color=Muted,fontSize=11.sp)
        Button(onClick={vm.generateCaptions(target)},enabled=!vm.busy && vm.captionSettingsReady && routes.isSuccess && slices.isSuccess,modifier=Modifier.fillMaxWidth()) {Text("Generate English captions")}
        if(slices.isFailure) Text(slices.exceptionOrNull()?.message.orEmpty(),color=Muted,fontSize=11.sp)
    } else {
        val review=vm.captionReview!!
        Text("${review.cues.size} short captions · ${review.providers.joinToString()} · ${review.cachedChunks} cached chunks",color=Muted,fontSize=11.sp)
        Text(when {
            review.totalChunks>0 && review.timedChunks==review.totalChunks ->"Word highlight synced to speech."
            review.timedChunks>0 ->"Word highlight synced to speech in ${review.timedChunks} of ${review.totalChunks} parts; the rest is estimated."
            else ->"Word highlight timing is estimated. Turn on speech sync in Caption settings (Groq, hosted or OpenAI)."
        },color=if(review.timedChunks>0) Lime else Muted,fontSize=11.sp)
        Text("Choose a style",fontWeight=FontWeight.SemiBold)
        CaptionPresetRow(style) {preset ->
            style=preset.id;color=preset.color;wordStyle=preset.wordStyle;capitalize=preset.capitalize
        }
        Toggle("Capitalize · ALL CAPS",capitalize,{capitalize=it})
        CaptionStyleControls(color,wordStyle,{color=it},{wordStyle=it},capitalize=capitalize,font=chosen.font,bold=chosen.bold,decoration=chosen.decoration)
        val count=remember(review.cues,wordStyle.pattern) {Captioning.groups(review.cues,wordStyle.pattern).size}
        Text(if(wordStyle.pattern in CaptionWords.animated) "Short phrases follow the speech. Adjust individual captions in Text → Style."
             else "Up to 5 words per caption. Adjust individual captions in Text → Style.",color=Muted,fontSize=11.sp)
        Text("Adjust each caption’s Timing if needed. Editing a caption’s words switches its highlight back to estimated timing.",color=Muted,fontSize=11.sp)
        val room=200-vm.project.titles.size
        if(count>room) Text("Room for $room captions. Remove extra cues below, or generate a shorter clip.",color=MaterialTheme.colorScheme.error,fontSize=12.sp)
        Button(onClick={vm.insertCaptions(style,color,wordStyle,capitalize)},enabled=!vm.busy && count in 1..room,modifier=Modifier.fillMaxWidth()) {Text("Add $count captions to Text")}
        TextButton(onClick={vm.discardCaptionReview()},enabled=!vm.busy) {Text("Discard result")}
        review.cues.forEachIndexed {index,cue ->
            Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${timecode(cue.startUs)} – ${timecode(cue.endUs)}",color=Lime,fontSize=10.sp)
                    Text(cue.text,fontSize=13.sp)
                }
                TextButton(onClick={vm.removeCaptionCue(index)},enabled=!vm.busy) {Text("Remove",fontSize=11.sp)}
            }
        }
    }
    if(settings) CaptionSettingsDialog(vm) {settings=false}
}

@Composable internal fun CaptionProgressDialog(vm: EditorViewModel,progress: CaptionProgress) {
    var cancelling by remember {mutableStateOf(false)}
    AlertDialog(onDismissRequest={},title={Text(if(cancelling) "Stopping captions…" else "Generating captions")},
        text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            LinearProgressIndicator(progress={progress.completed.toFloat()/progress.total.coerceAtLeast(1)},modifier=Modifier.fillMaxWidth())
            Text(progress.message)
            Text("Completed chunks are cached. Cancelled jobs do not change your edit.",fontSize=12.sp,color=Muted)
        }},confirmButton={TextButton(onClick={cancelling=true;vm.cancelCaptions()},enabled=!cancelling) {Text(if(cancelling) "Stopping…" else "Cancel")}})
}
