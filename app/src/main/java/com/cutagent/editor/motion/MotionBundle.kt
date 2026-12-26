package com.cutagent.editor.motion

import android.content.Context
import com.cutagent.editor.captions.CaptionCue
import com.cutagent.editor.captions.CaptionFiles
import com.cutagent.editor.data.CustomFonts
import com.cutagent.editor.data.FontLibrary
import com.cutagent.editor.data.SourceRow
import com.cutagent.editor.data.Store
import com.cutagent.editor.engine.FontBook
import com.cutagent.editor.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

/** What the phone sends: the recording behind the main track and its captions in that recording's time.
 * [voice] means the recording is a narration with no video: the PC generates the whole picture. */
data class MotionUpload(val video: Source,val srt: ByteArray,val cueCount: Int,val voice: Boolean=false)

object MotionBundle {
    fun upload(project: Project,sources: Map<String,Source>): MotionUpload {
        val video=project.clips.firstNotNullOfOrNull {clip -> sources[clip.sourceId]?.takeIf {it.mime.startsWith("video/") && it.hasAudio}}
        if(video==null) project.music.firstOrNull {sources[it.sourceId]?.hasAudio==true}?.let {return voiceUpload(project,sources.getValue(it.sourceId),it)}
        requireNotNull(video) {"Add your talking video to the main track first"}
        val places=project.placements().filter {it.clip.sourceId==video.id}
        // Captions are on the edit timeline; the server needs them in the raw recording's time.
        fun sourceTime(timelineUs: Long): Long?=places.firstOrNull {timelineUs>=it.startUs && timelineUs<it.endUs}?.let {
            it.clip.inUs+((timelineUs-it.startUs)*it.clip.speed.toDouble()).toLong()
        }
        val cues=project.titles.filter {it.captionGroupId.isNotEmpty()}.mapNotNull {title ->
            val start=sourceTime(title.startUs) ?: return@mapNotNull null
            val end=sourceTime(title.endUs-1)?.plus(1) ?: return@mapNotNull null
            if(end>start) CaptionCue(start,end,title.displayText) else null
        }
        require(cues.isNotEmpty()) {"Generate captions for this video first (Captions tool). The plan is built from them."}
        return MotionUpload(video,CaptionFiles.encode(cues,"srt"),cues.size)
    }

    private fun voiceUpload(project: Project,voice: Source,narration: Music): MotionUpload {
        val cues=project.titles.filter {it.captionGroupId.isNotEmpty()}.mapNotNull {title ->
            val start=maxOf(title.startUs,narration.startUs);val end=minOf(title.endUs,narration.endUs)
            if(end>start) CaptionCue(start-narration.startUs+narration.inUs,end-narration.startUs+narration.inUs,title.displayText) else null
        }
        require(cues.isNotEmpty()) {"Generate captions for this recording first (Captions tool). The plan is built from them."}
        return MotionUpload(voice,CaptionFiles.encode(cues,"srt"),cues.size,voice=true)
    }

    /** Writes a project with its media and imported fonts, so another phone can open and keep editing it. */
    suspend fun export(context: Context,project: Project,sources: Map<String,Source>,name: String,output: OutputStream)=withContext(Dispatchers.IO) {
        val used=(project.clips.map {it.sourceId}+project.music.map {it.sourceId}+project.images.map {it.sourceId})
            .filter {it.isNotEmpty()}.distinct().map {requireNotNull(sources[it]) {"This project uses media that is no longer on this phone"}}
        for(source in used) require(File(source.path).isFile) {"${source.name} is no longer on this phone"}
        val fontIds=project.titles.map {it.font}.toSet()
        val fonts=CustomFonts.list(context).filter {it.id in fontIds}
        ZipOutputStream(output.buffered()).use {zip ->
            suspend fun entry(path: String,compress: Boolean,write: suspend ()->Unit) {
                zip.setLevel(if(compress) Deflater.DEFAULT_COMPRESSION else Deflater.NO_COMPRESSION)  // media is compressed already
                zip.putNextEntry(ZipEntry(path));write();zip.closeEntry()
            }
            suspend fun file(path: String,file: File)=entry(path,false) {
                file.inputStream().use {input ->
                    val buffer=ByteArray(256*1024)
                    while(true) {coroutineContext.ensureActive();val n=input.read(buffer);if(n<0) break;zip.write(buffer,0,n)}
                }
            }
            val manifest=BundleManifest("cutagent-bundle",1,name=name,fonts=fonts.associate {it.id to it.name})
            entry("manifest.json",true) {zip.write(motionJson.encodeToString(manifest).encodeToByteArray())}
            entry("project.json",true) {zip.write(projectJson.encodeToString(project).encodeToByteArray())}
            entry("sources.json",true) {zip.write(projectJson.encodeToString(ListSerializer(Source.serializer()),
                used.map {it.copy(path="media/${it.id}")}).encodeToByteArray())}
            for(source in used) file("media/${source.id}",File(source.path))
            for(font in fonts) file("fonts/${font.id}.font",File(CustomFonts.directory(context),"${font.id}.font"))
        }
    }

    /** Imports a server bundle or a project shared from another phone as a new project and returns its id. Media is copied and verified by SHA-256.
     * A null [watermark] keeps the one in the project; an empty [name] keeps the name it was shared with. */
    suspend fun import(context: Context,store: Store,zipFile: File,name: String,watermark: String?=""): String=withContext(Dispatchers.IO) {
        val dir=File(context.filesDir,"sources").apply {mkdirs()}
        val copied=mutableListOf<File>()
        val inserted=mutableListOf<String>()
        var created: String?=null
        try {
            ZipFile(zipFile).use {zip ->
                fun text(entry: String)=requireNotNull(zip.getEntry(entry)) {"Bundle is missing $entry"}.let {e -> zip.getInputStream(e).use {it.readBytes().decodeToString()}}
                val manifest=motionJson.decodeFromString(BundleManifest.serializer(),text("manifest.json"))
                require(manifest.format=="cutagent-bundle" && manifest.version==1) {"Unsupported bundle format"}
                for((id,label) in manifest.fonts) {
                    val entry=requireNotNull(zip.getEntry("fonts/$id.font")) {"Bundle is missing the font $label"}
                    val font=CustomFonts.install(context,label.trim().take(80).ifBlank {"Custom font"}) {zip.getInputStream(entry)}
                    require(font.id==id) {"The font $label was damaged in transfer"}
                }
                if(manifest.fonts.isNotEmpty()) {FontBook.prepare(context);FontLibrary.refresh(context)}
                val project=decodeProject(text(manifest.project))
                val bundled=projectJson.decodeFromString(ListSerializer(Source.serializer()),text(manifest.sources))
                val ids=mutableMapOf<String,String>()
                for(source in bundled) {
                    coroutineContext.ensureActive()
                    val entry=requireNotNull(zip.getEntry(source.path)) {"Bundle is missing ${source.path}"}
                    val id=newId();val file=File(dir,id);copied+=file
                    val hash=MessageDigest.getInstance("SHA-256")
                    zip.getInputStream(entry).use {input -> file.outputStream().use {output ->
                        val buffer=ByteArray(256*1024)
                        while(true) {
                            coroutineContext.ensureActive()
                            val n=input.read(buffer);if(n<0) break
                            require(dir.usableSpace>32L*1024*1024) {"Not enough storage to import this bundle"}
                            output.write(buffer,0,n);hash.update(buffer,0,n)
                        }
                    }}
                    val digest=hash.digest().joinToString("") {"%02x".format(it)}
                    require(source.digest.isEmpty() || source.digest==digest) {"${source.name} was damaged in transfer. Download again."}
                    val local=source.copy(id=id,path=file.path,digest=digest,metadataVersion=2)
                    store.dao.source(SourceRow(id,projectJson.encodeToString(local)));inserted+=id
                    ids[source.id]=id
                }
                fun map(id: String)=if(id.isEmpty()) id else requireNotNull(ids[id]) {"Bundle references unknown media $id"}
                val remapped=project.copy(
                    output=if(watermark==null) project.output else project.output.copy(watermark=watermark),
                    clips=project.clips.map {it.copy(sourceId=map(it.sourceId))},
                    music=project.music.map {it.copy(sourceId=map(it.sourceId))},
                    images=project.images.map {it.copy(sourceId=map(it.sourceId))})
                val row=store.create(name.ifBlank {manifest.name.take(80)}).also {created=it.id}
                store.commit(row.id,row.revision,remapped).id
            }
        } catch(e: Throwable) {
            created?.let {store.delete(it)}
            if(inserted.isNotEmpty()) store.dao.deleteSources(inserted)
            copied.forEach {it.delete()}
            throw e
        }
    }
}
