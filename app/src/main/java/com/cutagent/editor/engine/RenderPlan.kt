@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.engine

import android.graphics.Bitmap
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.OverlaySettings
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.common.util.Size
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import com.cutagent.editor.model.*
import com.google.common.collect.ImmutableList
import java.io.File

@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class,androidx.media3.common.util.ExperimentalApi::class])
object RenderPlan {
    private const val MAX_OVERLAYS_PER_PASS=15
    fun build(project: Project,sources: Map<String,Source>,preview: Boolean=false,draft: (() -> GeometryDraft?)?=null,clipDraft: (() -> Clip?)?=null,overlayDraft: (() -> OverlayDraft?)?=null,live: (() -> Project)?=null,previewEdge: Int=1280): Composition {
        Validator.validate(project,sources)
        require(project.clips.isNotEmpty()) { "Add a video or photo first" }
        val requested=CanvasSize.resolve(project,sources)
        val dimensions=if(preview) CanvasSize.preview(requested,previewEdge) else requested
        val output=project.output.copy(width=dimensions.width,height=dimensions.height)
        val hasCrossfades=project.clips.any {it.transition.preset=="photo_crossfade"}
        val renderLive: (() -> Project)?=if(!hasCrossfades || live==null) live else {
            var last: Project?=null;var expanded: Project?=null
            {val current=live();if(current!==last && current!=last) {last=current;expanded=current.copy(images=PhotoCrossfades.overlays(current,sources)+current.images)};checkNotNull(expanded)}
        }
        val stills=project.clips.filter {it.background==null && sources[it.sourceId]?.image==true}.map {it.id}.toSet()
        val shared=EditorEffect.timeline(project.clips.first(),dimensions,output,draft,clipDraft,renderLive,project,stills)
        val items=project.clips.map { clip ->
            val source=if(clip.background==null) sources.getValue(clip.sourceId) else null
            if(source!=null) require(File(source.path).isFile) { "Missing source: ${source.name}" }
            // A bundled image supplies Media3's frame clock. Color/gradient pixels are
            // generated in the shared shader at the current canvas resolution.
            val media=MediaItem.Builder().setUri(if(source==null) Uri.parse("asset:///background-seed.png") else Uri.fromFile(File(source.path)))
            // Managed imports have extensionless paths. Transformer chooses its image
            // loader from this MIME type; sniffing them as video fails on still tracks.
            media.setMimeType(source?.mime ?: "image/png")
            if(source==null || source.image) media.setImageDurationMs((clip.outUs+999)/1000)
            media.setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
                .setStartPositionUs(clip.inUs).setEndPositionUs(clip.outUs).build())
            // Plain clips share one effect so joins never rebuild the GL chain (see EditorEffect.timeline).
            val video=if(clip.cutout.mode=="off") listOf<Effect>(shared) else buildList<Effect> {
                if(source?.image==true) add(StraightAlphaEffect())
                add(PersonCutoutEffect(clip.cutout,source?.image==true,preview))
                add(EditorEffect(clip,dimensions,output,draft,clipDraft,live=renderLive,timeline=project))
            }
            val audio=listOf(AudioGain(if(clip.muted || project.muted) 0f else clip.volume,clip.outUs-clip.inUs))
            // A still lasts as long as the clip shows it. Media3 sizes the still's generated silence from this,
            // so a long nominal source duration would put the audio far ahead of the video and stall export.
            EditedMediaItem.Builder(media.build()).setDurationUs(if(source==null || source.image) clip.outUs else source.durationUs)
                .setFrameRate(output.fps)
                .setSpeed(object: SpeedProvider {
                    override fun getSpeed(timeUs: Long)=clip.speed
                    override fun getNextSpeedChangeTimeUs(timeUs: Long)=C.TIME_UNSET
                })
                .setEffects(Effects(audio,video)).build()
        }
        // Explicit tracks synthesize silence for photos and silent video, preserving the clock.
        // Media3 composites the first registered video stream on top. All streams have
        // the full edit duration, including transparent leading/trailing gaps.
        // A contiguous run of ordinary photos above the native video/cutout stack
        // can use cached textures. Keeping other layers native preserves exact z-order.
        val crossfadePhotos=PhotoCrossfades.overlays(project,sources)
        val generatedIds=crossfadePhotos.map {it.id}.toSet()
        val renderImages=crossfadePhotos+project.images
        // A second video stream freezes Media3's compositor at clip joins on a Galaxy A15: the sound runs on over a stuck picture.
        // So preview keeps one stream wherever it can: stills are overlays, and a silent moving cut-out shows as one still cut-out
        // that follows the same keys. Exports use the real layers.
        val photos=if(!preview) emptyList() else RenderTracks.liftable(renderImages) {
            val source=sources[it.sourceId]
            val still=source?.image==true && it.cutout.mode=="off"
            it.id !in generatedIds && (still || CutoutStill.stands(it,source)) && VideoLooks.photoCacheEligible(it)
        }
        val photoIds=photos.map {it.id}.toSet()
        val stacked=renderImages.filterNot {it.id in photoIds}.asReversed()
        // Crossfade windows never overlap: each ends no later than the next cut.
        // Share one video input across all joins instead of retaining one GPU
        // stream/texture pool for every photo in a long sequence.
        // Other layers that never meet in time share a track too (z-order of overlapping layers kept).
        val layerTracks=RenderTracks.pack(stacked.filterNot {it.id in generatedIds})+
            if(crossfadePhotos.isEmpty()) emptyList() else listOf(crossfadePhotos)
        val sequences=layerTracks.map {layers ->
            // Muted overlay videos (e.g. a person cut-out of the main take) get no audio track at all.
            // An overlay audio stream with leading/trailing gaps can stall Media3's audio mixer mid-export.
            val hasAudio=layers.any {!it.muted && it.volume>0f && sources.getValue(it.sourceId).let {s ->!s.image && s.hasAudio}}
            val sequence=EditedMediaItemSequence.Builder(if(hasAudio) setOf(C.TRACK_TYPE_AUDIO,C.TRACK_TYPE_VIDEO) else setOf(C.TRACK_TYPE_VIDEO))
            var cursor=0L
            for(layer in layers) {
                require(layer.startUs>=cursor) {"Render track items must not overlap"}
                val source=sources.getValue(layer.sourceId)
                require(File(source.path).isFile) {"Missing overlay: ${source.name}"}
                val media=MediaItem.Builder().setUri(Uri.fromFile(File(source.path))).setMimeType(source.mime)
                val sourceSpan=layer.sourceSpanUs
                if(source.image) media.setImageDurationMs((layer.inUs+sourceSpan+999)/1000)
                media.setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionUs(layer.inUs).setEndPositionUs(layer.inUs+sourceSpan).build())
                val clip=layer.asClip()
                val effects=buildList<Effect> {
                    if(source.image) add(StraightAlphaEffect())
                    if(layer.cutout.mode!="off") add(PersonCutoutEffect(layer.cutout,source.image,preview))
                    add(EditorEffect(clip,dimensions,output,overlay=layer,overlayDraft=overlayDraft,live=renderLive,timeline=project))
                }
                val item=EditedMediaItem.Builder(media.build()).setDurationUs(if(source.image) layer.inUs+sourceSpan else source.durationUs)
                    .setSpeed(object: SpeedProvider {
                        override fun getSpeed(timeUs: Long)=layer.speed
                        override fun getNextSpeedChangeTimeUs(timeUs: Long)=C.TIME_UNSET
                    })
                    .setRemoveAudio(!hasAudio)
                    .setFrameRate(output.fps).setEffects(Effects(listOf(AudioGain(if(project.muted||layer.muted) 0f else layer.volume,sourceSpan)),effects)).build()
                if(layer.startUs>cursor) sequence.addGap(layer.startUs-cursor)
                sequence.addItem(item)
                cursor=layer.endUs
            }
            if(cursor<project.durationUs) sequence.addGap(project.durationUs-cursor)
            sequence.build()
        }.toMutableList()
        sequences+=EditedMediaItemSequence.withAudioAndVideoFrom(items)
        project.music.forEach { music ->
            val source=sources.getValue(music.sourceId)
            val span=music.endUs-music.startUs
            val item=EditedMediaItem.Builder(MediaItem.Builder().setUri(Uri.fromFile(File(source.path))).setMimeType(source.mime)
                .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionUs(music.inUs)
                    .setEndPositionUs(music.inUs+span).build()).build())
                .setDurationUs(source.durationUs).setRemoveVideo(true)
                .setEffects(Effects(listOf(AudioGain(if(project.muted||music.muted) 0f else music.volume,span,music.fadeInUs,music.fadeOutUs)),emptyList())).build()
            val sequence=EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
            if(music.startUs>0) sequence.addGap(music.startUs)
            sequence.addItem(item)
            if(music.endUs<project.durationUs) sequence.addGap(project.durationUs-music.endUs)
            sequences+=sequence.build()
        }
        // Layers that never meet share one overlay, and a pass holds at most 15 of them.
        val photo={layer: ImageLayer ->
            val source=sources.getValue(layer.sourceId)
            if(source.image) TimedPhoto(layer,source,output,overlayDraft,live)
            else TimedPhoto(layer,source,output,overlayDraft,live) {CutoutStill.load(it,layer)}
        }
        val overlays: List<TextureOverlay> = RenderTracks.pack(photos.asReversed()).asReversed().map {lane ->
            lane.singleOrNull()?.let(photo) ?:TimedPhotoLane(lane.map(photo))
        }+titleOverlays(project.titles,output,overlayDraft,live)+
            listOfNotNull(output.watermarkTitle(project.durationUs)?.let { TimedTitle(it,output,null) })
        val effects=overlays.chunked(MAX_OVERLAYS_PER_PASS).map<List<TextureOverlay>,Effect> {OverlayEffect(ImmutableList.copyOf(it))}
        val composition=Composition.Builder(sequences)
        // SingleInputVideoGraph only accepts DEFAULT settings. A custom compositor
        // is needed solely when independent photo/video layers add video inputs.
        if(layerTracks.isNotEmpty()) composition.setVideoCompositorSettings(object: VideoCompositorSettings {
            override fun getOutputSize(inputSizes: MutableList<Size>)=Size(dimensions.width,dimensions.height)
            override fun getOverlaySettings(inputId: Int,presentationTimeUs: Long): OverlaySettings {
                val layers=layerTracks.getOrNull(inputId)
                return StaticOverlaySettings.Builder().setAlphaScale(if(layers==null || layers.any {presentationTimeUs in it.startUs until it.endUs}) 1f else 0f).build()
            }
        })
        return composition.setEffects(Effects(emptyList(),effects)).build()
    }
}

@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
internal class TimedTitle(private val title: Title,private val output: Output,private val draft: (() -> OverlayDraft?)?,private val live: (() -> Project)?=null): BitmapOverlay() {
    private var bitmap: Bitmap?=null
    private var rasterKey: Title?=null
    private var rasterVisibleEnd=-1
    private var rasterWord=-2
    private var rasterPhase=-1
    private var revealText: String?=null
    private var revealEnds=IntArray(0)
    private var words=emptyList<CaptionWord>()
    private var wordEnds=IntArray(0)
    private var snapshot: List<Title>? = null
    private var currentTitle = title
    private fun visual(): Title {
        draft?.invoke()?.title?.takeIf {it.id==title.id}?.let {return it}
        val list=live?.invoke()?.titles ?: return title
        if(list!==snapshot) {
            currentTitle=list.firstOrNull {it.id==title.id} ?: title
            snapshot=list
        }
        return currentTitle
    }
    private val transparent=OverlayPlaceholder()
    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val value=TextCounters.at(visual(),presentationTimeUs).forRendering()
        if(presentationTimeUs<value.startUs || presentationTimeUs>=value.endUs) {
            return transparent.get()
        }
        val key=Title(id=title.id,text=value.text,size=value.size,color=value.color,bold=value.bold,endUs=SECOND,wrapWidth=value.wrapWidth,alignment=value.alignment,font=value.font,decoration=value.decoration,wordStyle=value.wordStyle)
        if(value.text!=revealText) {revealText=value.text;revealEnds=TextReveal.boundaries(value.text);words=CaptionWords.words(value.text);wordEnds=words.map {it.end}.toIntArray()}
        val activeWord=CaptionWords.active(value,presentationTimeUs,words)
        val frame=CaptionWords.frame(value,presentationTimeUs,words,activeWord,revealEnds)
        val visibleEnd=minOf(frame.visible,TextReveal.visibleEnd(value,presentationTimeUs,if(value.entrance.preset=="word_reveal") wordEnds else revealEnds))
        if(bitmap==null || key!=rasterKey || visibleEnd!=rasterVisibleEnd || activeWord!=rasterWord || rasterPhase!=frame.phase) {
            bitmap?.recycle();bitmap=TitleRaster.bitmap(value,output,visibleEnd,activeWord,frame.phase)
            rasterPhase=frame.phase
            rasterKey=key;rasterVisibleEnd=visibleEnd;rasterWord=activeWord
        }
        return checkNotNull(bitmap)
    }
    override fun getOverlaySettings(presentationTimeUs: Long)=titleOverlaySettings(visual(),presentationTimeUs)
    override fun release() {
        try {super.release()} finally {
            bitmap?.recycle();bitmap=null;transparent.release()
            rasterKey=null;rasterVisibleEnd=-1;rasterWord=-2
        }
    }
}

// Settings are read after texture upload. Keep them free of bitmap/cache mutations.
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
internal fun titleOverlaySettings(visual: Title,presentationTimeUs: Long): OverlaySettings {
    val active=presentationTimeUs>=visual.startUs && presentationTimeUs<visual.endUs
    val t=presentationTimeUs-visual.startUs; val d=visual.endUs-visual.startUs
    val enter=animationPose(visual.entrance,t,d); val exit=animationPose(visual.exit,t,d,true)
    return StaticOverlaySettings.Builder().setAlphaScale(if(active) enter.alpha*exit.alpha else 0f)
        .setBackgroundFrameAnchor((visual.x*2-1+(enter.x+exit.x)*.12f).coerceIn(-1f,1f),
            (1-visual.y*2+(enter.y+exit.y)*.12f).coerceIn(-1f,1f))
        .setScale(enter.scale*exit.scale*visual.scale*visual.stretchX,enter.scale*exit.scale*visual.scale*visual.stretchY)
        .setRotationDegrees(-visual.rotation+enter.rotation+exit.rotation).build()
}
