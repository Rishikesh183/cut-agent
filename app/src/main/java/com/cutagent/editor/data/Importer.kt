package com.cutagent.editor.data

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.ExifInterface
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.cutagent.editor.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

class Importer(private val context: Context,private val store: Store) {
    suspend fun import(uri: Uri): Source = withContext(Dispatchers.IO) {
        var name="Imported media"
        context.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use { if(it.moveToFirst()) name=it.getString(0) ?: name }
        val mime=context.contentResolver.getType(uri) ?: "application/octet-stream"
        val dir=File(context.filesDir,"sources").apply { mkdirs() }
        val id=newId(); val partial=File(dir,"$id.partial"); val file=File(dir,id)
        try {
            val hash=MessageDigest.getInstance("SHA-256")
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "This provider could not open the media" }
                partial.outputStream().use { output ->
                    val buffer=ByteArray(256*1024)
                    while(true) {
                        coroutineContext.ensureActive()
                        val n=input.read(buffer); if(n<0) break
                        require(dir.usableSpace>32L*1024*1024) { "Not enough storage to import this file" }
                        output.write(buffer,0,n); hash.update(buffer,0,n)
                    }
                }
            }
            require(partial.renameTo(file)) { "Could not finish the managed copy" }
            var duration=0L; var width=0; var height=0; var audio=false; var video=false
            if(mime.startsWith("image/")) {
                val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true }
                BitmapFactory.decodeFile(file.path,opts)
                require(opts.outWidth>0) { "This image format is unsupported" }
                width=opts.outWidth; height=opts.outHeight; duration=5*SECOND
            } else {
                val extractor=MediaExtractor()
                try {
                    extractor.setDataSource(file.path)
                    for(i in 0 until extractor.trackCount) {
                        val f=extractor.getTrackFormat(i); val type=f.getString(MediaFormat.KEY_MIME).orEmpty()
                        if(type.startsWith("audio/")) audio=true
                        if(type.startsWith("video/") && !mime.startsWith("audio/")) {
                            video=true
                            width=if(f.containsKey(MediaFormat.KEY_WIDTH)) f.getInteger(MediaFormat.KEY_WIDTH) else 0
                            height=if(f.containsKey(MediaFormat.KEY_HEIGHT)) f.getInteger(MediaFormat.KEY_HEIGHT) else 0
                            if(f.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                                val transfer=f.getInteger(MediaFormat.KEY_COLOR_TRANSFER)
                                require(transfer!=6 && transfer!=7) { "HDR media needs a verified tone-map path. Convert this source to SDR first." }
                            }
                        }
                        if(f.containsKey(MediaFormat.KEY_DURATION)) duration=maxOf(duration,f.getLong(MediaFormat.KEY_DURATION))
                    }
                } finally { extractor.release() }
                if(duration<=0) {
                    val probe=MediaMetadataRetriever()
                    try { probe.setDataSource(file.path); duration=(probe.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0)*1000 }
                    finally { probe.release() }
                }
                require(duration>=MIN_CLIP && (video||audio)) { "No supported audio or video stream was found" }
            }
            val resolvedMime=when { mime.startsWith("image/") -> mime; video -> "video/mp4"; else -> "audio/mp4" }
            val source=probeOrientation(Source(id,file.path,name,resolvedMime,duration,width,height,audio,hash.digest().joinToString("") { "%02x".format(it) }))
            store.dao.source(SourceRow(id,projectJson.encodeToString(source)))
            source
        } catch(e: Throwable) { partial.delete(); file.delete(); throw e }
    }
    companion object {
        fun probeOrientation(source: Source): Source {
            if(source.image) {
                val rotation=runCatching {
                    val exif=ExifInterface(source.path)
                    when(exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL)) {
                        ExifInterface.ORIENTATION_ROTATE_180 ->180
                        ExifInterface.ORIENTATION_ROTATE_90,ExifInterface.ORIENTATION_TRANSPOSE ->90
                        ExifInterface.ORIENTATION_ROTATE_270,ExifInterface.ORIENTATION_TRANSVERSE ->270
                        else ->0
                    }
                }.getOrDefault(0)
                return source.copy(rotationDegrees=rotation,metadataVersion=2)
            }
            if(!source.mime.startsWith("video/")) return source.copy(metadataVersion=2)
            val probe=MediaMetadataRetriever()
            return try {
                probe.setDataSource(source.path)
                source.copy(
                    width=probe.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: source.width,
                    height=probe.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: source.height,
                    rotationDegrees=probe.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0,
                    metadataVersion=2)
            } finally { probe.release() }
        }
    }
}
