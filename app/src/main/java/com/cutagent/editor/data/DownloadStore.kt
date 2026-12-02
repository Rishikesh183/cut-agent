package com.cutagent.editor.data

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.*
import java.io.OutputStream

/** Android 10+ owned download: no storage permission; publish only after a complete write. */
object DownloadStore {
    suspend fun save(resolver: ContentResolver,name: String,mime: String,write: suspend (OutputStream)->Unit): Uri=withContext(Dispatchers.IO) {
        val values=ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME,name)
            put(MediaStore.Downloads.MIME_TYPE,mime)
            put(MediaStore.Downloads.RELATIVE_PATH,"Download/CutAgent")
            put(MediaStore.Downloads.IS_PENDING,1)
        }
        val uri=requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values)) {"Could not create the download"}
        try {
            resolver.openOutputStream(uri).use {out ->write(requireNotNull(out) {"Could not open the download"})}
            currentCoroutineContext().ensureActive()
            require(resolver.update(uri,ContentValues().apply {put(MediaStore.Downloads.IS_PENDING,0)},null,null)==1) {"Could not finish saving the download"}
            uri
        } catch(e: Throwable) {
            withContext(NonCancellable) {runCatching {resolver.delete(uri,null,null)}}
            throw e
        }
    }
    fun name(project: String,extension: String): String {
        val safe=project.replace(Regex("[\\p{Cntrl}<>:\"/\\\\|?*]"),"_").trim().take(60).ifBlank {"Untitled"}
        return "CutAgent-$safe-${System.currentTimeMillis()}.$extension"
    }
}
