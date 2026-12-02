package com.cutagent.editor.ui

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cutagent.editor.engine.ExportPhase
import com.cutagent.editor.engine.ExportState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable internal fun ExportProgressOverlay(state: ExportState,onCancel: ()->Unit) {
    if(!state.busy) return
    val medium=if(state.audioOnly) "audio" else "video"
    val underlyingView=LocalView.current
    var backdrop by remember {mutableStateOf<Bitmap?>(null)}
    var cancelRequested by remember {mutableStateOf(false)}
    LaunchedEffect(underlyingView) {
        if(Build.VERSION.SDK_INT<31) {
            val captured=ExportBackdrop.capture(underlyingView)
            if(captured!=null) backdrop=withContext(Dispatchers.Default) {ExportBackdrop.blur(captured)}
        }
    }
    Dialog(onDismissRequest={},properties=DialogProperties(dismissOnBackPress=false,dismissOnClickOutside=false,
        usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        Box(Modifier.fillMaxSize()) {
            backdrop?.let {Image(it.asImageBitmap(),null,Modifier.matchParentSize(),contentScale=ContentScale.Crop)}
            Box(Modifier.matchParentSize().background(Ink.copy(alpha=.78f)))
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.Center) {
                val ringSize=minOf(192.dp,maxHeight*.38f)
                val progress=state.progress?.coerceIn(0,100)
                val cancelling=cancelRequested || state.phase==ExportPhase.CANCELLING
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=28.dp,vertical=24.dp),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                    Box(Modifier.size(ringSize),contentAlignment=Alignment.Center) {
                        if(progress==null) CircularProgressIndicator(Modifier.fillMaxSize(),color=Lime,strokeWidth=7.dp,trackColor=Muted.copy(alpha=.2f))
                        else CircularProgressIndicator(progress={progress/100f},modifier=Modifier.fillMaxSize(),color=Lime,strokeWidth=7.dp,trackColor=Muted.copy(alpha=.2f))
                        Column(horizontalAlignment=Alignment.CenterHorizontally) {
                            Text(progress?.let {"$it%"} ?: "…",color=Color.White,fontSize=if(ringSize<130.dp) 30.sp else 44.sp,fontWeight=FontWeight.Bold)
                            Text(if(progress==null) "Please wait" else "Export",color=Muted,fontSize=12.sp)
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    Text(when {cancelling ->"Stopping export…";state.phase==ExportPhase.SAVING ->"Saving your $medium…"
                        state.phase==ExportPhase.PREPARING ->"Preparing your $medium…";else ->"Exporting your $medium"},
                        color=Color.White,fontWeight=FontWeight.SemiBold,fontSize=21.sp,textAlign=TextAlign.Center)
                    Spacer(Modifier.height(10.dp))
                    Text(if(state.phase==ExportPhase.SAVING) if(state.audioOnly) "Finishing up in Downloads/CutAgent" else "Finishing up in Movies/CutAgent" else "Your edit is saved. You can leave the app while export continues.",
                        color=Muted,textAlign=TextAlign.Center,fontSize=13.sp)
                    Spacer(Modifier.height(24.dp))
                    OutlinedButton(onClick={cancelRequested=true;onCancel()},enabled=!cancelling) {Text(if(cancelling) "Stopping…" else "Cancel export")}
                }
            }
        }
    }
}
