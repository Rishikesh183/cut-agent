@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.engine

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.*
import com.cutagent.editor.MainActivity
import com.cutagent.editor.data.*
import com.cutagent.editor.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

enum class ExportPhase {PREPARING,RENDERING,SAVING,CANCELLING}
data class ExportState(val busy: Boolean=false,val progress: Int?=null,val message: String="",val uri: String="",val failed: Boolean=false,
    val phase: ExportPhase=ExportPhase.PREPARING,val audioOnly: Boolean=false)
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
class ExportService: Service() {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var transformer: Transformer?=null
    private var partial: File?=null
    private var jobRow: JobRow?=null
    private val store by lazy { Store.get(this) }
    private var terminal=false
    @Volatile private var cancellationRequested=false
    private var publishing=false
    private var audioOnly=false
    private var audioTarget="main"
    private var wakeLock: PowerManager.WakeLock?=null
    override fun onBind(intent: Intent?): IBinder?=null
    override fun onCreate() {
        super.onCreate()
        FontBook.prepare(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("exports","Exports",NotificationManager.IMPORTANCE_LOW))
    }
    override fun onStartCommand(intent: Intent?,flags: Int,startId: Int): Int {
        if(intent?.action=="cancel") {
            cancellationRequested=true
            state.value=state.value.copy(phase=ExportPhase.CANCELLING,message="Stopping export…")
            if(!publishing) scope.launch { finish("cancelled","Export cancelled") }
            return START_NOT_STICKY
        }
        if(state.value.busy) return START_NOT_STICKY
        terminal=false
        cancellationRequested=false
        publishing=false
        audioOnly=intent?.getBooleanExtra("audioOnly",false)==true
        audioTarget=intent?.getStringExtra("audioTarget") ?: "main"
        state.value=ExportState(busy=true,message="Preparing export…",audioOnly=audioOnly)
        val type=if(Build.VERSION.SDK_INT>=35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        startForeground(12,notification("Preparing export…",null),type)
        wakeLock=getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"CutAgent:Export").apply { acquire(6*60*60*1000L) }
        val id=intent?.getStringExtra("job") ?: return START_NOT_STICKY
        scope.launch {
            try {
                jobRow=requireNotNull(store.dao.job(id))
                val p=decodeProject(jobRow!!.snapshot)
                val estimate=p.durationUs/SECOND*(if(audioOnly) 64_000L else 2_000_000L)+(if(audioOnly) 10_000_000L else 100_000_000L)
                require(cacheDir.usableSpace>estimate) { "Free at least ${estimate/1_000_000} MB to export this project" }
                store.dao.job(jobRow!!.copy(status="running"))
                val sources=store.sources()
                val composition=if(audioOnly) AudioRenderPlan.build(p,sources,audioTarget) else RenderPlan.build(p,sources)
                partial=File(cacheDir,"export-${id}.${if(audioOnly) "m4a" else "mp4"}")
                transformer=Transformer.Builder(this@ExportService)
                    .setAssetLoaderFactory(ExportPipeline.assetLoaderFactory(this@ExportService))
                    .setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(DefaultEncoderFactory.Builder(this@ExportService).setEnableFallback(false).setEnableFormatFallback(false).build())
                    .addListener(object: Transformer.Listener {
                        override fun onCompleted(composition: Composition,exportResult: ExportResult) {
                            scope.launch { publish() }
                        }
                        override fun onError(composition: Composition,exportResult: ExportResult,exportException: ExportException) {
                            android.util.Log.e("CutAgentExport","Export failed",exportException)
                            scope.launch { finish("failed",ExportPipeline.errorMessage(exportException)) }
                        }
                    }).build()
                transformer!!.start(composition,partial!!.path)
                launch {
                    val holder=ProgressHolder()
                    while(isActive && !terminal) {
                        if(publishing) { delay(500); continue }
                        val available=transformer?.getProgress(holder)==Transformer.PROGRESS_STATE_AVAILABLE
                        val progress=if(available) holder.progress else null
                        state.value=ExportState(true,progress,"Exporting saved revision ${jobRow!!.revision}",phase=ExportPhase.RENDERING,audioOnly=audioOnly)
                        getSystemService(NotificationManager::class.java).notify(12,notification(state.value.message,progress))
                        delay(500)
                    }
                }
            } catch(e: Exception) {
                android.util.Log.e("CutAgentExport","Export setup failed",e)
                finish("failed",ExportPipeline.errorMessage(e))
            }
        }
        return START_NOT_STICKY
    }
    private suspend fun publish() {
        if(terminal) return
        if(audioOnly) {publishAudio();return}
        publishing=true
        var uri: Uri?=null
        try {
            state.value=ExportState(true,100,"Saving to Movies/CutAgent…",phase=ExportPhase.SAVING)
            uri=withContext(Dispatchers.IO) {
                val values=ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME,"CutAgent-${System.currentTimeMillis()}.mp4")
                    put(MediaStore.Video.Media.MIME_TYPE,"video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH,"Movies/CutAgent")
                    put(MediaStore.Video.Media.IS_PENDING,1)
                }
                val result=requireNotNull(contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,values))
                try {
                    contentResolver.openOutputStream(result).use { out ->
                        requireNotNull(out)
                        partial!!.inputStream().use { input ->
                            val buffer=ByteArray(256*1024)
                            while(true) {
                                ensureActive()
                                check(!cancellationRequested) { "Export cancelled" }
                                val count=input.read(buffer); if(count<0) break
                                out.write(buffer,0,count)
                            }
                        }
                    }
                    check(!cancellationRequested) { "Export cancelled" }
                    contentResolver.update(result,ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING,0) },null,null)
                } catch(e: Exception) { contentResolver.delete(result,null,null); throw e }
                result
            }
            finish("completed","Saved to Movies/CutAgent",uri.toString())
        } catch(e: Exception) {
            uri?.let { contentResolver.delete(it,null,null) }
            finish(if(cancellationRequested) "cancelled" else "failed",e.message ?: "Could not save the exported video")
        }
    }
    private suspend fun publishAudio() {
        publishing=true
        var uri: Uri?=null
        try {
            state.value=ExportState(true,0,"Converting audio to MP3…",phase=ExportPhase.SAVING,audioOnly=true)
            val job=currentCoroutineContext()
            uri=DownloadStore.save(contentResolver,DownloadStore.name("Audio", "mp3"),"audio/mpeg") {out ->
                java.io.BufferedOutputStream(out,256*1024).let {buffered ->
                    Mp3Export.transcode(requireNotNull(partial),buffered,{job.ensureActive();check(!cancellationRequested) {"Export cancelled"}}) {
                        state.value=ExportState(true,it,"Converting audio to MP3…",phase=ExportPhase.SAVING,audioOnly=true)
                    }
                    buffered.flush()
                }
                check(!cancellationRequested) {"Export cancelled"}
            }
            check(!cancellationRequested) {"Export cancelled"}
            finish("completed","Audio saved to Downloads/CutAgent",uri.toString())
        } catch(e: Exception) {
            uri?.let {withContext(Dispatchers.IO) {contentResolver.delete(it,null,null)}}
            finish(if(cancellationRequested) "cancelled" else "failed",e.message ?: "Could not save audio")
        }
    }
    private suspend fun finish(status: String,message: String,uri: String="") {
        if(terminal) return
        terminal=true
        transformer?.cancel(); transformer=null
        partial?.delete(); partial=null
        wakeLock?.let { if(it.isHeld) it.release() };wakeLock=null
        jobRow?.let { store.dao.job(it.copy(status=status,message=message,uri=uri)) }
        state.value=ExportState(message=message,uri=uri,failed=status=="failed",audioOnly=audioOnly)
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }
    private fun notification(message: String,progress: Int?): Notification {
        val open=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val cancel=PendingIntent.getService(this,1,Intent(this,ExportService::class.java).setAction("cancel"),PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this,"exports").setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(if(audioOnly) "CutAgent · Audio download" else "CutAgent · Export").setContentText(message).setContentIntent(open)
            .setProgress(100,progress ?: 0,progress==null).setOngoing(true).addAction(0,"Cancel",cancel).build()
    }
    override fun onTimeout(startId: Int,fgsType: Int) { scope.launch { finish("failed","Android's processing time limit was reached. Export a shorter edit.") } }
    override fun onDestroy() {
        transformer?.cancel(); partial?.delete(); scope.cancel()
        wakeLock?.let { if(it.isHeld) it.release() };wakeLock=null
        if(!terminal) state.value=ExportState(message="Export interrupted. Please export again.",failed=true,audioOnly=audioOnly)
        super.onDestroy()
    }
    companion object { val state=MutableStateFlow(ExportState()) }
}
