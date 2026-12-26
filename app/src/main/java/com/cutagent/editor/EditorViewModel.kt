@file:Suppress("UnstableApiUsage")
package com.cutagent.editor

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.transformer.CompositionPlayer
import com.cutagent.editor.data.*
import com.cutagent.editor.engine.*
import com.cutagent.editor.model.*
import com.cutagent.editor.motion.*
import com.cutagent.editor.captions.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicReference

@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class,androidx.media3.common.util.ExperimentalApi::class])
class EditorViewModel(application: Application): AndroidViewModel(application) {
    val store=Store.get(application)
    val projects=store.dao.projects().stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),emptyList())
    val jobs=store.dao.jobs().stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),emptyList())
    var row by mutableStateOf<ProjectRow?>(null); private set
    var project by mutableStateOf(Project()); private set
    var sources by mutableStateOf<Map<String,Source>>(emptyMap()); private set
    private var selection by mutableStateOf<String?>(null)
    var selected: String?
        get()=selection
        set(value) {if(selection!=value) {flushAutoSave();clearGeometryDraft()};selection=value}
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null)
    var notice by mutableStateOf<String?>(null)
    private val captionCredentials=CaptionConfigStore(application)
    var captionConfig by mutableStateOf(CaptionConfig());private set
    var captionSettingsReady by mutableStateOf(false);private set
    var captionProgress by mutableStateOf<CaptionProgress?>(null);private set
    var captionReview by mutableStateOf<CaptionReview?>(null);private set
    private var captionJob: Job?=null
    var captionAudioTarget by mutableStateOf("main")
    /** Shared with the photo editor through [FontLibrary]: one library, no duplicate imports. */
    val importedFonts: List<EditorFont> get()=FontLibrary.imported
    fun importFont(uri: Uri,onImported: (EditorFont)->Unit)=work {
        val font=FontLibrary.import(getApplication(),uri)
        onImported(font)
        notice="Font added to your library"
    }
    var captionDownloadSet by mutableStateOf("auto")
    var captionDownloadFormat by mutableStateOf("srt")
    var captionDownloadUri by mutableStateOf("");private set
    val captionFileSets get()=CaptionFiles.sets(project,captionReview,row?.id)
    val canDownloadCaptions get()=captionFileSets.isNotEmpty()
    private fun resetCaptionDownloads() {captionAudioTarget="main";captionDownloadSet="auto";captionDownloadFormat="srt";captionDownloadUri=""}
    fun downloadCaptions(setId: String?=null,format: String=captionDownloadFormat)=work {
        require(!ExportService.state.value.busy) {"Finish the active export first"}
        val sets=captionFileSets
        val requested=setId ?:captionDownloadSet
        val chosen=sets.firstOrNull {it.id==requested} ?:if(setId==null) sets.firstOrNull() else null
        requireNotNull(chosen) {"Generate captions first, or choose an available caption group"}
        val bytes=CaptionFiles.encode(chosen.cues,format)
        val context=getApplication<Application>()
        val uri=DownloadStore.save(context.contentResolver,DownloadStore.name(requireNotNull(row).name,format),
            if(format=="srt") "application/x-subrip" else "text/plain") {it.write(bytes)}
        captionDownloadUri=uri.toString();notice="Captions saved to Downloads/CutAgent"
    }
    var player by mutableStateOf<CompositionPlayer?>(null); private set
    var playing by mutableStateOf(false); private set
    val playhead=mutableLongStateOf(0L)
    private val previewScrub = PreviewScrub(
        scope = viewModelScope,
        setScrubbingMode = { enabled -> player?.setScrubbingModeEnabled(enabled) },
        seek = { positionMs -> player?.seekTo(positionMs) },
    )
    private var titlePreviewWindow: LayerRange?=null
    private val mutex=Mutex()
    private data class PendingAuto(val projectId: String,val owner: String,val patch: AutoEditPatch,val dragging: Boolean)
    private var pendingAuto: PendingAuto?=null
    private var failedAuto: PendingAuto?=null
    private var autoSaveJob: Job?=null
    var autoSavePending by mutableStateOf(false);private set
    var inspectorEpoch by mutableIntStateOf(0);private set
    var geometryGestureActive by mutableStateOf(false)
    private val inspectorDraft=AtomicReference<Clip?>(null)
    internal fun clipPreview(id: String)=inspectorDraft.get()?.takeIf {it.id==id} ?:project.clips.firstOrNull {it.id==id}
    fun queueAutoSave(owner: String,patch: AutoEditPatch?,dragging: Boolean,preview: Clip?=null,overlay: OverlayDraft?=null,canvasColor: String?=null,outputPreview: Output?=null) {
        // A Room transaction or Undo can suspend between model updates. Do not requeue its old draft.
        if(busy) return
        val id=row?.id ?: return
        if(patch==null || patch.empty) {
            if(pendingAuto?.owner==owner) {autoSaveJob?.cancel();pendingAuto=null;autoSavePending=false;clearGeometryDraft();refreshDraftFrame()}
            return
        }
        val next=PendingAuto(id,owner,patch,dragging)
        if(failedAuto?.owner==owner && failedAuto?.patch==patch) return
        failedAuto=null
        if(next==pendingAuto) return
        if(outputPreview!=null) {canvasOutputDraft.set(outputPreview);if(!playing) refreshDraftFrame()}
        autoSaveJob?.cancel();pendingAuto=next;autoSavePending=true
        if(canvasColor!=null && Regex("#[0-9A-Fa-f]{6}").matches(canvasColor)) {
            canvasColorDraft.set(canvasColor)
            if(!playing) refreshDraftFrame()
        }
        val saved=project.clips.firstOrNull {it.id==preview?.id}
        if(preview!=null && saved!=null && preview.inUs==saved.inUs && preview.outUs==saved.outUs && preview.speed==saved.speed) {
            inspectorDraft.set(preview);if(!playing) refreshDraftFrame()
        }
        if(overlay!=null && !geometryGestureActive) {
            overlayDraft=overlay;shaderOverlayDraft.set(overlay)
            if(!playing) refreshDraftFrame()
        }
        if(!dragging) autoSaveJob=viewModelScope.launch {delay(400);flushAutoSave(owner)}
    }
    private fun takeAutoSave(): PendingAuto? {
        autoSaveJob?.cancel();autoSaveJob=null
        return pendingAuto.also {pendingAuto=null;autoSavePending=false}
    }
    fun flushAutoSave(owner: String?=null) {
        if(owner!=null && pendingAuto?.owner!=owner) return
        val pending=takeAutoSave() ?: return
        work(flush=false) {saveAuto(pending)}
    }
    fun finishAutoSave(owner: String,patch: AutoEditPatch?,epoch: Int,projectId: String?) {
        if(pendingAuto?.owner==owner) takeAutoSave()
        // Disposing after Undo/another explicit edit must not replay the old inspector values.
        if(epoch!=inspectorEpoch || projectId!=row?.id || projectId==null || patch==null || patch.empty) return
        if(failedAuto?.owner==owner && failedAuto?.patch==patch) return
        val pending=PendingAuto(projectId,owner,patch,false)
        work(flush=false) {if(epoch==inspectorEpoch) saveAuto(pending)}
    }
    private suspend fun saveAuto(pending: PendingAuto) {
        val current=row?.takeIf {it.id==pending.projectId} ?: return
        try {
            val changed=pending.patch.apply(project)
            if(changed==project) return
            row=store.commit(current.id,current.revision,changed);project=decodeProject(row!!.json)
            playhead.longValue=playhead.longValue.coerceIn(0,project.durationUs)
            schedulePreview()
        } catch(e: CancellationException) {throw e} catch(e: Exception) {failedAuto=pending;clearGeometryDraft();throw e}
    }
    private var previewJob: Job?=null
    private var draftRefresh: Job?=null
    private val liveProject=AtomicReference<Project?>(null)
    private val canvasColorDraft=AtomicReference<String?>(null)
    private val canvasOutputDraft=AtomicReference<Output?>(null)
    private var pipelineProject: Project?=null
    private var previewCanRedraw=false
    private var previewFrameReady=false
    private var useReplayCache=true
    private var compatibilityRetry=false
    private val previewRecovery=PreviewRecovery()
    private var pendingPreviewPlay: Boolean?=null
    private val frameRefreshGate=FrameRefreshGate()
    private var refreshTimeout: Job?=null
    private var previewSurfaceOwner: Any?=null
    private var surfaceReady: ()->Boolean={false}
    fun attachPreviewSurface(owner: Any,ready: ()->Boolean) {previewSurfaceOwner=owner;surfaceReady=ready}
    fun detachPreviewSurface(owner: Any) {if(previewSurfaceOwner===owner) {previewSurfaceOwner=null;surfaceReady={false};frameRefreshGate.reset()}}
    var previewEdge by mutableIntStateOf(1280);private set
    private var manualPreviewDetail = false
    fun choosePreviewDetail(edge: Int) {
        require(edge in listOf(960,1280,1920))
        manualPreviewDetail = true
        if(previewEdge!=edge) {previewEdge=edge;pipelineProject=null;schedulePreview()}
    }
    var geometryDraft by mutableStateOf<GeometryDraft?>(null); private set
    var overlayDraft by mutableStateOf<OverlayDraft?>(null);private set
    private val shaderOverlayDraft=AtomicReference<OverlayDraft?>(null)
    private val shaderDraft=AtomicReference<GeometryDraft?>(null)
    private var foreground=true
    private var importing=false
    private var rendering=false
    private var cropWorkspaceActive=false
    fun setCropWorkspaceActive(active: Boolean) {
        if(cropWorkspaceActive==active) return
        cropWorkspaceActive=active
        clearGeometryDraft()
        if(active) {player?.pause();releasePreview()} else schedulePreview()
    }
    val selectedClip: Clip? get()=project.clips.firstOrNull { it.id==selected }
    val canvas: CanvasDimensions get()=CanvasSize.resolve(project,sources)
    init {
        FontBook.prepare(application)
        FontLibrary.refresh(application)
        viewModelScope.launch {
            try {captionConfig=captionCredentials.load()}
            catch(e: Exception) {error="Caption credentials could not be unlocked. Re-enter them in Caption settings."}
            finally {captionSettingsReady=true}
        }
        viewModelScope.launch {
            sources=store.sources()
            // Only reconcile at a fresh process start; service state survives Activity recreation.
            if(!ExportService.state.value.busy) store.dao.recoverJobs()
            ExportService.state.collect { s ->
                if(rendering!=s.busy) { rendering=s.busy; if(s.busy) releasePreview() else schedulePreview() }
            }
        }
    }
    fun create(name: String) = work {
        resetCaptionDownloads();captionReview=null
        previewRecovery.reset()
        row=store.create(name); project=Project(); selected=null; playhead.longValue=0; schedulePreview()
    }
    /** From picking a voice recording until its captions are in: the editor walks through captions, then AI graphics. */
    var voiceSetup by mutableStateOf(false)
    fun createVoice(uri: Uri,name: String) = work {
        resetCaptionDownloads();captionReview=null
        previewRecovery.reset()
        val created=store.create(name)
        val voice=Importer(getApplication(),store).import(uri)
        sources=store.sources()
        val p=VoiceProject.start(voice)
        row=store.commit(created.id,created.revision,p);project=p;selected=null;playhead.longValue=0
        captionAudioTarget=p.music.first().id;voiceSetup=true;schedulePreview()
    }
    /** "Open with CutAgent" from another app: the video becomes a new project; the one that was open stays saved. */
    fun createFromVideo(uri: Uri) = work {
        require(!ExportService.state.value.busy) {"Finish or cancel the export before opening another video"}
        voiceSetup=false
        resetCaptionDownloads();captionReview=null
        previewRecovery.reset()
        // Close the open editor first so none of its panels or drafts carry over to the new project.
        releasePreview();clearGeometryDraft();row=null;selected=null;project=Project();playhead.longValue=0
        val source=Importer(getApplication(),store).import(uri)
        require(source.mime.startsWith("video/")) {"This file has no video in it"}
        sources=store.sources()
        val created=store.create(source.name.substringBeforeLast('.').take(60))
        val clip=Clip(sourceId=source.id,outUs=source.durationUs)
        val p=Project(clips=listOf(clip))
        val saved=store.commit(created.id,created.revision,p)
        project=p;selected=clip.id;row=saved;schedulePreview()
    }
    /** A project file from another phone (or a bundle from the PC) becomes a new project here. */
    fun openProjectFile(uri: Uri) = work {
        require(!ExportService.state.value.busy) {"Finish or cancel the export before opening a project file"}
        val app=getApplication<Application>()
        val file=java.io.File.createTempFile("shared-",".zip",app.cacheDir)
        val id=try {
            withContext(Dispatchers.IO) {
                requireNotNull(app.contentResolver.openInputStream(uri)) {"Could not open that file"}.use {input ->
                    file.outputStream().use {output ->
                        val buffer=ByteArray(256*1024)
                        while(true) {
                            ensureActive();val n=input.read(buffer);if(n<0) break
                            require(app.cacheDir.usableSpace>32L*1024*1024) {"Not enough storage to open this project"}
                            output.write(buffer,0,n)
                        }
                    }
                }
                val project=runCatching {java.util.zip.ZipFile(file).use {it.getEntry("manifest.json")!=null}}.getOrDefault(false)
                require(project) {"This is not a CutAgent project file"}
            }
            MotionBundle.import(app,store,file,"",null)
        } finally {file.delete()}
        row=null  // close the open editor so none of its panels carry over
        load(id);notice="Project opened as a copy on this phone"
    }
    /** Set once a project file is saved in Downloads: the UI offers to send it. */
    var projectFile by mutableStateOf<Uri?>(null)
    fun shareProject(item: ProjectRow) = work {
        val saved=requireNotNull(store.dao.project(item.id))
        val context=getApplication<Application>()
        projectFile=DownloadStore.save(context.contentResolver,DownloadStore.name(saved.name,"zip"),"application/zip") {
            MotionBundle.export(context,decodeProject(saved.json),store.sources(),saved.name,it)
        }
        notice="Project file saved to Downloads/CutAgent"
    }
    /** This phone's connection to the graphics PC, for the home screen and invite links. */
    var server by mutableStateOf(MotionConfig());private set
    var invite by mutableStateOf<MotionConfig?>(null)
    fun refreshServer() {viewModelScope.launch {runCatching {MotionConfigStore(getApplication()).load()}.onSuccess {server=it}}}
    fun offerInvite(link: String) {
        val found=TeamInvite.parse(link)
        if(found==null) error="This invite link is incomplete. Ask for a new one." else invite=found
    }
    fun acceptInvite() = work {
        val offered=requireNotNull(invite);invite=null
        val name=try {MotionClient(offered).health()} catch(e: java.io.IOException) {
            error("Couldn’t reach the graphics PC. Turn on Tailscale on this phone, check the PC is running, then open the invite link again.")
        }
        val joined=offered.copy(member=name)
        MotionConfigStore(getApplication()).save(joined);server=joined
        notice="Connected as ${joined.member.ifEmpty {"the channel owner"}}"
    }
    fun open(id: String) = work {load(id)}
    private suspend fun load(id: String) {
        voiceSetup=false
        resetCaptionDownloads();captionReview=null
        previewRecovery.reset()
        releasePreview(); clearGeometryDraft();row=requireNotNull(store.dao.project(id)); project=decodeProject(row!!.json)
        sources=store.sources(); Validator.validate(project,sources)
        if(!manualPreviewDetail) previewEdge = initialPreviewEdge(project)
        selected=project.clips.firstOrNull()?.id; playhead.longValue=0; schedulePreview()
    }
    fun home()=work { voiceSetup=false;releasePreview();clearGeometryDraft();resetCaptionDownloads();captionReview=null;row=null;selected=null;project=Project() }
    fun rename(item: ProjectRow,name: String) = work {
        val fresh=requireNotNull(store.dao.project(item.id))
        store.dao.project(fresh.copy(name=name.ifBlank { "Untitled edit" },modified=System.currentTimeMillis()))
        if(row?.id==item.id) row=store.dao.project(item.id)
    }
    fun archive(item: ProjectRow) = work {
        val fresh=requireNotNull(store.dao.project(item.id))
        store.dao.project(fresh.copy(archived=!fresh.archived))
    }
    fun delete(item: ProjectRow) = work {
        require(!ExportService.state.value.busy) { "Finish or cancel the export before deleting a project" }
        store.delete(item.id); store.pruneUnusedSources(getApplication()); if(row?.id==item.id) home(); notice="Project deleted"
    }
    fun edit(message: String?="Saved",change: (Project)->Project) = work {
        commitEdit(change(project), message)
    }

    private fun cut(change: (Project) -> TimelineCut) {
        player?.pause()
        previewScrub.interrupt()
        titlePreviewWindow = null
        pendingPreviewPlay = null
        work {
            try {
                val result = change(project)
                commitEdit(result.project, null, result)
            } catch (e: Exception) {
                // A rejected trim must never leave the temporary source on screen.
                if (e !is CancellationException) {
                    if (pipelineProject == null) schedulePreview(immediate = true)
                    else seek(playhead.longValue)
                }
                throw e
            }
        }
    }

    fun splitAtCursor() {
        val id = selected ?: return
        val position = playhead.longValue
        cut { TimelineCut.split(it, id, position) }
    }

    fun deleteSelected() {
        val id = selected ?: return
        val position = playhead.longValue
        cut { TimelineCut.delete(it, id, position) }
    }

    private var trimOwner: Any? = null
    internal var trimFrame by mutableStateOf<TrimFrame?>(null)
        private set
    private var sourcePreview = false
    private var sourceUnavailable = false

    internal fun previewTrim(owner: Any, frame: TrimFrame) {
        if (trimOwner !== owner) {
            trimOwner?.let { cancelTrim(it) }
            previewScrub.interrupt()
            player?.pause()
            pendingPreviewPlay = null
            titlePreviewWindow = null
            draftRefresh?.cancel()
            trimOwner = owner
            sourceUnavailable = false
        }
        if (trimFrame == frame) return
        trimFrame = frame
        showTrimFrame(owner, frame)
    }

    private fun showTrimFrame(owner: Any, frame: TrimFrame) {
        val current = player?.takeIf { it.playerError == null } ?: return
        if (frame.outside && !sourcePreview && !sourceUnavailable) {
            // An ordinary seek beyond an in/out point would reveal the adjacent
            // clip. Open this source once for the rest of the gesture instead.
            val shot = TrimFrame.sourceProject(project, frame.id, sources)
            if (shot != null) {
                try {
                    val composition = RenderPlan.build(shot, sources, preview = true, previewEdge = previewEdge)
                    previewScrub.interrupt()
                    pipelineProject = null
                    previewFrameReady = false
                    sourcePreview = true
                    current.setComposition(composition, checkNotNull(frame.sourceUs) / 1000)
                    return
                } catch (e: Exception) {
                    android.util.Log.w("CutAgentPreview", "Could not preview the uncut source", e)
                    sourceUnavailable = true
                    if (sourcePreview) {
                        sourcePreview = false
                        schedulePreview(immediate = true)
                        return
                    }
                }
            } else sourceUnavailable = true
        }
        val positionMs = if (sourcePreview) checkNotNull(frame.sourceUs) / 1000 else previewPositionMs(frame.timelineUs)
        previewScrub.move(owner, positionMs, trimming = true)
    }

    internal fun cancelTrim(owner: Any) {
        if (trimOwner !== owner) return
        trimOwner = null
        trimFrame = null
        previewScrub.interrupt()
        if (sourcePreview || pipelineProject == null && player != null) {
            sourcePreview = false
            schedulePreview(immediate = true)
        } else player?.seekTo(previewPositionMs(playhead.longValue))
    }

    internal fun commitTrim(owner: Any, clip: Clip?, layer: LayerItem?) {
        if (trimOwner !== owner) return
        val frame = trimFrame ?: return
        if (clip == null && layer == null) {
            cancelTrim(owner)
            return
        }
        previewScrub.finish(owner)
        trimOwner = null
        trimFrame = null
        sourcePreview = false
        cut { p ->
            if (clip != null) TimelineCut.trim(p, clip, frame.left)
            else {
                val item = checkNotNull(layer)
                TimelineCut(Layers.trim(p, item.id, item.startUs, item.endUs), item.id, frame.timelineUs)
            }
        }
    }

    private suspend fun commitEdit(next: Project, message: String?, cut: TimelineCut? = null) {
        val current = row ?: return
        val changed = ClipTransitions.prune(next)
        if (changed == project) return
        row=store.commit(current.id,current.revision,changed); project=decodeProject(row!!.json)
        inspectorEpoch++
        if(!geometryGestureActive) clearGeometryDraft()
        if (cut != null) {
            selected = cut.selected
            playhead.longValue = cut.positionUs
        } else {
            if(selected !in (project.clips.map { it.id }+project.titles.map { it.id }+project.music.map { it.id }+project.images.map {it.id})) selected=project.clips.firstOrNull()?.id
            playhead.longValue=playhead.longValue.coerceIn(0,project.durationUs)
        }
        if(message!=null) notice=message
        schedulePreview(immediate = cut != null)
    }
    fun updateClip(clip: Clip)=edit { p -> p.copy(clips=p.clips.map { if(it.id==clip.id) clip else it }) }
    fun history(step: Int)=work {
        val current=row ?: return@work
        player?.pause();previewScrub.interrupt()
        clearGeometryDraft();row=store.history(current.id,current.revision,step); project=decodeProject(row!!.json)
        inspectorEpoch++
        playhead.longValue=playhead.longValue.coerceAtMost(project.durationUs)
        if (project.titles.none { it.id == selected } && project.music.none { it.id == selected } && project.images.none { it.id == selected })
            selectAtPlayhead()
        schedulePreview(immediate = true)
    }
    fun addTitle()=work {
        val current=requireNotNull(row)
        val range=Layers.defaultRange(project.durationUs,playhead.longValue)
        val title=Title(startUs=range.startUs,endUs=range.endUs)
        val changed=project.copy(titles=project.titles+title)
        row=store.commit(current.id,current.revision,changed);project=changed;selected=title.id;seek(range.startUs)
        notice="Text layer added · ${seconds(range.durationUs)}s";schedulePreview()
    }
    fun saveCaptionConfig(config: CaptionConfig)=work {
        captionCredentials.save(config);captionConfig=config;notice="Caption settings saved"
    }
    fun clearCaptionCache()=work {
        CaptionCache(getApplication()).clear();captionReview=null;notice="Caption cache cleared; saved text is unchanged"
    }
    fun generateCaptions(target: String) {
        if(captionJob?.isActive==true || busy) return
        captionJob=work {
            require(!ExportService.state.value.busy) {"Finish or cancel the export before generating captions"}
            require(captionSettingsReady) {"Caption settings are still loading"}
            captionConfig.routes()
            val current=requireNotNull(row)
            val snapshot=project;val media=sources;val config=captionConfig
            Captioning.slices(snapshot,media,target)
            captionAudioTarget=target;captionDownloadSet="auto"
            captionReview=null;captionProgress=CaptionProgress("Preparing speech audio")
            releasePreview()
            try {
                val run=CaptionJobs(CaptionCache(getApplication())).generate(snapshot,media,target,config) {captionProgress=it}
                require(run.cues.isNotEmpty()) {"No speech captions were found. Choose a speech track or try another provider."}
                captionReview=CaptionReview(current.id,current.revision,run.cues,run.providers,run.cachedChunks,run.timedChunks,run.totalChunks)
            } finally {captionProgress=null;schedulePreview()}
        }
    }
    fun cancelCaptions() {captionJob?.cancel()}
    fun discardCaptionReview() {captionReview=null}
    fun removeCaptionCue(index: Int) {captionReview=captionReview?.let {it.copy(cues=it.cues.filterIndexed {i,_ ->i!=index})}}
    fun insertCaptions(style: String,color: String?=null,wordStyle: CaptionWordStyle?=null,capitalize: Boolean=true)=work {
        val review=requireNotNull(captionReview)
        val current=requireNotNull(row)
        require(current.id==review.projectId && current.revision==review.revision) {"The edit changed since generation. Generate captions again; unchanged audio uses the cache."}
        require(review.cues.isNotEmpty()) {"No captions to insert"}
        val dimensions=canvas
        val titles=Captioning.titles(review.cues,style,color=color,wordStyle=wordStyle,capitalize=capitalize).map {title ->
            // Anchor the complete rendered box above a 4% bottom margin, including
            // wrapped lines, outlines and background padding. Stored anchors are centers.
            val box=TitleRaster.box(title,dimensions,dimensions.width.toFloat(),dimensions.height.toFloat())
            val bottom=(.96f-box.height/(2*dimensions.height)).coerceIn(0f,1f)
            val y=when {
                project.images.any {it.id=="stage-bg"} && dimensions.height>dimensions.width ->.5f
                title.wordStyle.pattern !in CaptionWords.animated ->bottom
                dimensions.height>dimensions.width ->.69f
                else ->.81f
            }
            title.copy(y=minOf(y,bottom))
        }
        require(project.titles.size+titles.size<=200) {"This edit supports 200 text items. Remove some cues or use a shorter narration selection."}
        val changed=project.copy(titles=project.titles+titles)
        row=store.commit(current.id,current.revision,changed);project=changed;inspectorEpoch++
        captionReview=null;selected=titles.first().id;seek(titles.first().startUs)
        notice="${titles.size} editable captions added";schedulePreview()
    }
    /** Removes every caption (titles in a caption group); other text stays. Undo restores them. */
    fun deleteAllCaptions() {
        if(project.titles.any {it.id==selected && it.captionGroupId.isNotEmpty()}) selected=null
        edit("Captions deleted · Undo restores them") {p ->p.copy(titles=p.titles.filter {it.captionGroupId.isEmpty()})}
    }
    fun animateCaptionGroup(id: String,entrance: Animation,exit: Animation)=edit(null) {p ->
        val source=p.titles.first {it.id==id}
        require(source.captionGroupId.isNotBlank())
        p.copy(titles=p.titles.map {if(it.captionGroupId!=source.captionGroupId) it else it.copy(entrance=entrance,exit=exit)})
    }
    fun resetCaptionOverrides(group: String)=edit("Custom captions reset") {p ->
        val base=p.titles.firstOrNull {it.captionGroupId==group && !it.customCaptionStyle}
            ?:p.titles.first {it.captionGroupId==group}
        p.copy(titles=p.titles.map {t ->if(t.captionGroupId!=group || !t.customCaptionStyle) t else
            t.copy(customCaptionStyle=false,size=base.size,color=base.color,bold=base.bold,font=base.font,
                decoration=base.decoration,wordStyle=base.wordStyle,capitalize=base.capitalize,entrance=base.entrance)})
    }
    fun styleCaptionGroup(id: String,template: Title?=null,copyEntrance: Boolean=false)=edit(null) {p ->
        val saved=p.titles.first {it.id==id}
        val source=template ?:saved
        require(source.id==saved.id && source.captionGroupId==saved.captionGroupId)
        require(source.captionGroupId.isNotBlank())
        p.copy(titles=p.titles.map {if(it.captionGroupId!=source.captionGroupId) it else it.copy(
            customCaptionStyle=false,x=source.x,y=source.y,size=source.size,color=source.color,bold=source.bold,font=source.font,
            wrapWidth=source.wrapWidth,alignment=source.alignment,scale=source.scale,rotation=source.rotation,
            stretchX=source.stretchX,stretchY=source.stretchY,decoration=source.decoration,wordStyle=source.wordStyle,capitalize=source.capitalize,
            entrance=if(copyEntrance) source.entrance else it.entrance)})
    }
    fun addBackground(background: Background)=work {
        val current=requireNotNull(row)
        val start=project.durationUs
        val changed=Backgrounds.append(project,background)
        row=store.commit(current.id,current.revision,changed);project=changed
        selected=changed.clips.last().id;inspectorEpoch++;clearGeometryDraft();seek(start)
        notice="Background added · 5s";schedulePreview()
    }
    fun addSoundEffect(id: String)=work {
        val current=requireNotNull(row)
        require(project.durationUs>0) {"Add a clip or background before sound effects"}
        require(project.music.size<8) {"This edit already has eight audio layers. Remove one before adding a sound effect."}
        val cue=EditorLibrary.sounds(getApplication()).sounds.single {it.id==id}
        val source=EditorLibrary.importSound(getApplication(),store,id)
        sources=sources+(source.id to source)
        val layer=SoundEffects.layer(source,project.durationUs,playhead.longValue,cue.defaultVolume)
        val changed=project.copy(music=project.music+layer)
        row=store.commit(current.id,current.revision,changed);project=changed;selected=layer.id
        seek(layer.startUs);notice="${cue.name} added";schedulePreview()
    }
    fun import(uris: List<Uri>,asAudio: Boolean=false,asImageLayer: Boolean=false) {
        if(importing) return
        importing=true
        work {
            try {
                val current=requireNotNull(row)
                val imported=mutableListOf<Source>()
                for(uri in uris) imported+=Importer(getApplication(),store).import(uri)
                sources=store.sources()
                var p=project
                for(source in imported) {
                    p=if(asImageLayer) {
                        require(source.image || source.mime.startsWith("video/")) {"Choose a photo or video for the overlay"}
                        val range=Layers.defaultRange(p.durationUs,playhead.longValue,if(source.image) Long.MAX_VALUE else source.durationUs)
                        val layer=ImageLayer(sourceId=source.id,startUs=range.startUs,endUs=range.endUs)
                        selected=layer.id;p.copy(images=p.images+layer)
                    } else if(asAudio || source.mime.startsWith("audio/")) {
                        require(p.durationUs>0) { "Add a video or photo before music" }
                        val range=Layers.defaultRange(p.durationUs,playhead.longValue,source.durationUs)
                        val m=Music(sourceId=source.id,startUs=range.startUs,endUs=range.endUs)
                        selected=m.id; p.copy(music=p.music+m)
                    } else {
                        val c=Clip(sourceId=source.id,outUs=source.durationUs)
                        selected=c.id; p.copy(clips=p.clips+c)
                    }
                }
                row=store.commit(current.id,current.revision,p); project=p
                Layers.items(p,sources).firstOrNull {it.id==selected}?.let {seek(it.startUs)}
                notice="${imported.size} file${if(imported.size==1) "" else "s"} imported"; schedulePreview()
            } finally { importing=false }
        }
    }
    /** Swap the picture of the selected overlay; its look and timing stay. One undo step. */
    fun replaceLayer(uri: Uri) {
        val id=selected ?: return
        if(importing || project.images.none {it.id==id}) return
        importing=true
        work {
            try {
                val current=requireNotNull(row)
                val source=Importer(getApplication(),store).import(uri)
                sources=store.sources()
                val p=Layers.replaceSource(project,id,source)
                row=store.commit(current.id,current.revision,p);project=p
                inspectorEpoch++
                notice="Overlay replaced · its effects are kept";schedulePreview()
            } finally {importing=false}
        }
    }
    fun navigateTo(us: Long) {
        seek(us)
        if (selectedClip != null) selectAtPlayhead()
    }
    fun seek(us: Long) {
        previewScrub.interrupt()
        titlePreviewWindow=null
        draftRefresh?.cancel()
        val target=us.coerceIn(0,project.durationUs)
        playhead.longValue=target
        player?.seekTo(previewPositionMs(target))
    }
    private fun previewPositionMs(us: Long): Long = TrimFrame.playerMs(project, us)

    internal fun scrubTo(owner: Any, us: Long) {
        titlePreviewWindow = null
        draftRefresh?.cancel()
        val target = us.coerceIn(0, project.durationUs)
        playhead.longValue = target
        if (player != null && player?.playerError == null) previewScrub.move(owner, previewPositionMs(target))
    }

    internal fun finishScrub(owner: Any) {
        previewScrub.finish(owner)
    }
    fun selectAtPlayhead() {
        selected = (project.placements().firstOrNull { playhead.longValue < it.endUs }?.clip ?: project.clips.lastOrNull())?.id
    }

    fun togglePlay() {
        if (trimOwner != null) return
        previewScrub.interrupt()
        titlePreviewWindow=null
        if(player==null || player?.playerError!=null) {
            previewRecovery.reset();error=null
            if(playhead.longValue>=project.durationUs-20_000) seek(0)
            schedulePreview(resume=true)
        } else player?.let { if(it.playWhenReady) it.pause() else { if(playhead.longValue>=project.durationUs-20_000) seek(0); it.play() } }
    }
    fun updateClock() { player?.let { if(it.isPlaying && trimOwner==null && !previewScrub.active) {
        val now=(it.currentPosition*1000).coerceIn(0,project.durationUs)
        val preview=titlePreviewWindow
        if(preview!=null && now>=preview.endUs) {
            it.pause();titlePreviewWindow=null;seek((preview.endUs-1000).coerceAtLeast(preview.startUs))
        } else playhead.longValue=now
    } } }
    /** Audition the current draft immediately; the normal inspector auto-save owns persistence. */
    fun previewTitleAnimation(id: String,animation: Animation,exit: Boolean) {
        if(!foreground || rendering || player==null) return
        val saved=project.titles.firstOrNull {it.id==id} ?: return
        val current=overlayDraft?.title?.takeIf {it.id==id} ?: saved
        val title=if(exit) current.copy(exit=animation) else current.copy(entrance=animation)
        previewOverlay(OverlayDraft(title=title))
        // Playback will render the draft; do not redraw a paused cached frame
        // while the seek is buffering with playWhenReady enabled.
        draftRefresh?.cancel()
        val range=AnimationPreview.range(title,exit)
        seek(range.startUs);titlePreviewWindow=range;player?.play()
    }
    fun previewClipAnimation(id: String,animation: Animation,exit: Boolean) {
        val overlay=project.images.firstOrNull {it.id==id}
        if(overlay!=null) {
            val current=overlayDraft?.image?.takeIf {it.id==id} ?:overlay
            val changed=if(exit) current.copy(exit=animation) else current.copy(entrance=animation)
            previewOverlay(OverlayDraft(image=changed));draftRefresh?.cancel()
            val range=AnimationPreview.range(changed.asClip(),changed.startUs,exit)
            seek(range.startUs);titlePreviewWindow=range;player?.play();return
        }
        val place=project.placements().firstOrNull {it.clip.id==id} ?:return
        val current=clipPreview(id) ?:return
        inspectorDraft.set(if(exit) current.copy(exit=animation) else current.copy(entrance=animation))
        draftRefresh?.cancel()
        val range=AnimationPreview.range(if(exit) current.copy(exit=animation) else current.copy(entrance=animation),place.startUs,exit)
        seek(range.startUs);titlePreviewWindow=range;player?.play()
    }
    fun previewTransition(leftId: String,preset: String,durationUs: Long) {
        if(preset=="photo_crossfade" || project.clips.firstOrNull {it.id==leftId}?.transition?.preset=="photo_crossfade") {
            val changed=ClipTransitions.set(project,leftId,preset,durationUs)
            if(changed!=project) {edit(null) {ClipTransitions.set(it,leftId,preset,durationUs)};return}
            val (left,right)=ClipTransitions.join(changed,leftId) ?:return
            val span=ClipTransitions.duration(left.clip,right.clip)
            val range=LayerRange((left.endUs-150_000).coerceAtLeast(left.startUs),minOf(right.endUs,right.startUs+span+250_000))
            seek(range.startUs);titlePreviewWindow=range;player?.play()
            return
        }
        val changed=ClipTransitions.set(project,leftId,preset,durationUs)
        val (left,right)=ClipTransitions.join(changed,leftId) ?:return
        inspectorDraft.set(left.clip);draftRefresh?.cancel()
        val half=ClipTransitions.duration(left.clip,right.clip)/2
        val range=LayerRange((left.endUs-half-150_000).coerceAtLeast(left.startUs),minOf(right.endUs,right.startUs+half+250_000))
        seek(range.startUs);titlePreviewWindow=range;player?.play()
    }
    fun previewGeometry(clip: Clip,geometry: ClipGeometry) {
        CanvasGeometry.validate(geometry)
        val draft=GeometryDraft(clip.id,geometry);geometryDraft=draft;shaderDraft.set(draft)
        if(player?.playWhenReady==true) player?.pause()
        val place=project.placements().firstOrNull {it.clip.id==clip.id} ?: return
        if(playhead.longValue !in place.startUs until place.endUs) seek(place.startUs)
        // At most one pending refresh; the shader reads the most recent draft when decoding.
        refreshDraftFrame()
    }
    private fun refreshDraftFrame() {
        if(draftRefresh?.isActive!=true) draftRefresh=viewModelScope.launch {
            delay(if(previewCanRedraw) 16 else 80)
            player?.let {p ->
                if(trimOwner!=null || previewScrub.active || p.isPlaying || p.playWhenReady || p.playerError!=null || !foreground || !surfaceReady()) return@let
                if(previewCanRedraw && previewFrameReady) {
                    if(frameRefreshGate.request()) {
                        p.experimentalRedrawLastFrame()
                        refreshTimeout?.cancel()
                        // Some devices omit metadata callbacks for redrawn frames.
                        // Replay the latest dirty state instead of dropping it.
                        refreshTimeout=viewModelScope.launch {delay(100);if(frameRefreshGate.completed()) refreshDraftFrame()}
                    }
                }
                else p.seekTo(playhead.longValue.coerceAtMost((project.durationUs-1000).coerceAtLeast(0))/1000)
            }
        }
    }
    fun previewOverlay(draft: OverlayDraft) {
        overlayDraft=draft;shaderOverlayDraft.set(draft)
        if(player?.playWhenReady==true) player?.pause()
        val start=draft.image?.startUs ?: draft.title?.startUs ?: return
        val end=draft.image?.endUs ?: draft.title?.endUs ?: return
        if(playhead.longValue !in start until end) seek(start)
        refreshDraftFrame()
    }
    fun applyOverlay(draft: OverlayDraft)=edit(null) {p ->p.copy(
        images=p.images.map {current ->draft.image?.takeIf {it.id==current.id}?.let {current.copy(x=it.x,y=it.y,width=it.width,rotation=it.rotation,stretchX=it.stretchX,stretchY=it.stretchY)} ?: current},
        titles=p.titles.map {current ->draft.title?.takeIf {it.id==current.id}?.let {current.copy(x=it.x,y=it.y,scale=it.scale,rotation=it.rotation,stretchX=it.stretchX,stretchY=it.stretchY,wrapWidth=it.wrapWidth)} ?: current})}
    fun clearGeometryDraft() {draftRefresh?.cancel();geometryDraft=null;shaderDraft.set(null);inspectorDraft.set(null);overlayDraft=null;shaderOverlayDraft.set(null);canvasColorDraft.set(null);canvasOutputDraft.set(null)}
    fun discardGeometry() {clearGeometryDraft();refreshDraftFrame()}
    fun applyGeometry(id: String,geometry: ClipGeometry)=edit(null) {p ->
        p.copy(clips=p.clips.map {if(it.id==id) it.copy(geometry=geometry) else it})
    }
    fun setForeground(value: Boolean) { if(!value) flushAutoSave();foreground=value; if(value) schedulePreview() else releasePreview() }
    private fun schedulePreview(resume: Boolean?=null, immediate: Boolean=false) {
        if(resume!=null) pendingPreviewPlay=resume
        previewJob?.cancel()
        liveProject.set(project)
        if(canvasColorDraft.get()==project.output.background) canvasColorDraft.set(null)
        if(!foreground || rendering || cropWorkspaceActive || row==null || project.clips.isEmpty()) { releasePreview(); return }
        inspectorDraft.get()?.let {if(project.clips.firstOrNull {c ->c.id==it.id}==it) inspectorDraft.set(null)}
        shaderOverlayDraft.get()?.let {d ->
            if((d.image==null || project.images.firstOrNull {it.id==d.image.id}==d.image) &&
                (d.title==null || project.titles.firstOrNull {it.id==d.title.id}==d.title)) {overlayDraft=null;shaderOverlayDraft.set(null)}
        }
        if(player!=null && player?.playerError==null && pipelineProject?.let {PreviewChanges.canReuse(it,project,sources)}==true) {
            if (immediate) player?.seekTo(previewPositionMs(playhead.longValue))
            else if(!playing) refreshDraftFrame()
            return
        }
        previewJob=viewModelScope.launch {
            if (!immediate) delay(180)
            // Buffering can set isPlaying=false while the user's Play request remains active.
            val shouldPlay=trimOwner==null && (pendingPreviewPlay ?: player?.playWhenReady ?: playing)
            pendingPreviewPlay=null
            val position=playhead.longValue
            releasePlayer()
            inspectorDraft.get()?.let {if(project.clips.firstOrNull {c ->c.id==it.id}==it) inspectorDraft.set(null)}
            geometryDraft?.let {if(project.clips.firstOrNull {c ->c.id==it.clipId}?.geometry==it.geometry) {geometryDraft=null;shaderDraft.set(null)}}
            try {
                val composition=RenderPlan.build(project,sources,preview=true,draft={shaderDraft.get()},clipDraft={inspectorDraft.get()},overlayDraft={shaderOverlayDraft.get()},live={
                    val snapshot=checkNotNull(liveProject.get())
                    canvasOutputDraft.get()?.let {snapshot.copy(output=it)} ?:canvasColorDraft.get()?.let {snapshot.copy(output=snapshot.output.copy(background=it))} ?: snapshot
                },previewEdge=previewEdge)
                previewCanRedraw=PreviewPipeline.canRedraw(composition) && useReplayCache;pipelineProject=project
                val p=PreviewPipeline.create(getApplication(),composition,useReplayCache)
                player=p
                p.setVideoFrameMetadataListener {_,_,_,_ ->viewModelScope.launch {
                    if(player===p) {refreshTimeout?.cancel();if(frameRefreshGate.completed()) refreshDraftFrame()}
                }}
                p.addListener(object: Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {if(player===p) playing=isPlaying}
                    override fun onRenderedFirstFrame() {
                        if (player === p && !previewFrameReady) {
                            previewFrameReady = true
                            refreshDraftFrame()
                        }
                    }
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if(player===p && trimOwner==null && !previewScrub.active && playbackState==Player.STATE_ENDED) playhead.longValue=project.durationUs
                    }
                    override fun onPlayerError(e: PlaybackException) {
                        if(player!==p) return
                        android.util.Log.e("CutAgentPreview","Playback failed",e)
                        if (sourcePreview) {
                            // A failed isolated shot must not consume the recovery
                            // attempt for normal playback, or overwrite the cut time.
                            sourceUnavailable=true
                            sourcePreview=false
                            schedulePreview(resume=false)
                            return
                        }
                        if(previewRecovery.retry(e)) {
                            if(PreviewPipeline.graphicsAllocationFailure(e) && !compatibilityRetry) {
                                compatibilityRetry=true;useReplayCache=false;previewEdge=minOf(previewEdge,960)
                                notice="Preview switched to compatibility mode"
                            }
                            if (trimOwner==null && !previewScrub.active) playhead.longValue=(p.currentPosition*1000).coerceIn(0,project.durationUs)
                            schedulePreview(resume=p.playWhenReady)
                        } else error=PreviewPipeline.errorMessage(e)+". Tap Play to retry the preview."
                    }
                })
                p.setComposition(composition, previewPositionMs(position))
                p.prepare()
                p.playWhenReady=shouldPlay
                trimOwner?.let { owner -> trimFrame?.let { showTrimFrame(owner, it) } }
            } catch(e: CancellationException) {throw e} catch(e: Exception) {
                android.util.Log.e("CutAgentPreview","Preview setup failed",e)
                releasePlayer()
                error=PreviewPipeline.errorMessage(e)+". Tap Play to retry the preview."
            }
        }
    }
    private fun releasePlayer() {
        sourcePreview=false
        previewScrub.discard()
        titlePreviewWindow=null;refreshTimeout?.cancel();frameRefreshGate.reset();draftRefresh?.cancel()
        val previous=player
        player=null;playing=false;previewFrameReady=false;pipelineProject=null
        previous?.release()
    }
    fun releasePreview() {
        trimOwner=null;trimFrame=null
        previewJob?.cancel();pendingPreviewPlay=null;releasePlayer()
    }
    fun export()=startExport()
    fun downloadAudio(target: String=captionAudioTarget)=startExport(target)
    private fun startExport(audioTarget: String?=null)=work {
        require(!ExportService.state.value.busy) { "An export is already running" }
        val current=requireNotNull(row); Validator.validate(project,sources)
        require(project.clips.isNotEmpty()) { "Add media before exporting" }
        if(audioTarget!=null) Captioning.slices(project,sources,audioTarget)
        releasePreview()
        val job=JobRow(newId(),current.id,current.revision,current.json,"queued")
        store.dao.job(job)
        val context=getApplication<Application>()
        context.startForegroundService(Intent(context,ExportService::class.java).putExtra("job",job.id)
            .putExtra("audioOnly",audioTarget!=null).putExtra("audioTarget",audioTarget ?: "main"))
    }
    private fun work(flush: Boolean=true,block: suspend ()->Unit): Job {
        val pending=if(flush) takeAutoSave() else null
        return viewModelScope.launch {
            mutex.withLock {
                busy=true
                try { if(pending!=null) saveAuto(pending);block() } catch(e: CancellationException) { throw e } catch(e: Exception) { error=e.message ?: "Something went wrong" }
                finally { busy=false }
            }
        }
    }
    override fun onCleared() { releasePreview(); super.onCleared() }
}
