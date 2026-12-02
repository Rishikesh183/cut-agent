package com.cutagent.editor.model

import kotlinx.serialization.Serializable
import kotlin.math.*

@Serializable data class SourceCrop(val left: Float=0f,val right: Float=0f,val top: Float=0f,val bottom: Float=0f) {
    val width: Float get()=1-left-right
    val height: Float get()=1-top-bottom
}
@Serializable data class ClipGeometry(val scale: Float=1f,val x: Float=.5f,val y: Float=.5f,
    val crop: SourceCrop=SourceCrop(),val fitCrop: Boolean=false)
data class GeometryDraft(val clipId: String,val geometry: ClipGeometry)
data class CanvasDimensions(val width: Int,val height: Int)
data class FittedSize(val width: Float,val height: Float)

fun decodeProject(json: String): Project {
    val p=projectJson.decodeFromString<Project>(json)
    require(p.format=="cutagent-native" && p.version in 1..15) { "Unsupported project format or version" }
    return if(p.version<15) p.copy(version=15) else p
}

object CanvasSize {
    val ratios=listOf("original","9:16","16:9","2:3","3:2","4:5","5:4","1:1")
    fun preset(ratio: String,shortSide: Int): CanvasDimensions {
        require(ratio in ratios && ratio!="original")
        val (a,b)=ratio.split(':').map {it.toInt()}
        // A multiple of 2*a and 2*b guarantees even dimensions and the exact requested ratio.
        val unit=(shortSide.toDouble()/(2*min(a,b))).roundToInt().coerceAtLeast(1)*2
        return CanvasDimensions(a*unit,b*unit)
    }
    fun resolve(p: Project,sources: Map<String,Source>): CanvasDimensions {
        val output=p.output
        if(output.ratio=="original") {
            p.clips.firstOrNull()?.let {clip ->
                if(clip.background!=null) return Backgrounds.defaultCanvas
                sources[clip.sourceId]?.let {s ->
                    if(s.displayWidth>0 && s.displayHeight>0) return CanvasDimensions(even(s.displayWidth),even(s.displayHeight))
                }
            }
        }
        return CanvasDimensions(output.width,output.height)
    }
    fun preview(size: CanvasDimensions,maxEdge: Int=1280): CanvasDimensions {
        val factor=min(1.0,maxEdge.toDouble()/max(size.width,size.height))
        return CanvasDimensions((size.width*factor/2).roundToInt().coerceAtLeast(1)*2,
            (size.height*factor/2).roundToInt().coerceAtLeast(1)*2)
    }
    private fun even(value: Int): Int=(value+1)/2*2
}

object CanvasGeometry {
    fun validate(g: ClipGeometry) {
        require(g.scale in .1f..4f && g.x in 0f..1f && g.y in 0f..1f) { "Size must be 10–400%; position must be inside the canvas" }
        val c=g.crop
        require(listOf(c.left,c.right,c.top,c.bottom).all {it.isFinite() && it in 0f..0.98f} && c.width>=.019999f && c.height>=.019999f) { "Crop must retain at least 2% of the source width and height" }
    }
    fun fit(sourceWidth: Int,sourceHeight: Int,canvas: CanvasDimensions,crop: SourceCrop,cover: Boolean): FittedSize {
        require(sourceWidth>0 && sourceHeight>0)
        val w=sourceWidth*crop.width;val h=sourceHeight*crop.height
        val scale=if(cover) max(canvas.width/w,canvas.height/h) else min(canvas.width/w,canvas.height/h)
        return FittedSize(w*scale/canvas.width,h*scale/canvas.height)
    }
    // A crop selection must survive the canvas fitting step. Fill remains available for
    // uncropped/legacy clips; Move & resize can deliberately enlarge a saved selection.
    fun fit(sourceWidth: Int,sourceHeight: Int,canvas: CanvasDimensions,geometry: ClipGeometry,
        cover: Boolean,rotation: Float=0f): FittedSize {
        val fitted=fit(sourceWidth,sourceHeight,canvas,geometry.crop,cover && !geometry.fitCrop)
        if(!geometry.fitCrop) return fitted
        val bounds=rotatedBounds(fitted,canvas,rotation)
        val scale=min(1f,1/max(bounds.width,bounds.height))
        return FittedSize(fitted.width*scale,fitted.height*scale)
    }
    fun rotatedBounds(size: FittedSize,canvas: CanvasDimensions,rotation: Float): FittedSize {
        val radians=rotation*PI.toFloat()/180;val c=abs(cos(radians));val s=abs(sin(radians))
        val aspect=canvas.width.toFloat()/canvas.height
        return FittedSize(size.width*c+size.height*s/aspect,size.width*s*aspect+size.height*c)
    }
    fun cropToRatio(width: Int,height: Int,ratio: String): SourceCrop {
        if(ratio=="original") return SourceCrop()
        require(width>0 && height>0 && ratio in CanvasSize.ratios)
        val (a,b)=ratio.split(':').map {it.toFloat()};val target=a/b;val source=width.toFloat()/height
        return if(source>target) {val edge=(1-target/source)/2;SourceCrop(left=edge,right=edge)}
            else {val edge=(1-source/target)/2;SourceCrop(top=edge,bottom=edge)}
    }
    // CPU reference of the shader's inverse mapping, using top-left source/canvas coordinates.
    fun sourcePoint(u: Float,v: Float,sourceWidth: Int,sourceHeight: Int,canvas: CanvasDimensions,
        geometry: ClipGeometry,cover: Boolean=false,rotation: Float=0f): Pair<Float,Float>? {
        val size=fit(sourceWidth,sourceHeight,canvas,geometry,cover,rotation)
        val aspect=canvas.width.toFloat()/canvas.height
        val x=(u-geometry.x)*2*aspect;val y=(v-geometry.y)*2
        val angle=-rotation*PI.toFloat()/180;val cosine=cos(angle);val sine=sin(angle)
        val localX=(cosine*x-sine*y)/aspect/(size.width*geometry.scale)
        val localY=(sine*x+cosine*y)/(size.height*geometry.scale)
        val a=(localX+1)/2;val b=(localY+1)/2
        if(a !in 0f..1f || b !in 0f..1f) return null
        return (geometry.crop.left+a*geometry.crop.width) to (geometry.crop.top+b*geometry.crop.height)
    }
}
