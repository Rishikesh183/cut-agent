@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.engine

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import androidx.media3.common.OverlaySettings
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.StaticOverlaySettings
import com.cutagent.editor.model.*
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.*

/** Still overlays above the native video stack need one cached GPU texture, no decoder/sequence. Everything about a
 * still that does not move (crop, rounded card, colour look, frame and shadow) is baked into that texture once, on a
 * background thread ahead of the layer's first frame, so the GL thread only uploads it. */
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
internal class TimedPhoto(private val layer: ImageLayer,private val source: Source,private val output: Output,
    private val draft: (() -> OverlayDraft?)?,private val live: (() -> Project)?,
    private val bitmapLoader: ((Source)->Bitmap)=::decodePhoto): BitmapOverlay() {
    /** What a baked texture depends on. */
    private data class Look(val crop: SourceCrop,val mask: Mask,val grade: Grade,val frame: PhotoFrame,val width: Float)
    /** A baked texture: the photo sits inside it with these margins (texture pixels) for its frame and shadow. */
    private class Baked(val look: Look,val bitmap: Bitmap,val photoWidth: Int,val photoHeight: Int,
        val left: Float,val top: Float,val right: Float,val bottom: Float)
    private var loading: Future<Baked>?=null
    private var decoded: Bitmap?=null
    @Volatile private var baked: Baked?=null
    private val transparent=OverlayPlaceholder()
    private var snapshot: List<ImageLayer>? = null
    private var currentLayer = layer
    private fun visual(): ImageLayer {
        draft?.invoke()?.image?.takeIf {it.id==layer.id}?.let {return it}
        val images=live?.invoke()?.images ?: return layer
        // Every lane warms all of its images for every frame. Look up each layer
        // once per immutable project revision, including after an undo or trim.
        if(images!==snapshot) {
            currentLayer=images.firstOrNull {it.id==layer.id} ?: layer
            snapshot=images
        }
        return currentLayer
    }
    private fun lookOf(value: ImageLayer)=Look(value.crop,value.mask,value.effects,value.frame,value.width)
    fun covers(presentationTimeUs: Long)=visual().let {presentationTimeUs in it.startUs until it.endUs}
    /** Bakes ahead of the layer's first frame: decoding and baking on the GL thread would hold up the picture. */
    fun warm(presentationTimeUs: Long) {
        val value=visual()
        when(presentationTimeUs) {
            in value.startUs until value.endUs ->Unit
            in value.startUs-PRELOAD_US until value.startUs ->if(baked==null && loading==null) {
                val look=lookOf(value);loading=decoder.submit<Baked> {bake(look)}
            }
            else ->if(loading!=null || baked!=null || decoded!=null) releasePixels()
        }
    }
    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val value=visual()
        warm(presentationTimeUs)
        if(presentationTimeUs !in value.startUs until value.endUs) return transparent.get()
        return current(lookOf(value)).bitmap
    }
    private fun current(look: Look): Baked {
        baked?.takeIf {it.look==look}?.let {return it}
        val ready=loading?.let {runCatching {it.get()}.getOrNull()}?.takeIf {it.look==look}
        loading=null
        val next=ready ?: bake(look)  // an edit while paused: bake now
        baked?.takeIf {it!==next}?.bitmap?.recycle()
        baked=next
        return next
    }
    @Synchronized private fun bake(look: Look): Baked {
        val full=decoded ?: bitmapLoader(source).also {decoded=it}
        val c=look.crop
        val x=(c.left*full.width).roundToInt().coerceIn(0,full.width-1)
        val y=(c.top*full.height).roundToInt().coerceIn(0,full.height-1)
        val w=(c.width*full.width).roundToInt().coerceIn(1,full.width-x)
        val h=(c.height*full.height).roundToInt().coerceIn(1,full.height-y)
        val flip=Matrix().apply {postScale(if(look.grade.flipX) -1f else 1f,if(look.grade.flipY) -1f else 1f)}
        var picture=Bitmap.createBitmap(full,x,y,w,h,flip,false)
        if(picture===full) picture=full.copy(Bitmap.Config.ARGB_8888,true)
        if(look.mask.shape=="rounded_rectangle") picture=card(picture,look.mask).also {picture.recycle()}
        if(PhotoBake.grades(look.grade)) {
            val pixels=IntArray(picture.width*picture.height)
            picture.getPixels(pixels,0,picture.width,0,0,picture.width,picture.height)
            PhotoBake.grade(pixels,picture.width,picture.height,look.grade)
            val graded=Bitmap.createBitmap(pixels,picture.width,picture.height,Bitmap.Config.ARGB_8888)
            picture.recycle();picture=graded
        }
        // The shader measures frames and rings in 720-high canvas units; at this layer's width one unit is this many texture pixels.
        val unit=picture.width/(look.width*output.width)*(output.height/720f)
        // After the grade, so the ring keeps its exact colour.
        if(look.mask.shape=="circle") picture=PhotoBake.circle(picture,look.mask,unit).also {picture.recycle()}
        if(!PhotoBake.frames(look.frame)) return Baked(look,picture,picture.width,picture.height,0f,0f,0f,0f)
        val m=PhotoBake.margins(look.frame,unit)
        val out=Bitmap.createBitmap((picture.width+m.left+m.right).roundToInt(),(picture.height+m.top+m.bottom).roundToInt(),Bitmap.Config.ARGB_8888)
        val canvas=Canvas(out);canvas.translate(m.left,m.top)
        val f=look.frame;val border=f.border*unit
        val box=RectF(-border,-border,picture.width+border,picture.height+border+f.bottom*unit)
        if(f.shadowOpacity>0f) {
            val shadow=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color=Color.parseColor(f.shadowColor);alpha=(f.shadowOpacity*255).roundToInt().coerceIn(0,255)
                if(f.shadowBlur>0f) maskFilter=BlurMaskFilter(f.shadowBlur*unit*.6f,BlurMaskFilter.Blur.NORMAL)
            }
            canvas.drawRect(RectF(box).apply {offset(f.shadowX*unit,f.shadowY*unit)},shadow)
        }
        if(f.border>0f || f.bottom>0f) canvas.drawRect(box,Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.parseColor(f.color)})
        canvas.drawBitmap(picture,0f,0f,null)
        val result=Baked(look,out,picture.width,picture.height,m.left,m.top,m.right,m.bottom)
        picture.recycle()
        return result
    }
    private fun card(picture: Bitmap,shape: Mask): Bitmap {
        val out=Bitmap.createBitmap(picture.width,picture.height,Bitmap.Config.ARGB_8888)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {this.shader=BitmapShader(picture,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)}
        val insetX=picture.width*(1-shape.size)/2;val insetY=picture.height*(1-shape.size)/2
        val radius=min(picture.width,picture.height)*shape.size*.15f
        Canvas(out).drawRoundRect(RectF(insetX,insetY,picture.width-insetX,picture.height-insetY),radius,radius,paint)
        return out
    }
    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        val value=visual()
        if(presentationTimeUs !in value.startUs until value.endUs) return StaticOverlaySettings.Builder().setAlphaScale(0f).build()
        val b=baked ?: current(lookOf(value))
        val duration=value.endUs-value.startUs
        val time=(presentationTimeUs-value.startUs).coerceIn(0,duration)
        val key=Motion.at(value.keys,time)
        val enter=animationPose(value.entrance,time,duration)
        val exit=animationPose(value.exit,time,duration,true)
        val width=value.width*output.width*key.scale*enter.scale*exit.scale
        val aspect=source.displayWidth*value.crop.width/(source.displayHeight*value.crop.height)
        val photoWidth=width*value.stretchX
        val photoHeight=width/aspect*value.stretchY
        // Canvas pixels per texture pixel, and where the texture's centre sits relative to the photo's centre.
        val kx=photoWidth/b.photoWidth;val ky=photoHeight/b.photoHeight
        val shownWidth=b.bitmap.width*kx;val shownHeight=b.bitmap.height*ky
        val dx=(b.right-b.left)/2*kx*2/output.width
        val dy=(b.bottom-b.top)/2*ky*2/output.height
        val x=PhotoAnchor.of((value.x-.5f)*2+(key.x-.5f)*2+enter.x+exit.x+dx,shownWidth/output.width)
        val y=PhotoAnchor.of((.5f-value.y)*2+(.5f-key.y)*2+enter.y+exit.y-dy,shownHeight/output.height)
        return StaticOverlaySettings.Builder()
            .setAlphaScale(value.opacity*key.opacity.coerceIn(0f,1f)*enter.alpha*exit.alpha)
            .setBackgroundFrameAnchor(x.background,y.background).setOverlayFrameAnchor(x.overlay,y.overlay)
            .setScale(kx,ky)
            .setRotationDegrees(-(value.rotation+key.rotation+enter.rotation+exit.rotation)).build()
    }
    private fun releasePixels() {
        loading?.cancel(false);loading=null
        synchronized(this) {baked?.bitmap?.recycle();baked=null;decoded?.recycle();decoded=null}
    }
    override fun release() {try {super.release()} finally {releasePixels();transparent.release()}}
    private companion object {
        const val PRELOAD_US=1_500_000L
        val decoder: ExecutorService=Executors.newSingleThreadExecutor {Thread(it,"cutagent-photo-decoder").apply {isDaemon=true}}
    }
}

/** The editor shader's still-image look, done once on the CPU for a texture that never changes. */
internal object PhotoBake {
    data class Margins(val left: Float,val top: Float,val right: Float,val bottom: Float)
    /** A round window (or, inverted, a round hole the layers below show through) with its ring. The ring on a hole
     * casts a soft shadow onto the photo so the window reads as set into it. */
    fun circle(picture: Bitmap,m: Mask,unit: Float): Bitmap {
        val w=picture.width;val h=picture.height
        val out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(out)
        val cx=m.x*w;val cy=m.y*h;val r=min(w,h)*m.size/2
        if(m.invert) {
            canvas.drawBitmap(picture,0f,0f,null)
            canvas.drawCircle(cx,cy,r,Paint(Paint.ANTI_ALIAS_FLAG).apply {xfermode=PorterDuffXfermode(PorterDuff.Mode.CLEAR)})
        } else {
            canvas.drawCircle(cx,cy,r,Paint(Paint.ANTI_ALIAS_FLAG).apply {shader=BitmapShader(picture,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)})
        }
        if(m.stroke>0f) {
            val width=m.stroke*unit
            canvas.drawCircle(cx,cy,if(m.invert) r+width/2 else r-width/2,Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style=Paint.Style.STROKE;strokeWidth=width;color=Color.parseColor(m.strokeColor)
                if(m.invert) setShadowLayer(width*1.2f,0f,width*.4f,Color.argb(140,0,0,0))
            })
        }
        return out
    }
    fun frames(f: PhotoFrame)=f.border>0f || f.bottom>0f || f.shadowOpacity>0f
    fun grades(g: Grade)=g.copy(rotation=0f,flipX=false,flipY=false)!=Grade()
    /** Room around the photo for its frame and shadow, in texture pixels. */
    fun margins(f: PhotoFrame,unit: Float): Margins {
        val border=f.border*unit
        val blur=if(f.shadowOpacity>0f) f.shadowBlur*unit else 0f
        val sx=if(f.shadowOpacity>0f) f.shadowX*unit else 0f;val sy=if(f.shadowOpacity>0f) f.shadowY*unit else 0f
        return Margins(border+max(0f,blur-sx),border+max(0f,blur-sy),border+max(0f,blur+sx),border+f.bottom*unit+max(0f,blur+sy))
    }
    private fun tone(c: FloatArray,warmth: Float,tint: Float,fade: Float) {
        c[0]+=warmth*.12f+tint*.025f;c[1]+=-tint*.065f;c[2]+=-warmth*.12f+tint*.025f
        for(i in 0..2) c[i]=c[i]+(.14f+c[i]*.72f-c[i])*fade
    }
    private fun basic(c: FloatArray,brightness: Float,contrast: Float,saturation: Float,gamma: Float) {
        for(i in 0..2) c[i]=(c[i]-.5f)*contrast+.5f+brightness
        val luma=c[0]*.2126f+c[1]*.7152f+c[2]*.0722f
        for(i in 0..2) c[i]=(luma+(c[i]-luma)*saturation).coerceIn(0f,1f).pow(1f/gamma)
    }
    /** ARGB pixels (straight alpha) graded in place exactly as EditorShader grades a frame (no animated effect). */
    fun grade(pixels: IntArray,width: Int,height: Int,g: Grade) {
        val look=VideoLooks.filter(g.look)
        val lookAmount=if(g.look=="none") 0f else g.lookAmount
        val c=FloatArray(3);val s=FloatArray(3)
        for(i in pixels.indices) {
            val p=pixels[i];val a=p ushr 24
            if(a==0) continue
            c[0]=(p shr 16 and 255)/255f;c[1]=(p shr 8 and 255)/255f;c[2]=(p and 255)/255f
            basic(c,g.brightness,g.contrast,g.saturation,g.gamma)
            if(lookAmount>0f) {
                c.copyInto(s);basic(s,look.brightness,look.contrast,look.saturation,look.gamma)
                val r=s[0]*.393f+s[1]*.769f+s[2]*.189f;val gg=s[0]*.349f+s[1]*.686f+s[2]*.168f;val b=s[0]*.272f+s[1]*.534f+s[2]*.131f
                s[0]+=(r-s[0])*look.sepia;s[1]+=(gg-s[1])*look.sepia;s[2]+=(b-s[2])*look.sepia
                tone(s,look.warmth,look.tint,look.fade)
                for(k in 0..2) c[k]+=(s[k]-c[k])*lookAmount
            }
            tone(c,g.warmth,g.tint,g.fade)
            if(g.vignette>0f) {
                val u=(i%width+.5f)/width-.5f;val v=(i/width+.5f)/height-.5f
                val t=((sqrt(u*u+v*v)-.25f)/(.72f-.25f)).coerceIn(0f,1f)
                val k=1f-g.vignette*t*t*(3-2*t)
                for(j in 0..2) c[j]*=k
            }
            pixels[i]=(a shl 24) or ((c[0].coerceIn(0f,1f)*255).roundToInt() shl 16) or
                ((c[1].coerceIn(0f,1f)*255).roundToInt() shl 8) or (c[2].coerceIn(0f,1f)*255).roundToInt()
        }
    }
}

/** Media3 anchors must stay inside the frame, yet a layer can start below it. What the frame anchor cannot reach moves the
 * overlay around its own anchor instead. `halfSize` is half the layer's size as a share of the canvas's half size. */
internal data class PhotoAnchor(val background: Float,val overlay: Float) {
    companion object {
        fun of(position: Float,halfSize: Float): PhotoAnchor {
            val inside=position.coerceIn(-1f,1f)
            return PhotoAnchor(inside,((inside-position)/halfSize.coerceAtLeast(.001f)).coerceIn(-1f,1f))
        }
    }
}

/** Stills that never meet share one overlay slot. */
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
internal class TimedPhotoLane(private val photos: List<TimedPhoto>): BitmapOverlay() {
    private val transparent=OverlayPlaceholder()
    private fun at(time: Long)=photos.firstOrNull {it.covers(time)}
    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        photos.forEach {it.warm(presentationTimeUs)}
        return at(presentationTimeUs)?.getBitmap(presentationTimeUs) ?:transparent.get()
    }
    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings =
        at(presentationTimeUs)?.getOverlaySettings(presentationTimeUs) ?:StaticOverlaySettings.Builder().setAlphaScale(0f).build()
    override fun release() {try {super.release()} finally {photos.forEach {it.release()};transparent.release()}}
}

private fun decodePhoto(source: Source): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(File(source.path))) {decoder,info,_ ->
    decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
    decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
    val scale=min(1f,1448f/max(info.size.width,info.size.height))
    decoder.setTargetSize(max(1,(info.size.width*scale).roundToInt()),max(1,(info.size.height*scale).roundToInt()))
}
