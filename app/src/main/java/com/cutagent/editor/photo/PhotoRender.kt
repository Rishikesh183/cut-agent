package com.cutagent.editor.photo

import android.content.Context
import android.graphics.*
import android.media.FaceDetector
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.MetricAffectingSpan
import android.util.LruCache
import com.cutagent.editor.engine.FontBook
import com.cutagent.editor.model.TextStyle
import kotlin.math.*
import kotlin.random.Random

/** Draws a [PhotoDoc] on an Android canvas in document pixels. Preview (scaled) and export share this code. */
object PhotoRender {
    private val layouts=LruCache<String,StaticLayout>(160)
    private val grainShader by lazy {
        val size=256
        val rnd=Random(7)
        val px=IntArray(size*size) {val v=rnd.nextInt(256);Color.rgb(v,v,v)}
        BitmapShader(Bitmap.createBitmap(px,size,size,Bitmap.Config.ARGB_8888),Shader.TileMode.REPEAT,Shader.TileMode.REPEAT)
    }

    fun prepare(context: Context) {FontBook.ensure(context.applicationContext)}

    /** Photo editor closed: drop its text layouts and weighted faces; the video editor's caches stay. */
    fun release() {layouts.evictAll();FontBook.trimWeights()}

    /** Clamp that tolerates float rounding (an image exactly filling its frame made min a hair above max). */
    private fun Float.within(a: Float,b: Float)=if(a<=b) coerceIn(a,b) else (a+b)/2f

    fun color(hex: String,fallback: Int=Color.WHITE): Int=runCatching {Color.parseColor(hex.trim())}.getOrDefault(fallback)
    /** Layer opacity goes into each paint's alpha: no off-screen layer per element, so dragging stays smooth. */
    private fun faded(c: Int,opacity: Float)=Color.argb((Color.alpha(c)*opacity.coerceIn(0f,1f)).roundToInt(),Color.red(c),Color.green(c),Color.blue(c))

    fun face(id: String,weight: Int): Typeface=runCatching {FontBook.weighted(id,weight)}.getOrDefault(Typeface.DEFAULT)

    private class Skew: MetricAffectingSpan() {
        override fun updateDrawState(tp: TextPaint) {tp.textSkewX=-.2f}
        override fun updateMeasureState(tp: TextPaint) {tp.textSkewX=-.2f}
    }

    private fun shown(l: PhotoLayer)=if(l.caps) l.text.uppercase() else l.text

    /** `{word}` becomes the accent colour (and italic when asked); the braces are not drawn. */
    fun spans(l: PhotoLayer): CharSequence {
        val out=SpannableStringBuilder()
        var start=-1
        for(ch in shown(l)) when {
            ch=='{' && start<0 ->start=out.length
            ch=='}' && start>=0 -> {
                if(out.length>start) {
                    out.setSpan(ForegroundColorSpan(faded(color(l.accent),l.opacity)),start,out.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    if(l.accentItalic) out.setSpan(Skew(),start,out.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                start=-1
            }
            else ->out.append(ch)
        }
        return out
    }

    private fun paint(l: PhotoLayer)=TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface=face(l.font,l.weight);textSize=l.size.coerceAtLeast(1f);letterSpacing=l.spacing;color=faded(color(l.color),l.opacity)
    }

    fun layout(l: PhotoLayer): StaticLayout {
        val key=listOf(l.text,l.font,l.weight,l.size,l.spacing,l.align,l.caps,l.w.roundToInt(),l.accent,l.accentItalic,l.color,l.opacity).joinToString("\u0001")
        layouts.get(key)?.let {return it}
        val text=spans(l)
        val align=when(l.align) {"center" ->Layout.Alignment.ALIGN_CENTER;"right" ->Layout.Alignment.ALIGN_OPPOSITE;else ->Layout.Alignment.ALIGN_NORMAL}
        val built=StaticLayout.Builder.obtain(text,0,text.length,paint(l),l.w.roundToInt().coerceAtLeast(1))
            .setAlignment(align).setIncludePad(false).build()
        layouts.put(key,built)
        return built
    }

    private fun lineHeight(l: PhotoLayer)=l.size*l.lineHeight

    /** CSS-like line boxes: every line is size × lineHeight tall, glyphs centred in it. */
    fun height(l: PhotoLayer): Float=if(l.isText) layout(l).lineCount.coerceAtLeast(1)*lineHeight(l) else l.h

    /** The part of the box with content in it (text lines are often narrower than the wrap width). */
    fun bounds(l: PhotoLayer): RectF {
        if(!l.isText) return RectF(l.x,l.y,l.x+l.w,l.y+l.h)
        val layout=layout(l)
        var left=Float.MAX_VALUE;var right=-Float.MAX_VALUE
        for(i in 0 until layout.lineCount) {left=min(left,layout.getLineLeft(i));right=max(right,layout.getLineRight(i))}
        if(left>right) {left=0f;right=l.w}
        val p=l.padding
        return RectF(l.x+left-p,l.y-p,l.x+right+p,l.y+height(l)+p)
    }

    /** Point in document pixels -> is it inside the (rotated) layer? */
    fun hit(l: PhotoLayer,x: Float,y: Float): Boolean {
        val b=bounds(l)
        val pts=floatArrayOf(x,y)
        if(l.rotation!=0f) Matrix().apply {setRotate(-l.rotation,b.centerX(),b.centerY())}.mapPoints(pts)
        val slop=18f
        return pts[0] in b.left-slop..b.right+slop && pts[1] in b.top-slop..b.bottom+slop
    }

    fun draw(canvas: Canvas,doc: PhotoDoc,image: (String)->Bitmap?) {
        canvas.save()
        canvas.clipRect(0f,0f,doc.width.toFloat(),doc.height.toFloat())
        canvas.drawColor(color(doc.background,Color.BLACK))
        for(l in doc.layers) if(!l.hidden) layer(canvas,l,image)
        if(doc.grain>0f) canvas.drawRect(0f,0f,doc.width.toFloat(),doc.height.toFloat(),Paint().apply {
            shader=grainShader;blendMode=BlendMode.OVERLAY;alpha=(doc.grain*255).roundToInt().coerceIn(0,255)})
        canvas.restore()
    }

    private fun layer(canvas: Canvas,l: PhotoLayer,image: (String)->Bitmap?) {
        val b=bounds(l)
        canvas.save()
        if(l.rotation!=0f) canvas.rotate(l.rotation,b.centerX(),b.centerY())
        when(l.kind) {
            PhotoLayer.IMAGE ->picture(canvas,l,l.src.takeIf {it.isNotBlank()}?.let(image))
            PhotoLayer.TEXT ->text(canvas,l,b)
            else ->shape(canvas,l)
        }
        canvas.restore()
    }

    private fun shape(canvas: Canvas,l: PhotoLayer) {
        val r=RectF(l.x,l.y,l.x+l.w,l.y+l.h)
        fun draw(p: Paint) {if(l.kind==PhotoLayer.ELLIPSE) canvas.drawOval(r,p) else if(l.radius>0) canvas.drawRoundRect(r,l.radius,l.radius,p) else canvas.drawRect(r,p)}
        if(l.fill.isNotBlank()) draw(Paint(Paint.ANTI_ALIAS_FLAG).apply {color=faded(color(l.fill),l.opacity)})
        if(l.stroke.isNotBlank() && l.strokeWidth>0) {
            val half=l.strokeWidth/2;r.inset(half,half)
            draw(Paint(Paint.ANTI_ALIAS_FLAG).apply {style=Paint.Style.STROKE;strokeWidth=l.strokeWidth;color=faded(color(l.stroke),l.opacity)})
        }
    }

    private fun text(canvas: Canvas,l: PhotoLayer,b: RectF) {
        if(l.fill.isNotBlank()) canvas.drawRoundRect(b,l.radius,l.radius,Paint(Paint.ANTI_ALIAS_FLAG).apply {color=faded(color(l.fill),l.opacity)})
        val layout=layout(l)
        val lh=lineHeight(l)
        for(i in 0 until layout.lineCount) {
            val top=layout.getLineTop(i).toFloat();val bottom=layout.getLineBottom(i).toFloat()
            val natural=layout.getLineDescent(i)-layout.getLineAscent(i)
            // Move line i so its natural box is centred in a CSS line box of height lh.
            val dy=l.y+i*lh+(lh-natural)/2f-(layout.getLineBaseline(i)+layout.getLineAscent(i))
            canvas.save()
            canvas.translate(l.x,dy)
            canvas.clipRect(-l.size,top,l.w+l.size,bottom)
            layout.draw(canvas)
            canvas.restore()
        }
    }

    private fun picture(canvas: Canvas,l: PhotoLayer,bitmap: Bitmap?) {
        val r=RectF(l.x,l.y,l.x+l.w,l.y+l.h)
        canvas.save()
        if(l.radius>0) canvas.clipPath(Path().apply {addRoundRect(r,l.radius,l.radius,Path.Direction.CW)}) else canvas.clipRect(r)
        if(bitmap==null) {
            canvas.drawRect(r,Paint().apply {shader=LinearGradient(0f,r.top,0f,r.bottom,Color.rgb(48,52,60),Color.rgb(24,26,31),Shader.TileMode.CLAMP)})
            val p=TextPaint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.argb(150,255,255,255);textSize=max(24f,l.w/22);textAlign=Paint.Align.CENTER;typeface=face("inter",600)}
            canvas.drawText("Tap, then Replace photo",r.centerX(),r.centerY(),p)
        } else {
            val sx=l.w/bitmap.width;val sy=l.h/bitmap.height
            val s=if(l.fit) min(sx,sy) else max(sx,sy)*l.zoom.coerceAtLeast(1f)
            val dw=bitmap.width*s;val dh=bitmap.height*s
            val left=if(l.fit) r.centerX()-dw/2 else (r.centerX()-l.fx*dw).within(r.right-dw,r.left)
            val top=if(l.fit) r.centerY()-dh/2 else (r.top+l.h*l.anchorY-l.fy*dh).within(r.bottom-dh,r.top)
            val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {alpha=(l.opacity.coerceIn(0f,1f)*255).roundToInt()}
            if(l.brightness!=0f || l.contrast!=1f || l.saturation!=1f) p.colorFilter=ColorMatrixColorFilter(grade(l))
            canvas.drawBitmap(bitmap,null,RectF(left,top,left+dw,top+dh),p)
        }
        val fade=color(l.fadeColor,Color.BLACK)
        fun tone(a: Float)=Color.argb((a*l.opacity.coerceIn(0f,1f)*255).roundToInt().coerceIn(0,255),Color.red(fade),Color.green(fade),Color.blue(fade))
        if(l.fadeLeft>0f) canvas.drawRect(r,Paint().apply {shader=LinearGradient(r.left,0f,r.left+r.width()*.6f,0f,
            intArrayOf(tone(.85f*l.fadeLeft),tone(.35f*l.fadeLeft),tone(0f)),floatArrayOf(0f,.45f,1f),Shader.TileMode.CLAMP)})
        if(l.fadeBottom>0f) {
            val start=r.bottom-r.height()*l.fadeBottom.coerceAtMost(1f)
            canvas.drawRect(r.left,start,r.right,r.bottom,Paint().apply {shader=LinearGradient(0f,start,0f,r.bottom,
                intArrayOf(tone(0f),tone(.35f),tone(.8f),tone(1f)),floatArrayOf(0f,.35f,.75f,1f),Shader.TileMode.CLAMP)})
        }
        canvas.restore()
    }

    fun grade(l: PhotoLayer): ColorMatrix {
        val c=l.contrast;val t=(1-c)*128f+l.brightness*255f
        return ColorMatrix().apply {
            setSaturation(l.saturation)
            postConcat(ColorMatrix(floatArrayOf(c,0f,0f,0f,t, 0f,c,0f,0f,t, 0f,0f,c,0f,t, 0f,0f,0f,1f,0f)))
        }
    }

    fun export(doc: PhotoDoc,image: (String)->Bitmap?): Bitmap {
        val out=Bitmap.createBitmap(doc.width,doc.height,Bitmap.Config.ARGB_8888)
        draw(Canvas(out),doc,image)
        return out
    }

    data class Focus(val x: Float,val y: Float,val group: Boolean)

    /** Face centre in 0..1 image coordinates with Android's built-in detector (on device, no AI call). */
    fun focus(bitmap: Bitmap): Focus? = runCatching {
        val scale=min(1f,640f/max(bitmap.width,bitmap.height))
        var w=(bitmap.width*scale).roundToInt();if(w%2==1) w-=1
        val h=(bitmap.height*scale).roundToInt()
        val small=Bitmap.createScaledBitmap(bitmap,w,h,true).copy(Bitmap.Config.RGB_565,false)
        val found=arrayOfNulls<FaceDetector.Face>(4)
        val n=FaceDetector(w,h,4).findFaces(small,found)
        small.recycle()
        val face=found.take(n).filterNotNull().maxByOrNull {it.eyesDistance()} ?: return@runCatching null
        val mid=PointF().also {face.getMidPoint(it)}
        val group=found.take(n).filterNotNull().count {it.eyesDistance()>=face.eyesDistance()*.55f}>1
        Focus((mid.x/w).coerceIn(0f,1f),((mid.y+face.eyesDistance()*.4f)/h).coerceIn(0f,1f),group)
    }.getOrNull()
}
