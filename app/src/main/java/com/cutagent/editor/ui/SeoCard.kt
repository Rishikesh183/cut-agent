package com.cutagent.editor.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cutagent.editor.motion.MotionController
import com.cutagent.editor.motion.MotionJob

/** YouTube + Instagram upload copy for the finished video: tap Copy on any field, or save everything as a .txt. */
@Composable
fun SeoCard(job: MotionJob,motion: MotionController,idle: Boolean,name: String) {
    var notes by remember {mutableStateOf("")}
    Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(16.dp)).padding(14.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text("UPLOAD COPY · YOUTUBE & INSTAGRAM",color=Muted,fontSize=11.sp,letterSpacing=1.5.sp)
        val seo=job.seo
        when {
            job.seoWriting -> Row(verticalAlignment=Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp),strokeWidth=2.dp);Spacer(Modifier.width(10.dp))
                Text("Writing upload copy and designing the thumbnail…",color=Muted,fontSize=13.sp)
            }
            seo==null -> {
                if(job.seoError.isNotBlank()) Text("Could not write it: ${job.seoError.takeLast(160)}",color=MaterialTheme.colorScheme.error,fontSize=12.sp)
                Button(onClick={motion.writeSeo()},enabled=idle,modifier=Modifier.fillMaxWidth()) {Text("Create upload copy & thumbnail")}
            }
            else -> {
                seo.thumbnail?.let { ThumbnailCard(job.id,it,motion.config) }
                if(seo.thumbnail==null && seo.thumbnailError.isBlank()) {
                    Text("Rewrite the upload copy on the updated PC server to add a thumbnail.",color=Muted,fontSize=13.sp)
                }
                if(seo.thumbnailError.isNotBlank()) Text(seo.thumbnailError,color=MaterialTheme.colorScheme.error)
                Text("YouTube",fontWeight=FontWeight.SemiBold,color=Lime)
                CopyField("Title",seo.youtube.title)
                seo.youtube.altTitles.forEachIndexed {i,t -> CopyField("Other title ${i+1}",t)}
                CopyField("Description",seo.youtube.description,collapsed=true)
                CopyField("Keywords",seo.youtube.keywords.joinToString(", "))
                HorizontalDivider(color=Muted.copy(alpha=.2f))
                Text("Instagram",fontWeight=FontWeight.SemiBold,color=Lime)
                CopyField("Caption",seo.instagram.caption,collapsed=true)
                CopyField("Keywords",seo.instagram.keywords.joinToString(", "))
                if(seo.instagram.altText.isNotBlank()) CopyField("Alt text (Advanced settings › Accessibility)",seo.instagram.altText)
                Button(onClick={motion.downloadSeo(name)},enabled=idle,modifier=Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Download,null);Spacer(Modifier.width(8.dp));Text("Download as .txt")
                }
                OutlinedTextField(notes,{notes=it},label={Text("Notes for a rewrite (optional)")},
                    placeholder={Text("e.g. shorter title, mention the auction")},modifier=Modifier.fillMaxWidth())
                OutlinedButton(onClick={motion.writeSeo(notes)},enabled=idle,modifier=Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Refresh,null);Spacer(Modifier.width(8.dp));Text("Rewrite")
                }
            }
        }
        motion.notice?.let {Text(it,color=Lime,fontSize=12.sp)}
    }
}

@Composable
private fun CopyField(label: String,text: String,collapsed: Boolean=false) {
    if(text.isBlank()) return
    val context=LocalContext.current
    var open by remember(text) {mutableStateOf(!collapsed)}
    Column(verticalArrangement=Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(label,color=Muted,fontSize=12.sp,modifier=Modifier.weight(1f))
            TextButton(onClick={copy(context,label,text)},contentPadding=PaddingValues(horizontal=8.dp)) {
                Icon(Icons.Outlined.ContentCopy,null,Modifier.size(16.dp));Spacer(Modifier.width(6.dp));Text("Copy",fontSize=13.sp)
            }
        }
        Text(text,fontSize=14.sp,maxLines=if(open) Int.MAX_VALUE else 4,
            modifier=if(collapsed) Modifier.clickable {open=!open} else Modifier)
        if(collapsed && !open) Text("Tap to show all",color=Muted,fontSize=11.sp,modifier=Modifier.clickable {open=true})
    }
}

private fun copy(context: Context,label: String,text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label,text))
    Toast.makeText(context,"$label copied",Toast.LENGTH_SHORT).show()
}
