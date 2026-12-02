package com.cutagent.editor.model

import kotlin.math.*

enum class CropHandle {NONE,MOVE,LEFT,RIGHT,TOP,BOTTOM,TOP_LEFT,TOP_RIGHT,BOTTOM_LEFT,BOTTOM_RIGHT}

/** Source-normalized crop geometry, independent of clip placement and the output canvas. */
object CropGeometry {
    private const val MIN=.02f
    fun hit(c: SourceCrop,x: Float,y: Float,slopX: Float,slopY: Float): CropHandle {
        val l=c.left;val r=1-c.right;val t=c.top;val b=1-c.bottom
        val left=abs(x-l)<=slopX;val right=abs(x-r)<=slopX
        val top=abs(y-t)<=slopY;val bottom=abs(y-b)<=slopY
        // Resolve close edges by nearest distance when the crop is very small.
        val onLeft=left && (!right || abs(x-l)<=abs(x-r))
        val onTop=top && (!bottom || abs(y-t)<=abs(y-b))
        if((left || right) && (top || bottom)) return when {
            onLeft && onTop ->CropHandle.TOP_LEFT;onTop ->CropHandle.TOP_RIGHT
            onLeft ->CropHandle.BOTTOM_LEFT;else ->CropHandle.BOTTOM_RIGHT}
        if(y in t..b && (left || right)) return if(onLeft) CropHandle.LEFT else CropHandle.RIGHT
        if(x in l..r && (top || bottom)) return if(onTop) CropHandle.TOP else CropHandle.BOTTOM
        return if(x in l..r && y in t..b) CropHandle.MOVE else CropHandle.NONE
    }
    fun drag(c: SourceCrop,handle: CropHandle,dx: Float,dy: Float,sourceAspect: Float,lockedAspect: Float?=null): SourceCrop {
        require(dx.isFinite() && dy.isFinite() && sourceAspect.isFinite() && sourceAspect>0)
        if(handle==CropHandle.NONE) return c
        val l=c.left;val r=1-c.right;val t=c.top;val b=1-c.bottom
        fun rect(left: Float,top: Float,right: Float,bottom: Float)=SourceCrop(left.coerceIn(0f,.98f),(1-right).coerceIn(0f,.98f),top.coerceIn(0f,.98f),(1-bottom).coerceIn(0f,.98f))
        if(handle==CropHandle.MOVE) {
            val x=dx.coerceIn(-l,1-r);val y=dy.coerceIn(-t,1-b)
            return rect(l+x,t+y,r+x,b+y)
        }
        val left=handle in setOf(CropHandle.LEFT,CropHandle.TOP_LEFT,CropHandle.BOTTOM_LEFT)
        val right=handle in setOf(CropHandle.RIGHT,CropHandle.TOP_RIGHT,CropHandle.BOTTOM_RIGHT)
        val top=handle in setOf(CropHandle.TOP,CropHandle.TOP_LEFT,CropHandle.TOP_RIGHT)
        val bottom=handle in setOf(CropHandle.BOTTOM,CropHandle.BOTTOM_LEFT,CropHandle.BOTTOM_RIGHT)
        if(lockedAspect==null) return rect(if(left) (l+dx).coerceIn(0f,r-MIN) else l,
            if(top) (t+dy).coerceIn(0f,b-MIN) else t,
            if(right) (r+dx).coerceIn(l+MIN,1f) else r,
            if(bottom) (b+dy).coerceIn(t+MIN,1f) else b)
        require(lockedAspect.isFinite() && lockedAspect>0)
        val aspect=lockedAspect/sourceAspect
        val minW=max(MIN,MIN*aspect)
        if((left || right) && (top || bottom)) {
            val anchorX=if(left) r else l;val anchorY=if(top) b else t
            val availableX=if(left) anchorX else 1-anchorX
            val availableY=if(top) anchorY else 1-anchorY
            val maxW=min(availableX,availableY*aspect)
            if(maxW<minW) return c
            val w=(if(abs(dx)>=abs(dy*aspect)) c.width+if(left) -dx else dx else (c.height+if(top) -dy else dy)*aspect).coerceIn(minW,maxW)
            val h=w/aspect
            return rect(if(left) anchorX-w else anchorX,if(top) anchorY-h else anchorY,
                if(left) anchorX else anchorX+w,if(top) anchorY else anchorY+h)
        }
        if(left || right) {
            val cy=(t+b)/2;val anchor=if(left) r else l
            val maxW=min(if(left) anchor else 1-anchor,2*min(cy,1-cy)*aspect)
            if(maxW<minW) return c
            val w=(c.width+if(left) -dx else dx).coerceIn(minW,maxW);val h=w/aspect
            return rect(if(left) anchor-w else anchor,cy-h/2,if(left) anchor else anchor+w,cy+h/2)
        }
        val cx=(l+r)/2;val anchor=if(top) b else t
        val minH=max(MIN,MIN/aspect)
        val maxH=min(if(top) anchor else 1-anchor,2*min(cx,1-cx)/aspect)
        if(maxH<minH) return c
        val h=(c.height+if(top) -dy else dy).coerceIn(minH,maxH);val w=h*aspect
        return rect(cx-w/2,if(top) anchor-h else anchor,cx+w/2,if(top) anchor else anchor+h)
    }
}
