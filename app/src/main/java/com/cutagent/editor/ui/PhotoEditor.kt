package com.cutagent.editor.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.cutagent.editor.data.FontLibrary
import com.cutagent.editor.model.TextStyle
import com.cutagent.editor.motion.MotionClient
import com.cutagent.editor.motion.MotionController
import com.cutagent.editor.photo.*
import kotlinx.coroutines.*
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private val SWATCHES=listOf("#FFFFFF","#0B0C0E","#000000","#E8B04B","#D4A017","#F9CD05","#FF9933","#F26522",
    "#ED1B24","#EA1A85","#1F6FEB","#00AEEF","#2FBF71","#0F0A1F","#07121F")

/** Entry: AI edit from a story/stats + photos, the editorial template without AI, a blank canvas, or a recent post. */
@Composable internal fun PhotoStudio(close: ()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val motion=remember {MotionController(context.applicationContext,scope,"photo-post")}
    LaunchedEffect(Unit) {PhotoRender.prepare(context);FontLibrary.load(context)}
    var open by remember {mutableStateOf<PhotoDoc?>(null)}
    var settings by rememberSaveable {mutableStateOf(false)}
    var story by rememberSaveable {mutableStateOf("")}
    var ratio by rememberSaveable {mutableStateOf("4:5")}
    var picked by remember {mutableStateOf<List<Uri>>(emptyList())}
    var review by remember {mutableStateOf(false)}
    var working by remember {mutableStateOf("")}
    var problem by remember {mutableStateOf("")}
    var notice by remember {mutableStateOf("")}
    var recent by remember {mutableStateOf<List<PhotoDoc>>(emptyList())}
    var deleting by remember {mutableStateOf<PhotoDoc?>(null)}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {picked=(picked+it).distinct().take(3)}
    LaunchedEffect(picked.isEmpty()) {if(picked.isEmpty()) review=false}
    LaunchedEffect(open) {if(open==null) recent=withContext(Dispatchers.IO) {PhotoStore.list(context)}}
    open?.let {doc ->PhotoCanvasEditor(doc,notice) {open=null;notice=""};return}
    BackHandler {if(settings) settings=false else close()}

    fun create(ai: Boolean,blank: Boolean=false) {
        working=if(ai) "Writing the post…" else "Building…";problem=""
        scope.launch {
            try {
                val id=PhotoStore.newId()
                val (w,h)=PhotoDoc.ratios.getValue(ratio)
                val doc=if(blank) PhotoDoc(id,"Blank $ratio",w,h) else {
                    val previews=if(ai && review) picked.map {PhotoStore.preview(context,it)} else emptyList()
                    val content=if(ai) MotionClient(motion.config).planPhoto(story.trim(),previews=previews) else PostContent.sample
                    notice=buildList {
                        if(content.cached) add("Reused the saved plan.")
                        if(picked.isNotEmpty()) when {
                            content.ranked ->add("Photos are hidden in Layers for this comparison.")
                            content.reviewed && content.leadPhoto==0 ->add("No matching photo. Your picks are in Layers.")
                            content.reviewed ->add("AI chose photo "+content.leadPhoto+".")
                            picked.size>1 && content.layout in listOf("xi","squad","statement","news","quote") ->
                                add("Used the first photo. Other picks are in Layers.")
                        }
                        if(content.layout=="xi" && content.lineup.size<11) add(content.working)
                        if(picked.isEmpty() || content.reviewed && content.leadPhoto==0) add(content.photoBrief)
                    }.joinToString(" ").trim()
                    working="Placing photos…"
                    val assets=picked.map {PhotoStore.import(context,id,it)}
                    Editorial.build(content,assets,w,h,id,PhotoRender::height)
                }
                PhotoStore.save(context,doc)
                picked=emptyList()
                open=doc
            } catch(e: CancellationException) {throw e}
            catch(e: Exception) {problem=e.message ?: "Could not make the post."}
            finally {working=""}
        }
    }

    deleting?.let {doc ->
        AlertDialog(onDismissRequest={deleting=null},title={Text("Delete this post?")},text={Text("\"${doc.title}\" and its photos are removed from the app. Saved JPGs stay in your gallery.")},
            confirmButton={TextButton(onClick={scope.launch {PhotoStore.delete(context,doc.id);recent=recent-doc;deleting=null}}) {Text("Delete")}},
            dismissButton={TextButton(onClick={deleting=null}) {Text("Cancel")}})
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick={if(settings) settings=false else close()}) {Icon(Icons.AutoMirrored.Outlined.ArrowBack,"Back")}
            Text("Photo editor",Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=20.sp)
            IconButton(onClick={settings=true},enabled=working.isEmpty() && motion.loaded) {Icon(Icons.Outlined.Settings,"Server settings")}
        }
        if(settings) {MotionSettings(motion) {settings=false};return@Column}
        Text("AI edit",fontWeight=FontWeight.SemiBold,fontSize=16.sp)
        OutlinedTextField(story,{if(it.length<=6000) {story=it;problem=""}},label={Text("Playing XI, news, quotes, stats or X link")},
            modifier=Modifier.fillMaxWidth(),minLines=4,maxLines=10,enabled=working.isEmpty(),
            placeholder={Text("Bumrah 4-1-8-1 vs CSK, Qualifier 1. Balls: 0 W 0 1 0 4 …")})
        Text("AI chooses a layout from your story. Paste names in batting order. For a quote, include the speaker and exact words in double quotes.",
            color=Muted,fontSize=13.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
            OutlinedButton(onClick={picker.launch(arrayOf("image/*"))},enabled=working.isEmpty() && picked.size<3) {
                Icon(Icons.Outlined.AddPhotoAlternate,null);Spacer(Modifier.width(6.dp));Text(if(picked.isEmpty()) "Add photos" else "${picked.size} photo${if(picked.size>1) "s" else ""}")
            }
            if(picked.isNotEmpty()) TextButton(enabled=working.isEmpty(),onClick={picked=emptyList()}) {Text("Clear")}
            PhotoDoc.ratios.keys.forEach {r ->FilterChip(ratio==r,{ratio=r},enabled=working.isEmpty(),label={Text(r)})}
        }
        if(picked.isNotEmpty()) {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                picked.forEachIndexed {i,uri ->key(uri) {
                    val thumb by produceState<Bitmap?>(null,uri) {
                        value=withContext(Dispatchers.IO) {
                            runCatching {
                                val bytes=PhotoStore.preview(context,uri)
                                BitmapFactory.decodeByteArray(bytes,0,bytes.size)
                            }.getOrNull()
                        }
                    }
                    Box(Modifier.size(82.dp).border(1.dp,if(i==0 && !review) Lime else Muted)
                        .clickable(enabled=working.isEmpty() && !review) {picked=listOf(uri)+(picked-uri)}) {
                        thumb?.let {Image(it.asImageBitmap(),"Photo "+(i+1),Modifier.fillMaxSize())}
                        Text((i+1).toString(),color=Color.White,modifier=Modifier.background(Ink).padding(horizontal=5.dp))
                    }
                }}
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                Switch(review,{review=it},enabled=working.isEmpty())
                Spacer(Modifier.width(10.dp))
                Text("Let AI choose and frame the photo",fontWeight=FontWeight.Medium)
            }
            Text(if(review) "Sends small previews to your PC and Claude for this edit. Originals stay on your phone."
                else "Photos stay on this phone. Tap a photo to put it first. AI selection sends small previews to your PC and Claude.",
                color=Muted,fontSize=12.sp)
        }
        if(problem.isNotBlank()) Text(problem,color=MaterialTheme.colorScheme.error)
        val ready=motion.loaded && motion.config.configured
        Button(onClick={if(ready) create(true) else settings=true},enabled=working.isEmpty() && story.trim().length>=8,
            modifier=Modifier.fillMaxWidth().height(52.dp)) {
            if(working.isNotEmpty()) {CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp);Spacer(Modifier.width(8.dp))}
            Text(working.ifEmpty {if(ready) "Edit with AI" else "Connect the PC server first"})
        }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick={create(false)},enabled=working.isEmpty(),modifier=Modifier.weight(1f)) {Text("Template, no AI")}
            OutlinedButton(onClick={create(false,blank=true)},enabled=working.isEmpty(),modifier=Modifier.weight(1f)) {Text("Blank canvas")}
        }
        if(recent.isNotEmpty()) {
            Text("Recent",fontWeight=FontWeight.SemiBold,fontSize=16.sp,modifier=Modifier.padding(top=8.dp))
            recent.forEach {doc ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled=working.isEmpty()) {open=doc}
                    .border(1.dp,Muted.copy(alpha=.3f),RoundedCornerShape(12.dp)).padding(start=14.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical=10.dp)) {
                        Text(doc.title,maxLines=1,fontWeight=FontWeight.Medium)
                        Text("${doc.width}×${doc.height} · ${doc.layers.size} layers · "+android.text.format.DateUtils.getRelativeTimeSpanString(doc.updated),color=Muted,fontSize=12.sp)
                    }
                    IconButton(onClick={deleting=doc}) {Icon(Icons.Outlined.Delete,"Delete",tint=Muted)}
                }
            }
        }
        Spacer(Modifier.height(30.dp))
    }
}

/** Undo history and the open document. During a drag only [live] changes (the canvas redraws, the panels do not
 * recompose); the gesture's end commits it to [doc] as one undo step. */
private class PhotoState(doc: PhotoDoc) {
    var doc by mutableStateOf(doc)
    var live by mutableStateOf<PhotoDoc?>(null)
    val shown get()=live ?: doc
    var selected by mutableStateOf<String?>(null)
    var groupMove by mutableStateOf(true)
    var panPhoto by mutableStateOf(false)
    var guide by mutableStateOf(false)
    private val undo=ArrayDeque<PhotoDoc>();private val redo=ArrayDeque<PhotoDoc>()
    var canUndo by mutableStateOf(false);var canRedo by mutableStateOf(false)
    private var lastKey: String?=null

    /** Saves an undo step; a repeated [key] (typing, one slider drag) keeps the first step only. */
    fun checkpoint(key: String?=null) {
        if(key!=null && key==lastKey) return
        lastKey=key
        undo.addLast(doc);if(undo.size>40) undo.removeFirst()
        redo.clear();sync()
    }
    fun endStroke() {lastKey=null}
    fun set(next: PhotoDoc,key: String?=null) {if(next!=doc) {checkpoint(key);doc=next}}
    fun edit(key: String?=null,f: (PhotoLayer)->PhotoLayer) {doc.layer(selected)?.let {set(doc.replace(f(it)),key)}}
    fun undo() {undo.removeLastOrNull()?.let {redo.addLast(doc);doc=it;lastKey=null;if(doc.layer(selected)==null) selected=null};sync()}
    fun redo() {redo.removeLastOrNull()?.let {undo.addLast(doc);doc=it;lastKey=null};sync()}
    private fun sync() {canUndo=undo.isNotEmpty();canRedo=redo.isNotEmpty()}

    fun begin() {checkpoint();live=doc}
    fun end() {live?.let {doc=it};live=null;guide=false}

    fun members(l: PhotoLayer,from: PhotoDoc=shown)=if(groupMove && l.group.isNotBlank()) from.layers.filter {it.group==l.group} else listOf(l)

    fun transform(id: String,dx: Float,dy: Float,zoom: Float,turn: Float,cx: Float,cy: Float) {
        val cur=live ?: return
        val l=cur.layer(id) ?: return
        if(panPhoto && l.isImage && !l.fit) {
            live=cur.replace(l.copy(fx=(l.fx-dx/(l.w*l.zoom)).coerceIn(0f,1f),fy=(l.fy-dy/(l.h*l.zoom*1.4f)).coerceIn(0f,1f),
                zoom=(l.zoom*zoom).coerceIn(1f,5f)))
            return
        }
        val group=members(l,cur)
        val ids=group.map {it.id}.toSet()
        val single=group.size==1
        var moved=cur.layers.map {m ->
            if(m.id !in ids) m else {
                var n=m.copy(x=m.x+dx,y=m.y+dy)
                if(zoom!=1f) n=n.copy(x=cx+(n.x-cx)*zoom,y=cy+(n.y-cy)*zoom,w=n.w*zoom,h=n.h*zoom,size=n.size*zoom,
                    strokeWidth=n.strokeWidth*zoom,radius=n.radius*zoom,padding=n.padding*zoom)
                if(single && turn!=0f) {
                    var r=(n.rotation+turn+540f)%360f-180f
                    if(abs(r)<2.5f) r=0f
                    n=n.copy(rotation=r)
                }
                n
            }
        }
        // Snap a single layer's centre to the canvas centre line.
        guide=false
        if(single) moved.firstOrNull {it.id==id}?.let {m ->
            val b=PhotoRender.bounds(m)
            val off=cur.width/2f-b.centerX()
            if(abs(off)<10f) {guide=true;moved=moved.map {if(it.id==id) it.copy(x=it.x+off) else it}}
        }
        live=cur.copy(layers=moved)
    }
}

private const val PREVIEW_SIDE=1280  // on-screen pictures; Save JPG decodes full size only while saving

@Composable private fun PhotoCanvasEditor(initial: PhotoDoc,notice: String,close: ()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val state=remember {PhotoState(initial)}
    val images=remember {mutableStateMapOf<String,Bitmap>()}
    var layersOpen by remember {mutableStateOf(false)}
    var canvasOpen by remember {mutableStateOf(false)}
    var saving by remember {mutableStateOf(false)}
    var saved by remember {mutableStateOf<String?>(null)}
    var message by remember {mutableStateOf(notice)}
    var replaceTarget by remember {mutableStateOf<String?>(null)}
    // Leaving the photo editor frees its pictures, text layouts and weighted fonts, so the video editor gets the memory.
    DisposableEffect(Unit) {onDispose {images.clear();PhotoRender.release()}}
    val doc=state.doc
    val srcs=doc.layers.filterNot {it.hidden}.mapNotNull {it.src.takeIf {s ->s.isNotBlank()}}.toSet()
    LaunchedEffect(srcs) {
        (images.keys-srcs).forEach {images.remove(it)}
        for(s in srcs) if(s !in images) withContext(Dispatchers.IO) {PhotoStore.loadImage(context,doc.id,s,PREVIEW_SIDE)}?.let {images[s]=it}
    }
    LaunchedEffect(doc) {delay(700);runCatching {PhotoStore.save(context,doc)}}
    BackHandler {when {state.selected!=null ->state.selected=null;layersOpen ->layersOpen=false;canvasOpen ->canvasOpen=false
        else ->scope.launch {runCatching {PhotoStore.save(context,state.doc)};close()}}}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {uri ->
        if(uri==null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val asset=PhotoStore.import(context,doc.id,uri)
                withContext(Dispatchers.IO) {PhotoStore.loadImage(context,doc.id,asset.src,PREVIEW_SIDE)}?.let {images[asset.src]=it}
                val target=replaceTarget?.let {state.doc.layer(it)}
                if(target!=null) state.set(state.doc.replace(target.copy(src=asset.src,fx=asset.fx,fy=asset.fy,zoom=1f,fit=asset.fitFrame(target.w,target.h))))
                else {
                    val bmp=images[asset.src]
                    val w=state.doc.width*.7f
                    val h=if(bmp!=null) w*bmp.height/bmp.width else w
                    val l=PhotoLayer("img-"+System.nanoTime(),PhotoLayer.IMAGE,x=(state.doc.width-w)/2,y=(state.doc.height-h)/2,w=w,h=h,
                        src=asset.src,fx=asset.fx,fy=asset.fy)
                    state.set(state.doc.copy(layers=state.doc.layers+l));state.selected=l.id
                }
            } catch(e: CancellationException) {throw e}
            catch(e: Exception) {message=e.message ?: "Could not open that picture."}
            finally {replaceTarget=null}
        }
    }
    fun add(l: PhotoLayer) {state.set(state.doc.copy(layers=state.doc.layers+l));state.selected=l.id;layersOpen=false;canvasOpen=false}

    Column(Modifier.fillMaxSize().background(Color(0xFF111317))) {
        Row(Modifier.fillMaxWidth().padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick={scope.launch {runCatching {PhotoStore.save(context,state.doc)};close()}}) {Icon(Icons.AutoMirrored.Outlined.ArrowBack,"Back")}
            Text(doc.title,Modifier.weight(1f),maxLines=1,fontWeight=FontWeight.SemiBold)
            IconButton(onClick=state::undo,enabled=state.canUndo) {Icon(Icons.AutoMirrored.Outlined.Undo,"Undo")}
            IconButton(onClick=state::redo,enabled=state.canRedo) {Icon(Icons.AutoMirrored.Outlined.Redo,"Redo")}
            Button(enabled=!saving,onClick={
                saving=true;state.selected=null
                scope.launch {
                    try {saved=PhotoStore.exportJpeg(context,state.doc);message="Saved to Pictures/CutAgent"}
                    catch(e: CancellationException) {throw e}
                    catch(_: Throwable) {message="Could not save. Check storage and try again."}
                    finally {saving=false}
                }
            }) {Text(if(saving) "Saving…" else "Save JPG")}
        }
        if(message.isNotBlank()) Row(Modifier.fillMaxWidth().padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(message,color=if(saved!=null) Lime else Muted,fontSize=13.sp,modifier=Modifier.weight(1f))
            saved?.let {ShareButton(it)}
            IconButton(onClick={message="";saved=null},Modifier.size(32.dp)) {Icon(Icons.Outlined.Close,"Dismiss",tint=Muted)}
        }
        // Canvas: fit the document, draw with the export renderer, then the selection on top.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(8.dp),contentAlignment=Alignment.Center) {
            val density=LocalDensity.current
            val boxW=with(density) {maxWidth.toPx()};val boxH=with(density) {maxHeight.toPx()}
            val scale=min(boxW/doc.width,boxH/doc.height)
            val w=with(density) {(doc.width*scale).toDp()};val h=with(density) {(doc.height*scale).toDp()}
            val stroke=remember(scale) {Paint(Paint.ANTI_ALIAS_FLAG).apply {style=Paint.Style.STROKE;strokeWidth=2.5f/scale;color=0xFF4DA3FF.toInt()
                pathEffect=DashPathEffect(floatArrayOf(10f/scale,6f/scale),0f)}}
            val guidePaint=remember(scale) {Paint().apply {color=0xFFFF4FA3.toInt();strokeWidth=2f/scale}}
            Canvas(Modifier.size(w,h).pointerInput(state,scale) {
                awaitEachGesture {
                    val down=awaitFirstDown(requireUnconsumed=false)
                    val px=down.position.x/scale;val py=down.position.y/scale
                    val hit=state.doc.layers.asReversed().firstOrNull {!it.hidden && !it.locked && PhotoRender.hit(it,px,py)}?.id
                    // A touch on a layer picks it; a touch on empty canvas keeps the selection, so a pinch there resizes it.
                    val target=hit ?: state.selected
                    if(hit!=null) state.selected=hit
                    var moved=false;var travel=0f
                    try {
                        do {
                            val event=awaitPointerEvent()
                            val pan=event.calculatePan();val zoom=event.calculateZoom();val turn=event.calculateRotation()
                            travel+=pan.getDistance()
                            val multi=event.changes.count {it.pressed}>1
                            if(!moved && (travel>viewConfiguration.touchSlop || (multi && (abs(zoom-1f)>.01f || abs(turn)>1f)))) {
                                moved=true;if(target!=null) state.begin()
                            }
                            if(moved && target!=null) {
                                val c=event.calculateCentroid(useCurrent=true)
                                state.transform(target,pan.x/scale,pan.y/scale,if(multi) zoom else 1f,if(multi) turn else 0f,c.x/scale,c.y/scale)
                                event.changes.forEach {it.consume()}
                            }
                        } while(event.changes.any {it.pressed})
                    } finally {state.end()}
                    if(!moved && hit==null) state.selected=null
                }
            }) {
                drawIntoCanvas {c ->
                    val n=c.nativeCanvas
                    val shown=state.shown
                    n.save();n.scale(scale,scale)
                    PhotoRender.draw(n,shown) {images[it]}
                    shown.layer(state.selected)?.let {sel ->
                        for(m in state.members(sel,shown)) {
                            val b=PhotoRender.bounds(m)
                            n.save();n.rotate(m.rotation,b.centerX(),b.centerY())
                            stroke.alpha=if(m.id==sel.id) 255 else 110
                            n.drawRect(b,stroke);n.restore()
                        }
                    }
                    if(state.guide) n.drawLine(shown.width/2f,0f,shown.width/2f,shown.height.toFloat(),guidePaint)
                    n.restore()
                }
            }
        }
        // Bottom panel: inspector for the selection, otherwise the tools.
        Surface(color=Color(0xFF1A1D23),shape=RoundedCornerShape(topStart=18.dp,topEnd=18.dp)) {
            Column(Modifier.fillMaxWidth().heightIn(max=330.dp).verticalScroll(rememberScrollState()).padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                val sel=doc.layer(state.selected)
                when {
                    sel!=null ->Inspector(state,sel,replace={replaceTarget=sel.id;picker.launch(arrayOf("image/*"))})
                    layersOpen ->LayerList(state) {layersOpen=false}
                    canvasOpen ->CanvasPanel(state) {canvasOpen=false}
                    else ->Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        val photo=doc.layers.firstOrNull {it.isImage && !it.hidden && !it.locked}
                        if(photo!=null) Tool(Icons.Outlined.Tune,"Edit photo") {state.selected=photo.id}
                        Tool(Icons.Outlined.TextFields,"Text") {add(PhotoLayer("t-"+System.nanoTime(),PhotoLayer.TEXT,x=doc.width*.1f,y=doc.height*.45f,
                            w=doc.width*.8f,text="Your {text}",font="dm_serif",size=doc.width/12f,align="center",accent=accentOf(doc)))}
                        Tool(Icons.Outlined.AddPhotoAlternate,"Add photo") {replaceTarget=null;picker.launch(arrayOf("image/*"))}
                        Tool(Icons.Outlined.CropSquare,"Box") {add(PhotoLayer("r-"+System.nanoTime(),PhotoLayer.RECT,x=doc.width*.3f,y=doc.height*.45f,
                            w=doc.width*.4f,h=doc.width*.12f,fill=accentOf(doc),radius=12f))}
                        Tool(Icons.Outlined.Circle,"Circle") {add(PhotoLayer("c-"+System.nanoTime(),PhotoLayer.ELLIPSE,x=doc.width*.4f,y=doc.height*.45f,
                            w=doc.width*.2f,h=doc.width*.2f,stroke="#FFFFFF",strokeWidth=4f))}
                        Tool(Icons.Outlined.Layers,"Layers") {layersOpen=true}
                        Tool(Icons.Outlined.AspectRatio,"Canvas") {canvasOpen=true}
                    }
                }
            }
        }
    }
}

private fun accentOf(doc: PhotoDoc)=doc.layers.firstOrNull {it.isText && it.text.contains('{')}?.accent ?: "#E8B04B"

@Composable private fun Tool(icon: androidx.compose.ui.graphics.vector.ImageVector,label: String,onClick: ()->Unit) {
    Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick=onClick).padding(horizontal=12.dp,vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Icon(icon,label);Text(label,fontSize=12.sp)
    }
}

@Composable private fun Tabs(names: List<String>,tab: String,choose: (String)->Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        names.forEach {n ->FilterChip(tab==n,{choose(n)},{Text(n,fontWeight=if(tab==n) FontWeight.Bold else FontWeight.Normal)})}
    }
}

@Composable private fun Labeled(label: String,value: String,content: @Composable ()->Unit) {
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text(label,fontSize=13.sp,color=Muted,modifier=Modifier.width(86.dp))
        Box(Modifier.weight(1f)) {content()}
        Text(value,fontSize=12.sp,color=Muted,modifier=Modifier.width(44.dp))
    }
}

@Composable private fun Slide(state: PhotoState,label: String,value: Float,range: ClosedFloatingPointRange<Float>,shown: String,set: (Float)->Unit) =
    Labeled(label,shown) {
        Slider(value.coerceIn(range.start,max(range.start,range.endInclusive)),{set(it)},valueRange=range,onValueChangeFinished=state::endStroke)
    }

@Composable private fun Colors(label: String,value: String,allowNone: Boolean=false,extra: List<String> =emptyList(),pick: (String)->Unit) {
    var wheel by remember {mutableStateOf(false)}
    if(wheel) Dialog(onDismissRequest={wheel=false}) {
        Surface(shape=RoundedCornerShape(18.dp)) {Column(Modifier.padding(18.dp)) {
            ColorWheelPicker(value.ifBlank {"#FFFFFF"}) {pick(it)}
            TextButton(onClick={wheel=false},modifier=Modifier.align(Alignment.End)) {Text("Done")}
        }}
    }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text(label,fontSize=13.sp,color=Muted,modifier=Modifier.width(86.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            if(allowNone) Box(Modifier.size(28.dp).clip(CircleShape).border(if(value.isBlank()) 3.dp else 1.dp,if(value.isBlank()) Color(0xFF4DA3FF) else Muted,CircleShape)
                .clickable {pick("")},contentAlignment=Alignment.Center) {Icon(Icons.Outlined.Block,"None",Modifier.size(16.dp),tint=Muted)}
            (extra+SWATCHES).distinct().forEach {hex ->
                val c=Color(PhotoRender.color(hex))
                Box(Modifier.size(28.dp).clip(CircleShape).background(c)
                    .border(if(hex.equals(value,true)) 3.dp else 1.dp,if(hex.equals(value,true)) Color(0xFF4DA3FF) else Muted.copy(alpha=.5f),CircleShape)
                    .clickable {pick(hex)})
            }
            Box(Modifier.size(28.dp).clip(CircleShape).border(1.dp,Muted,CircleShape).clickable {wheel=true},contentAlignment=Alignment.Center) {
                Icon(Icons.Outlined.Palette,"Custom colour",Modifier.size(16.dp))
            }
        }
    }
}

@Composable private fun Inspector(state: PhotoState,l: PhotoLayer,replace: ()->Unit) {
    val doc=state.doc
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text(l.label,Modifier.weight(1f),fontWeight=FontWeight.SemiBold,maxLines=1)
        IconButton(onClick={val copy=l.copy(id=l.kind.take(1)+"-"+System.nanoTime(),x=l.x+24,y=l.y+24,group="")
            state.set(doc.copy(layers=doc.layers.toMutableList().apply {add(indexOf(l)+1,copy)}));state.selected=copy.id}) {Icon(Icons.Outlined.ContentCopy,"Duplicate")}
        IconButton(onClick={state.set(doc.copy(layers=doc.layers.filter {it.id!=l.id}));state.selected=null}) {Icon(Icons.Outlined.Delete,"Delete")}
        IconButton(onClick={state.selected=null}) {Icon(Icons.Outlined.Check,"Done")}
    }
    when(l.kind) {
        PhotoLayer.TEXT ->TextInspector(state,l)
        PhotoLayer.IMAGE ->ImageInspector(state,l,replace)
        else ->ShapeInspector(state,l)
    }
}

/** Order, lock, group and opacity: the same for every kind of layer. */
@Composable private fun Arrange(state: PhotoState,l: PhotoLayer) {
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        AssistChip({move(state,l,1)},{Text("Forward")},leadingIcon={Icon(Icons.Outlined.FlipToFront,null,Modifier.size(16.dp))})
        AssistChip({move(state,l,-1)},{Text("Back")},leadingIcon={Icon(Icons.Outlined.FlipToBack,null,Modifier.size(16.dp))})
        if(l.group.isNotBlank()) FilterChip(state.groupMove,{state.groupMove=!state.groupMove},{Text("Move group")})
        AssistChip({state.edit {it.copy(locked=true)};state.selected=null},{Text("Lock")},leadingIcon={Icon(Icons.Outlined.Lock,null,Modifier.size(16.dp))})
        if(l.rotation!=0f) AssistChip({state.edit {it.copy(rotation=0f)}},{Text("Straighten")})
    }
    Slide(state,"Opacity",l.opacity,0f..1f,"${(l.opacity*100).toInt()}%") {v ->state.edit("slide:Opacity") {it.copy(opacity=v)}}
}

private fun move(state: PhotoState,l: PhotoLayer,by: Int) {
    val list=state.doc.layers.toMutableList()
    val i=list.indexOfFirst {it.id==l.id};val j=(i+by).coerceIn(0,list.lastIndex)
    if(i<0 || i==j) return
    list.removeAt(i);list.add(j,l);state.set(state.doc.copy(layers=list))
}

@Composable private fun TextInspector(state: PhotoState,l: PhotoLayer) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var tab by rememberSaveable {mutableStateOf("Text")}
    var importing by remember {mutableStateOf(false)}
    Tabs(listOf("Text","Font","Colour","Plate","Arrange"),tab) {tab=it}
    when(tab) {
        "Text" -> {
            OutlinedTextField(l.text,{v ->state.edit("text:${l.id}") {it.copy(text=v)}},Modifier.fillMaxWidth(),minLines=1,maxLines=4,
                supportingText={Text("Wrap a word in { } for the accent colour",fontSize=11.sp)})
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                listOf("left","center","right").forEach {a ->FilterChip(l.align==a,{state.edit {it.copy(align=a)}},{Text(a.replaceFirstChar(Char::uppercase))})}
                FilterChip(l.caps,{state.edit {it.copy(caps=!l.caps)}},{Text("CAPS")})
            }
            Slide(state,"Size",l.size,8f..max(420f,l.size),"${l.size.toInt()}") {v ->state.edit("slide:Size") {it.copy(size=v)}}
            Slide(state,"Box width",l.w,40f..max(state.doc.width*1.2f,l.w),"${l.w.toInt()}") {v ->state.edit("slide:Width") {it.copy(w=v)}}
        }
        "Font" -> {
            // The same picker and library as the video editor: a font imported here shows there, and the reverse.
            FontPicker(l.font,l.weight>=650,importing,importFont={uri ->
                importing=true
                scope.launch {
                    try {val f=FontLibrary.import(context,uri);state.edit {it.copy(font=f.id)}}
                    catch(e: CancellationException) {throw e}
                    catch(_: Exception) {}
                    finally {importing=false}
                }
            }) {id ->state.edit {it.copy(font=id)}}
            val font=TextStyle.fonts.firstOrNull {it.id==l.font}
            if(font?.variableWeight==true || l.font=="inter") Slide(state,"Weight",l.weight.toFloat(),300f..900f,"${l.weight}") {v ->
                state.edit("slide:Weight") {it.copy(weight=(v/100).toInt()*100)}}
            else Labeled("Weight","") {FilterChip(l.weight>=650,{state.edit {it.copy(weight=if(l.weight>=650) 400 else 700)}},{Text("Bold")})}
            Slide(state,"Spacing",l.spacing,-0.1f..0.6f,"%.2f".format(l.spacing)) {v ->state.edit("slide:Spacing") {it.copy(spacing=v)}}
            Slide(state,"Line height",l.lineHeight,.7f..1.8f,"%.2f".format(l.lineHeight)) {v ->state.edit("slide:Line") {it.copy(lineHeight=v)}}
        }
        "Colour" -> {
            Colors("Colour",l.color) {c ->state.edit {it.copy(color=c)}}
            Colors("Accent { }",l.accent) {c ->state.edit {it.copy(accent=c)}}
            FilterChip(l.accentItalic,{state.edit {it.copy(accentItalic=!l.accentItalic)}},{Text("Italic accent")})
        }
        "Plate" -> {
            Colors("Plate",l.fill,allowNone=true) {c ->state.edit {it.copy(fill=c,padding=if(c.isNotBlank() && l.padding==0f) l.size*.25f else l.padding)}}
            if(l.fill.isNotBlank()) {
                Slide(state,"Plate pad",l.padding,0f..120f,"${l.padding.toInt()}") {v ->state.edit("slide:Pad") {it.copy(padding=v)}}
                Slide(state,"Corners",l.radius,0f..80f,"${l.radius.toInt()}") {v ->state.edit("slide:Radius") {it.copy(radius=v)}}
            }
        }
        else ->Arrange(state,l)
    }
}

@Composable private fun ImageInspector(state: PhotoState,l: PhotoLayer,replace: ()->Unit) {
    var tab by rememberSaveable {mutableStateOf("Filters")}
    Tabs(listOf("Filters","Adjust","Fade","Frame","Arrange"),tab) {tab=it}
    when(tab) {
        "Filters" ->Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            // Editorial is the default look (contrast 1.06, saturation 0.88).
            listOf("Editorial" to Triple(0f,1.06f,.88f),"Original" to Triple(0f,1f,1f),"Vivid" to Triple(.02f,1.12f,1.25f),
                "Mono" to Triple(0f,1.15f,0f),"Moody" to Triple(-.06f,1.18f,.7f),"Bright" to Triple(.08f,1.02f,1.05f)).forEach {(name,g) ->
                val on=l.brightness==g.first && l.contrast==g.second && l.saturation==g.third
                FilterChip(on,{state.edit {it.copy(brightness=g.first,contrast=g.second,saturation=g.third)}},{Text(name)})
            }
        }
        "Adjust" -> {
            Slide(state,"Brightness",l.brightness,-.4f..+.4f,"%+.2f".format(l.brightness)) {v ->state.edit("slide:Bright") {it.copy(brightness=v)}}
            Slide(state,"Contrast",l.contrast,.5f..1.8f,"%.2f".format(l.contrast)) {v ->state.edit("slide:Contrast") {it.copy(contrast=v)}}
            Slide(state,"Saturation",l.saturation,0f..2f,"%.2f".format(l.saturation)) {v ->state.edit("slide:Sat") {it.copy(saturation=v)}}
        }
        "Fade" -> {
            Slide(state,"Fade bottom",l.fadeBottom,0f..1f,"${(l.fadeBottom*100).toInt()}%") {v ->state.edit("slide:FadeB") {it.copy(fadeBottom=v)}}
            Slide(state,"Left shade",l.fadeLeft,0f..1f,"${(l.fadeLeft*100).toInt()}%") {v ->state.edit("slide:FadeL") {it.copy(fadeLeft=v)}}
            Colors("Fade colour",l.fadeColor,extra=listOf(state.doc.background)) {c ->state.edit {it.copy(fadeColor=c)}}
        }
        "Frame" -> {
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Button(onClick=replace) {Text(if(l.src.isBlank()) "Add photo" else "Replace photo")}
                FilterChip(l.fit,{state.panPhoto=false;state.edit {it.copy(fit=!it.fit,zoom=1f)}},{Text("Show full photo")})
                if(!l.fit) FilterChip(state.panPhoto,{state.panPhoto=!state.panPhoto},{Text("Drag photo inside frame")})
                AssistChip({state.edit {it.copy(x=0f,y=0f,w=state.doc.width.toFloat(),h=state.doc.height.toFloat(),rotation=0f)}},{Text("Fill canvas")})
            }
            if(!l.fit) Slide(state,"Zoom",l.zoom,1f..5f,"%.1f×".format(l.zoom)) {v ->state.edit("slide:Zoom") {it.copy(zoom=v)}}
            Slide(state,"Corners",l.radius,0f..200f,"${l.radius.toInt()}") {v ->state.edit("slide:Radius") {it.copy(radius=v)}}
        }
        else ->Arrange(state,l)
    }
}

@Composable private fun ShapeInspector(state: PhotoState,l: PhotoLayer) {
    Colors("Fill",l.fill,allowNone=true) {c ->state.edit {it.copy(fill=c)}}
    Colors("Outline",l.stroke,allowNone=true) {c ->state.edit {it.copy(stroke=c,strokeWidth=if(c.isNotBlank() && l.strokeWidth==0f) 3f else l.strokeWidth)}}
    Slide(state,"Outline width",l.strokeWidth,0f..40f,"%.1f".format(l.strokeWidth)) {v ->state.edit("slide:Stroke") {it.copy(strokeWidth=v)}}
    Slide(state,"Width",l.w,1f..max(state.doc.width.toFloat(),l.w),"${l.w.toInt()}") {v ->state.edit("slide:W") {it.copy(w=v)}}
    Slide(state,"Height",l.h,1f..max(state.doc.height.toFloat(),l.h),"${l.h.toInt()}") {v ->state.edit("slide:H") {it.copy(h=v)}}
    if(l.kind==PhotoLayer.RECT) Slide(state,"Corners",l.radius,0f..200f,"${l.radius.toInt()}") {v ->state.edit("slide:Radius") {it.copy(radius=v)}}
    Arrange(state,l)
}

@Composable private fun LayerList(state: PhotoState,close: ()->Unit) {
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("Layers (top first)",Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
        TextButton(onClick=close) {Text("Done")}
    }
    state.doc.layers.asReversed().forEach {l ->
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {if(!l.locked) state.selected=l.id}.padding(start=8.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(l.label+if(l.group.isNotBlank()) "  · ${l.group}" else "",Modifier.weight(1f),maxLines=1,fontSize=14.sp,
                color=if(l.hidden) Muted else Color.Unspecified)
            IconButton(onClick={state.set(state.doc.replace(l.copy(hidden=!l.hidden)))},Modifier.size(36.dp)) {
                Icon(if(l.hidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,"Show or hide",Modifier.size(18.dp))}
            IconButton(onClick={state.set(state.doc.replace(l.copy(locked=!l.locked)))},Modifier.size(36.dp)) {
                Icon(if(l.locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,"Lock",Modifier.size(18.dp))}
            IconButton(onClick={move(state,l,1)},Modifier.size(36.dp)) {Icon(Icons.Outlined.KeyboardArrowUp,"Up",Modifier.size(18.dp))}
            IconButton(onClick={move(state,l,-1)},Modifier.size(36.dp)) {Icon(Icons.Outlined.KeyboardArrowDown,"Down",Modifier.size(18.dp))}
        }
    }
}

@Composable private fun CanvasPanel(state: PhotoState,close: ()->Unit) {
    val doc=state.doc
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("Canvas",Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
        TextButton(onClick=close) {Text("Done")}
    }
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        PhotoDoc.ratios.forEach {(name,size) ->FilterChip(doc.width==size.first && doc.height==size.second,
            {state.set(doc.copy(width=size.first,height=size.second))},{Text(name)})}
    }
    Colors("Background",doc.background) {c ->state.set(doc.copy(background=c))}
    Slide(state,"Film grain",doc.grain,0f..0.25f,"${(doc.grain*100).toInt()}%") {v ->state.set(state.doc.copy(grain=v),"slide:Grain")}
    if(doc.note.isNotBlank()) Text(doc.note,color=Muted,fontSize=12.sp)
}
