package com.cutagent.editor.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cutagent.editor.motion.*
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.*

private suspend fun picture(context: Context,uri: Uri)=withContext(Dispatchers.IO) {
    val bitmap=ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,uri)) {decoder,info,_ ->
        decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
        val size=info.size
        val scale=maxOf(size.width,size.height)/2200f
        if(scale>1) decoder.setTargetSize((size.width/scale).toInt().coerceAtLeast(1),(size.height/scale).toInt().coerceAtLeast(1))
    }
    try {
        ByteArrayOutputStream().use {
            check(bitmap.compress(if(bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,94,it))
            it.toByteArray()
        }
    } finally {bitmap.recycle()}
}

private suspend fun saveJpeg(context: Context,data: ByteArray,kind: String)=withContext(Dispatchers.IO) {
    val resolver=context.contentResolver
    val values=ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME,"CRICMAWA-"+kind+"-"+System.currentTimeMillis()+".jpg")
        put(MediaStore.Images.Media.MIME_TYPE,"image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/CutAgent")
        put(MediaStore.Images.Media.IS_PENDING,1)
    }
    val uri=checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values)) {"Could not create gallery image"}
    try {
        checkNotNull(resolver.openOutputStream(uri)).use {it.write(data)}
        check(resolver.update(uri,ContentValues().apply {put(MediaStore.Images.Media.IS_PENDING,0)},null,null)>0)
        uri.toString()
    } catch(e: Exception) {
        resolver.delete(uri,null,null)
        throw e
    }
}

@Composable internal fun ThumbnailCard(id: String,cover: PressDesign,config: MotionConfig) {
    var open by rememberSaveable(id,cover.version) {mutableStateOf(false)}
    var image by remember(id,cover.version) {mutableStateOf<Bitmap?>(null)}
    var failure by remember(id,cover.version) {mutableStateOf(false)}
    LaunchedEffect(id,cover.version,config) {
        try {
            val bytes=MotionClient(config).thumbnail(id,cover.ratio)
            image=withContext(Dispatchers.Default) {BitmapFactory.decodeByteArray(bytes,0,bytes.size)}
            failure=image==null
        } catch(e: CancellationException) {throw e}
        catch(_: Exception) {failure=true}
    }
    Text("Thumbnail",fontWeight=FontWeight.SemiBold,color=Lime)
    image?.let {Image(it.asImageBitmap(),"Video thumbnail",Modifier.fillMaxWidth().heightIn(max=215.dp))}
    if(failure) Text("Open the editor to rebuild this preview.",color=Muted)
    if(!cover.hasPhoto && cover.photo.isNotBlank()) Text(cover.photo,color=Muted,fontSize=13.sp)
    OutlinedButton(onClick={open=true},modifier=Modifier.fillMaxWidth()) {Text("Edit or save thumbnail")}
    if(open) Dialog(onDismissRequest={open=false},properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(color=Ink,modifier=Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
            ThumbnailEditor(config,cover,id) {open=false}
        }
    }
}

@Composable private fun Options(values: List<String>,value: String,choose: (String)->Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        values.forEach {key->FilterChip(selected=key==value,onClick={choose(key)},label={Text(key.replaceFirstChar {it.uppercase()})})}
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun ThumbnailEditor(config: MotionConfig,initial: PressDesign,video: String,close: ()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var encoded by rememberSaveable {mutableStateOf(initial.encode())}
    val spec=remember(encoded) {motionJson.decodeFromString(PressDesign.serializer(),encoded)}
    fun update(value: PressDesign) {encoded=value.encode()}
    var tab by rememberSaveable {mutableStateOf("copy")}
    var roster by rememberSaveable {mutableStateOf(initial.names.joinToString("\n"))}
    var useJob by rememberSaveable {mutableStateOf(initial.hasPhoto)}
    var selected by rememberSaveable {mutableStateOf<String?>(null)}
    var bitmap by remember {mutableStateOf<Bitmap?>(null)}
    var photoBytes by remember(selected) {mutableStateOf<ByteArray?>(null)}
    var photoError by remember(selected) {mutableStateOf("")}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {uri ->
        if(uri!=null) {selected=uri.toString();useJob=false;update(spec.copy(x=.5f,y=.32f,zoom=1f))}
    }
    LaunchedEffect(selected) {
        val uri=selected ?: return@LaunchedEffect
        try {photoBytes=picture(context,Uri.parse(uri))}
        catch(e: CancellationException) {throw e}
        catch(_: Exception) {photoError="Could not open the picture. Choose another one."}
    }
    var retry by remember {mutableIntStateOf(0)}
    var data by remember(encoded,selected,useJob,retry) {mutableStateOf<ByteArray?>(null)}
    var problem by remember(encoded,selected,useJob,retry) {mutableStateOf("")}
    var saving by remember {mutableStateOf(false)}
    var saved by remember(encoded,selected,useJob) {mutableStateOf<String?>(null)}
    val issue=spec.issue()
    LaunchedEffect(encoded,selected,photoBytes,useJob,retry,config) {
        if(issue!=null || (selected!=null && photoBytes==null)) return@LaunchedEffect
        try {
            delay(380)
            val client=MotionClient(config)
            val bytes=if(initial.copy(ratio=spec.ratio)==spec && selected==null &&
                useJob==initial.hasPhoto && spec.ratio in listOf("16:9","9:16") && retry==0)
                client.thumbnail(video,spec.ratio) else client.proof(spec,video.takeIf {useJob},photoBytes)
            val image=withContext(Dispatchers.Default) {checkNotNull(BitmapFactory.decodeByteArray(bytes,0,bytes.size))}
            ensureActive()
            bitmap=image
            data=bytes
        } catch(e: CancellationException) {throw e}
        catch(e: Exception) {problem=e.message ?: "Preview failed."}
    }
    val scroll=rememberScrollState()
    val title="Thumbnail"
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick=close) {Icon(Icons.AutoMirrored.Outlined.ArrowBack,"Back")}
            Text(title,Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=19.sp)
            if(scroll.value>200 && bitmap!=null) IconButton(onClick={scope.launch {scroll.animateScrollTo(0)}}) {
                Icon(Icons.Outlined.Visibility,"Show preview")
            }
            val bytes=data
            Button(enabled=bytes!=null && !saving,onClick={
                if(bytes!=null) {
                    saving=true
                    scope.launch {
                        try {saved=saveJpeg(context,bytes,"cover")}
                        catch(e: CancellationException) {throw e}
                        catch(_: Exception) {problem="Could not save. Check storage and try again."}
                        finally {saving=false}
                    }
                }
            }) {Text(if(saving) "Saving…" else "Save JPG")}
        }
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(bottom=30.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            saved?.let {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Saved to Pictures/CutAgent",color=Lime,fontSize=13.sp,modifier=Modifier.weight(1f))
                    ShareButton(it)
                }
            }
            val image=bitmap
            if(image!=null && issue==null && problem.isEmpty() && photoError.isEmpty())
                Image(image.asImageBitmap(),"Thumbnail preview",Modifier.fillMaxWidth().heightIn(max=340.dp))
            else if(issue==null && problem.isEmpty()) Spacer(Modifier.height(90.dp))
            if(issue!=null || photoError.isNotBlank() || problem.isNotBlank()) {
                Text(issue ?: photoError.ifBlank {problem},color=MaterialTheme.colorScheme.error,fontSize=14.sp)
                if(problem.isNotBlank()) TextButton(onClick={retry++}) {Text("Retry preview")}
            } else if(data==null) LinearProgressIndicator(Modifier.fillMaxWidth())
            Options(listOf("copy","photo","design"),tab) {tab=it}
            when(tab) {
                "copy" -> {
                    if(spec.guidance.isNotEmpty()) Text(spec.guidance,color=Muted,fontSize=14.sp)
                    OutlinedTextField(spec.headline,{if(it.length<=90) update(spec.copy(headline=it))},label={Text("Headline")},modifier=Modifier.fillMaxWidth())
                    OutlinedTextField(spec.accent,{if(it.length<=48) update(spec.copy(accent=it))},
                        label={Text(when(spec.layout) {"stat"->"Key figure";"announcement"->"Role or decision";else->"Highlight"})},modifier=Modifier.fillMaxWidth())
                    OutlinedTextField(spec.detail,{if(it.length<=360) update(spec.copy(detail=it))},
                        label={Text(if(spec.layout=="quote") "Exact quote" else "Context")},modifier=Modifier.fillMaxWidth(),maxLines=8)
                    OutlinedTextField(spec.credit,{if(it.length<=88) update(spec.copy(credit=it))},
                        label={Text(if(spec.layout=="quote") "Speaker" else "Source")},modifier=Modifier.fillMaxWidth())
                    if(spec.layout=="squad" || roster.isNotEmpty()) {
                        OutlinedTextField(roster,{if(it.length<1900) {
                            roster=it
                            update(spec.copy(names=it.lines().map(String::trim).filter(String::isNotEmpty)))
                        }},label={Text("Players · one per line")},modifier=Modifier.fillMaxWidth(),minLines=4,maxLines=9)
                    }
                    Text("Check names, figures and attribution before sharing.",color=Muted,fontSize=13.sp)
                }
                "photo" -> {
                    if(spec.photo.isNotBlank()) Text(spec.photo,color=Muted,fontSize=14.sp)
                    val has=useJob || selected!=null
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        OutlinedButton(onClick={picker.launch(arrayOf("image/*"))}) {Text(if(has) "Replace photo" else "Add photo")}
                        if(has) TextButton(onClick={selected=null;useJob=false}) {Text("Remove")}
                    }
                    if(initial.hasPhoto && !useJob) TextButton(onClick={selected=null;useJob=true}) {Text("Use video photo")}
                    if(has) {
                        Options(listOf("natural","mono","punch"),spec.tone) {update(spec.copy(tone=it))}
                        Text("Zoom")
                        Slider(spec.zoom,{update(spec.copy(zoom=it))},valueRange=1f..3f)
                        Text("Horizontal crop")
                        Slider(spec.x,{update(spec.copy(x=it))})
                        Text("Vertical crop")
                        Slider(spec.y,{update(spec.copy(y=it))})
                    }
                }
                else -> {
                    if(initial.why.isNotEmpty() && spec.layout==initial.layout) Text(initial.why,color=Muted,fontSize=14.sp)
                    Text("Layout",fontWeight=FontWeight.SemiBold)
                    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        PressDesign.layouts.forEach {key ->
                            FilterChip(selected=spec.layout==key,onClick={update(spec.copy(layout=key))},
                                label={Text(key.replaceFirstChar {it.uppercase()})})
                        }
                    }
                    if(spec.guidance.isNotEmpty()) Text(spec.guidance,color=Muted,fontSize=14.sp)
                    Text("Composition",fontWeight=FontWeight.SemiBold)
                    Options(listOf("classic","alternate"),spec.variant) {update(spec.copy(variant=it))}
                    Text("Format",fontWeight=FontWeight.SemiBold)
                    Options(listOf("4:5","1:1","16:9","9:16"),spec.ratio) {update(spec.copy(ratio=it))}
                    Text("Team colours",fontWeight=FontWeight.SemiBold)
                    Options(listOf("gold","navy","crimson","teal","pitch","night","royal","claret"),spec.theme) {update(spec.copy(theme=it))}
                }
            }
        }
    }
}
