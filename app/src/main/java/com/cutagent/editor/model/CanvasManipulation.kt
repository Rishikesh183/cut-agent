package com.cutagent.editor.model

/** Pan is measured against the actual canvas, independently of its ratio or the media ratio. */
object CanvasManipulation {
    private fun check(dx: Float,dy: Float,zoom: Float) {
        require(dx.isFinite() && dy.isFinite() && zoom.isFinite() && zoom>0)
    }
    fun clip(g: ClipGeometry,dx: Float,dy: Float,zoom: Float): ClipGeometry {
        check(dx,dy,zoom)
        return g.copy(x=(g.x+dx).coerceIn(0f,1f),y=(g.y+dy).coerceIn(0f,1f),scale=(g.scale*zoom).coerceIn(.1f,4f))
    }
    fun image(layer: ImageLayer,dx: Float,dy: Float,zoom: Float): ImageLayer {
        check(dx,dy,zoom)
        return layer.copy(x=(layer.x+dx).coerceIn(0f,1f),y=(layer.y+dy).coerceIn(0f,1f),width=(layer.width*zoom).coerceIn(.01f,16f))
    }
    fun title(layer: Title,dx: Float,dy: Float,zoom: Float): Title {
        check(dx,dy,zoom)
        return layer.copy(x=(layer.x+dx).coerceIn(0f,1f),y=(layer.y+dy).coerceIn(0f,1f),scale=(layer.scale*zoom).coerceIn(.1f,8f))
    }
}

data class OverlayDraft(val image: ImageLayer?=null,val title: Title?=null)
