@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.engine

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import androidx.media3.common.GlTextureInfo
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlRect
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.ByteBufferGlEffect
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.cutagent.editor.model.Cutout
import com.cutagent.editor.model.Cutouts
import com.google.android.gms.tasks.Tasks
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.io.*
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.*
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.*

/** Inference precedes user geometry. The future belongs to this exact decoded frame,
 * so VFR, seeking, trims and speed changes cannot attach a different frame's mask. */
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
class PersonCutoutEffect(private val settings: Cutout,private val still: Boolean,private val preview: Boolean=false): GlEffect {
    override fun toGlShaderProgram(context: Context,useHdr: Boolean): GlShaderProgram {
        require(!useHdr) {"Background removal currently supports SDR media"}
        return ByteBufferGlEffect(Processor(settings,still,preview,File(context.cacheDir,"person-beta6-single-512-v1"))).toGlShaderProgram(context,false)
    }
    private data class Matte(val width: Int,val height: Int,val bytes: ByteArray)

    private class Processor(private val settings: Cutout,private val still: Boolean,private val preview: Boolean,private val directory: File): ByteBufferGlEffect.Processor<Matte> {
        private var inputWidth=1;private var inputHeight=1
        private val worker=Executors.newSingleThreadExecutor()
        private val pending=ConcurrentHashMap.newKeySet<SettableFuture<Matte>>()
        // Stateless inference gives identical masks on random seeks and export, independently of history.
        private val segmenter=Segmentation.getClient(SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).enableRawSizeMask().build())
        private val memory=object: LinkedHashMap<String,Matte>(12,.75f,true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String,Matte>?)=size>12
        }
        private var staticFuture: ListenableFuture<Matte>?=null
        // Preview only: a phone cannot detect a person 30 times a second, and every frame would wait for it. Frames
        // borrow the newest mask while the next one is worked out behind them. Exports stay exact, frame by frame.
        @Volatile private var newest: Matte?=null
        private val refreshing=java.util.concurrent.atomic.AtomicBoolean(false)
        private var lastFrameUs=Long.MIN_VALUE
        private var program: GlProgram?=null
        private var texture=0
        private var uploaded: Matte?=null
        private var writes=0
        @Volatile private var released=false
        override fun configure(inputWidth: Int,inputHeight: Int): Size {
            this.inputWidth=inputWidth;this.inputHeight=inputHeight
            val factor=min(1f,512f/max(inputWidth,inputHeight))
            return Size(max(1,(inputWidth*factor).roundToInt()),max(1,(inputHeight*factor).roundToInt()))
        }
        override fun getScaledRegion(presentationTimeUs: Long)=GlRect(inputWidth,inputHeight)
        override fun processImage(image: ByteBufferGlEffect.Image,presentationTimeUs: Long): ListenableFuture<Matte> {
            if(still) staticFuture?.let {return it}
            if(preview && !still) {
                val jumped=lastFrameUs==Long.MIN_VALUE || abs(presentationTimeUs-lastFrameUs)>MAX_BORROW_GAP_US  // a seek: old mask is wrong
                lastFrameUs=presentationTimeUs
                val borrowed=newest
                if(borrowed!=null && !jumped) {
                    if(refreshing.compareAndSet(false,true)) refresh(image)
                    return Futures.immediateFuture(borrowed)
                }
            }
            val future=SettableFuture.create<Matte>();pending.add(future)
            // A PBO buffer becomes invalid once its future completes. Copy it before dispatching.
            val rgba=ByteArray(image.width*image.height*4)
            image.pixelBuffer.duplicate().apply {rewind();get(rgba)}
            try {
                worker.execute {
                    try {
                        if(released || future.isCancelled) {future.cancel(false);return@execute}
                        val digest=MessageDigest.getInstance("SHA-256")
                        digest.update(ByteBuffer.allocate(8).putInt(image.width).putInt(image.height).array())
                        val key=digest.digest(rgba).joinToString("") {"%02x".format(it)}
                        var matte=memory[key] ?: load(key)
                        if(matte==null) {
                            val bitmap=Bitmap.createBitmap(Cutouts.rgbaToArgb(rgba,image.width,image.height),image.width,image.height,Bitmap.Config.ARGB_8888)
                            val task=try {segmenter.process(InputImage.fromBitmap(bitmap,0))} catch(e: Exception) {bitmap.recycle();throw e}
                            task.addOnCompleteListener(Executor {it.run()}) {bitmap.recycle()}
                            val result=Tasks.await(task,30,TimeUnit.SECONDS)
                            val buffer=result.buffer.apply {rewind()}
                            val bytes=ByteArray(result.width*result.height) {Cutouts.maskByte(buffer.float)}
                            matte=Matte(result.width,result.height,bytes)
                            if(!released) save(key,matte)
                        }
                        memory[key]=matte
                        newest=matte
                        future.set(matte)
                    } catch(e: Exception) {future.setException(IllegalStateException("Person cutout failed. Disable background removal or try again: ${e.message}",e))}
                    finally {pending.remove(future)}
                }
            } catch(e: RejectedExecutionException) {pending.remove(future);future.cancel(false)}
            if(still) staticFuture=future
            return future
        }
        private fun refresh(image: ByteBufferGlEffect.Image) {
            val rgba=ByteArray(image.width*image.height*4)
            image.pixelBuffer.duplicate().apply {rewind();get(rgba)}
            val width=image.width;val height=image.height
            try {
                worker.execute {
                    try {
                        if(released) return@execute
                        val bitmap=Bitmap.createBitmap(Cutouts.rgbaToArgb(rgba,width,height),width,height,Bitmap.Config.ARGB_8888)
                        val task=try {segmenter.process(InputImage.fromBitmap(bitmap,0))} catch(e: Exception) {bitmap.recycle();throw e}
                        task.addOnCompleteListener(Executor {it.run()}) {bitmap.recycle()}
                        val result=Tasks.await(task,30,TimeUnit.SECONDS)
                        val buffer=result.buffer.apply {rewind()}
                        newest=Matte(result.width,result.height,ByteArray(result.width*result.height) {Cutouts.maskByte(buffer.float)})
                    } catch(_: Exception) {  // the borrowed mask stays; the next frame tries again
                    } finally {refreshing.set(false)}
                }
            } catch(_: RejectedExecutionException) {refreshing.set(false)}
        }
        private fun load(key: String): Matte? = runCatching {
            val file=File(directory,"$key.mask")
            if(!file.isFile) return@runCatching null
            DataInputStream(GZIPInputStream(file.inputStream())).use {input ->
                check(input.readInt()==0x43414D31)
                val width=input.readInt();val height=input.readInt()
                check(width in 1..512 && height in 1..512)
                val bytes=ByteArray(width*height);input.readFully(bytes)
                file.setLastModified(System.currentTimeMillis())
                Matte(width,height,bytes)
            }
        }.getOrNull()
        private fun save(key: String,matte: Matte) {
            // Cache failures do not change inference results or turn a failed cutout into original footage.
            runCatching {
                directory.mkdirs()
                if(directory.usableSpace<32L*1024*1024) return
                val partial=File.createTempFile("matte-",".partial",directory)
                try {
                    DataOutputStream(GZIPOutputStream(partial.outputStream())).use {
                        it.writeInt(0x43414D31);it.writeInt(matte.width);it.writeInt(matte.height);it.write(matte.bytes)
                    }
                    val target=File(directory,"$key.mask")
                    if(!target.isFile) partial.renameTo(target)
                } finally {partial.delete()}
                if(writes++%32==0) {
                    val files=directory.listFiles {file ->file.extension=="mask"}?.sortedBy {it.lastModified()}.orEmpty()
                    var size=files.sumOf {it.length()}
                    for(file in files) {if(size<=128L*1024*1024) break;val length=file.length();if(file.delete()) size-=length}
                }
            }
        }
        override fun finishProcessingAndBlend(outputFrame: GlTextureInfo,presentationTimeUs: Long,result: Matte) {
            val shader=program ?: GlProgram(VERTEX,FRAGMENT).also {
                it.setBufferAttribute("aPosition",floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f),2)
                program=it
            }
            if(texture==0) texture=GlUtil.createTexture(1,1,false)
            if(uploaded!==result) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,texture)
                GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT,1)
                GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D,0,GLES20.GL_LUMINANCE,result.width,result.height,0,GLES20.GL_LUMINANCE,GLES20.GL_UNSIGNED_BYTE,ByteBuffer.wrap(result.bytes))
                GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT,4)
                uploaded=result
            }
            GlUtil.focusFramebufferUsingCurrentContext(outputFrame.fboId,outputFrame.width,outputFrame.height)
            shader.use();shader.setSamplerTexIdUniform("uMask",texture,0)
            shader.setFloatUniform("uThreshold",settings.threshold);shader.setFloatUniform("uSoftness",settings.softness)
            shader.setFloatUniform("uInverse",if(settings.mode=="background") 1f else 0f)
            shader.bindAttributesAndUniforms()
            // Multiply source alpha only. RGB stays straight; transparent image padding stays transparent.
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glColorMask(false,false,false,true)
            GLES20.glBlendFuncSeparate(GLES20.GL_ZERO,GLES20.GL_ONE,GLES20.GL_ZERO,GLES20.GL_SRC_ALPHA)
            try {GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4)} finally {
                GLES20.glColorMask(true,true,true,true);GLES20.glDisable(GLES20.GL_BLEND)
            }
            GlUtil.checkGlError()
        }
        override fun release() {
            released=true;pending.forEach {it.cancel(true)};worker.shutdownNow()
            segmenter.close();program?.delete();program=null
            if(texture!=0) GlUtil.deleteTexture(texture)
            texture=0;uploaded=null;staticFuture=null
        }
    }
    companion object {
        private const val MAX_BORROW_GAP_US=500_000L
        private const val VERTEX="""
            attribute vec2 aPosition;
            varying vec2 vUv;
            void main() {gl_Position=vec4(aPosition,0.0,1.0);vUv=aPosition*0.5+0.5;}
        """
        private const val FRAGMENT="""
            precision mediump float;
            uniform sampler2D uMask;
            uniform float uThreshold;
            uniform float uSoftness;
            uniform float uInverse;
            varying vec2 vUv;
            void main() {
                float p=texture2D(uMask,vec2(vUv.x,1.0-vUv.y)).r;
                float a=smoothstep(uThreshold-uSoftness,uThreshold+uSoftness,p);
                gl_FragColor=vec4(1.0,1.0,1.0,mix(a,1.0-a,uInverse));
            }
        """
    }
}
