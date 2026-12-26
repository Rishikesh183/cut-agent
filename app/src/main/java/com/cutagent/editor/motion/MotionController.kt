package com.cutagent.editor.motion

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cutagent.editor.data.Store
import com.cutagent.editor.model.Project
import com.cutagent.editor.model.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import java.io.File

/** UI state for one project's AI-graphics session. Lives as long as the AI graphics screen. */
class MotionController(private val context: Context,private val scope: CoroutineScope,private val projectId: String) {
    private val configStore=MotionConfigStore(context)
    private val prefs=context.getSharedPreferences("motion-jobs",Context.MODE_PRIVATE)
    var watermarkEnabled by mutableStateOf(prefs.getBoolean("wm-enabled-$projectId",true));private set
    var watermarkText by mutableStateOf(prefs.getString("wm-text-$projectId","CRICMAWA") ?: "CRICMAWA");private set
    fun changeWatermark(enabled: Boolean,text: String) {
        watermarkEnabled=enabled
        watermarkText=text.take(24)
        prefs.edit().putBoolean("wm-enabled-$projectId",enabled).putString("wm-text-$projectId",watermarkText).apply()
    }
    var config by mutableStateOf(MotionConfig());private set
    var loaded by mutableStateOf(false);private set
    var job by mutableStateOf<MotionJob?>(null);private set
    var working by mutableStateOf<String?>(null);private set
    var error by mutableStateOf<String?>(null)
    var notice by mutableStateOf<String?>(null)
    val lastJobId: String? get()=prefs.getString(projectId,null)
    /** Which subscription plans the next job: switch to the other one when a session limit is hit. */
    var planner by mutableStateOf(prefs.getString("planner","claude") ?: "claude");private set
    fun choosePlanner(id: String) {planner=id;prefs.edit().putString("planner",id).apply()}
    /** Talking video compositions. An empty id means Auto. */
    var catalog by mutableStateOf(StyleCatalog());private set
    var pace by mutableStateOf("auto");private set
    fun choosePace(id: String) {if(id in catalog.paces) pace=id}
    var style by mutableStateOf(prefs.getString("style","")?.takeIf {it in TalkingStyles}.orEmpty());private set
    fun chooseStyle(id: String) {style=id;prefs.edit().putString("style",id).apply()}
    private var poller: Job?=null

    init {
        scope.launch {
            config=runCatching {configStore.load()}.getOrElse {error=it.message;MotionConfig()}
            loaded=true
            if(config.configured) loadCatalog()
        }
    }

    private fun client()=MotionClient(config)

    private suspend fun loadCatalog() {
        val server=config
        val result=runCatching {MotionClient(server).styles()}
        if(server!=config) return
        catalog=result.getOrDefault(StyleCatalog())
        if(job==null && style !in catalog.styles) style=""
        if(job==null && pace !in catalog.paces) pace="auto"
        if(result.isFailure) error="Couldn’t load editing styles. Check your PC connection and reopen AI graphics."
    }

    private fun run(label: String,block: suspend ()->Unit) {
        if(working!=null) return
        scope.launch {
            working=label;error=null
            try {block()} catch(e: CancellationException) {throw e} catch(e: Exception) {error=e.message ?: "Something went wrong"}
            finally {working=null}
        }
    }

    private fun show(updated: MotionJob) {
        if(job?.id!=updated.id && !updated.voice) {
            style=updated.style
            pace=updated.pace
        }
        job=updated
        prefs.edit().putString(projectId,updated.id).apply()
        if(updated.busy || updated.seoWriting || updated.request!=null) poll()
    }

    private fun poll() {
        if(poller?.isActive==true) return
        poller=scope.launch {
            while(isActive) {
                // The creator may take hours to tap Start AI, so a waiting job is asked about less often.
                delay(if(job?.request!=null) 15_000 else 4_000)
                val id=job?.id ?: break
                val fresh=runCatching {client().get(id)}.getOrElse {error=it.message;continue}
                job=fresh
                if(!fresh.busy && !fresh.seoWriting && fresh.request==null) break
            }
        }
    }

    fun saveConfig(url: String,token: String,onSaved: ()->Unit) =run("Checking server…") {
        val typed=TeamInvite.parse(url) ?: MotionConfig(MotionConfig.base(url),token.trim())
        val candidate=typed.copy(member=MotionClient(typed).health())
        configStore.save(candidate);config=candidate;loadCatalog();onSaved()
    }

    fun resume()=run("Loading job…") {show(client().get(requireNotNull(lastJobId)))}

    fun forget() {
        prefs.edit().remove(projectId).apply();poller?.cancel();job=null;pace="auto"
        if(style !in TalkingStyles) style=""
    }

    fun send(project: Project,sources: Map<String,Source>,script: String,ratios: List<String>,tighten: Boolean=false,
             look: String?=null)=run("Uploading…") {
        require(ratios.isNotEmpty()) {"Choose at least one ratio"}
        val upload=MotionBundle.upload(project,sources)
        val name=upload.video.name.ifBlank {if(upload.voice) "voice.m4a" else "video.mp4"}
        // The PC goes by the file name; a shared recording can arrive without an extension.
        val named=if(upload.voice && name.substringAfterLast('.',"").length !in 2..4) "$name.m4a" else name
        // A voice video's "style" is its look (explainer or photo story), chosen on the voice screen.
        show(client().create(File(upload.video.path),named,upload.srt,script,ratios,planner,tighten,
            if(upload.voice) look.orEmpty() else style,if(upload.voice) "voice" else "talking",if(upload.voice) "auto" else pace))
    }

    fun replan(notes: String,remember: Boolean=false)=run("Asking ${plannerName(planner)} to update the plan…") {
        val current=requireNotNull(job)
        show(client().replan(current.id,notes,planner,remember,if(current.voice) current.style else style,
            pace.takeIf {!current.voice && it in catalog.paces}))
    }

    fun review(fix: Boolean)=run("Asking the PC to review the edit…") {show(client().review(requireNotNull(job).id,fix))}

    fun editScene(sceneId: String,patch: JsonObject)=run("Saving scene…") {show(client().patchScene(requireNotNull(job).id,sceneId,patch))}

    fun uploadPhoto(slot: String,uri: Uri)=run("Uploading photo…") {
        var name="photo.jpg"
        context.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {if(it.moveToFirst()) name=it.getString(0) ?: name}
        val mime=context.contentResolver.getType(uri) ?: "image/jpeg"
        show(client().uploadPhoto(requireNotNull(job).id,slot,name,mime) {
            requireNotNull(context.contentResolver.openInputStream(uri)) {"Could not open that photo"}
        })
    }

    fun render(visualReview: Boolean?=null)=run("Starting render…") {show(client().render(requireNotNull(job).id,visualReview))}

    fun writeSeo(notes: String="")=run("Asking for a title and description…") {show(client().writeSeo(requireNotNull(job).id,notes))}

    /** Saves the upload copy to Download/CutAgent as a .txt the creator can open or share. */
    fun downloadSeo(name: String)=run("Saving title and description…") {
        val current=requireNotNull(job)
        val text=client().seoText(current.id)
        com.cutagent.editor.data.DownloadStore.save(context.contentResolver,
            com.cutagent.editor.data.DownloadStore.name("$name YouTube Instagram","txt"),"text/plain") {it.write(text.toByteArray())}
        notice="Saved to Download/CutAgent"
    }

    /** Downloads one ratio's bundle and imports it as a new project; returns the new project id. */
    fun import(store: Store,ratio: String,name: String,onImported: (String)->Unit)=run("Importing $ratio project…") {
        val current=requireNotNull(job)
        val orient=if(ratio=="9:16") "portrait" else "landscape"
        val zip=File(context.cacheDir,"motion-${current.id}-$orient.zip")
        try {
            client().download(current.id,orient,zip)
            // Time in the name: re-imports of a job stay distinguishable in the project list.
            val stamp=java.text.SimpleDateFormat("HH:mm",java.util.Locale.ROOT).format(java.util.Date())
            val mark=if(watermarkEnabled) watermarkText.trim().ifBlank {"CRICMAWA"} else ""
            onImported(MotionBundle.import(context,store,zip,"$name · AI $ratio · $stamp",mark))
        } finally {zip.delete()}
    }
}
