package com.cutagent.editor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cutagent.editor.motion.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The creator's list of AI work editors asked for. Nothing here starts by itself: each one needs a tap on Start AI. */
@Composable internal fun TeamScreen(onClose: ()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var requests by remember {mutableStateOf<List<TeamRequest>?>(null)}
    var working by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf<String?>(null)}
    var notice by remember {mutableStateOf<String?>(null)}
    suspend fun client()=MotionClient(MotionConfigStore(context.applicationContext).load())
    suspend fun refresh() {
        try {requests=client().teamRequests();error=null} catch(e: CancellationException) {throw e}
        catch(e: Exception) {error=e.message ?: "Could not reach the PC"}
    }
    fun act(done: String,block: suspend (MotionClient)->Unit) {
        if(working) return
        scope.launch {
            working=true;notice=null
            val problem=try {block(client());notice=done;null} catch(e: CancellationException) {throw e} catch(e: Exception) {e.message ?: "Something went wrong"}
            refresh();if(problem!=null) error=problem
            working=false
        }
    }
    LaunchedEffect(Unit) {while(true) {if(!working) refresh();delay(15_000)}}
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxSize(),color=Ink) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars).padding(horizontal=16.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    IconButton(onClick=onClose) {Icon(Icons.Outlined.ArrowBack,"Back")}
                    Text("Team requests",fontWeight=FontWeight.Bold,fontSize=18.sp,modifier=Modifier.weight(1f))
                    IconButton(onClick={scope.launch {refresh()}},enabled=!working) {Icon(Icons.Outlined.Refresh,"Refresh",tint=Muted)}
                }
                if(working || (requests==null && error==null)) LinearProgressIndicator(Modifier.fillMaxWidth(),color=Lime)
                error?.let {Text(it,color=MaterialTheme.colorScheme.error,fontSize=13.sp,modifier=Modifier.padding(vertical=6.dp))}
                notice?.let {Text(it,color=Lime,fontSize=13.sp,modifier=Modifier.padding(vertical=6.dp))}
                LazyColumn(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(vertical=12.dp)) {
                    if(requests?.isEmpty()==true) item {Text("Nothing is waiting. Videos your editors send appear here.",color=Muted,fontSize=14.sp)}
                    items(requests.orEmpty(),key={it.id}) {request ->
                        TeamRequestCard(request,!working,
                            onApprove={act("Started for ${request.by}. They see it in their app.") {it.approve(request)}},
                            onDecline={act("Declined. ${request.by} sees that in their app.") {it.decline(request.id)}})
                    }
                }
            }
        }
    }
}

@Composable internal fun TeamRequestCard(request: TeamRequest,enabled: Boolean,onApprove: ()->Unit,onDecline: ()->Unit) {
    Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(16.dp)).padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text("${request.by} · ${request.label}",fontWeight=FontWeight.SemiBold)
        Text("${if(request.mode=="voice") "Voice video" else "Video"} · ${timecode((request.durationS*1_000_000).toLong())} · ${plannerName(request.provider)}",color=Muted,fontSize=12.sp)
        if(request.captions.isNotBlank()) Text("“${request.captions}”",fontSize=13.sp,maxLines=4,overflow=TextOverflow.Ellipsis)
        if(request.script.isNotBlank()) Text("Instructions: ${request.script}",color=Muted,fontSize=13.sp)
        if(request.notes.isNotBlank()) Text("Notes: ${request.notes}",color=Muted,fontSize=13.sp)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Button(onClick=onApprove,enabled=enabled,modifier=Modifier.weight(1f)) {
                Icon(Icons.Outlined.AutoAwesome,null);Spacer(Modifier.width(8.dp));Text("Start AI")
            }
            TextButton(onClick=onDecline,enabled=enabled) {Text("Decline")}
        }
    }
}

/** What an editor sees while the creator has not tapped Start AI yet, or after a decline. */
@Composable internal fun RequestBanner(job: MotionJob) {
    val text=job.request?.let {"Waiting for the channel owner to tap Start AI: ${requestLabel(it.kind)}. Tell them it’s ready."} ?: job.requestNote
    if(text.isNotBlank()) Text(text,color=TrackAmber,fontSize=13.sp,modifier=Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(12.dp)).padding(12.dp))
}

/** A link can come from anyone, so joining always shows which PC this phone would send videos to. */
@Composable internal fun JoinTeamDialog(invite: MotionConfig,replaces: Boolean,onJoin: ()->Unit,onDismiss: ()->Unit) {
    AlertDialog(onDismissRequest=onDismiss,title={Text("Join as ${invite.member}?")},
        text={Text("AI graphics on this phone will use ${invite.serverUrl.removePrefix("https://")}. Videos you send for AI graphics go to that PC."+
            (if(replaces) "\n\nThis replaces the PC this phone is connected to now." else "")+"\n\nOnly join if the channel owner sent you this link.")},
        confirmButton={TextButton(onClick=onJoin) {Text("Join")}},dismissButton={TextButton(onClick=onDismiss) {Text("Cancel")}})
}
