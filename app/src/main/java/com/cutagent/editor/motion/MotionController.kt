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
    /** Editing styles saved on the PC (planner/styles); "" is the house style. */
    var styles by mutableStateOf(emptyList<String>());private set
    var style by mutableStateOf(prefs.getString("style","") ?: "");private set
    fun chooseStyle(id: String) {style=id;prefs.edit().putString("style",id).apply()}
    private var poller: Job?=null

    init {
        scope.launch {
            config=runCatching {configStore.load()}.getOrElse {error=it.message;MotionConfig()}
            loaded=true
            if(config.configured) styles=runCatching {client().styles()}.getOrDefault(emptyList())
        }
    }

    private fun client()=MotionClient(config)

    private fun run(label: String,block: suspend ()->Unit) {
        if(working!=null) return
        scope.launch {
            working=label;error=null
            try {block()} catch(e: CancellationException) {throw e} catch(e: Exception) {error=e.message ?: "Something went wrong"}
            finally {working=null}
        }
    }

    private fun show(updated: MotionJob) {
        job=updated
        prefs.edit().putString(projectId,updated.id).apply()
        if(updated.busy || updated.seoWriting) poll()
    }

    private fun poll() {
        if(poller?.isActive==true) return
        poller=scope.launch {
            while(isActive) {
                delay(4_000)
                val id=job?.id ?: break
                val fresh=runCatching {client().get(id)}.getOrElse {error=it.message;continue}
                job=fresh
                if(!fresh.busy && !fresh.seoWriting) break
            }
        }
    }

    fun saveConfig(url: String,token: String,onSaved: ()->Unit) =run("Checking server…") {
        val candidate=MotionConfig(MotionConfig.base(url),token.trim())
        MotionClient(candidate).health()
        configStore.save(candidate);config=candidate;onSaved()
    }

    fun resume()=run("Loading job…") {show(client().get(requireNotNull(lastJobId)))}

    fun forget() {prefs.edit().remove(projectId).apply();poller?.cancel();job=null}

    fun send(project: Project,sources: Map<String,Source>,script: String,ratios: List<String>,tighten: Boolean=false,
             look: String?=null)=run("Uploading…") {
        require(ratios.isNotEmpty()) {"Choose at least one ratio"}
        val upload=MotionBundle.upload(project,sources)
        val name=upload.video.name.ifBlank {if(upload.voice) "voice.m4a" else "video.mp4"}
        // The PC goes by the file name; a shared recording can arrive without an extension.
        val named=if(upload.voice && name.substringAfterLast('.',"").length !in 2..4) "$name.m4a" else name
        // A voice video's "style" is its look (explainer or photo story), chosen on the voice screen.
        show(client().create(File(upload.video.path),named,upload.srt,script,ratios,planner,tighten,
            if(upload.voice) look.orEmpty() else style,if(upload.voice) "voice" else "talking"))
    }

    fun replan(notes: String,remember: Boolean=false)=run("Asking ${plannerName(planner)} to update the plan…") {
        val current=requireNotNull(job)
        show(client().replan(current.id,notes,planner,remember,if(current.voice) current.style else style))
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

    fun render()=run("Starting render…") {show(client().render(requireNotNull(job).id))}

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
            onImported(MotionBundle.import(context,store,zip,"$name · AI $ratio · $stamp"))
        } finally {zip.delete()}
    }
}
