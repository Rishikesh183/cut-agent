@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.data.EditorLibrary
import com.cutagent.editor.model.SoundCatalog
import kotlinx.coroutines.CancellationException
import java.util.Locale

/** Placed inside the scrollable lower controls panel; never covers the preview. */
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class,androidx.media3.common.util.ExperimentalApi::class])
@Composable internal fun SoundEffectsLibrary(vm: EditorViewModel) {
    val context=LocalContext.current.applicationContext
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var catalog by remember {mutableStateOf<SoundCatalog?>(null)}
    var error by remember {mutableStateOf<String?>(null)}
    var active by remember {mutableStateOf<String?>(null)}
    var attempt by remember {mutableIntStateOf(0)}
    var samplePlayer by remember {mutableStateOf<ExoPlayer?>(null)}
    // Allocate a decoder only on the first audition; one instance is reused until the panel closes.
    DisposableEffect(lifecycle) {
        vm.player?.pause()
        val observer=LifecycleEventObserver {_,event ->if(event==Lifecycle.Event.ON_STOP) {samplePlayer?.stop();active=null}}
        lifecycle.addObserver(observer)
        onDispose {lifecycle.removeObserver(observer);samplePlayer?.release();samplePlayer=null}
    }
    LaunchedEffect(attempt) {
        error=null
        try {catalog=EditorLibrary.sounds(context)} catch(e: CancellationException) {throw e}
        catch(_: Exception) {error="The sound library could not be opened."}
    }
    Text("Sound effects",fontWeight=FontWeight.SemiBold,fontSize=17.sp)
    Text("Preview a cue, then add it at the playhead. Volume starts at 70%.",color=Muted,fontSize=12.sp)
    Spacer(Modifier.height(8.dp))
    catalog?.sounds?.forEach {cue ->
        Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            IconButton(onClick={
                if(active==cue.id) {samplePlayer?.stop();active=null}
                else try {
                    vm.player?.pause();error=null
                    val player=samplePlayer ?: ExoPlayer.Builder(context).build().also {p ->
                        p.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SONIFICATION).build(),true)
                        p.setHandleAudioBecomingNoisy(true)
                        p.addListener(object: Player.Listener {
                            override fun onPlaybackStateChanged(playbackState: Int) {if(playbackState==Player.STATE_ENDED) active=null}
                            override fun onPlayerError(e: PlaybackException) {active=null;error="Could not preview this sound. Try again."}
                            override fun onPlayWhenReadyChanged(playWhenReady: Boolean,reason: Int) {if(!playWhenReady) active=null}
                        })
                        samplePlayer=p
                    }
                    player.setMediaItem(MediaItem.fromUri("asset:///${cue.asset}"));player.volume=cue.defaultVolume
                    player.prepare();player.play();active=cue.id
                } catch(_: Exception) {active=null;error="Could not preview this sound. Try again."}
            },enabled=!vm.busy) {Icon(if(active==cue.id) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                if(active==cue.id) "Stop ${cue.name}" else "Preview ${cue.name}",tint=Lime)}
            Column(Modifier.weight(1f)) {
                Text(cue.name,fontWeight=FontWeight.SemiBold,fontSize=14.sp)
                Text("${String.format(Locale.US,"%.2f",cue.durationUs/1_000_000.0)}s · ${cue.description}",fontSize=11.sp,color=Muted)
            }
            TextButton(onClick={samplePlayer?.stop();active=null;vm.addSoundEffect(cue.id)},enabled=!vm.busy && vm.project.durationUs>0 && vm.project.music.size<8) {Text("Add")}
        }
        HorizontalDivider(color=Muted.copy(alpha=.15f))
    }
    if(catalog==null && error==null) LinearProgressIndicator(Modifier.fillMaxWidth())
    if(error!=null) {Text(error!!,color=MaterialTheme.colorScheme.error,fontSize=12.sp);if(catalog==null) TextButton(onClick={attempt++}) {Text("Retry")}}
    if(vm.project.music.size>=8) Text("Eight audio layers are already in this edit. Remove one to add another cue.",color=Muted,fontSize=12.sp)
    Spacer(Modifier.height(12.dp))
    Text("Offline starter pack · original sounds · no attribution needed. Cues keep their short duration and trim at the video end.",color=Muted,fontSize=11.sp)
}
