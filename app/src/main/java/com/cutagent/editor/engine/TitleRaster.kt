package com.cutagent.editor.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Rect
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
    /** Hard shadow offset and glow radius, in 720-high canvas units. */
    private const val HARD_DX=2.5f
    private const val HARD_DY=4.5f
    private const val GLOW_RADIUS=14f
    /** Extra plate around each line in "lines" background mode, as a share of the font size. */
    private const val LINE_PLATE=.2f

    private fun shadowExtent(decoration: TextDecoration)=when(decoration.shadow) {"hard" ->HARD_DY+1f;"glow" ->GLOW_RADIUS*1.2f;else ->0f}
    private fun linePlate(title: Title)=if(title.decoration.background.isNotEmpty() && title.decoration.backgroundMode=="lines") title.size*LINE_PLATE else 0f
    /** Room for the spoken word drawn larger than its slot; constant for a title so its texture never resizes. */
    private fun popPad(title: Title,layout: StaticLayout): Int {
        if(!CaptionWords.pops(title.wordStyle)) return 0
        val text=title.forRendering().text
        val widest=CaptionWords.words(text).maxOfOrNull {layout.paint.measureText(text,it.start,it.end)} ?: 0f
        return ceil((title.wordStyle.emphasisScale-1f)/2f*max(widest,layout.paint.textSize*1.2f)).toInt()
    }
    private fun basePad(title: Title,height: Int)=PAD+ceil((title.decoration.padding+title.decoration.strokeWidth+shadowExtent(title.decoration)+linePlate(title)+
        when(title.wordStyle.pattern) {
            "spotlight","paper_mark" ->title.wordStyle.padding
            "soft_rise" ->title.size*.18f
            else ->0f
        })*height/720f).toInt()
    private fun padding(title: Title,height: Int,layout: StaticLayout)=basePad(title,height)+popPad(title,layout)

    /** Per-word color and transparency; stroke passes keep their outline color. */
    private class WordInk(private val color: Int?,private val alpha: Float): CharacterStyle() {
        override fun updateDrawState(paint: TextPaint) {
            if(color!=null && paint.style==Paint.Style.FILL) {val a=paint.alpha;paint.color=color;paint.alpha=a}
            // Dimmed words drop their shadow too: a full-strength shadow under faded letters reads as smudge.
            if(alpha<1f) {paint.alpha=(paint.alpha*alpha).roundToInt();paint.clearShadowLayer()}
        }
    }

    fun layout(value: Title,width: Int,height: Int,visibleEnd: Int=Int.MAX_VALUE,activeWord: Int=-1): StaticLayout {
        val title=value.forRendering()
        val paint=TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color=Color.parseColor(title.color);textSize=title.size*height/720f
            typeface=FontBook.typeface(title.font,title.bold)
            // The original soft drop shadow. Hard and glow shadows are applied per pass in bitmap().
            if(title.decoration.shadow=="soft") setShadowLayer(3f,0f,2f,Color.parseColor(title.decoration.shadowColor))
        }
        val styled=SpannableString(title.text)
        val style=title.wordStyle
        if(style.pattern=="alternating") CaptionWords.words(title.text).forEachIndexed {index,word ->if(index%2==1) {
            styled.setSpan(RelativeSizeSpan(style.emphasisScale),word.start,word.end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            styled.setSpan(object: CharacterStyle() {
                override fun updateDrawState(paint: TextPaint) {
                    // Preserve the outline color and any typewriter transparency.
                    if(paint.style==Paint.Style.FILL) {val alpha=paint.alpha;paint.color=Color.parseColor(style.secondaryColor);paint.alpha=alpha}
                }
            },word.start,word.end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }}
        else if(CaptionWords.timed(style.pattern) && style.pattern!="spotlight") CaptionWords.words(title.text).forEachIndexed {index,word ->
            val look=CaptionWords.look(style,index,activeWord,
                if(style.pattern=="gold_focus") CaptionWords.mark(title.text) else -1)
            // A popped word is drawn separately at its larger size; its laid-out slot stays empty.
            val popped=index==activeWord && CaptionWords.pops(style)
            if(look.color!=null || look.alpha<1f || popped) styled.setSpan(WordInk(look.color?.let(Color::parseColor),if(popped) 0f else look.alpha),
                word.start,word.end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val wrap=(width*(title.wrapWidth.takeIf {it>0f} ?: .85f)-2*basePad(title,height)).toInt().coerceAtLeast(1)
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

    /** Vertical ink band of a line: cap height to baseline, grown for any accents or descenders on that line.
     * One band per line keeps every word box on the line the same height and centered on the letters. */
    private fun inkBand(text: String,layout: StaticLayout,line: Int): Pair<Float,Float> {
        val cap=Rect();layout.paint.getTextBounds("H",0,1,cap)
        val start=layout.getLineStart(line);val end=max(start,layout.getLineVisibleEnd(line))
        val ink=Rect();if(end>start) layout.paint.getTextBounds(text,start,end,ink)
        val baseline=layout.getLineBaseline(line).toFloat()
        return baseline+min(cap.top,ink.top) to baseline+max(cap.bottom,ink.bottom)
    }

    /** Selection paths cover the actual shaped word, including wrapping/bidi text.
     * Keep each line separate so a wrapping word never highlights a whole paragraph. */
    internal fun highlightRects(value: Title,layout: StaticLayout,index: Int): List<RectF> {
        val title=value.forRendering()
        if(title.wordStyle.pattern !in setOf("spotlight","paper_mark")) return emptyList()
        val word=CaptionWords.words(title.text).getOrNull(index) ?:return emptyList()
        return (layout.getLineForOffset(word.start)..layout.getLineForOffset(word.end-1)).mapNotNull {line ->
            val start=max(word.start,layout.getLineStart(line));val end=min(word.end,layout.getLineEnd(line))
            if(end<=start) null else RectF().also {rect ->
                val path=Path();layout.getSelectionPath(start,end,path);path.computeBounds(rect,true)
                // Android selection paths may extend to the paragraph edge on a
                // wrapped run. Keep word fill inside the laid-out text area.
                if(!rect.intersect(0f,0f,layout.width.toFloat(),layout.height.toFloat())) rect.setEmpty()
                if(!rect.isEmpty) {
                    // Selection line heights include font leading, and a fixed "Ag" reference sat ALL CAPS words
                    // high in their box. Center the box on the line's real ink instead.
                    val (top,bottom)=inkBand(title.text,layout,line)
                    rect.top=max(0f,top);rect.bottom=min(layout.height.toFloat(),bottom)
                }
            }.takeUnless {it.isEmpty}
        }
    }

    private fun shadowPaint(paint: TextPaint,decoration: TextDecoration,unit: Float) {
        val color=Color.parseColor(decoration.shadowColor)
        when(decoration.shadow) {
            "hard" ->paint.setShadowLayer(max(.5f,.6f*unit),HARD_DX*unit,HARD_DY*unit,color)
            "glow" ->paint.setShadowLayer(GLOW_RADIUS*unit,0f,0f,color)
        }
    }

    fun bitmap(value: Title,output: Output,visibleEnd: Int=Int.MAX_VALUE,
        activeWord: Int=if(CaptionWords.timed(value.wordStyle.pattern)) 0 else -1,phase: Int=6): Bitmap {
        val title=value.forRendering()
        val layout=layout(title,output.width,output.height,visibleEnd,activeWord)
        val pop=popPad(title,layout)
        val pad=basePad(title,output.height)+pop
        val w=layout.width+2*pad;val h=layout.height+2*pad
        require(w.toLong()*h*4<=8*1024*1024) {"This title is too large. Use smaller text or split it into shorter titles."}
        val unit=output.height/720f
        return Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888).also {
            Canvas(it).apply {
                val decoration=title.decoration
                if(decoration.background.isNotEmpty()) {
                    val radius=decoration.cornerRadius*unit
                    val fill=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.parseColor(decoration.background);alpha=(255*decoration.backgroundOpacity).roundToInt()}
                    if(decoration.backgroundMode=="lines") {
                        // One plate per line, merged so overlapping plates never double their opacity.
                        val grow=decoration.padding*unit+title.size*LINE_PLATE*unit
                        val plates=Path()
                        for(line in 0 until layout.lineCount) {
                            if(layout.getLineVisibleEnd(line)<=layout.getLineStart(line)) continue
                            val (top,bottom)=inkBand(title.text,layout,line)
                            plates.op(Path().apply {addRoundRect(pad+layout.getLineLeft(line)-grow,pad+top-grow,pad+layout.getLineRight(line)+grow,pad+bottom+grow,
                                radius,radius,Path.Direction.CW)},Path.Op.UNION)
                        }
                        drawPath(plates,fill)
                    } else drawRoundRect(pop.toFloat(),pop.toFloat(),(w-pop).toFloat(),(h-pop).toFloat(),radius,radius,fill)
                }
                translate(pad.toFloat(),pad.toFloat())
                val wordStyle=title.wordStyle
                if(wordStyle.pattern=="spotlight" || wordStyle.pattern=="paper_mark") {
                    val target=if(wordStyle.pattern=="paper_mark") CaptionWords.mark(title.text) else activeWord
                    val fill=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.parseColor(wordStyle.highlightColor)}
                    val inset=wordStyle.padding*unit
                    val radius=wordStyle.cornerRadius*unit
                    if(target in 0..activeWord && (CaptionWords.words(title.text).getOrNull(target)?.start ?: Int.MAX_VALUE)<visibleEnd) {
                        highlightRects(title,layout,target).forEach {rect ->
                            rect.inset(-inset,-inset);drawRoundRect(rect,radius,radius,fill)
                        }
                    }
                }
                val paint=layout.paint
                val outerShadow=decoration.shadow in listOf("hard","glow")
                // Glow is drawn twice so the halo reads at phone size.
                val outerPasses=if(decoration.shadow=="glow") 2 else 1
                fun strokePass(draw: ()->Unit) {
                    if(decoration.strokeWidth<=0) return
                    val originalColor=paint.color
                    paint.clearShadowLayer();if(outerShadow) shadowPaint(paint,decoration,unit)
                    paint.style=Paint.Style.STROKE;paint.strokeJoin=Paint.Join.ROUND
                    paint.strokeWidth=2*decoration.strokeWidth*unit;paint.color=Color.parseColor(decoration.strokeColor)
                    repeat(if(outerShadow) outerPasses else 1) {draw()}
                    paint.style=Paint.Style.FILL;paint.color=originalColor;paint.clearShadowLayer()
                }
                fun fillPass(draw: ()->Unit) {
                    // Soft keeps its original rule: an outlined title has no soft shadow.
                    if(decoration.shadow=="soft" && decoration.strokeWidth<=0) paint.setShadowLayer(3f,0f,2f,Color.parseColor(decoration.shadowColor))
                    else if(outerShadow && decoration.strokeWidth<=0) shadowPaint(paint,decoration,unit) else paint.clearShadowLayer()
                    repeat(if(outerShadow && decoration.strokeWidth<=0) outerPasses else 1) {draw()}
                }
                strokePass {layout.draw(this)}
                fillPass {layout.draw(this)}
                // The spoken word, drawn larger around its own center so the line never reflows.
                val word=CaptionWords.words(title.text).getOrNull(activeWord)
                if(word!=null && CaptionWords.pops(wordStyle) && word.start<visibleEnd) {
                    val look=CaptionWords.look(wordStyle,activeWord,activeWord)
                    val cap=Rect();paint.getTextBounds("H",0,1,cap)
                    val baseColor=paint.color
                    for(line in layout.getLineForOffset(word.start)..layout.getLineForOffset(word.end-1)) {
                        val start=max(word.start,layout.getLineStart(line));val end=min(word.end,layout.getLineVisibleEnd(line))
                        if(end<=start) continue
                        val x=layout.getPrimaryHorizontal(start);val baseline=layout.getLineBaseline(line).toFloat()
                        val width=paint.measureText(title.text,start,end)
                        val cx=x+width/2;val cy=baseline+cap.top/2f
                        // Long words grow less, so the popped word never runs into its neighbors: each side may
                        // take at most 40% of a word space.
                        val bounce=when(wordStyle.pattern) {
                            "punch" ->floatArrayOf(.80f,1.02f,1.14f,1.09f,1.025f,.985f,1f)[phase]
                            else ->look.scale
                        }
                        val grow=min(bounce,1f+.8f*paint.measureText(" ")/width.coerceAtLeast(1f))
                        if(wordStyle.pattern=="soft_rise" && phase<6) {
                            val progress=phase/6f
                            saveLayerAlpha(null,(255*progress).roundToInt())
                            translate(0f,paint.textSize*.18f*(1-progress)*(1-progress))
                        } else save()
                        scale(grow,grow,cx,cy)
                        strokePass {drawText(title.text,start,end,x,baseline,paint)}
                        paint.color=look.color?.let(Color::parseColor) ?: baseColor
                        fillPass {drawText(title.text,start,end,x,baseline,paint)}
                        paint.color=baseColor
                        restore()
                    }
                }
            }
        }
    }
    fun box(title: Title,canvas: CanvasDimensions,viewWidth: Float,viewHeight: Float): SelectionBox {
        val final=TextCounters.final(title)
        val layout=layout(final,canvas.width,canvas.height)
        val pad=padding(final.forRendering(),canvas.height,layout)
        return SelectionBox(title.x*viewWidth,title.y*viewHeight,
            (layout.width+2*pad).toFloat()/canvas.width*viewWidth*title.stretchX*title.scale,
            (layout.height+2*pad).toFloat()/canvas.height*viewHeight*title.stretchY*title.scale,title.rotation)
    }
}
