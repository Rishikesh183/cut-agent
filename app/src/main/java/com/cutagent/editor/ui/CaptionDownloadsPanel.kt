package com.cutagent.editor.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.captions.Captioning
import com.cutagent.editor.engine.ExportService

@Composable internal fun CaptionDownloadsPanel(vm: EditorViewModel) {
    val export by ExportService.state.collectAsState()
    val ready=!vm.busy && !export.busy
    Heading("Download audio & captions","Files save to Downloads/CutAgent on this device.")
    val sources=buildList {
        add("main" to "Main speech")
        vm.project.placements().forEachIndexed {index,p ->if(vm.sources[p.clip.sourceId]?.hasAudio==true) add("clip:${p.clip.id}" to "Clip ${index+1}")}
        vm.project.images.filter {vm.sources[it.sourceId]?.hasAudio==true}.forEachIndexed {index,it ->add(it.id to "Overlay ${index+1}")}
        vm.project.music.forEachIndexed {index,it ->add(it.id to "Audio ${index+1}")}
    }
    Choice("Audio source",sources.map {it.second},sources.firstOrNull {it.first==vm.captionAudioTarget}?.second.orEmpty(),{label ->vm.captionAudioTarget=sources.first {it.second==label}.first})
    val audio=runCatching {Captioning.slices(vm.project,vm.sources,vm.captionAudioTarget)}
    Text("M4A/AAC audio only. Uses the selected speech source with its trims and playback speed. Gaps stay silent so project caption timestamps line up. Added music and SFX are included only if chosen as the source.",fontSize=11.sp,color=Muted)
    Button(onClick={vm.downloadAudio()},enabled=ready && audio.isSuccess,modifier=Modifier.fillMaxWidth()) {Text("Download audio")}
    if(audio.isFailure) Text(audio.exceptionOrNull()?.message.orEmpty(),fontSize=11.sp,color=Muted)
    Spacer(Modifier.height(16.dp))
    val sets=vm.captionFileSets
    val current=sets.firstOrNull {it.id==vm.captionDownloadSet} ?:sets.firstOrNull()
    if(sets.size>1) Choice("Caption set",sets.map {it.label},current?.label.orEmpty(),{label ->vm.captionDownloadSet=sets.first {it.label==label}.id})
    if(sets.size==1) Text(current!!.label,fontSize=12.sp)
    Choice("Caption format",listOf("SRT · timed","TXT · text only"),if(vm.captionDownloadFormat=="txt") "TXT · text only" else "SRT · timed",{vm.captionDownloadFormat=if(it.startsWith("TXT")) "txt" else "srt"})
    Text("SRT includes project timestamps. TXT contains words only. Saved captions include your text edits and ALL CAPS setting; a generated review uses the words shown in that review. Styling needs no new API request.",fontSize=11.sp,color=Muted)
    OutlinedButton(onClick={vm.downloadCaptions(current?.id)},enabled=ready && current!=null,modifier=Modifier.fillMaxWidth()) {Text("Download captions")}
    if(current==null) Text("Generate captions first to enable caption download.",fontSize=11.sp,color=Muted)
    if(vm.captionDownloadUri.isNotEmpty()) ShareButton(vm.captionDownloadUri)
    if(export.audioOnly && export.uri.isNotEmpty()) {
        Text(export.message,fontSize=11.sp,color=Muted)
        ShareButton(export.uri)
    }
}
