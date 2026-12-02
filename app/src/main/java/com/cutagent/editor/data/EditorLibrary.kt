package com.cutagent.editor.data

import android.content.Context
import com.cutagent.editor.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.io.File
import java.security.MessageDigest

object EditorLibrary {
    suspend fun guide(context: Context): GuideCatalog=withContext(Dispatchers.IO) {
        context.assets.open("guide/editor-guide.json").bufferedReader().use {projectJson.decodeFromString<GuideCatalog>(it.readText())}
            .also {require(it.schemaVersion==1)}
    }
    suspend fun sounds(context: Context): SoundCatalog=withContext(Dispatchers.IO) {
        context.assets.open("sounds/catalog.json").bufferedReader().use {projectJson.decodeFromString<SoundCatalog>(it.readText())}
            .also {require(it.schemaVersion==1)}
    }
    /** Copy only the chosen bundled cue. Project/history references use the normal managed-source path. */
    suspend fun importSound(context: Context,store: Store,id: String): Source=withContext(Dispatchers.IO) {
        val catalog=sounds(context)
        val cue=catalog.sounds.single {it.id==id}
        require(cue.asset.matches(Regex("sounds/[a-z_]+\\.wav")))
        val sourceId="builtin_sfx_${catalog.packVersion}_${cue.id}"
        val existing=store.sources()[sourceId]
        if(existing!=null && File(existing.path).isFile && existing.digest==cue.sha256) return@withContext existing
        val directory=File(context.filesDir,"sources").apply {mkdirs()}
        val target=File(directory,sourceId)
        val partial=File.createTempFile("sfx-",".partial",directory)
        try {
            val digest=MessageDigest.getInstance("SHA-256")
            context.assets.open(cue.asset).use {input ->partial.outputStream().use {output ->
                val buffer=ByteArray(32768)
                while(true) {val n=input.read(buffer);if(n<0) break;digest.update(buffer,0,n);output.write(buffer,0,n)}
            }}
            val hash=digest.digest().joinToString("") {"%02x".format(it)}
            check(hash==cue.sha256) {"The bundled sound could not be verified"}
            check(partial.renameTo(target)) {"Could not save sound effect. Check free device storage."}
            val source=Source(id=sourceId,path=target.absolutePath,name="${cue.name} · Sound effect",mime="audio/wav",
                durationUs=cue.durationUs,hasAudio=true,digest=hash,metadataVersion=2)
            val row=SourceRow(source.id,projectJson.encodeToString(source))
            if(existing==null) store.dao.source(row) else store.dao.updateSource(row)
            source
        } finally {partial.delete()}
    }
}
