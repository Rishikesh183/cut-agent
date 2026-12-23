package com.cutagent.editor.photo

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

val photoJson=Json {ignoreUnknownKeys=true;encodeDefaults=true}

/** One layer of a photo post. Positions and sizes are canvas pixels; the box is (x, y, w, h) before rotation.
 * Text: `w` is the wrap width and `{word}` in the text is drawn in [accent] (italic when [accentItalic]). */
@Serializable data class PhotoLayer(
    val id: String,val kind: String,val name: String="",
    val x: Float=0f,val y: Float=0f,val w: Float=200f,val h: Float=200f,
    val rotation: Float=0f,val opacity: Float=1f,val hidden: Boolean=false,val locked: Boolean=false,val group: String="",
    // image
    val src: String="",val fit: Boolean=false,val anchorY: Float=.4f,val zoom: Float=1f,val fx: Float=.5f,val fy: Float=.35f,
    val brightness: Float=0f,val contrast: Float=1f,val saturation: Float=1f,
    val fadeBottom: Float=0f,val fadeLeft: Float=0f,val fadeColor: String="#000000",
    // text
    val text: String="",val font: String="inter",val weight: Int=400,val size: Float=48f,
    val color: String="#FFFFFF",val accent: String="#E8B04B",val accentItalic: Boolean=true,
    val spacing: Float=0f,val lineHeight: Float=1.1f,val align: String="left",val caps: Boolean=false,
    // shapes, and the plate behind text
    val fill: String="",val stroke: String="",val strokeWidth: Float=0f,val radius: Float=0f,val padding: Float=0f,
) {
    val isText get()=kind==TEXT
    val isImage get()=kind==IMAGE
    val label get()=name.ifBlank {when(kind) {TEXT ->text.replace(Regex("[{}\\n]")," ").trim().take(24).ifBlank {"Text"}
        IMAGE ->"Photo";ELLIPSE ->"Circle";else ->"Shape"}}
    companion object {const val TEXT="text";const val IMAGE="image";const val RECT="rect";const val ELLIPSE="ellipse"}
}

@Serializable data class PhotoDoc(
    val id: String,val title: String="Photo post",val width: Int=1080,val height: Int=1350,
    val background: String="#0B0C0E",val grain: Float=0f,val layers: List<PhotoLayer> =emptyList(),
    val note: String="",val updated: Long=0L,
) {
    fun layer(id: String?)=layers.firstOrNull {it.id==id}
    fun replace(layer: PhotoLayer)=copy(layers=layers.map {if(it.id==layer.id) layer else it})
    fun encode()=photoJson.encodeToString(serializer(),this)
    companion object {
        val ratios=linkedMapOf("4:5" to (1080 to 1350),"1:1" to (1080 to 1080),"9:16" to (1080 to 1920),"16:9" to (1920 to 1080))
        fun decode(text: String)=photoJson.decodeFromString(serializer(),text)
    }
}

/** What the AI (or the creator) fills in; [Editorial] turns it into layers. Field names match POST /photo/plan. */
@Serializable data class PostStat(val value: String="",val label: String="")
/** One unit counted in a ranked row (a title, a win): small league tag over a big year. */
@Serializable data class PostTile(val top: String="",val main: String="")
/** One item of a comparison, top first. Tiles when [value] counts units, else a bar as long as the value. */
@Serializable data class PostRow(val name: String="",val sub: String="",val value: String="",
                                 val tiles: List<PostTile> =emptyList(),val color: String="")
@Serializable data class PostContent(
    val tagLeft: String="",val tagRight: String="",val headline: String="",val name: String="",
    val hero: String="",val heroLabel: String="",val stats: List<PostStat> =emptyList(),val balls: List<String> =emptyList(),
    val footerLeft: String="",val footerRight: String="",val players: List<String> =emptyList(),
    val accent: String="#E8B04B",val base: String="#0B0C0E",val working: String="",val cached: Boolean=false,
    val message: String="",val dek: String="",val unit: String="",val rows: List<PostRow> =emptyList(),
    val layout: String="",val lineup: List<String> =emptyList(),val credit: String="",val photoBrief: String="",
    val reviewed: Boolean=false,val leadPhoto: Int=0,val focusX: Int=50,val focusY: Int=35,val showFull: Boolean=false,
) {
    /** Two or more items compared: each gets its own row (the gap shows), not one huge number over a footer. */
    val ranked get()=rows.size>=2
    companion object {
        /** Placeholder copy for "template without AI": every element shows, so the creator only retypes. */
        val sample=PostContent("EVENT · 2026","CONTEXT","The {headline.}","Player Name","4/8","Hero number",
            listOf(PostStat("2.00","Economy"),PostStat("18","Dots"),PostStat("1","Maidens")),
            listOf("0","1","W","0","4","0"),"4 – 1 – 8 – 1","Overs · Maidens · Runs · Wickets")
    }
}

/** A picked photo with the point to keep in frame (face centre when found, else upper middle). */
data class PhotoAsset(val src: String,val fx: Float=.5f,val fy: Float=.33f,val aspect: Float=1f,val full: Boolean=false) {
    fun fitFrame(w: Float,h: Float)=full || w/h/aspect !in .48f..2.1f
}

/** The creator's default look: magazine sports-editorial (near-black base, one jersey accent, DM Serif headline with
 * one italic accent word, huge Anton number, Inter labels, thin-line stat grid, ball circles, tiny footer).
 * Built bottom-up so nothing collides whatever is missing; `measure` returns a text layer's real height. */
object Editorial {
    const val WHITE="#FFFFFF"
    fun estimate(l: PhotoLayer): Float {
        val perLine=(l.w/(l.size*(.52f+l.spacing))).coerceAtLeast(1f)
        val lines=l.text.split('\n').sumOf {kotlin.math.ceil(it.length.coerceAtLeast(1)/perLine).toInt()}
        return lines*l.size*l.lineHeight
    }

    fun build(c: PostContent,photos: List<PhotoAsset>,width: Int=1080,height: Int=1350,id: String="post",
              measure: (PhotoLayer)->Float=::estimate): PhotoDoc {
        if(c.ranked) return Ranked.build(c,photos,width,height,id,measure)
        val lead=if(c.reviewed) photos.getOrNull(c.leadPhoto-1)?.copy(
            fx=c.focusX.coerceIn(0,100)/100f,fy=c.focusY.coerceIn(0,100)/100f,full=c.showFull)
            else photos.firstOrNull()
        val story=c.layout in listOf("xi","squad","news","statement","quote")
        if(story || c.reviewed || (photos.isEmpty() && c.layout=="hero")) {
            val doc=if(story) StoryLayout(c,width,height,measure).build(id,lead)
                else hero(c.copy(players=emptyList()),listOfNotNull(lead),width,height,id,measure)
            // Retain every pick for manual editing without placing alternative shots under the main caption.
            val extras=photos.filter {it.src!=lead?.src}.mapIndexed {i,p ->
                PhotoLayer("alt-$i",PhotoLayer.IMAGE,name="Alternate photo "+(i+1),src=p.src,fx=p.fx,fy=p.fy,
                    w=width.toFloat(),h=height*.5f,fit=true,hidden=true)
            }
            return doc.copy(layers=doc.layers.filterNot {it.isImage && it.src.isBlank()}+extras)
        }
        return hero(c,photos,width,height,id,measure)
    }

    private fun hero(c: PostContent,photos: List<PhotoAsset>,width: Int,height: Int,id: String,
                     measure: (PhotoLayer)->Float): PhotoDoc {
        val u=minOf(width,height)/1080f
        val m=48*u
        val base=c.base
        val accent=c.accent
        var n=0
        fun next(prefix: String)="$prefix-${++n}"
        val out=mutableListOf<PhotoLayer>()
        fun label(text: String,x: Float,y: Float,w: Float,size: Float=13f,align: String="left",opacity: Float=.55f,
                  spacing: Float=.3f,group: String="")=PhotoLayer(next("t"),PhotoLayer.TEXT,x=x,y=y,w=w,text=text,font="inter",
            weight=600,size=size*u,spacing=spacing,lineHeight=1.2f,align=align,caps=true,opacity=opacity,group=group).let {it.copy(h=measure(it))}

        // Photos: top ~65%, full bleed; several players sit side by side with 3px gaps, the top player widest.
        val photoH=(height*.65f).roundToInt().toFloat()
        val shares=when(photos.size.coerceIn(1,3)) {1 ->listOf(1f);2 ->listOf(.6f,.4f);else ->listOf(.5f,.25f,.25f)}
        val gap=3*u
        var px=0f
        shares.forEachIndexed {i,share ->
            val w=if(i==shares.lastIndex) width-px else (width-gap*(shares.size-1))*share
            val p=photos.getOrNull(i)
            out+=PhotoLayer(next("img"),PhotoLayer.IMAGE,name=if(i==0) "Main photo" else "Photo ${i+1}",x=px,y=0f,w=w,h=photoH,
                src=p?.src.orEmpty(),fx=p?.fx ?: .5f,fy=p?.fy ?: .33f,fit=p?.fitFrame(w,photoH)==true,contrast=1.06f,saturation=.88f,
                fadeBottom=.42f,fadeLeft=if(i==0) .6f else 0f,fadeColor=base)
            px+=w+gap
        }
        val panelNames=c.players.drop(1).take(shares.size-1)
        var nx=0f
        shares.forEachIndexed {i,share ->
            val w=if(i==shares.lastIndex) width-nx else (width-gap*(shares.size-1))*share
            if(i>0) panelNames.getOrNull(i-1)?.let {out+=label(it,nx+24*u,photoH*.5f,w-48*u,size=12f,opacity=.8f)}
            nx+=w+gap
        }

        // Corner tags.
        if(c.tagLeft.isNotBlank()) out+=label(c.tagLeft,m,m,width/2f-m)
        if(c.tagRight.isNotBlank()) out+=label(c.tagRight,width/2f,m,width/2f-m,align="right")

        // Bottom-up: footer, balls, stats, hero label, hero, name, headline.
        var y=height-m
        if(c.footerLeft.isNotBlank() || c.footerRight.isNotBlank()) {
            val left=label(c.footerLeft,m,0f,width*.45f,size=11f,opacity=.45f,spacing=.25f,group="footer")
            val right=label(c.footerRight,width*.45f,0f,width*.55f-m,size=11f,align="right",opacity=.45f,spacing=.25f,group="footer")
            val fh=maxOf(left.h,right.h)
            y-=fh
            if(c.footerLeft.isNotBlank()) out+=left.copy(y=y)
            if(c.footerRight.isNotBlank()) out+=right.copy(y=y)
            y-=34*u
        }
        if(c.balls.isNotEmpty()) {
            val d=46*u;val step=d+12*u
            y-=d
            c.balls.take(12).forEachIndexed {i,ball ->
                val x=m+i*step
                val wicket=ball.equals("W",true)
                val dot=ball=="0"
                out+=PhotoLayer(next("ball"),PhotoLayer.ELLIPSE,name="Ball ${i+1}",x=x,y=y,w=d,h=d,group="balls",
                    fill=when {wicket ->accent;dot ->"";else ->"#1AFFFFFF"},stroke=if(dot) "#59FFFFFF" else "",strokeWidth=if(dot) 1.5f*u else 0f)
                if(!dot) out+=PhotoLayer(next("t"),PhotoLayer.TEXT,x=x,w=d,text=ball,font="inter",weight=if(wicket) 800 else 600,
                    size=(if(ball.length>1) 14f else 18f)*u,lineHeight=1f,align="center",group="balls").let {
                    val h=measure(it);it.copy(y=y+(d-h)/2f,h=h)}
            }
            val cap=label("Ball by ball",m,0f,width-2*m,size=12f,group="balls")
            y-=10*u+cap.h
            out+=cap.copy(y=y)
            y-=40*u
        }
        if(c.stats.isNotEmpty()) {
            val stats=c.stats.take(4)
            val col=(width-2*m)/stats.size
            val cells=stats.mapIndexed {i,s ->
                val x=m+i*col+if(i==0) 0f else 22*u
                val v=PhotoLayer(next("t"),PhotoLayer.TEXT,x=x,w=col-22*u,text=s.value,font="anton",size=60*u,spacing=.01f,
                    lineHeight=.95f,group="stats").let {it.copy(h=measure(it))}
                v to label(s.label,x,0f,col-22*u,size=12f,group="stats")
            }
            val ch=cells.maxOf {(v,l) ->v.h+8*u+l.h}
            val top=y-ch-22*u
            out+=PhotoLayer(next("line"),PhotoLayer.RECT,name="Stats line",x=m,y=top,w=width-2*m,h=maxOf(1f,u),fill=WHITE,opacity=.22f,group="stats")
            for(i in 1 until stats.size) out+=PhotoLayer(next("line"),PhotoLayer.RECT,name="Stats divider",x=m+i*col,y=top,
                w=maxOf(1f,u),h=ch+22*u,fill=WHITE,opacity=.22f,group="stats")
            cells.forEach {(v,l) ->out+=v.copy(y=top+22*u);out+=l.copy(y=top+22*u+v.h+8*u)}
            y=top-38*u
        }
        if(c.heroLabel.isNotBlank()) {
            val l=label(c.heroLabel,m,0f,width-2*m,size=13f)
            y-=l.h;out+=l.copy(y=y);y-=6*u
        }
        if(c.hero.isNotBlank()) {
            val text=c.hero.replace("/","{/}")
            val hero=PhotoLayer(next("t"),PhotoLayer.TEXT,name="Hero number",x=m-6*u,w=width-2*m,text=text,font="anton",
                size=(if(c.hero.length<=4) 270f else 200f)*u,spacing=-.02f,lineHeight=.92f,accent=accent,accentItalic=false)
            val h=measure(hero)
            y-=h;out+=hero.copy(y=y,h=h);y-=4*u
        }
        if(c.name.isNotBlank()) {
            val l=label(c.name,m,0f,width-2*m,size=15f,opacity=.85f,spacing=.38f)
            y-=l.h;out+=l.copy(y=y,name="Player name");y-=14*u
        }
        if(c.headline.isNotBlank()) {
            val l=PhotoLayer(next("t"),PhotoLayer.TEXT,name="Headline",x=m,w=width*.66f,text=c.headline,font="dm_serif",
                size=96*u,lineHeight=1.0f,spacing=-.01f,accent=accent).let {it.copy(h=measure(it))}
            y-=l.h;out+=l.copy(y=maxOf(y,m+40*u))
        }
        // Text over the picture must not sit under the tags; images first, then shapes and text in reading order.
        val images=out.filter {it.isImage}
        return PhotoDoc(id,title=c.headline.replace(Regex("[{}]"),"").ifBlank {c.name.ifBlank {"Photo post"}},
            width=width,height=height,background=base,grain=.07f,layers=images+out.filterNot {it.isImage},note=note(c))
    }

    fun note(c: PostContent)=listOf(c.message,c.working,c.photoBrief).filter {it.isNotBlank()}.joinToString("\n")
}

/** Comparison post: headline and dek on top, then one row per item, ranked (rank, name, what it is made of, one
 * tile per unit in the item's team colour, its number on the right), key and date in the footer. Photos stay in the
 * doc but hidden: a comparison reads better on the plain base, and the creator can show one again. Everything is
 * scaled down together until the rows fit between the header and the footer. */
object Ranked {
    private fun light(hex: String): Boolean {
        val v=hex.removePrefix("#").takeLast(6).toLongOrNull(16) ?: return false
        val r=(v shr 16 and 255)/255.0;val g=(v shr 8 and 255)/255.0;val b=(v and 255)/255.0
        return .2126*r+.7152*g+.0722*b>.55
    }

    fun build(c: PostContent,photos: List<PhotoAsset>,width: Int,height: Int,id: String,measure: (PhotoLayer)->Float): PhotoDoc {
        val u=width/1080f
        val m=48*u
        val inner=width-2*m
        var n=0
        fun next(prefix: String)="$prefix-${++n}"
        fun text(t: String,x: Float,w: Float,size: Float,font: String="inter",weight: Int=400,align: String="left",
                 caps: Boolean=false,spacing: Float=0f,opacity: Float=1f,lineHeight: Float=1.2f,color: String=Editorial.WHITE,
                 group: String="",name: String="")=PhotoLayer(next("t"),PhotoLayer.TEXT,name=name,x=x,w=w,text=t,font=font,
            weight=weight,size=size,align=align,caps=caps,spacing=spacing,opacity=opacity,lineHeight=lineHeight,color=color,
            accent=c.accent,group=group).let {it.copy(h=measure(it))}
        fun tag(t: String,x: Float,w: Float,size: Float=13f,align: String="left",opacity: Float=.55f,group: String="",
                color: String=Editorial.WHITE)=text(t,x,w,size*u,weight=600,align=align,caps=true,spacing=.3f,opacity=opacity,
            color=color,group=group)
        fun line(y: Float,group: String="")=PhotoLayer(next("line"),PhotoLayer.RECT,name="Divider",x=m,y=y,w=inner,
            h=maxOf(1f,u),fill=Editorial.WHITE,opacity=.14f,group=group)

        val out=mutableListOf<PhotoLayer>()
        out+=photos.take(3).mapIndexed {i,p ->PhotoLayer(next("img"),PhotoLayer.IMAGE,name="Photo ${i+1} (hidden)",x=0f,y=0f,
            w=width.toFloat(),h=height*.4f,src=p.src,fx=p.fx,fy=p.fy,hidden=true,opacity=.35f,fadeBottom=.6f,fadeColor=c.base)}

        // Header, top-down: tags, headline, dek, divider.
        var y=m
        if(c.tagLeft.isNotBlank()) out+=tag(c.tagLeft,m,inner*.6f).copy(y=y)
        if(c.tagRight.isNotBlank()) out+=tag(c.tagRight,width*.5f,inner-width*.5f+m,align="right",opacity=.9f,
            color=c.accent).copy(y=y)
        y+=62*u
        if(c.headline.isNotBlank()) {
            val h=text(c.headline,m,inner,104*u,font="dm_serif",lineHeight=1.0f,spacing=-.01f,name="Headline")
            out+=h.copy(y=y);y+=h.h+22*u
        }
        if(c.dek.isNotBlank()) {
            val d=text(c.dek,m,inner*.6f,21*u,opacity=.7f,lineHeight=1.35f,name="Dek")
            out+=d.copy(y=y);y+=d.h+26*u
        }
        out+=line(y)
        val top=y

        // Footer, bottom-up.
        var bottom=height-m
        if(c.footerLeft.isNotBlank() || c.footerRight.isNotBlank()) {
            val l=tag(c.footerLeft,m,inner*.5f,size=11f,opacity=.45f,group="footer")
            val r=tag(c.footerRight,width*.5f,inner*.5f,size=11f,align="right",opacity=.45f,group="footer")
            bottom-=maxOf(l.h,r.h)
            if(c.footerLeft.isNotBlank()) out+=l.copy(y=bottom)
            if(c.footerRight.isNotBlank()) out+=r.copy(y=bottom)
            bottom-=40*u
        }

        val rows=c.rows.take(6)
        val max=rows.mapNotNull {it.value.replace(",","").toFloatOrNull()}.maxOrNull()?.takeIf {it>0f}
        fun layout(s: Float): List<PhotoLayer> {
            val res=mutableListOf<PhotoLayer>()
            var ry=top
            rows.forEachIndexed {i,row ->
                val g="row-${i+1}"
                val color=row.color.ifBlank {c.accent}
                if(i>0) res+=line(ry,g)
                ry+=30*u*s
                // Number block on the right; the name block sits level with its foot.
                val numW=240*u
                val num=row.value.takeIf {it.isNotBlank()}?.let {text(it,width-m-numW,numW,150*u*s,font="anton",align="right",
                    lineHeight=.9f,group=g,name="${row.name} number")}
                val unit=if(num!=null && c.unit.isNotBlank()) tag(c.unit,width-m-numW,numW,size=11f*s.coerceAtLeast(.8f),
                    align="right",opacity=.6f,group=g) else null
                val numH=(num?.h ?: 0f)+(unit?.let {it.h+6*u} ?: 0f)
                val rank=text("%02d".format(i+1),m,60*u,30*u*s,font="anton",color=c.accent,lineHeight=1f,group=g)
                val nameX=m+52*u*s
                val name=text(row.name,nameX,inner-numW-(nameX-m)-16*u,62*u*s,font="dm_serif",lineHeight=1.05f,group=g,name=row.name)
                val sub=row.sub.takeIf {it.isNotBlank()}?.let {tag(it,nameX+4*u,name.w,size=13f*s.coerceAtLeast(.8f),group=g)}
                val nameH=name.h+(sub?.let {it.h+10*u*s} ?: 0f)
                val blockH=maxOf(numH,nameH)
                num?.let {res+=it.copy(y=ry)}
                unit?.let {res+=it.copy(y=ry+(num?.h ?: 0f)+6*u)}
                val ny=ry+blockH-nameH
                res+=name.copy(y=ny)
                res+=rank.copy(y=ny+(name.h-rank.h)*.62f)
                sub?.let {res+=it.copy(y=ny+name.h+10*u*s)}
                ry+=blockH+20*u*s
                if(row.tiles.isNotEmpty()) {
                    val tw=68*u*s;val th=58*u*s;val gap=8*u*s
                    val perLine=((inner+gap)/(tw+gap)).toInt().coerceAtLeast(1)
                    val lt=light(color)
                    row.tiles.forEachIndexed {k,t ->
                        val x=m+(k%perLine)*(tw+gap);val ty=ry+(k/perLine)*(th+gap)
                        // Light team colours (CSK yellow) become outlined tiles: no small dark text on a yellow plate.
                        res+=PhotoLayer(next("tile"),PhotoLayer.RECT,name="${row.name} tile ${k+1}",x=x,y=ty,w=tw,h=th,
                            radius=2*u,group=g,fill=if(lt) "#2E"+color.removePrefix("#").takeLast(6) else color,
                            stroke=if(lt) color else "",strokeWidth=if(lt) 1.5f*u else 0f)
                        val ink=if(lt) color else Editorial.WHITE
                        if(t.top.isNotBlank()) res+=tag(t.top,x+7*u*s,tw-10*u*s,size=9.5f*s.coerceAtLeast(.85f),
                            opacity=.85f,group=g,color=ink).copy(y=ty+6*u*s)
                        if(t.main.isNotBlank()) {
                            val mt=text(t.main,x+6*u*s,tw-8*u*s,30*u*s,font="anton",lineHeight=1f,color=ink,group=g)
                            res+=mt.copy(y=ty+th-mt.h-6*u*s)
                        }
                    }
                    val lines=(row.tiles.size+perLine-1)/perLine
                    ry+=lines*th+(lines-1)*gap
                } else {
                    val v=row.value.replace(",","").toFloatOrNull()
                    if(v!=null && max!=null && v>0f) {
                        val bh=18*u*s
                        res+=PhotoLayer(next("bar"),PhotoLayer.RECT,name="${row.name} bar",x=m,y=ry,w=maxOf(bh,inner*v/max),
                            h=bh,radius=2*u,fill=color,group=g)
                        ry+=bh
                    }
                }
                ry+=30*u*s
            }
            return res
        }
        // Largest scale whose rows end above the footer; rows share the spare height so there is no dead zone.
        var s=1.4f
        var body=layout(s)
        fun end(l: List<PhotoLayer>)=l.maxOfOrNull {it.y+it.h} ?: top
        while(s>.5f && end(body)>bottom) {s-=.05f;body=layout(s)}
        val spare=(bottom-end(body)).coerceAtLeast(0f)
        if(rows.size>1 && spare>0f) {
            val step=spare/rows.size
            body=body.map {l ->
                val i=l.group.removePrefix("row-").toIntOrNull() ?: 1
                l.copy(y=l.y+step*(i-1)+step/2f)
            }
        }
        out+=body
        val images=out.filter {it.isImage}
        return PhotoDoc(id,title=c.headline.replace(Regex("[{}]"),"").ifBlank {"Ranking"},width=width,height=height,
            background=c.base,grain=.07f,layers=images+out.filterNot {it.isImage},note=Editorial.note(c))
    }
}
