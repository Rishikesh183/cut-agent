@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.data.ProjectRow
import com.cutagent.editor.engine.ExportService
import com.cutagent.editor.model.*
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*

val Ink=Color(0xFF0C0E13)
val Panel=Color(0xFF171B23)
val Muted=Color(0xFF969EAD)
val Lime=Color(0xFFB7F774)
val TrackGreen=Color(0xFF4BBD94)
val TrackAmber=Color(0xFFE9B970)
val TrackBlue=Color(0xFF78AAEE)
val TrackTeal=Color(0xFF65D9D0)
val TrackPurple=Color(0xFFB397EA)

@Composable fun CutAgentApp(vm: EditorViewModel) {
    MaterialTheme(colorScheme=darkColorScheme(primary=Lime,onPrimary=Ink,background=Ink,surface=Panel,
        onBackground=Color(0xFFF1F3F6),onSurface=Color(0xFFF1F3F6),secondary=TrackTeal)) {
        val lifecycle=LocalLifecycleOwner.current.lifecycle
        DisposableEffect(lifecycle) {
            val observer=LifecycleEventObserver { _,event ->
                if(event==Lifecycle.Event.ON_START) vm.setForeground(true)
                if(event==Lifecycle.Event.ON_STOP) vm.setForeground(false)
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }
        val snackbar=remember { SnackbarHostState() }
        val export by ExportService.state.collectAsState()
        val context=LocalContext.current
        val focus=LocalFocusManager.current
        val keyboard=LocalSoftwareKeyboardController.current
        var wasExporting by remember {mutableStateOf(false)}
        LaunchedEffect(export.busy,export.failed) {
            if(export.busy) {focus.clearFocus(force=true);keyboard?.hide()}
            if(wasExporting && !export.busy && export.failed) vm.error=export.message
            wasExporting=export.busy
        }
        LaunchedEffect(vm.notice) { vm.notice?.let { message -> snackbar.showSnackbar(message); vm.notice=null } }
        // Keep the editor/SurfaceView in the full window. Only its controls avoid
        // the IME; padding the entire scaffold would resize the video every frame.
        val exportBlur=if(export.busy && Build.VERSION.SDK_INT>=31) Modifier.blur(18.dp) else Modifier
        Scaffold(modifier=Modifier.fillMaxSize().then(exportBlur).windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),containerColor=Ink,
            snackbarHost={ SnackbarHost(snackbar) }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                if(vm.row==null) Box(Modifier.fillMaxSize().imePadding()) {Home(vm)} else Editor(vm)
                if(vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter),color=Lime)
            }
        }
        vm.error?.let { message -> AlertDialog(onDismissRequest={vm.error=null},title={Text("Couldn’t finish that")},
            text={Text(message)},confirmButton={TextButton(onClick={vm.error=null}) { Text("Got it") }}) }
        if(export.busy) ExportProgressOverlay(export) {context.startService(Intent(context,ExportService::class.java).setAction("cancel"))}
        vm.captionProgress?.let {CaptionProgressDialog(vm,it)}
        LaunchedEffect(vm.projectFile) {
            val file=vm.projectFile ?: return@LaunchedEffect
            vm.projectFile=null
            context.startActivity(Intent.createChooser(shareIntent(context,file,"application/zip"),"Share project"))
        }
        vm.invite?.let {invite -> JoinTeamDialog(invite,vm.server.configured && (vm.server.serverUrl!=invite.serverUrl || vm.server.member!=invite.member),
            onJoin={vm.acceptInvite()},onDismiss={vm.invite=null})}
    }
}

@Composable private fun Home(vm: EditorViewModel) {
    val projects by vm.projects.collectAsState()
    var search by remember { mutableStateOf("") }
    var archived by remember { mutableStateOf(false) }
    var newProject by remember { mutableStateOf(false) }
    val voicePicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {uri ->
        if(uri!=null) vm.createVoice(uri,"Voice video")
    }
    val projectPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {uri -> if(uri!=null) vm.openProjectFile(uri)}
    var teamOpen by rememberSaveable {mutableStateOf(false)}
    LaunchedEffect(Unit) {vm.refreshServer()}
    if(teamOpen) TeamScreen {teamOpen=false}
    var rename by remember { mutableStateOf<ProjectRow?>(null) }
    var deleting by remember { mutableStateOf<ProjectRow?>(null) }
    var about by remember { mutableStateOf(false) }
    val jobs by vm.jobs.collectAsState()
    var guideOpen by rememberSaveable {mutableStateOf(false)}
    var photoOpen by rememberSaveable {mutableStateOf(false)}
    if(photoOpen) {PhotoStudio {photoOpen=false};return}
    var captionSettings by remember {mutableStateOf(false)}
    if(captionSettings) CaptionSettingsDialog(vm) {captionSettings=false}
    if(guideOpen) {GuideScreen {guideOpen=false};return}
    Column(Modifier.fillMaxSize().padding(horizontal=22.dp)) {
        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment=Alignment.CenterVertically) {
            Image(painter=androidx.compose.ui.res.painterResource(com.cutagent.editor.R.drawable.home_logo),contentDescription="CutAgent logo",
                contentScale=ContentScale.Crop,modifier=Modifier.size(54.dp).clip(CircleShape))
            Spacer(Modifier.width(10.dp)); Text("cutagent",fontWeight=FontWeight.Bold,fontSize=24.sp,letterSpacing=(-1).sp)
            Spacer(Modifier.weight(1f))
            IconButton(onClick={captionSettings=true},enabled=vm.captionSettingsReady && !vm.busy) {Icon(Icons.Outlined.Settings,"Caption settings",tint=Muted)}
            IconButton(onClick={about=true}) { Icon(Icons.Outlined.Info,"Build information",tint=Muted) }
        }
        Spacer(Modifier.height(22.dp))
        Button(onClick={newProject=true},modifier=Modifier.fillMaxWidth().height(58.dp),shape=RoundedCornerShape(16.dp)) {
            Icon(Icons.Outlined.Add,null); Spacer(Modifier.width(8.dp)); Text("New project",fontWeight=FontWeight.Bold)
            Spacer(Modifier.weight(1f)); Icon(Icons.Outlined.ArrowForward,null)
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick={voicePicker.launch(arrayOf("audio/*","video/mp4","application/octet-stream"))},enabled=!vm.busy,modifier=Modifier.fillMaxWidth().height(52.dp),shape=RoundedCornerShape(16.dp)) {
            Icon(Icons.Outlined.Mic,null); Spacer(Modifier.width(8.dp)); Text("Voice video",fontWeight=FontWeight.Bold)
            Spacer(Modifier.weight(1f)); Text("from a recording",color=Muted,fontSize=12.sp)
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick={photoOpen=true},enabled=!vm.busy,modifier=Modifier.fillMaxWidth().height(52.dp),shape=RoundedCornerShape(16.dp)) {
            Icon(Icons.Outlined.AutoFixHigh,null); Spacer(Modifier.width(8.dp));Text("Photo editor",fontWeight=FontWeight.Bold)
            Spacer(Modifier.weight(1f)); Text("AI edit, then edit freely",color=Muted,fontSize=12.sp)
        }
        Row(Modifier.fillMaxWidth()) {
            TextButton(onClick={projectPicker.launch(arrayOf("application/zip","application/x-zip-compressed","application/octet-stream"))},enabled=!vm.busy,modifier=Modifier.weight(1f)) {
                Icon(Icons.Outlined.FolderOpen,null,Modifier.size(18.dp));Spacer(Modifier.width(8.dp));Text("Open project file")
            }
            // Only the creator's phone approves AI work; an editor's phone has nothing to show here.
            if(vm.server.configured && vm.server.member.isEmpty()) TextButton(onClick={teamOpen=true},modifier=Modifier.weight(1f)) {
                Icon(Icons.Outlined.Group,null,Modifier.size(18.dp));Spacer(Modifier.width(8.dp));Text("Team requests")
            }
        }
        TextButton(onClick={guideOpen=true},modifier=Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.MenuBook,null,Modifier.size(18.dp));Spacer(Modifier.width(8.dp))
            Text("Editor guide · features & buttons");Spacer(Modifier.weight(1f));Icon(Icons.Outlined.ChevronRight,null)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(if(archived) "Archived projects" else "Your projects",fontSize=19.sp,fontWeight=FontWeight.SemiBold)
            Spacer(Modifier.weight(1f)); TextButton(onClick={archived=!archived}) { Text(if(archived) "Active" else "Archive",color=Muted) }
        }
        OutlinedTextField(search,{search=it},placeholder={Text("Find an edit",color=Muted)},leadingIcon={Icon(Icons.Outlined.Search,null,tint=Muted)},singleLine=true,shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth())
        Spacer(Modifier.height(14.dp))
        val visible=projects.filter { it.archived==archived && it.name.contains(search,true) }
        LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp),modifier=Modifier.weight(1f)) {
            if(visible.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(vertical=32.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Icon(Icons.Outlined.Movie,null,tint=Muted,modifier=Modifier.size(36.dp)); Spacer(Modifier.height(12.dp))
                    Text(if(search.isEmpty()) "Your next story starts here" else "No matching projects",color=Muted)
                }
            }
            items(visible.size,key={visible[it].id}) { i ->
                val item=visible[i]
                var menu by remember { mutableStateOf(false) }
                val p=remember(item.json) { runCatching { decodeProject(item.json) }.getOrDefault(Project()) }
                Row(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(16.dp)).clickable(enabled=!vm.busy) { vm.open(item.id) }.padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(58.dp).background(Color(0xFF263729),RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center) { Icon(Icons.Outlined.Movie,null,tint=Lime) }
                    Column(Modifier.weight(1f).padding(start=14.dp)) {
                        Text(item.name,maxLines=1,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.SemiBold)
                        Spacer(Modifier.height(5.dp))
                        Text("${timecode(p.durationUs)}  ·  ${p.clips.size} clips",color=Muted,fontSize=12.sp)
                        Text(SimpleDateFormat("d MMM · h:mm a",Locale.getDefault()).format(Date(item.modified)),color=Muted,fontSize=11.sp)
                    }
                    Box {
                        IconButton(onClick={menu=true}) { Icon(Icons.Outlined.MoreVert,"Project options",tint=Muted) }
                        DropdownMenu(menu,{menu=false}) {
                            DropdownMenuItem(text={Text("Rename")},onClick={menu=false;rename=item})
                            DropdownMenuItem(text={Text("Share project")},enabled=!vm.busy,onClick={menu=false;vm.shareProject(item)})
                            DropdownMenuItem(text={Text(if(item.archived) "Restore" else "Archive")},onClick={menu=false;vm.archive(item)})
                            DropdownMenuItem(text={Text("Delete")},onClick={menu=false;deleting=item})
                        }
                    }
                }
            }
            if(jobs.isNotEmpty()) item {
                Spacer(Modifier.height(10.dp)); Text("RECENT EXPORTS",color=Muted,fontSize=10.sp,letterSpacing=1.5.sp)
                jobs.take(3).forEach { job ->
                    Column(Modifier.fillMaxWidth().padding(vertical=10.dp)) {
                        Text(job.message.ifEmpty { job.status.replaceFirstChar { it.uppercase() } },fontSize=12.sp,color=if(job.status=="failed") MaterialTheme.colorScheme.error else Muted)
                        if(job.uri.isNotEmpty()) ShareButton(job.uri)
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)); Text("LOCAL FIRST  /  NO ACCOUNT NEEDED",color=Muted,fontSize=10.sp,letterSpacing=1.sp); Spacer(Modifier.height(24.dp)) }
        }
    }
    if(newProject) NameDialog("New project","Untitled edit",{newProject=false}) { name -> newProject=false;vm.create(name) }
    rename?.let { item -> NameDialog("Rename project",item.name,{rename=null}) { name -> rename=null;vm.rename(item,name) } }
    deleting?.let { item -> AlertDialog(onDismissRequest={deleting=null},title={Text("Delete 1 project?")},
        text={Text("Delete “${item.name}” and its edit history? Your original media stays safe.")},
        confirmButton={TextButton(onClick={deleting=null;vm.delete(item)}) { Text("Delete") }},dismissButton={TextButton(onClick={deleting=null}) {Text("Keep")}}) }
    if(about) AlertDialog(onDismissRequest={about=false},title={Text("CutAgent · 0.12")},text={Text("Native Kotlin editor · Android 10+\n\nIncludes direct overlay/text selection, corner resize, image stretch and text wrapping, rotation grips, alignment, offline fonts and color wheels, a bottom controls panel, layer-end shortcuts, Edit text and live previews, selectable preview detail, canvas ratios and first-clip sizing, direct preview drag/pinch for clips and overlays, interactive crop handles, solid/gradient background clips, a 50/50 preview and controls layout, on-device person background removal, photo/video overlays, full-screen playback and Move & resize tools, sequential clips/photos, trim, split, speed, grading, shape masks, motion keys, animations, continuous timeline zoom, automatically saved controls and collapsible overlay/text/audio layers with five-second defaults, titles, music and MP4 export.\n\nTwo-video transitions, reverse, EQ and proxies are not available in this build. Person cutout targets people and may miss objects or fine hair; first playback can be slower. Device codec and performance testing is still needed.")},confirmButton={TextButton(onClick={about=false}) {Text("Close")}})
}

@Composable fun NameDialog(title: String,initial: String,onDismiss: ()->Unit,onSave: (String)->Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest=onDismiss,title={Text(title)},text={OutlinedTextField(name,{name=it},singleLine=true,label={Text("Project name")})},
        confirmButton={TextButton(onClick={onSave(name.trim())},enabled=name.isNotBlank()) { Text("Create") }},dismissButton={TextButton(onClick=onDismiss) {Text("Cancel")}})
}
@Composable fun Tool(icon: ImageVector,label: String,enabled: Boolean=true,onClick: ()->Unit) {
    Column(Modifier.widthIn(min=60.dp).clickable(enabled=enabled,onClick=onClick).padding(horizontal=8.dp,vertical=6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Icon(icon,null,tint=if(enabled) Color.White else Muted.copy(alpha=.35f),modifier=Modifier.size(21.dp))
        Spacer(Modifier.height(4.dp)); Text(label,fontSize=11.sp,maxLines=1,color=if(enabled) Color.White else Muted.copy(alpha=.35f))
    }
}
private fun shareIntent(context: android.content.Context,uri: Uri,mime: String)=Intent(Intent.ACTION_SEND).apply {
    type=mime;putExtra(Intent.EXTRA_STREAM,uri)
    clipData=android.content.ClipData.newUri(context.contentResolver,"CutAgent file",uri)
    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}
@Composable fun ShareButton(uri: String) {
    val context=LocalContext.current
    val parsed=remember(uri) {Uri.parse(uri)}
    val mime=remember(uri) {runCatching {context.contentResolver.getType(parsed)}.getOrNull() ?: "application/octet-stream"}
    val label=when {mime.startsWith("video/") ->"Share video";mime.startsWith("audio/") ->"Share audio";mime=="application/x-subrip" || mime.startsWith("text/") ->"Share captions";else ->"Share file"}
    TextButton(onClick={context.startActivity(Intent.createChooser(shareIntent(context,parsed,mime),label))}) {
        Icon(Icons.Outlined.Share,null,modifier=Modifier.size(16.dp));Spacer(Modifier.width(6.dp));Text(label)
    }
}

fun timecode(us: Long): String {
    val ms=us.coerceAtLeast(0)/1000
    return "%02d:%02d.%01d".format(Locale.US,ms/60000,(ms/1000)%60,(ms%1000)/100)
}
