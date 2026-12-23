package com.cutagent.editor.photo

import kotlin.math.min

/** Team sheets and editorial stories share editable primitives. All fitting uses the export renderer's metrics. */
internal class StoryLayout(private val c: PostContent,width: Int,height: Int,private val measure: (PhotoLayer)->Float) {
    private val w=width.toFloat()
    private val h=height.toFloat()
    private val u=min(w,h)/1080f
    private val m=56*u
    private val layers=mutableListOf<PhotoLayer>()
    private val teamSheet=c.layout=="xi" || c.layout=="squad"
    private val quote=c.layout=="quote"
    private val statement=c.layout=="statement"
    private val news=c.layout=="news"
    private val title=c.headline.replace(Regex("[{}]"),"").ifBlank {
        when(c.layout) {"xi" ->"Playing XI";"squad" ->"Squad";"quote" ->c.credit;"statement" ->"Statement";else ->"News"}
    }
    private val accent=if(brightness(c.accent)<.39f) "#FFD072" else c.accent
    private val base=if(brightness(c.base)>.3f) "#091421" else c.base

    private fun brightness(hex: String): Float {
        val rgb=hex.removePrefix("#").toIntOrNull(16) ?: return 0f
        return ((rgb shr 16)*.2126f+(rgb shr 8 and 255)*.7152f+(rgb and 255)*.0722f)/255f
    }

    private fun rule(x: Float,y: Float,width: Float,height: Float,subtle: Boolean=false) {
        layers+=PhotoLayer("rule-"+layers.size,PhotoLayer.RECT,name="Rule",x=x,y=y,w=width,h=height,
            fill=if(subtle) "#38FFFFFF" else accent)
    }

    private fun text(name: String,value: String,x: Float,y: Float,width: Float,maxHeight: Float,
                     size: Float,font: String="inter",weight: Int=600,color: String="#FFFFFF",
                     caps: Boolean=false,tracking: Float=0f,leading: Float=1.17f,center: Boolean=false,
                     group: String=""): Float {
        if(value.isBlank()) return 0f
        var l=PhotoLayer("type-"+layers.size,PhotoLayer.TEXT,name=name,text=value,x=x,y=y,w=width,
            font=font,weight=weight,color=color,size=size*u,lineHeight=leading,caps=caps,spacing=tracking,
            accent=accent,accentItalic=false,group=group)
        var height=measure(l)
        while(height>maxHeight && l.size>4f) {
            l=l.copy(size=l.size*.95f)
            height=measure(l)
        }
        layers+=l.copy(h=height,y=if(center) y+(maxHeight-height)/2 else y)
        return height
    }

    fun build(id: String,p: PhotoAsset?): PhotoDoc {
        // Keep the pitch and the team together in wide images. Portraits on team sheets sit beside the list.
        val side=p!=null && (w>h || (teamSheet && p.aspect<1.2f && h<1.6f*w && c.lineup.size<=12))
        var x=m
        var y=m
        var inner=w-2*m
        if(p!=null) {
            val photoW=if(side) w*(if(teamSheet) .44f else .46f) else w
            val photoH=when {
                side ->h
                teamSheet ->min(h*(if(c.lineup.size>12) .33f else .36f),w/p.aspect)
                news ->h*(if(c.dek.length>130) .43f else .54f)
                quote ->h*(if(c.dek.length>170) .34f else .47f)
                else ->h*.36f
            }
            val px=if(side && teamSheet) w-photoW else 0f
            val fit=p.fitFrame(photoW,photoH)
            layers+=PhotoLayer("lead",PhotoLayer.IMAGE,name="Lead photo",src=p.src,x=px,w=photoW,h=photoH,
                fx=p.fx,fy=p.fy,fit=fit,anchorY=if(photoW/photoH>1.8f) .5f else .4f,fadeColor=base,fadeBottom=if(fit || side) 0f else .14f)
            if(side) {
                if(!teamSheet) x+=photoW
                inner-=photoW
                rule(if(teamSheet) px else photoW,0f,5*u,h)
            } else {
                rule(0f,photoH-5*u,w,5*u)
                y=photoH+m*.64f
            }
        } else rule(0f,0f,w,14*u)

        // A statement reads like a signed letter on warm paper, with a separate masthead.
        if(statement) {
            val edge=if(side) x-m+5*u else 0f
            val start=if(side) 0f else if(p==null) 14*u else y-m*.64f
            layers+=PhotoLayer("paper",PhotoLayer.RECT,name="Paper",x=edge,y=start,w=w-edge,h=h-start,
                fill="#F6F3EB",locked=true)
        }
        val tags=listOf(c.tagLeft,c.tagRight).filter {it.isNotBlank()}.joinToString("   /   ")
        val eyebrow=tags.ifBlank {when {news ->"News";c.layout=="statement" ->"Statement";else ->""}}
        if(eyebrow.isNotEmpty()) {
            y+=text("Context",eyebrow,x,y,inner,65*u,25f,weight=750,color=if(statement) base else accent,caps=true,tracking=.09f)
            y+=20*u
        }
        when {
            teamSheet ->sheet(x,y,inner)
            statement ->letter(x,y,inner)
            else ->article(x,y,inner,p!=null)
        }
        return PhotoDoc(id,title=title,width=w.toInt(),height=h.toInt(),background=base,grain=.025f,
            layers=layers,note=Editorial.note(c))
    }

    private fun sheet(x: Float,top: Float,inner: Float) {
        val available=h-m-top
        val titleH=text("Headline",title,x,top,inner,available*.18f,126f,"anton",400,accent,caps=true,leading=1.09f)
        val start=top+titleH+28*u
        val noteH=if(c.dek.isBlank()) 0f else min(available*.18f,140*u)
        val end=h-m-noteH
        val columns=if(c.lineup.size>12 || (inner>850*u && c.lineup.size>=8 && end-start<820*u)) 2 else 1
        val rows=(c.lineup.size+columns-1)/columns
        val stride=(inner+36*u)/columns
        val colW=stride-36*u
        val rowH=min((end-start)/rows.coerceAtLeast(1),116*u)
        c.lineup.forEachIndexed {i,player ->
            val px=x+(i/rows)*stride
            val py=start+(i%rows)*rowH
            val group="starter-$i"
            val numW=min(colW*.13f,62*u)
            rule(px,py,colW,1.5f*u,true)
            text("Position", (i+1).toString().padStart(2,'0'),px,py,numW,rowH,23f,
                color=accent,center=true,group=group)
            text("Player "+(i+1),player,px+numW,py,colW-numW,rowH*.96f,min(53f,rowH/u*.61f),
                weight=700,leading=1.1f,center=true,group=group)
        }
        if(noteH>0) {
            rule(x,end,inner,3*u)
            text("Team note",c.dek,x,end+12*u,inner,noteH-12*u,29f,weight=550,center=true)
        }
    }

    private fun letter(x: Float,top: Float,inner: Float) {
        rule(x,top,inner,6*u)
        val start=top+38*u
        val creditH=if(c.credit.isBlank()) 0f else 90*u
        val end=h-m-creditH
        val heading=text("Headline",title,x,start,inner,(end-start)*.36f,104f,"dm_serif",400,base,leading=1.08f)
        val y=start+heading+34*u
        text("Detail",c.dek,x,y,inner,end-y,53f,weight=450,color="#273444",leading=1.32f)
        if(creditH>0) {
            rule(x,end,92*u,7*u)
            text("Attribution",c.credit,x,end+16*u,inner,creditH-16*u,36f,
                weight=750,color=base,center=true)
        }
    }

    private fun article(x: Float,top: Float,inner: Float,hasPhoto: Boolean) {
        val creditH=if(c.credit.isBlank()) 0f else min(100*u,(h-top-m)*.17f)
        val available=h-top-m-creditH
        val gap=22*u
        var y=top
        if(quote) {
            val markH=min(140*u,available*.19f)
            text("Quotation mark","“",x,y,inner,markH,180f,"dm_serif",400,accent,leading=1f)
            y+=markH
        } else {
            val cap=if(c.dek.isBlank()) available else available*.59f-gap
            y+=text("Headline",title,x,y,inner,cap,125f,"anton",400,caps=true,leading=1.12f)
            y+=gap
        }
        val end=top+available
        if(c.dek.isNotBlank()) {
            val body=if(quote) c.dek+"”" else c.dek
            text(if(quote) "Quote" else "Detail",body,x,y,inner,end-y,
                if(quote) (if(hasPhoto) 100f else 124f) else 43f,
                if(quote) "dm_serif" else "inter",if(quote) 400 else 500,
                color=if(quote) "#FFFFFF" else "#DBE1E9",leading=if(quote) 1.13f else 1.26f)
        }
        if(creditH>0) {
            if(quote) {
                rule(x,end,inner,creditH)
                text("Attribution",c.credit,x+24*u,end,inner-48*u,creditH,35f,
                    weight=800,color=base,caps=true,tracking=.045f,center=true)
            } else {
                rule(x,end,inner,2*u,true)
                text("Attribution",c.credit,x,end+12*u,inner,creditH-12*u,32f,
                    weight=750,color=accent,caps=true,tracking=.045f,center=true)
            }
        }
    }
}
