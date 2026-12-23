package com.cutagent.editor.photo

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/** Photo posts live in the app's files: `photo-posts/<id>/doc.json` plus that post's own pictures. */
object PhotoStore {
    private fun root(context: Context)=File(context.filesDir,"photo-posts").apply {mkdirs()}
    fun folder(context: Context,id: String)=File(root(context),id.filter {it.isLetterOrDigit() || it=='-'}).apply {mkdirs()}
    fun newId()="p"+UUID.randomUUID().toString().replace("-","").take(12)

    fun list(context: Context): List<PhotoDoc> =root(context).listFiles().orEmpty().mapNotNull {dir ->
        runCatching {PhotoDoc.decode(File(dir,"doc.json").readText())}.getOrNull()
    }.sortedByDescending {it.updated}

    suspend fun save(context: Context,doc: PhotoDoc)=withContext(Dispatchers.IO) {
        val dir=folder(context,doc.id)
        val tmp=File(dir,"doc.json.tmp")
        tmp.writeText(doc.copy(updated=System.currentTimeMillis()).encode())
        check(tmp.renameTo(File(dir,"doc.json")) || run {File(dir,"doc.json").delete();tmp.renameTo(File(dir,"doc.json"))})
    }

    suspend fun delete(context: Context,id: String)=withContext(Dispatchers.IO) {folder(context,id).deleteRecursively()}

    /** Explicit opt-in only. Decode directly at preview size, discarding file names and EXIF. */
    suspend fun preview(context: Context,uri: Uri): ByteArray=withContext(Dispatchers.IO) {
        val bitmap=ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,uri)) {decoder,info,_ ->
            decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
            val scale=maxOf(info.size.width,info.size.height)/512f
            if(scale>1) decoder.setTargetSize((info.size.width/scale).toInt().coerceAtLeast(1),(info.size.height/scale).toInt().coerceAtLeast(1))
        }
        try {
            ByteArrayOutputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.JPEG,85,it))
                it.toByteArray()
            }
        } finally {bitmap.recycle()}
    }

    /** Copies a picked picture into the post (max 2400 px side) and returns its file name and face focus. */
    suspend fun import(context: Context,docId: String,uri: Uri): PhotoAsset=withContext(Dispatchers.IO) {
        val bitmap=ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,uri)) {decoder,info,_ ->
            decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
            val scale=maxOf(info.size.width,info.size.height)/2400f
            if(scale>1) decoder.setTargetSize((info.size.width/scale).toInt().coerceAtLeast(1),(info.size.height/scale).toInt().coerceAtLeast(1))
        }
        try {
            val png=bitmap.hasAlpha()
            val name="img-"+UUID.randomUUID().toString().take(8)+if(png) ".png" else ".jpg"
            File(folder(context,docId),name).outputStream().use {
                check(bitmap.compress(if(png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,93,it))
            }
            val focus=PhotoRender.focus(bitmap)
            PhotoAsset(name,focus?.x ?: .5f,focus?.y ?: .33f,bitmap.width.toFloat()/bitmap.height,focus?.group==true)
        } finally {bitmap.recycle()}
    }

    /** [maxSide] > 0 decodes a smaller copy (power-of-two sampling) for the on-screen preview; 0 = full size. */
    fun loadImage(context: Context,docId: String,name: String,maxSide: Int=0): Bitmap? {
        if(name.isBlank() || name.contains('/') || name.contains('\\')) return null
        val file=File(folder(context,docId),name)
        if(!file.isFile) return null
        val options=BitmapFactory.Options()
        if(maxSide>0) {
            options.inJustDecodeBounds=true
            BitmapFactory.decodeFile(file.path,options)
            var sample=1
            while(maxOf(options.outWidth,options.outHeight)/(sample*2)>=maxSide) sample*=2
            options.inJustDecodeBounds=false
            options.inSampleSize=sample
            if(name.endsWith(".jpg")) options.inPreferredConfig=Bitmap.Config.RGB_565  // half the memory; no alpha in JPEGs
        }
        return BitmapFactory.decodeFile(file.path,options)
    }

    /** Full-size pictures exist only while saving: decoded here, freed right after the JPG is written. */
    suspend fun exportJpeg(context: Context,doc: PhotoDoc): String=withContext(Dispatchers.IO) {
        val full=doc.layers.filterNot {it.hidden}.mapNotNull {it.src.takeIf {s ->s.isNotBlank()}}.toSet()
            .associateWith {loadImage(context,doc.id,it)}
        try {exportJpeg(context,doc) {full[it]}} finally {full.values.forEach {it?.recycle()}}
    }

    suspend fun exportJpeg(context: Context,doc: PhotoDoc,image: (String)->Bitmap?): String=withContext(Dispatchers.Default) {
        val bitmap=PhotoRender.export(doc,image)
        try {
            val resolver=context.contentResolver
            val values=ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME,"CRICMAWA-photo-"+System.currentTimeMillis()+".jpg")
                put(MediaStore.Images.Media.MIME_TYPE,"image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/CutAgent")
                put(MediaStore.Images.Media.IS_PENDING,1)
            }
            val uri=checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values)) {"Could not create gallery image"}
            try {
                withContext(Dispatchers.IO) {checkNotNull(resolver.openOutputStream(uri)).use {check(bitmap.compress(Bitmap.CompressFormat.JPEG,95,it))}}
                resolver.update(uri,ContentValues().apply {put(MediaStore.Images.Media.IS_PENDING,0)},null,null)
                uri.toString()
            } catch(e: Exception) {resolver.delete(uri,null,null);throw e}
        } finally {bitmap.recycle()}
    }
}
