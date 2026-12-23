package com.cutagent.editor.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.math.roundToLong

fun newId(): String = UUID.randomUUID().toString()
const val SECOND = 1_000_000L
const val MIN_CLIP = 50_000L
fun seconds(us: Long): Double = us / 1_000_000.0
fun micros(seconds: Double): Long {
    require(seconds.isFinite() && seconds >= 0 && seconds < Long.MAX_VALUE / 1_000_000.0)
    return (seconds * 1_000_000).roundToLong()
}
val projectJson = Json { encodeDefaults = true; ignoreUnknownKeys = false }

// Native storage has its own format marker; it never impersonates the guide's v1 interchange.
@Serializable data class Project(
    val format: String = "cutagent-native", val version: Int = 15,
    val clips: List<Clip> = emptyList(), val titles: List<Title> = emptyList(),
    val music: List<Music> = emptyList(), val output: Output = Output(ratio="original"), val muted: Boolean = false,
    val images: List<ImageLayer> = emptyList()
) {
    val durationUs: Long get() = clips.sumOf { it.durationUs }
    fun placements(): List<Placement> {
        var time = 0L
        return clips.map { clip -> Placement(clip, time).also { time += clip.durationUs } }
    }
}
@Serializable data class Source(
    val id: String = newId(), val path: String, val name: String, val mime: String,
    val durationUs: Long, val width: Int = 0, val height: Int = 0,
    val hasAudio: Boolean = false, val digest: String = "", val rotationDegrees: Int = 0,
    val metadataVersion: Int = 0
) {
    val image: Boolean get() = mime.startsWith("image/")
    val displayWidth: Int get() = if(rotationDegrees % 180 != 0) height else width
    val displayHeight: Int get() = if(rotationDegrees % 180 != 0) width else height
}
// "custom" is the decoding default so v1 output objects retain their saved dimensions.
@Serializable data class Output(val width: Int = 1280, val height: Int = 720, val fps: Int = 30,
    val cover: Boolean = false, val ratio: String = "custom", val background: String = "#000000",
    val fillMode: String="solid",val blurFill: Float=.6f,val blurFillDim: Float=.15f,
    val watermark: String="")

fun Output.watermarkTitle(duration: Long): Title? {
    val label=watermark.trim().replace(Regex("\\s+")," ").take(24)
    if(label.isEmpty() || duration<=0) return null
    val portrait=height>width
    val size=minOf(if(portrait) 12f else 18f,(if(portrait) 136f else 265f)/label.length)
    return Title(id="output-watermark",text=label,endUs=duration,x=if(portrait) .762f else .85f,
        y=.93f,size=size,font="montserrat_black",decoration=TextDecoration(
            background="#0C1016",backgroundOpacity=.68f,padding=4f,cornerRadius=2f,shadow="none"))
}
@Serializable data class Clip(
    val id: String = newId(), val sourceId: String="", val inUs: Long = 0, val outUs: Long,
    val speed: Float = 1f, val volume: Float = 1f, val muted: Boolean = false,
    val effects: Grade = Grade(), val mask: Mask = Mask(), val keys: List<MotionKey> = emptyList(),
    val entrance: Animation = Animation(), val exit: Animation = Animation(),
    val geometry: ClipGeometry = ClipGeometry(),val cutout: Cutout=Cutout(),val background: Background?=null,
    val transition: ClipTransition=ClipTransition(),val opacity: Float=1f,
    val stretchX: Float=1f,val stretchY: Float=1f,val maskLocal: Boolean=false,
    val pointEffects: List<PointEffect> =emptyList(),val frame: PhotoFrame=PhotoFrame()
) { val durationUs: Long get() = ((outUs - inUs) / speed.toDouble()).roundToLong() }
@Serializable data class Grade(
    val brightness: Float = 0f, val contrast: Float = 1f, val saturation: Float = 1f,
    val gamma: Float = 1f, val vignette: Float = 0f, val rotation: Float = 0f,
    val flipX: Boolean = false, val flipY: Boolean = false, val mirror: String = "none",
    val look: String="none",val lookAmount: Float=1f,val warmth: Float=0f,val tint: Float=0f,val fade: Float=0f,
    val effect: String="none",val effectAmount: Float=.5f,val effectSpeed: Float=1f,val clockOffsetUs: Long=0
)
@Serializable data class Mask(val shape: String = "none", val size: Float = 1f, val x: Float = .5f,
    val y: Float = .5f, val feather: Float = 0f, val angle: Float = 0f, val invert: Boolean = false,
    /** A ring along the mask edge, on the visible side, in 720-high canvas units (0 = none). */
    val stroke: Float = 0f, val strokeColor: String = "#FFFFFF")
@Serializable data class MotionKey(val timeUs: Long, val scale: Float = 1f, val x: Float = .5f,
    val y: Float = .5f, val rotation: Float = 0f, val easing: String = "linear", val easeStart: Float = 0f, val easeEnd: Float = 1f,
    val opacity: Float=1f,val blur: Float=0f,val maskX: Float?=null,val maskY: Float?=null)
@Serializable data class Animation(val preset: String = "none", val durationUs: Long = 400_000L)
@Serializable data class Title(val id: String = newId(), val text: String = "Your story, your cut.",
    val startUs: Long = 0, val endUs: Long, val x: Float = .5f, val y: Float = .8f,
    val size: Float = 42f, val color: String = "#FFFFFF", val bold: Boolean = true,
    val entrance: Animation = Animation(), val exit: Animation = Animation(),
    val stretchX: Float=1f,val stretchY: Float=1f,val rotation: Float=0f,val scale: Float=1f,
    val wrapWidth: Float=0f,val alignment: String="center",val font: String="system",
    val decoration: TextDecoration=TextDecoration(),val captionGroupId: String="",
    val wordStyle: CaptionWordStyle=CaptionWordStyle(),val capitalize: Boolean=false,val counter: TextCounter=TextCounter(),
    /** Speech-synced start of each word, relative to startUs. Ignored (estimated instead) once the word count changes. */
    val wordStartsUs: List<Long> =emptyList(),val customCaptionStyle: Boolean=false) {
    val displayText: String get()=if(capitalize) text.uppercase(java.util.Locale.ROOT) else text
    /** New timing that keeps speech-synced word starts on the same moments of the timeline. */
    fun retimed(start: Long,end: Long): Title=copy(startUs=start,endUs=end,wordStartsUs=wordStartsUs.map {(it+startUs-start).coerceAtLeast(0)})
    fun forRendering(): Title=if(capitalize) copy(text=displayText,capitalize=false) else this
}
/** shadow: soft (the original small drop shadow), none, hard (crisp offset block) or glow (neon halo in shadowColor).
 * backgroundMode: block (one plate behind the whole text) or lines (a plate hugging each line). */
@Serializable data class TextDecoration(val background: String="",val backgroundOpacity: Float=.85f,
    val padding: Float=0f,val cornerRadius: Float=8f,val strokeColor: String="#000000",val strokeWidth: Float=0f,
    val shadow: String="soft",val shadowColor: String="#000000",val backgroundMode: String="block") {
    companion object {
        val shadows=listOf("none","soft","hard","glow")
        val backgroundModes=listOf("block","lines")
    }
}
@Serializable data class Music(val id: String = newId(), val sourceId: String, val inUs: Long = 0,
    val startUs: Long = 0, val endUs: Long, val volume: Float = .5f, val muted: Boolean = false,
    val fadeInUs: Long = 0, val fadeOutUs: Long = 0)
@Serializable data class ImageLayer(val id: String=newId(),val sourceId: String,val startUs: Long=0,val endUs: Long,
    val x: Float=.5f,val y: Float=.5f,val width: Float=.35f,val opacity: Float=1f,val rotation: Float=0f,
    val crop: SourceCrop=SourceCrop(),val inUs: Long=0,val volume: Float=1f,val muted: Boolean=false,
    val cutout: Cutout=Cutout(),val stretchX: Float=1f,val stretchY: Float=1f,
    val effects: Grade=Grade(),val mask: Mask=Mask(),val maskCanvas: Boolean=false,val speed: Float=1f,
    val keys: List<MotionKey> =emptyList(),val entrance: Animation=Animation(),val exit: Animation=Animation(),
    val sourceOutUs: Long?=null,val frame: PhotoFrame=PhotoFrame(),val pointEffects: List<PointEffect> =emptyList()) {
    val sourceSpanUs: Long get()=sourceOutUs?.minus(inUs) ?:kotlin.math.round((endUs-startUs)*speed.toDouble()).toLong()
    fun asClip()=Clip(id=id,sourceId=sourceId,inUs=inUs,outUs=inUs+sourceSpanUs,speed=speed,effects=effects.copy(rotation=rotation),
        keys=keys,entrance=entrance,exit=exit,opacity=opacity,stretchX=stretchX,stretchY=stretchY,pointEffects=pointEffects,frame=frame)
}
data class Placement(val clip: Clip, val startUs: Long) { val endUs get() = startUs + clip.durationUs }

object Validator {
    fun validate(p: Project, sources: Map<String, Source>) {
        require(p.format == "cutagent-native" && p.version == 15) { "Unsupported project format or version" }
        ClipTransitions.validate(p)
        require(p.clips.size <= 1000 && p.titles.size <= 200 && p.music.size <= 8)
        require(p.images.size<=64) {"Up to 64 photo and video overlays per project."}
        val ids = p.clips.map { it.id } + p.titles.map { it.id } + p.music.map { it.id } + p.images.map {it.id}
        require(ids.all { it.isNotBlank() } && ids.distinct().size == ids.size) { "Duplicate layer IDs" }
        val canvas=CanvasSize.resolve(p,sources)
        require(canvas.width in 2..16384 && canvas.width % 2 == 0 && canvas.height in 2..16384 && canvas.height % 2 == 0) { "Canvas dimensions must be even and between 2 and 16384 pixels" }
        require(p.output.fps in 12..60 && p.output.ratio in CanvasSize.ratios + "custom")
        require(Regex("#[0-9A-Fa-f]{6}").matches(p.output.background)) { "Choose a canvas color in #RRGGBB format" }
        require(p.output.fillMode in listOf("solid","blur") && p.output.blurFill in 0f..1f && p.output.blurFillDim in 0f..1f)
        PhotoCrossfades.validate(p,sources)
        p.clips.forEach { c ->
            val limit=if(c.background!=null) {
                Backgrounds.validate(c.background)
                require(c.sourceId.isEmpty() && c.cutout.mode=="off" && c.speed==1f) {"Background clips cannot have a media source, person cutout or speed change"}
                Backgrounds.MAX_DURATION
            } else {
                val s=requireNotNull(sources[c.sourceId]) {"Media is missing. Reimport the original."}
                require(s.image || s.mime.startsWith("video/"))
                s.durationUs
            }
            require(c.inUs >= 0 && c.outUs - c.inUs >= MIN_CLIP && c.outUs <= limit) { "Trim is outside the source" }
            require(c.speed.isFinite() && c.speed in .25f..4f)
            require(c.volume.isFinite() && c.volume in 0f..2f)
            CanvasGeometry.validate(c.geometry)
            Cutouts.validate(c.cutout)
            VisualTools.validate(c.effects);VisualTools.validate(c.mask)
            PointEffects.validate(c.pointEffects,c.durationUs)
            PhotoFrames.validate(c.frame)
            require(c.opacity in 0f..1f && c.stretchX in .1f..8f && c.stretchY in .1f..8f)
            require(c.keys.size <= 400 && c.keys.zipWithNext().all { (a,b) -> a.timeUs < b.timeUs })
            c.keys.forEach { k ->
                require(k.timeUs in 0..c.durationUs && k.scale in -8f..8f && k.x in -2f..3f && k.y in -2f..3f && k.rotation in -360f..360f)
                Motion.validateExtra(k)
                require(k.easing in Motion.easings)
                require(k.easeStart in 0f..1f && k.easeEnd in 0f..1f && k.easeEnd > k.easeStart)
            }
            animation(c.entrance); animation(c.exit)
        }
        p.titles.forEach {
            TextCounters.validate(it.counter)
            CaptionWords.validate(it.wordStyle)
            val decoration=it.decoration
            val hex=Regex("#[0-9A-Fa-f]{6}")
            require((decoration.background.isEmpty() || hex.matches(decoration.background)) && hex.matches(decoration.strokeColor) &&
                decoration.backgroundOpacity in 0f..1f && decoration.padding in 0f..48f && decoration.cornerRadius in 0f..48f && decoration.strokeWidth in 0f..12f &&
                decoration.shadow in TextDecoration.shadows && hex.matches(decoration.shadowColor) && decoration.backgroundMode in TextDecoration.backgroundModes) {"Invalid text background or outline"}
            require(it.captionGroupId.length<=100) {"Invalid caption group"}
            require(it.wordStartsUs.size<=200 && it.wordStartsUs.all {w ->w>=0} && it.wordStartsUs.zipWithNext().all {(a,b) ->a<=b}) {"Invalid caption word timing"}
            require(it.wrapWidth in 0f..2f && it.alignment in listOf("left","center","right") && TextStyle.validFont(it.font)) {"Invalid text layout or font"}
            require(it.stretchX in .1f..8f && it.stretchY in .1f..8f && it.rotation in -180f..180f && it.scale in .1f..8f) {"Invalid text transform"}
            require(it.text.isNotBlank() && it.text.length <= 1000 && it.startUs >= 0 && it.endUs > it.startUs && it.endUs <= p.durationUs)
            require(it.x in 0f..1f && it.y in 0f..1f && it.size in 12f..180f && Regex("#[0-9A-Fa-f]{6}").matches(it.color))
            animation(it.entrance,textEntrance=true); animation(it.exit)
        }
        p.images.forEach {layer ->
            VisualTools.validate(layer.effects);VisualTools.validate(layer.mask)
            require(layer.stretchX in .1f..8f && layer.stretchY in .1f..8f) {"Invalid overlay stretch"}
            val source=requireNotNull(sources[layer.sourceId]) {"Overlay source is missing"}
            require(source.image || source.mime.startsWith("video/")) {"Overlays need a photo or video"}
            require(layer.startUs>=0 && layer.endUs>layer.startUs && layer.endUs<=p.durationUs) {"Keep image timing inside the edit"}
            require(layer.speed in .25f..4f && layer.speed.isFinite())
            val span=layer.sourceSpanUs
            require(span>0 && kotlin.math.abs(kotlin.math.round(span/layer.speed.toDouble()).toLong()-(layer.endUs-layer.startUs))<=2) {"Overlay source timing does not match its duration"}
            require(layer.inUs>=0 && layer.inUs<=Long.MAX_VALUE-span && (source.image || layer.inUs<=source.durationUs-span)) {"Overlay timing exceeds its source video"}
            require(layer.volume in 0f..2f) {"Invalid overlay volume"}
            require(layer.x in 0f..1f && layer.y in 0f..1f && layer.width in .01f..16f && layer.opacity in 0f..1f && layer.rotation in -180f..180f) {"Invalid image size, position or opacity"}
            require(layer.keys.size<=400 && layer.keys.zipWithNext().all {(a,b) ->a.timeUs<b.timeUs})
            layer.keys.forEach {k ->require(k.timeUs in 0..(layer.endUs-layer.startUs) && k.scale in -8f..8f && k.x in -2f..3f && k.y in -2f..3f && k.rotation in -360f..360f)
                Motion.validateExtra(k)
                require(k.easing in Motion.easings && k.easeStart in 0f..1f && k.easeEnd in 0f..1f && k.easeEnd>k.easeStart)}
            animation(layer.entrance);animation(layer.exit)
            CanvasGeometry.validate(ClipGeometry(crop=layer.crop))
            Cutouts.validate(layer.cutout)
            PhotoFrames.validate(layer.frame)
            PointEffects.validate(layer.pointEffects,layer.endUs-layer.startUs)
        }
        var activeVideos=0
        // The extra slots are for stills. Keep the original project-wide video budget.
        val videos=p.images.filter {sources[it.sourceId]?.image==false}
        require(videos.size<=32) {"Up to 32 video overlays per project."}
        videos.flatMap {listOf(it.startUs to 1,it.endUs to -1)}
            .sortedWith(compareBy<Pair<Long,Int>> {it.first}.thenBy {it.second}).forEach {
                activeVideos+=it.second
                require(activeVideos<=3) {"Up to three video overlays can overlap. Move or shorten a layer."}
            }
        var activeOverlays=0
        (p.titles.flatMap {listOf(it.startUs to 1,it.endUs to -1)} + p.images.flatMap {listOf(it.startUs to 1,it.endUs to -1)})
            .sortedWith(compareBy<Pair<Long,Int>> {it.first}.thenBy {it.second}).forEach {
            activeOverlays+=it.second
            require(activeOverlays<=8) { "This build supports eight simultaneous image/text layers. Stagger their timing." }
        }
        p.music.forEach {
            val s = requireNotNull(sources[it.sourceId]); require(s.hasAudio)
            require(it.startUs >= 0 && it.endUs > it.startUs && it.endUs <= p.durationUs)
            require(it.inUs >= 0 && it.inUs + it.endUs - it.startUs <= s.durationUs)
            require(it.volume in 0f..2f && it.fadeInUs >= 0 && it.fadeOutUs >= 0)
        }
    }
    private fun animation(a: Animation,textEntrance: Boolean=false) {
        require((textEntrance && a.preset in listOf("typewriter","word_reveal","slam","count_up")) || a.preset in listOf("none", "fade", "slide_left", "slide_right", "slide_up", "slide_down", "zoom_in", "zoom_out", "pop", "bounce", "spin_left", "spin_right"))
        require(a.durationUs in 50_000L..3_000_000L)
    }
}
