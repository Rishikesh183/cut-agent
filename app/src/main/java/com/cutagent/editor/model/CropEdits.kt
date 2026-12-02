package com.cutagent.editor.model

/** Saves source edges and frames the entire selection, independently of Fill canvas. */
object CropEdits {
    fun apply(p: Project,targetId: String,crop: SourceCrop,sources: Map<String,Source>): Project {
        CanvasGeometry.validate(ClipGeometry(crop=crop))
        val canvas=CanvasSize.resolve(p,sources)
        return p.copy(clips=p.clips.map {clip ->
            if(clip.id!=targetId) clip else {
                val source=requireNotNull(sources[clip.sourceId])
                var geometry=clip.geometry.copy(crop=crop,fitCrop=true,scale=clip.geometry.scale.coerceAtMost(1f))
                val fitted=CanvasGeometry.fit(source.displayWidth,source.displayHeight,canvas,geometry,p.output.cover,clip.effects.rotation)
                val bounds=CanvasGeometry.rotatedBounds(fitted,canvas,clip.effects.rotation)
                val halfWidth=(bounds.width*geometry.scale/2).coerceAtMost(.5f)
                val halfHeight=(bounds.height*geometry.scale/2).coerceAtMost(.5f)
                geometry=geometry.copy(x=geometry.x.coerceIn(halfWidth,1-halfWidth),y=geometry.y.coerceIn(halfHeight,1-halfHeight))
                clip.copy(geometry=geometry)
            }
        },images=p.images.map {if(it.id==targetId) it.copy(crop=crop) else it})
    }
}
