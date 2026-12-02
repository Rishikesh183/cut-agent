package com.cutagent.editor.model

import kotlin.math.*

data class CanvasPoint(val x: Float,val y: Float) {
    fun distance(other: CanvasPoint)=hypot(x-other.x,y-other.y)
}
enum class TransformHandle { MOVE,SCALE_NW,ROTATE,SCALE_SE,SCALE_SW,LEFT,RIGHT,TOP,BOTTOM }
data class SelectionBox(val x: Float,val y: Float,val width: Float,val height: Float,val rotation: Float=0f) {
    fun local(point: CanvasPoint): CanvasPoint {
        val r=-rotation*PI.toFloat()/180;val dx=point.x-x;val dy=point.y-y
        return CanvasPoint(dx*cos(r)-dy*sin(r),dx*sin(r)+dy*cos(r))
    }
    fun point(a: Float,b: Float): CanvasPoint {
        val r=rotation*PI.toFloat()/180;val dx=a*width/2;val dy=b*height/2
        return CanvasPoint(x+dx*cos(r)-dy*sin(r),y+dx*sin(r)+dy*cos(r))
    }
    fun contains(point: CanvasPoint): Boolean=local(point).let {abs(it.x)<=width/2 && abs(it.y)<=height/2}
    fun handles()=linkedMapOf(TransformHandle.SCALE_NW to point(-1f,-1f),TransformHandle.ROTATE to point(1f,-1f),
        TransformHandle.SCALE_SE to point(1f,1f),TransformHandle.SCALE_SW to point(-1f,1f),
        TransformHandle.LEFT to point(-1f,0f),TransformHandle.RIGHT to point(1f,0f),
        TransformHandle.TOP to point(0f,-1f),TransformHandle.BOTTOM to point(0f,1f))
    fun hit(point: CanvasPoint,radius: Float): TransformHandle? = handles().entries
        .minByOrNull {it.value.distance(point)}?.takeIf {it.value.distance(point)<=radius}?.key
        ?: TransformHandle.MOVE.takeIf {contains(point)}
}
data class TransformDelta(val scale: Float=1f,val stretchX: Float=1f,val stretchY: Float=1f,val rotation: Float=0f)
object SelectionTransform {
    fun delta(box: SelectionBox,handle: TransformHandle,start: CanvasPoint,current: CanvasPoint): TransformDelta {
        val a=box.local(start);val b=box.local(current)
        fun ratio(n: Float,d: Float)=if(abs(d)<1) 1f else (n/d).coerceIn(.02f,100f)
        return when(handle) {
            TransformHandle.SCALE_NW,TransformHandle.SCALE_SW,TransformHandle.SCALE_SE ->
                TransformDelta(scale=ratio(hypot(b.x,b.y),hypot(a.x,a.y)))
            TransformHandle.LEFT,TransformHandle.RIGHT ->TransformDelta(stretchX=ratio(b.x,a.x))
            TransformHandle.TOP,TransformHandle.BOTTOM ->TransformDelta(stretchY=ratio(b.y,a.y))
            TransformHandle.ROTATE ->TransformDelta(rotation=angle((atan2(b.y,b.x)-atan2(a.y,a.x))*180/PI.toFloat()))
            else ->TransformDelta()
        }
    }
    fun angle(value: Float): Float=((value+180)%360+360)%360-180
    fun image(layer: ImageLayer,d: TransformDelta)=layer.copy(width=(layer.width*d.scale).coerceIn(.01f,16f),
        stretchX=(layer.stretchX*d.stretchX).coerceIn(.1f,8f),stretchY=(layer.stretchY*d.stretchY).coerceIn(.1f,8f),rotation=angle(layer.rotation+d.rotation))
    fun title(layer: Title,d: TransformDelta)=layer.copy(scale=(layer.scale*d.scale).coerceIn(.1f,8f),
        stretchX=(layer.stretchX*d.stretchX).coerceIn(.1f,8f),stretchY=(layer.stretchY*d.stretchY).coerceIn(.1f,8f),rotation=angle(layer.rotation+d.rotation))
    fun imageBox(layer: ImageLayer,source: Source,canvas: CanvasDimensions,width: Float,height: Float): SelectionBox {
        val aspect=(source.displayWidth*layer.crop.width)/(source.displayHeight*layer.crop.height)
        return SelectionBox(layer.x*width,layer.y*height,layer.width*layer.stretchX*width,
            layer.width*canvas.width/canvas.height/aspect*layer.stretchY*height,layer.rotation)
    }
}
