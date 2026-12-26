@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class,androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.cutagent.editor.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.motion.*
import kotlinx.serialization.json.*
import java.util.Locale

/** AI graphics: send the talking video + captions to the PC, review Claude's plan, add photos, render, import. */
@Composable fun MotionScreen(vm: EditorViewModel,onClose: ()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val projectId=vm.row?.id ?: return
    val motion=remember(projectId) {MotionController(context.applicationContext,scope,projectId)}
    var settings by remember {mutableStateOf(false)}
    Dialog(onDismissRequest={if(motion.working==null) onClose()},properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxSize(),color=Ink) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars).padding(horizontal=16.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    IconButton(onClick=onClose,enabled=motion.working==null) {Icon(Icons.Outlined.ArrowBack,"Back to editor")}
                    Text("AI graphics",fontWeight=FontWeight.Bold,fontSize=18.sp,modifier=Modifier.weight(1f))
                    IconButton(onClick={settings=true},enabled=motion.loaded) {Icon(Icons.Outlined.Settings,"Server settings",tint=Muted)}
                }
                motion.working?.let {LinearProgressIndicator(Modifier.fillMaxWidth(),color=Lime);Text(it,color=Muted,fontSize=12.sp)}
                motion.error?.let {Text(it,color=MaterialTheme.colorScheme.error,fontSize=13.sp,modifier=Modifier.padding(vertical=6.dp))}
                val job=motion.job
                when {
                    !motion.loaded ->Unit
                    !motion.config.configured || settings ->MotionSettings(motion) {settings=false}
                    job==null ->MotionStart(vm,motion)
                    job.request!=null && job.plan==null ->MotionWaiting("Waiting for the channel owner","Your video is on the PC. Tell them it’s ready: the AI starts when they tap Start AI in Team requests. You can leave this screen.")
                    job.status=="planning" ->MotionWaiting("${plannerName(job.provider)} is planning your graphics…","Usually under a minute. You can leave this screen; the job keeps running on your PC.")
                    job.status=="reviewing" ->MotionWaiting("Reviewing the edit…","The PC is looking at frames of your edit and the photos, then fixing what it finds. A few minutes.")
                    job.status=="rendering" && job.voice ->MotionWaiting("Claude is making your video…","${job.renders.size} of ${job.plan?.scenes?.size ?: 0} scenes done. About a minute each, then it checks its own work and fixes what it finds. You can leave this screen.")
                    job.status=="rendering" ->MotionWaiting("Rendering on your PC…","${job.renders.size} clips done. About 20 seconds per scene and ratio.")
                    else ->MotionPlan(vm,motion,job,onClose)
                }
            }
        }
    }
}

@Composable private fun MotionWaiting(title: String,body: String) {
    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
        CircularProgressIndicator(color=Lime);Spacer(Modifier.height(16.dp))
        Text(title,fontWeight=FontWeight.SemiBold);Spacer(Modifier.height(6.dp));Text(body,color=Muted,fontSize=13.sp)
    }
}

@Composable internal fun MotionSettings(motion: MotionController,onDone: ()->Unit) {
    var url by remember {mutableStateOf(motion.config.serverUrl)}
    var token by remember {mutableStateOf(motion.config.token)}
    Column(Modifier.fillMaxWidth().padding(vertical=12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("Connect to your PC",fontWeight=FontWeight.SemiBold)
        Text("Run the motion server on your PC and expose it with `tailscale serve`. Enter its HTTPS address and the HF_API_TOKEN you set there. Editors: paste your invite link as the address and leave the token empty.",color=Muted,fontSize=13.sp)
        OutlinedTextField(url,{url=it},label={Text("Server address or invite link")},placeholder={Text("https://my-pc.tailnet.ts.net")},singleLine=true,modifier=Modifier.fillMaxWidth())
        OutlinedTextField(token,{token=it},label={Text("Server token")},singleLine=true,visualTransformation=PasswordVisualTransformation(),modifier=Modifier.fillMaxWidth())
        Button(onClick={motion.saveConfig(url,token,onDone)},enabled=url.isNotBlank() && (token.isNotBlank() || TeamInvite.parse(url)!=null) && motion.working==null,modifier=Modifier.fillMaxWidth()) {Text("Test & save")}
        if(motion.config.configured) TextButton(onClick=onDone) {Text("Cancel")}
    }
}

@Composable private fun MotionStart(vm: EditorViewModel,motion: MotionController) {
    var script by remember {mutableStateOf("")}
    var portrait by remember {mutableStateOf(true)}
    var landscape by remember {mutableStateOf(true)}
    var tighten by remember {mutableStateOf(true)}  // raw takes are the norm: cut long pauses and retakes unless switched off
    val upload=remember(vm.project,vm.sources) {runCatching {MotionBundle.upload(vm.project,vm.sources)}}
    if(upload.getOrNull()?.voice==true) {VoiceStart(vm,motion,upload.getOrThrow());return}
    Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(vertical=12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("Plan your edit",fontWeight=FontWeight.SemiBold,fontSize=17.sp)
        Text("The planner checks caption wording while it plans the edit. Add player spellings below or ask for verbatim captions.",color=Muted,fontSize=13.sp)
        upload.fold({Text("Video: ${it.video.name} · ${it.cueCount} caption cues",fontSize=13.sp)},
            {Text(it.message ?: "This project can’t be sent yet",color=MaterialTheme.colorScheme.error,fontSize=13.sp)})
        StyleChoice(motion)
        WatermarkChoice(motion)
        OutlinedTextField(script,{script=it},label={Text("Script or editing instructions (optional)")},
            placeholder={Text(when(motion.style) {
                "half-screen" -> "Put my video on top"
                "quiz" -> "Guess the player from five hints, or five questions and a score check"
                "daily-cricket" -> "Paste the day's stories in speaking order, one per line. Include sources and player spellings."
                else -> "Use ink for the flashback"
            })},
            minLines=2,maxLines=8,modifier=Modifier.fillMaxWidth())
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilterChip(portrait,{portrait=!portrait},label={Text("9:16")})
            FilterChip(landscape,{landscape=!landscape},label={Text("16:9")})
        }
        PlannerChoice(motion)
        Row(verticalAlignment=Alignment.CenterVertically) {
            Checkbox(tighten,{tighten=it},enabled=motion.working==null)
            Column {
                Text("Tighten pauses & retakes",fontSize=14.sp)
                Text("Cuts long silences (keeps a breath) and restarted sentences before planning. For raw takes.",color=Muted,fontSize=11.sp)
            }
        }
        Button(onClick={motion.send(vm.project,vm.sources,script,listOfNotNull("9:16".takeIf {portrait},"16:9".takeIf {landscape}),tighten)},
            enabled=upload.isSuccess && (portrait||landscape) && motion.working==null,modifier=Modifier.fillMaxWidth().height(52.dp)) {
            Icon(Icons.Outlined.AutoAwesome,null);Spacer(Modifier.width(8.dp));Text("Send to PC & plan")
        }
        if(motion.lastJobId!=null) OutlinedButton(onClick={motion.resume()},enabled=motion.working==null,modifier=Modifier.fillMaxWidth()) {Text("Open the last AI job for this project")}
    }
}

/** A recording with no video: Claude plans the whole picture, asks for images, then writes and renders every scene. */
@Composable private fun VoiceStart(vm: EditorViewModel,motion: MotionController,upload: MotionUpload) {
    var script by remember {mutableStateOf("")}
    var ratio by remember {mutableStateOf("16:9")}
    var look by remember {mutableStateOf("")}
    Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(vertical=12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("Make a video from your voice",fontWeight=FontWeight.SemiBold,fontSize=17.sp)
        Text("Claude on your PC reads the captions, plans every scene, picks colours for the script and tells you which images it needs. Then it writes and renders the scenes and checks them before you import.",color=Muted,fontSize=13.sp)
        Text("Recording: ${upload.video.name} · ${upload.cueCount} caption cues",fontSize=13.sp)
        WatermarkChoice(motion)
        OutlinedTextField(script,{script=it},label={Text("Script (optional, fixes names and spellings)")},minLines=3,maxLines=8,modifier=Modifier.fillMaxWidth())
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            listOf("16:9","9:16").forEach {FilterChip(ratio==it,{ratio=it},label={Text(it)})}
        }
        // Explainer: animated diagrams and screenshots. Photo story: faceless cricket stories over player photos,
        // big numbers and stat cards (fresh photos uploaded for every video).
        // Trade card: team-tinted full photos, gold italic headlines, a dark info card (the Hardik trade reference).
        // Stat story: darkened photos, white + orange condensed numbers, dot grids, bars and ranked lists (Naman Dhir).
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically,
            modifier=Modifier.horizontalScroll(rememberScrollState())) {
            Text("Look",color=Muted,fontSize=13.sp)
            listOf("" to "Explainer","photo-story" to "Photo story","trade-story" to "Trade card","stat-story" to "Stat story").forEach {(id,name) ->
                FilterChip(look==id,{look=id},label={Text(name)})}
        }
        when(look) {
            "photo-story" -> "Your voice over player photos, cut-outs, big numbers and stat cards. Claude asks for the photos it needs."
            "trade-story" -> "Full-screen photos tinted in the team's colours, big gold headlines, a dark info card with the key number."
            "stat-story" -> "Darkened full-screen photos with big white and orange numbers: dot grids, bars, ranked lists, two-player splits."
            else -> null
        }?.let {Text(it,color=Muted,fontSize=12.sp)}
        Button(onClick={motion.send(vm.project,vm.sources,script,listOf(ratio),look=look)},enabled=motion.working==null,modifier=Modifier.fillMaxWidth().height(52.dp)) {
            Icon(Icons.Outlined.AutoAwesome,null);Spacer(Modifier.width(8.dp));Text("Send to PC & plan")
        }
        if(motion.lastJobId!=null) OutlinedButton(onClick={motion.resume()},enabled=motion.working==null,modifier=Modifier.fillMaxWidth()) {Text("Open the last AI job for this project")}
    }
}

@Composable private fun WatermarkChoice(motion: MotionController) {
    val enabled=motion.working==null
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Row(Modifier.toggleable(motion.watermarkEnabled,enabled=enabled,role=Role.Checkbox,
            onValueChange={motion.changeWatermark(it,motion.watermarkText)}).heightIn(min=48.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Checkbox(motion.watermarkEnabled,null,enabled=enabled)
            Text("Watermark",modifier=Modifier.padding(horizontal=8.dp))
        }
        if(motion.watermarkEnabled) OutlinedTextField(motion.watermarkText,
            {motion.changeWatermark(true,it)},singleLine=true,enabled=enabled,
            placeholder={Text("CRICMAWA")},modifier=Modifier.weight(1f))
    }
}

@Composable internal fun VisualReviewChoice(provider: String,checked: Boolean,enabled: Boolean,onChange: (Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked,enabled=enabled,role=Role.Checkbox,onValueChange=onChange)
        .padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
        Checkbox(checked,null,enabled=enabled)
        Column(Modifier.padding(start=12.dp)) {
            Text("Check visuals and fix issues",fontSize=14.sp,fontWeight=FontWeight.SemiBold)
            Text("${plannerName(provider)} checks preview frames and photos, then makes one fix pass if needed. Uses extra time and AI quota.",color=Muted,fontSize=12.sp)
        }
    }
}

@Composable private fun MotionPlan(vm: EditorViewModel,motion: MotionController,job: MotionJob,onClose: ()->Unit) {
    var checkFrames by rememberSaveable(job.id) {mutableStateOf(false)}
    var notes by remember {mutableStateOf("")}
    var rememberNotes by remember {mutableStateOf(false)}
    var photoSlot by remember {mutableStateOf<String?>(null)}
    // OpenDocument lists Downloads too, including browser downloads saved without an image type;
    // the PC decodes any photo format (jpg/png/webp/avif/heic).
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {uri -> val slot=photoSlot;photoSlot=null
        if(uri!=null && slot!=null) motion.uploadPhoto(slot,uri)}
    val idle=motion.working==null
    LazyColumn(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(vertical=12.dp)) {
        if(job.request!=null || job.requestNote.isNotBlank()) item {RequestBanner(job)}
        if(job.status=="error") item {Text("The PC reported a problem: ${job.error}",color=MaterialTheme.colorScheme.error,fontSize=13.sp)}
        if(job.tightened.isNotBlank()) item {Text(job.tightened,color=if(job.voice) TrackAmber else Muted,fontSize=12.sp)}
        job.limits?.let {limits -> item {LimitsLine(limits)}}
        item {WatermarkChoice(motion)}
        if(job.status=="rendered") item {
            Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(16.dp)).padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("Graphics ready",fontWeight=FontWeight.SemiBold,color=Lime)
                Text(if(job.voice) "Imports as a new project: every scene, your voice, captions, sounds and music stay editable." else "Each ratio imports as a new project: your voice runs underneath, graphics cut in at the planned moments. Your captions come across as an editable caption group.",color=Muted,fontSize=13.sp)
                if(job.error.isNotBlank()) Text("Notes: ${job.error}",color=Muted,fontSize=12.sp)
                job.review?.let {r ->
                    Text(if(r.round>1) "Rechecked after fixes · ${r.summary}" else "Review · ${r.summary}",fontSize=13.sp)
                    if(r.sampleCount>0) Text("${r.sampleCount} preview frames checked",color=Muted,fontSize=12.sp)
                    (r.editIssues+r.photoIssues).forEach {i ->
                        Text("• ${i.sceneId.ifBlank {i.slot}}: ${i.problem}"+(if(i.fix.isNotBlank()) " → ${i.fix}" else ""),color=Muted,fontSize=12.sp)
                    }
                }
                OutlinedButton(onClick={motion.review(true)},enabled=idle,modifier=Modifier.fillMaxWidth()) {Text("Review & fix on PC")}
                job.exports.keys.sorted().forEach {ratio ->
                    Button(onClick={motion.import(vm.store,ratio,vm.row?.name ?: "Edit") {id ->onClose();vm.open(id)}},enabled=idle,modifier=Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.Download,null);Spacer(Modifier.width(8.dp));Text("Import $ratio project")
                    }
                }
            }
        }
        if(job.status=="rendered" || job.seo!=null || job.seoWriting) item {SeoCard(job,motion,idle,vm.row?.name ?: "Edit")}
        val plan=job.plan
        if(!job.voice) item {
            Text("Current plan · ${styleName(job.style)} · ${paceName(job.pace)} pace",color=Lime,style=MaterialTheme.typography.labelLarge)
        }
        if(plan==null) item {Text("No plan yet.",color=Muted)} else {
            item {Text("PLAN · ${plan.scenes.count {it.approved}} of ${plan.scenes.size} scenes on"+(if(plan.theme.isNotBlank()) " · ${plan.theme} colours" else ""),color=Muted,fontSize=11.sp,letterSpacing=1.5.sp)}
            items(plan.scenes,key={it.id}) {scene -> SceneCard(scene,job.templates,idle) {patch ->motion.editScene(scene.id,patch)}}
        }
        if(job.assets.isNotEmpty()) {
            item {Text(if(job.voice) "IMAGES CLAUDE NEEDS" else "PHOTOS",color=Muted,fontSize=11.sp,letterSpacing=1.5.sp)}
            items(job.assets,key={"asset-"+it.slot}) {asset ->
                Row(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(14.dp)).padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                    Icon(if(asset.ready) Icons.Outlined.CheckCircle else Icons.Outlined.AddPhotoAlternate,null,tint=if(asset.ready) Lime else Muted)
                    Column(Modifier.weight(1f).padding(horizontal=10.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            val name=asset.slot.replace("_cutout","").replace(Regex("_alt(\\d+)$")," (photo $1)").replace('_',' ')
                            Text(name.replaceFirstChar {it.titlecase(Locale.ROOT)},fontWeight=FontWeight.SemiBold,fontSize=14.sp,modifier=Modifier.weight(1f,fill=false))
                            if(asset.cutout) Text("CUT-OUT",color=Color.White,fontSize=10.sp,fontWeight=FontWeight.Bold,letterSpacing=1.sp,
                                modifier=Modifier.padding(start=8.dp).background(Color(0xFFE5322D),RoundedCornerShape(6.dp)).padding(horizontal=6.dp,vertical=2.dp))
                        }
                        if(asset.cutout) Text("Send the player with the background already removed (transparent PNG).",color=TrackAmber,fontSize=12.sp)
                        Text(asset.description,color=Muted,fontSize=12.sp)
                    }
                    TextButton(onClick={photoSlot=asset.slot;picker.launch(arrayOf("image/*","application/octet-stream"))},enabled=idle) {Text(if(asset.ready) "Replace" else "Pick")}
                }
            }
        }
        item {
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if(job.assets.any {!it.ready && !it.cutout && !Regex("_alt\\d+$").containsMatchIn(it.slot)}) Text(when {
                    job.voice -> "Screens without an image become animated scenes instead."
                    job.style in setOf("half-screen","match-desk","long-read") -> "Add the missing photos for a stronger edit. Comparisons can use initials and stories can use a cricket ball."
                    else -> "Scenes waiting for a photo will keep your face video instead."
                },color=TrackAmber,fontSize=12.sp)
                if(!job.voice && job.visualReviewAvailable) {
                    VisualReviewChoice(job.provider,checkFrames,idle) {checkFrames=it}
                }
                Button(onClick={motion.render(checkFrames.takeIf {!job.voice && job.visualReviewAvailable})},enabled=idle && plan!=null,modifier=Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(Icons.Outlined.Movie,null);Spacer(Modifier.width(8.dp));Text(when {job.status=="rendered" ->"Render again";job.voice ->"Make the video";else ->"Render graphics"})
                }
                OutlinedTextField(notes,{notes=it},label={Text("Notes for a new plan")},placeholder={Text("e.g. more graphics in the second half")},modifier=Modifier.fillMaxWidth())
                if(motion.config.member.isEmpty()) Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(rememberNotes,{rememberNotes=it},enabled=idle && notes.isNotBlank())
                    Text("Remember this for all future videos",fontSize=13.sp)
                }
                if(!job.voice) {PlannerChoice(motion);StyleChoice(motion)}
                OutlinedButton(onClick={motion.replan(notes,rememberNotes)},enabled=idle,modifier=Modifier.fillMaxWidth()) {Text("Update plan")}
                TextButton(onClick={motion.forget()},enabled=idle) {Text("Start over with a new upload")}
            }
        }
    }
}

/** The real cost of this edit against the Claude plan: limits are what run out, not tokens. */
@Composable private fun LimitsLine(limits: MotionLimits) {
    fun pct(v: Double)=String.format(Locale.ROOT,if(v%1.0==0.0) "%.0f%%" else "%.1f%%",v)
    val resets=limits.sessionResets?.let {" · resets "+java.text.SimpleDateFormat("h:mm a",Locale.getDefault()).format(java.util.Date(it*1000))}.orEmpty()
    Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(14.dp)).padding(12.dp)) {
        Text("This edit used ${pct(limits.sessionUsed)} of your 5-hour limit · ${pct(limits.weekUsed)} of the week",fontSize=13.sp,fontWeight=FontWeight.SemiBold)
        Text("Claude is now at ${pct(limits.sessionNow)} of 5 hours$resets · ${pct(limits.weekNow)} of the week",color=Muted,fontSize=12.sp)
    }
}

private fun styleName(id: String)=when(id) {
    "" -> "Auto"
    "creator-graphics" -> "Creator + graphics"
    "quiz" -> "Quiz"
    "daily-cricket" -> "Daily Cricket News"
    "half-screen" -> "Half-screen"
    "qa-verdict" -> "Q&A verdict"
    else -> id.replace('-',' ').replaceFirstChar {it.uppercase()}
}
private fun paceName(id: String)=id.replaceFirstChar {it.uppercase()}
private fun styleHint(id: String)=when(id) {
    "" -> "Stay on camera for reactions. Let the editor pick supporting visuals for the story."
    "half-screen" -> "In 9:16 your video fills the bottom half. Ask for “video on top” to flip it. In 16:9 you stay on the left."
    "creator-graphics" -> "Move between full camera, short headlines, illustrated explanations with a live camera card and source photos."
    "quiz" -> "Guess the player or play along with a question round. Leave pauses for a countdown. Say each answer when you want it revealed."
    "daily-cricket" -> "Record 5–10 updates. Each story gets a numbered headline, a photo and a key detail timed to your voice. Add notes below if needed."
    else -> "Saved style from an earlier edit."
}

@Composable private fun StyleChoice(motion: MotionController) {
    StyleControls(motion.catalog,motion.style,motion.pace,motion.working==null,motion::chooseStyle,motion::choosePace)
    motion.job?.let {job ->
        if(motion.style!=job.style || motion.pace!=job.pace)
            Text("Tap Update plan to apply these changes before rendering.",color=TrackAmber,style=MaterialTheme.typography.bodySmall)
    }
}

@Composable internal fun StyleControls(catalog: StyleCatalog,style: String,pace: String,idle: Boolean,
                                      chooseStyle: (String)->Unit,choosePace: (String)->Unit) {
    if(catalog.styles.isEmpty() && catalog.paces.isEmpty()) return
    var open by remember {mutableStateOf(false)}
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Box {
            OutlinedButton(onClick={open=true},enabled=idle,modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)) {
                Text("Style",color=Muted)
                Text(styleName(style),modifier=Modifier.weight(1f).padding(horizontal=12.dp))
                Icon(Icons.Outlined.ExpandMore,null)
            }
            DropdownMenu(expanded=open,onDismissRequest={open=false},modifier=Modifier.fillMaxWidth(.9f)) {
                val choices=listOf("")+com.cutagent.editor.motion.TalkingStyles.filter {it in catalog.styles}
                choices.forEach {id ->
                    DropdownMenuItem(text={Text(styleName(id))},onClick={chooseStyle(id);open=false},
                        trailingIcon={if(id==style) Icon(Icons.Outlined.Check,"Selected",tint=Lime)})
                }
            }
        }
        Text(styleHint(style),Modifier.padding(vertical=4.dp),color=Muted,style=MaterialTheme.typography.bodyMedium)
        if(catalog.paces.isNotEmpty()) {
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("Pace",modifier=Modifier.align(Alignment.CenterVertically),style=MaterialTheme.typography.labelLarge)
                catalog.paces.forEach {id ->
                    FilterChip(pace==id,{choosePace(id)},label={Text(paceName(id))},enabled=idle)
                }
            }
            Text(when(pace) {
                "measured" -> "Hold the scene for about 5–8 seconds as details build."
                "quick" -> "Aim for 2.5–4 seconds per idea. Keep comparisons together."
                else -> "Follow the rhythm of your speech."
            },color=Muted,style=MaterialTheme.typography.bodySmall)
        }
    }
}

/** Claude or ChatGPT: when one subscription's session limit is used up, plan with the other. */
@Composable private fun PlannerChoice(motion: MotionController) {
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
        Text("Plan with",color=Muted,fontSize=13.sp)
        MotionPlanners.forEach {(id,name) ->
            FilterChip(motion.planner==id,{motion.choosePlanner(id)},label={Text(name)},enabled=motion.working==null)
        }
    }
}

@Composable internal fun SceneCard(scene: MotionScene,templates: List<String>,enabled: Boolean,onPatch: (JsonObject)->Unit) {
    var expanded by remember {mutableStateOf(false)}
    val fields=remember(scene.data) {mutableStateMapOf<String,String>().apply {
        scene.data.forEach {(k,v) ->put(k,if(v is JsonPrimitive) v.content else v.toString())}
    }}
    val renders=scene.template in templates || scene.template=="photo-overlay"
    Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(16.dp)).padding(12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                val title=when(scene.template) {
                    "stage-duel" -> "Head to head"
                    "stage-story" -> "Turning point"
                    "creator-scene","stage-design" -> "Graphic · "+((scene.data["look"] as? JsonPrimitive)?.content ?: "Auto")
                    "creator-stack" -> "Headline"
                    "stage-quiz" -> "Quiz · "+((scene.data["prompt"] as? JsonPrimitive)?.content ?: "Round")
                    "stage-news" -> "News · "+((scene.data["title"] as? JsonPrimitive)?.content ?: "Story")
                    "creator-camera" -> "Camera"
                    "creator-proof" -> "Source photo"
                    else -> scene.template
                }
                Text("${clock(scene.start)}–${clock(scene.end)} · $title",fontWeight=FontWeight.SemiBold,fontSize=14.sp)
                Text(listOf(scene.mode,scene.reason).filter {it.isNotBlank()}.joinToString(" · "),color=Muted,fontSize=12.sp)
                if(scene.needsInput.isNotEmpty()) Text("Needs: ${scene.needsInput.joinToString()}",color=TrackAmber,fontSize=12.sp)
                if(!renders) Text("Template not built yet; this moment keeps your face video.",color=TrackAmber,fontSize=12.sp)
            }
            Switch(scene.approved,{onPatch(buildJsonObject {put("approved",it)})},enabled=enabled)
            IconButton(onClick={expanded=!expanded}) {Icon(if(expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,"Edit scene data")}
        }
        if(expanded) {
            val cards=(scene.data["cards"] as? JsonArray)?.takeIf {
                scene.template in setOf("stage-duel","creator-scene","stage-design") &&
                    it.size in 1..2 && it.all {card ->card is JsonObject}
            }
            fields.keys.sorted().filterNot {it=="cards" && cards!=null}.forEach {key ->
                OutlinedTextField(fields[key].orEmpty(),{fields[key]=it},label={Text(key)},modifier=Modifier.fillMaxWidth().padding(top=6.dp),textStyle=LocalTextStyle.current.copy(fontSize=14.sp))
            }
            if(cards!=null) {
                val draft=remember(fields["cards"]) {Json.parseToJsonElement(fields.getValue("cards")).jsonArray}
                draft.forEachIndexed {index,card ->
                    val side=if(scene.template!="stage-duel") "Row ${index+1}" else if(index==0) "Left" else "Right"
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.padding(top=6.dp)) {
                        listOf("name","value").forEach {key ->
                            val value=(card.jsonObject[key] as? JsonPrimitive)?.content.orEmpty()
                            OutlinedTextField(value,{text ->
                                val edited=JsonObject(card.jsonObject+(key to JsonPrimitive(text)))
                                fields["cards"]=JsonArray(draft.toMutableList().apply {set(index,edited)}).toString()
                            },singleLine=true,label={Text("$side $key")},modifier=Modifier.weight(1f))
                        }
                    }
                    if(scene.template!="stage-duel") {
                        val at=(card.jsonObject["at"] as? JsonPrimitive)?.content.orEmpty()
                        OutlinedTextField(at,{text ->
                            val edited=JsonObject(card.jsonObject+("at" to JsonPrimitive(text)))
                            fields["cards"]=JsonArray(draft.toMutableList().apply {set(index,edited)}).toString()
                        },singleLine=true,label={Text("$side reveal (seconds)")},modifier=Modifier.fillMaxWidth())
                    }
                }
            }
            Row(Modifier.padding(top=8.dp)) {
                Spacer(Modifier.weight(1f))
                TextButton(onClick={
                    val updated=fields.mapValues {(k,text) ->typed(scene.data[k],text)}.toMutableMap()
                    if(cards!=null && scene.template!="stage-duel") {
                        updated["cards"]=JsonArray(updated.getValue("cards").jsonArray.map {item ->
                            val row=item.jsonObject
                            val at=(row["at"] as? JsonPrimitive)?.takeIf {it.isString}?.doubleOrNull
                            if(at!=null && at.isFinite()) JsonObject(row+("at" to JsonPrimitive(at))) else item
                        })
                    }
                    onPatch(buildJsonObject {put("data",JsonObject(updated))})
                },enabled=enabled) {Text("Save changes")}
            }
        }
    }
}

/** Keep the original JSON type of a field when the creator edits it as text. */
private fun typed(original: JsonElement?,text: String): JsonElement=when {
    original is JsonPrimitive && !original.isString && text.toDoubleOrNull()!=null ->
        text.toLongOrNull()?.let {JsonPrimitive(it)} ?: JsonPrimitive(text.toDouble())
    original is JsonPrimitive && !original.isString && text.toBooleanStrictOrNull()!=null ->JsonPrimitive(text.toBooleanStrict())
    original is JsonArray || original is JsonObject ->runCatching {Json.parseToJsonElement(text)}.getOrElse {JsonPrimitive(text)}
    else ->JsonPrimitive(text)
}

private fun clock(seconds: Double): String=String.format(Locale.ROOT,"%d:%04.1f",(seconds/60).toInt(),seconds%60)
