package com.cutagent.editor.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Rect
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.SpannableString
import android.text.Spanned
import android.text.style.CharacterStyle
import android.text.style.RelativeSizeSpan
import com.cutagent.editor.model.*
import kotlin.math.*

/** Shared ink bounds for preview hit testing and the exported text bitmap. */
object TitleRaster {
    private const val PAD=6
    private fun padding(title: Title,height: Int)=PAD+ceil((title.decoration.padding+title.decoration.strokeWidth+
        if(title.wordStyle.pattern=="spotlight") title.wordStyle.padding else 0f)*height/720f).toInt()
    fun layout(value: Title,width: Int,height: Int,visibleEnd: Int=Int.MAX_VALUE): StaticLayout {
        val title=value.forRendering()
        val paint=TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color=Color.parseColor(title.color);textSize=title.size*height/720f
            typeface=FontBook.typeface(title.font,title.bold)
            setShadowLayer(3f,0f,2f,Color.BLACK)
        }
        val styled=SpannableString(title.text)
        if(title.wordStyle.pattern=="alternating") CaptionWords.words(title.text).forEachIndexed {index,word ->if(index%2==1) {
            styled.setSpan(RelativeSizeSpan(title.wordStyle.emphasisScale),word.start,word.end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            styled.setSpan(object: CharacterStyle() {
                override fun updateDrawState(paint: TextPaint) {
                    // Preserve the outline color and any typewriter transparency.
                    if(paint.style==Paint.Style.FILL) {val alpha=paint.alpha;paint.color=Color.parseColor(title.wordStyle.secondaryColor);paint.alpha=alpha}
                }
            },word.start,word.end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }}
        val wrap=(width*(title.wrapWidth.takeIf {it>0f} ?: .85f)-2*padding(title,height)).toInt().coerceAtLeast(1)
        val textWidth=if(title.wrapWidth>0f) wrap else ceil(Layout.getDesiredWidth(styled,paint).toDouble()).toInt().coerceIn(1,wrap)
        // Invisible glyphs keep their full layout/centering and the background size.
        // Clear their shadow too, otherwise unrevealed letters leak as dark ghosts.
        if(visibleEnd<title.text.length) styled.setSpan(object: CharacterStyle() {
                override fun updateDrawState(paint: TextPaint) {paint.alpha=0;paint.clearShadowLayer()}
            },visibleEnd.coerceAtLeast(0),styled.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return StaticLayout.Builder.obtain(styled,0,styled.length,paint,textWidth)
            .setAlignment(when(title.alignment) {"left" ->Layout.Alignment.ALIGN_NORMAL;"right" ->Layout.Alignment.ALIGN_OPPOSITE;else ->Layout.Alignment.ALIGN_CENTER})
            .setLineSpacing(0f,FontBook.lineSpacing(title.font)).setIncludePad(true).build()
    }
    /** Selection paths cover the actual shaped word, including wrapping/bidi text.
     * Keep each line separate so a wrapping word never highlights a whole paragraph. */
    internal fun highlightRects(value: Title,layout: StaticLayout,index: Int): List<RectF> {
        val title=value.forRendering()
        if(title.wordStyle.pattern!="spotlight") return emptyList()
        val word=CaptionWords.words(title.text).getOrNull(index) ?:return emptyList()
        val reference=Rect();layout.paint.getTextBounds("Ag",0,2,reference)
        return (layout.getLineForOffset(word.start)..layout.getLineForOffset(word.end-1)).mapNotNull {line ->
            val start=max(word.start,layout.getLineStart(line));val end=min(word.end,layout.getLineEnd(line))
            if(end<=start) null else RectF().also {rect ->
                val path=Path();layout.getSelectionPath(start,end,path);path.computeBounds(rect,true)
                // Android selection paths may extend to the paragraph edge on a
                // wrapped run. Keep word fill inside the laid-out text area.
                if(!rect.intersect(0f,0f,layout.width.toFloat(),layout.height.toFloat())) rect.setEmpty()
                if(!rect.isEmpty) {
                    // Selection line heights include font leading. Use a stable
                    // cap/descender box instead, expanded for accents/emoji ink.
                    val ink=Rect();layout.paint.getTextBounds(title.text,start,end,ink)
                    val baseline=layout.getLineBaseline(line)
                    rect.top=max(0f,(baseline+min(reference.top,ink.top)).toFloat())
                    rect.bottom=min(layout.height.toFloat(),(baseline+max(reference.bottom,ink.bottom)).toFloat())
                }
            }.takeUnless {it.isEmpty}
        }
    }
    fun bitmap(value: Title,output: Output,visibleEnd: Int=Int.MAX_VALUE,
        activeWord: Int=if(value.wordStyle.pattern=="spotlight") 0 else -1): Bitmap {
        val title=value.forRendering()
        val layout=layout(title,output.width,output.height,visibleEnd)
        val pad=padding(title,output.height)
        val w=layout.width+2*pad;val h=layout.height+2*pad
        require(w.toLong()*h*4<=8*1024*1024) {"This title is too large. Use smaller text or split it into shorter titles."}
        return Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888).also {
            Canvas(it).apply {
                val decoration=title.decoration
                if(decoration.background.isNotEmpty()) {
                    val radius=decoration.cornerRadius*output.height/720f
                    val fill=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.parseColor(decoration.background);alpha=(255*decoration.backgroundOpacity).roundToInt()}
                    drawRoundRect(0f,0f,w.toFloat(),h.toFloat(),radius,radius,fill)
                }
                translate(pad.toFloat(),pad.toFloat())
                val wordStyle=title.wordStyle
                if(wordStyle.pattern=="spotlight") {
                    val fill=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.parseColor(wordStyle.highlightColor)}
                    val inset=wordStyle.padding*output.height/720f
                    val radius=wordStyle.cornerRadius*output.height/720f
                    highlightRects(title,layout,activeWord).forEach {rect ->
                        rect.inset(-inset,-inset);drawRoundRect(rect,radius,radius,fill)
                    }
                }
                if(decoration.strokeWidth>0) {
                    val paint=layout.paint;val originalColor=paint.color
                    paint.clearShadowLayer();paint.style=Paint.Style.STROKE;paint.strokeJoin=Paint.Join.ROUND
                    paint.strokeWidth=2*decoration.strokeWidth*output.height/720f;paint.color=Color.parseColor(decoration.strokeColor)
                    layout.draw(this);paint.style=Paint.Style.FILL;paint.color=originalColor
                }
                layout.draw(this)
            }
        }
    }
    fun box(title: Title,canvas: CanvasDimensions,viewWidth: Float,viewHeight: Float): SelectionBox {
        val layout=layout(TextCounters.final(title),canvas.width,canvas.height)
        return SelectionBox(title.x*viewWidth,title.y*viewHeight,
            (layout.width+2*padding(title,canvas.height)).toFloat()/canvas.width*viewWidth*title.stretchX*title.scale,
            (layout.height+2*padding(title,canvas.height)).toFloat()/canvas.height*viewHeight*title.stretchY*title.scale,title.rotation)
    }
}
