package com.cutagent.editor.data

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import com.cutagent.editor.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/** Device library with immutable content IDs: projects/history never depend on picker URIs. */
object CustomFonts {
    const val MAX_BYTES=20*1024*1024
    private val mutex=Mutex()
    fun directory(context: Context)=File(context.filesDir,"fonts").apply {mkdirs()}
    fun list(context: Context): List<EditorFont> =directory(context).listFiles().orEmpty()
        .filter {it.extension=="json"}.mapNotNull {file ->runCatching {
            val font=projectJson.decodeFromString<EditorFont>(file.readText())
            require(TextStyle.customFont(font.id) && file.name==font.id+".json" && font.asset==null)
            require(File(file.parentFile,font.id+".font").isFile && font.name.length in 1..80)
            font
        }.getOrNull()}.sortedBy {it.name.lowercase(java.util.Locale.ROOT)}

    suspend fun import(context: Context,uri: Uri): EditorFont=withContext(Dispatchers.IO) {
            val name=context.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
                if(it.moveToFirst()) it.getString(0) else null
            } ?:uri.lastPathSegment?.substringAfterLast('/') ?: "Custom font"
            val filename=name.replace('\\','/').substringAfterLast('/')
            val label=filename.substringBeforeLast('.',filename).replace(Regex("[\\p{Cntrl}]"),"").trim().take(80).ifBlank {"Custom font"}
            install(context,label) {context.contentResolver.openInputStream(uri)}
    }

    /** Checks and stores a font from any source: the picker, or a project another phone shared. */
    suspend fun install(context: Context,label: String,open: ()->java.io.InputStream?): EditorFont=withContext(Dispatchers.IO) {mutex.withLock {
        val dir=directory(context)
        val pending=File.createTempFile("font-",".pending",dir)
        try {
            val digest=MessageDigest.getInstance("SHA-256")
            open().use {input ->
                requireNotNull(input) {"Could not open the font"}
                pending.outputStream().use {out ->
                    val buffer=ByteArray(64*1024);var total=0L
                    while(true) {
                        currentCoroutineContext().ensureActive()
                        val n=input.read(buffer);if(n<0) break
                        total+=n;require(total<=MAX_BYTES) {"Choose a font smaller than 20 MB"}
                        digest.update(buffer,0,n);out.write(buffer,0,n)
                    }
                }
            }
            validate(pending)
            val id="custom_"+digest.digest().joinToString("") {"%02x".format(it)}
            list(context).firstOrNull {it.id==id}?.let {return@withLock it}
            val font=EditorFont(id,label)
            val target=File(dir,"$id.font")
            currentCoroutineContext().ensureActive()
            require(pending.renameTo(target)) {"Could not store the font"}
            val metadata=File(dir,"$id.json.pending")
            try {
                // The native loader can keep the file mapped. Open its final path before publishing the metadata.
                Typeface.createFromFile(target)
                metadata.writeText(projectJson.encodeToString(EditorFont.serializer(),font))
                require(metadata.renameTo(File(dir,"$id.json"))) {"Could not store the font details"}
            } catch(e: Throwable) {metadata.delete();target.delete();throw e}
            font
        } finally {pending.delete()}
    }}

    /** Bounds-check the SFNT table directory; ZIP/WOFF/TTC and truncated fonts are rejected. */
    internal fun validate(file: File) {
        require(file.length() in 12..MAX_BYTES.toLong()) {"Choose a valid TTF or OTF font (up to 20 MB)"}
        RandomAccessFile(file,"r").use {input ->
            val signature=input.readInt()
            require(signature==0x00010000 || signature==0x4f54544f || signature==0x74727565) {"Choose an extracted .ttf or .otf font file"}
            val count=input.readUnsignedShort()
            require(count in 1..256 && 12L+count*16<=file.length()) {"Font table directory is damaged"}
            input.skipBytes(6)
            val tags=mutableSetOf<String>()
            repeat(count) {
                val tag=ByteArray(4);input.readFully(tag)
                require(tags.add(String(tag,Charsets.US_ASCII))) {"Duplicate font tables"}
                input.readInt()
                val start=input.readInt().toLong() and 0xffffffffL
                val size=input.readInt().toLong() and 0xffffffffL
                require(start>=12L+count*16 && start+size<=file.length()) {"Font file is incomplete"}
            }
            require(tags.containsAll(listOf("cmap","head","maxp")) &&
                (("glyf" in tags && "loca" in tags) || "CFF " in tags || "CFF2" in tags)) {"Unsupported font outlines"}
        }
    }
}
