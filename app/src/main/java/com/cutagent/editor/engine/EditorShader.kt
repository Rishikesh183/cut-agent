@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.engine

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.cutagent.editor.model.*
import kotlin.math.*

// The very same source/mask/grade program is used by CompositionPlayer and Transformer.
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
class EditorEffect(private val clip: Clip,private val canvas: CanvasDimensions,private val output: Output,
    private val draft: (() -> GeometryDraft?)?=null,private val clipDraft: (() -> Clip?)?=null,
    private val overlay: ImageLayer?=null,private val overlayDraft: (() -> OverlayDraft?)?=null,private val live: (() -> Project)?=null,
    private val timeline: Project?=null,private val follow: Boolean=false,private val stills: Set<String> =emptySet()): GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        require(!useHdr) { "This effect pipeline supports SDR only" }
        return EditorShader(clip,canvas,output,draft,clipDraft,overlay,overlayDraft,live,timeline,follow,stills)
    }
    companion object {
        /** One effect for every plain clip of the main track. Media3 rebuilds its whole GL chain (every shader, and every
         * caption and photo overlay with its bitmaps) whenever the next clip's effect list differs from the last one's. A
         * single shared instance keeps that list equal across joins; the shader looks up the clip playing at each frame.
         * `stills` are clips whose decoded pixels arrive premultiplied (photos), formerly a separate StraightAlphaEffect. */
        fun timeline(first: Clip,canvas: CanvasDimensions,output: Output,draft: (() -> GeometryDraft?)?,clipDraft: (() -> Clip?)?,
            live: (() -> Project)?,timeline: Project,stills: Set<String>)=
            EditorEffect(first,canvas,output,draft,clipDraft,live=live,timeline=timeline,follow=true,stills=stills)
    }
}
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
private class EditorShader(private val fixedClip: Clip,private val canvas: CanvasDimensions,private val output: Output,
    private val draft: (() -> GeometryDraft?)?,private val clipDraft: (() -> Clip?)?,
    private val overlay: ImageLayer?,private val overlayDraft: (() -> OverlayDraft?)?,private val live: (() -> Project)?,private val timeline: Project?,
    private val follow: Boolean,private val stills: Set<String>): BaseGlShaderProgram(false,1) {
    private val program=GlProgram(VERTEX,FRAGMENT)
    private var width=1; private var height=1
    private var placedFor: Project?=null
    private var placed: List<Placement> =emptyList()
    /** The main-track clip on screen at a composition time (a frame on a join belongs to the clip that starts there). */
    private fun clipAt(project: Project?,timeUs: Long): Clip? {
        if(project==null) return null
        if(project!==placedFor) {placed=project.placements();placedFor=project}
        return (placed.lastOrNull {it.startUs<=timeUs} ?: placed.firstOrNull())?.clip
    }
    init {
        program.setBufferAttribute("aPosition",floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f),2)
    }
    override fun configure(inputWidth: Int,inputHeight: Int): Size {
        width=inputWidth; height=inputHeight
        return Size(canvas.width,canvas.height)
    }
    override fun drawFrame(inputTexId: Int,presentationTimeUs: Long) {
        val state=live?.invoke()
        val clip=if(follow) clipAt(state ?:timeline,presentationTimeUs) ?:fixedClip else fixedClip
        val time=if(overlay!=null) (presentationTimeUs-overlay.startUs).coerceIn(0,overlay.endUs-overlay.startUs)
            else AnimationPreview.localTime(clip,presentationTimeUs,state ?:timeline)
        val edited=clipDraft?.invoke()
        val picture=overlayDraft?.invoke()?.image?.takeIf {it.id==overlay?.id} ?: state?.images?.firstOrNull {it.id==overlay?.id} ?: overlay
        // Only render-generated layers are crossfade scenes. An imported layer
        // may legitimately have an ID beginning with "crossfade_".
        val crossfade=overlay!=null && timeline?.images?.none {it.id==overlay.id}==true
        val visual=picture?.asClip() ?:edited?.takeIf {it.id==clip.id} ?: state?.clips?.firstOrNull {it.id==clip.id} ?: clip
        val baseMask=picture?.mask ?:visual.mask
        val key=Motion.at(visual.keys,time,baseMask)
        val point=PointEffects.at(visual.pointEffects,time)
        val enter=animationPose(visual.entrance,time,clip.durationUs)
        val exit=animationPose(visual.exit,time,clip.durationUs,true)
        val transition=if(overlay==null) (state ?:timeline)?.let {ClipTransitions.pose(it,clip.id,time,edited)} ?:TransitionPose() else TransitionPose()
        val g=if(picture==null) visual.effects else picture.effects.copy(rotation=picture.rotation)
        val look=VideoLooks.filter(g.look)
        val fx=VideoLooks.pose(g,time)
        val m=baseMask.copy(x=key.maskX ?:baseMask.x,y=key.maskY ?:baseMask.y)
        val imageFit=picture?.let {CanvasGeometry.fit(width,height,canvas,it.crop,false)}
        val geometry=if(picture!=null) ClipGeometry(scale=picture.width/imageFit!!.width,x=picture.x,y=picture.y,crop=picture.crop)
            else draft?.invoke()?.takeIf {it.clipId==clip.id}?.geometry ?: visual.geometry
        val fitted=imageFit ?: CanvasGeometry.fit(if(visual.background!=null) canvas.width else width,
            if(visual.background!=null) canvas.height else height,canvas,geometry,output.cover,g.rotation)
        val crop=geometry.crop
        program.use()
        program.setSamplerTexIdUniform("uTexture",inputTexId,0)
        program.setFloatUniform("uStraight",if(overlay==null && clip.id in stills) 1f else 0f)
        program.setFloatsUniform("uSize",floatArrayOf(canvas.width.toFloat(),canvas.height.toFloat()))
        program.setFloatsUniform("uFit",floatArrayOf(fitted.width,fitted.height))
        program.setFloatsUniform("uStretch",floatArrayOf(visual.stretchX,visual.stretchY))
        program.setFloatsUniform("uCrop",floatArrayOf(crop.left,crop.top,crop.width,crop.height))
        val canvasOutput=state?.output ?:output
        val background=canvasOutput.background.removePrefix("#").toLong(16)
        program.setFloatsUniform("uBackground",floatArrayOf(((background shr 16) and 255)/255f,((background shr 8) and 255)/255f,(background and 255)/255f))
        program.setFloatsUniform("uGrade",floatArrayOf(g.brightness,g.contrast,g.saturation,g.gamma))
        program.setFloatsUniform("uLookGrade",floatArrayOf(look.brightness,look.contrast,look.saturation,look.gamma))
        program.setFloatsUniform("uLookTone",floatArrayOf(look.warmth,look.tint,look.fade,look.sepia))
        program.setFloatUniform("uLookAmount",if(g.look=="none") 0f else g.lookAmount)
        program.setFloatsUniform("uTone",floatArrayOf(g.warmth,g.tint,g.fade))
        program.setIntUniform("uFxType",VideoLooks.effectIndex(g))
        program.setFloatsUniform("uFx",floatArrayOf(g.effectAmount,(time+g.clockOffsetUs)/1_000_000f*g.effectSpeed))
        program.setFloatsUniform("uPose",floatArrayOf(geometry.scale*key.scale*enter.scale*exit.scale*transition.scale*fx.scale*point.scale,
            (geometry.x-.5f)*2+(key.x-.5f)*2+enter.x+exit.x+transition.x+fx.x+point.x,
            (.5f-geometry.y)*2+(.5f-key.y)*2+enter.y+exit.y+transition.y+fx.y+point.y,
            (g.rotation+key.rotation+enter.rotation+exit.rotation+transition.rotation)*PI.toFloat()/180))
        program.setFloatsUniform("uFlip",floatArrayOf(if(g.flipX) -1f else 1f,if(g.flipY) -1f else 1f))
        program.setFloatUniform("uAlpha",enter.alpha*exit.alpha)
        program.setFloatsUniform("uTransition",floatArrayOf(transition.amount,transition.white))
        program.setFloatsUniform("uTransitionFx",floatArrayOf(transition.blur,transition.pixel,transition.chromatic))
        program.setFloatsUniform("uTransitionMotion",floatArrayOf(if(transition.wrap) 1f else 0f,transition.streakX,transition.streakY,transition.zoomStreak))
        program.setIntUniform("uReveal",transition.reveal)
        program.setFloatUniform("uRevealProgress",transition.progress)
        program.setFloatUniform("uTransparent",if(picture==null || crossfade) 0f else 1f)
        program.setFloatUniform("uOpacity",visual.opacity*if(crossfade) 1f else key.opacity.coerceIn(0f,1f))
        program.setFloatsUniform("uGhost",floatArrayOf(if(crossfade) 1f else 0f,key.opacity.coerceIn(0f,1f)))
        program.setFloatUniform("uKeyBlur",key.blur.coerceIn(0f,1f))
        program.setFloatUniform("uPointFlash",point.flash)
        val scene=visual.background
        fun rgb(hex: String): FloatArray {
            val value=hex.removePrefix("#").toLong(16)
            return floatArrayOf(((value shr 16) and 255)/255f,((value shr 8) and 255)/255f,(value and 255)/255f)
        }
        val frame=picture?.frame ?:visual.frame
        val unit=canvas.height/720f
        program.setFloatsUniform("uFrame",floatArrayOf(frame.border*unit,frame.bottom*unit,frame.shadowOpacity,frame.shadowBlur*unit))
        program.setFloatsUniform("uFrameColor",rgb(frame.color))
        program.setFloatsUniform("uShadowColor",rgb(frame.shadowColor))
        program.setFloatsUniform("uShadowOffset",floatArrayOf(frame.shadowX*unit,frame.shadowY*unit))
        program.setFloatsUniform("uFrameSize",floatArrayOf(canvas.width*fitted.width*geometry.scale*visual.stretchX,canvas.height*fitted.height*geometry.scale*visual.stretchY))
        val backFit=CanvasGeometry.fit(width,height,canvas,crop,true)
        program.setFloatsUniform("uBackgroundFit",floatArrayOf(backFit.width,backFit.height))
        program.setFloatsUniform("uBlurFill",floatArrayOf(if((picture==null || crossfade) && scene==null && canvasOutput.fillMode=="blur") 1f else 0f,canvasOutput.blurFill,canvasOutput.blurFillDim))
        program.setIntUniform("uSceneType",when(scene?.style) {"solid" ->1;"linear" ->2;else ->0})
        program.setFloatsUniform("uSceneStart",rgb(scene?.color ?: "#000000"))
        program.setFloatsUniform("uSceneEnd",rgb(scene?.secondColor ?: "#000000"))
        val angle=(scene?.angle ?: 0f)*PI.toFloat()/180
        program.setFloatsUniform("uSceneDirection",floatArrayOf(cos(angle),sin(angle)))
        program.setFloatUniform("uVignette",g.vignette)
        program.setIntUniform("uMirror",VisualTools.mirrors.indexOf(g.mirror))
        program.setIntUniform("uShape",VisualTools.shapes.indexOf(m.shape))
        val maskLocal=picture?.let {!it.maskCanvas} ?:visual.maskLocal
        program.setFloatUniform("uMaskLocal",if(maskLocal) 1f else 0f)
        program.setFloatsUniform("uMaskSize",if(!maskLocal) floatArrayOf(canvas.width.toFloat(),canvas.height.toFloat()) else
            floatArrayOf(canvas.width*fitted.width*geometry.scale*visual.stretchX,canvas.height*fitted.height*geometry.scale*visual.stretchY))
        program.setFloatsUniform("uMask",floatArrayOf(m.x,m.y,m.size,m.feather))
        program.setFloatUniform("uAngle",m.angle*PI.toFloat()/180)
        program.setFloatUniform("uInvert",if(m.invert) 1f else 0f)
        program.setFloatsUniform("uMaskRing",rgb(m.strokeColor).let {floatArrayOf(m.stroke*unit,it[0],it[1],it[2])})
        program.bindAttributesAndUniforms()
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4)
        GlUtil.checkGlError()
    }
    override fun release() { super.release(); program.delete() }
    companion object {
        const val VERTEX="""
            attribute vec2 aPosition;
            varying vec2 vUv;
            void main() { gl_Position=vec4(aPosition,0.0,1.0); vUv=aPosition*0.5+0.5; }
        """
        const val FRAGMENT="""
            precision highp float;
            uniform sampler2D uTexture;
            uniform float uStraight;
            uniform vec2 uSize;
            uniform vec2 uFit;
            uniform vec4 uCrop;
            uniform vec2 uStretch;
            uniform vec3 uBackground;
            uniform vec4 uGrade;
            uniform vec4 uLookGrade;
            uniform vec4 uLookTone;
            uniform float uLookAmount;
            uniform vec3 uTone;
            uniform int uFxType;
            uniform vec2 uFx;
            uniform vec4 uPose;
            uniform vec2 uFlip;
            uniform float uAlpha;
            uniform vec2 uTransition;
            uniform vec3 uTransitionFx;
            uniform vec4 uTransitionMotion;
            uniform int uReveal;
            uniform float uRevealProgress;
            uniform float uTransparent;
            uniform float uOpacity;
            uniform vec2 uGhost;
            uniform float uKeyBlur;
            uniform float uPointFlash;
            uniform vec4 uFrame;
            uniform vec3 uFrameColor;
            uniform vec3 uShadowColor;
            uniform vec2 uShadowOffset;
            uniform vec2 uFrameSize;
            uniform vec2 uBackgroundFit;
            uniform vec3 uBlurFill;
            uniform int uSceneType;
            uniform vec3 uSceneStart;
            uniform vec3 uSceneEnd;
            uniform vec2 uSceneDirection;
            uniform float uVignette;
            uniform int uMirror;
            uniform int uShape;
            uniform vec4 uMask;
            uniform vec2 uMaskSize;
            uniform float uMaskLocal;
            uniform float uAngle;
            uniform float uInvert;
            uniform vec4 uMaskRing;
            varying vec2 vUv;
            vec4 sampleSource(vec2 uv) {
                uv=clamp(uv,uCrop.xy,uCrop.xy+uCrop.zw);
                vec4 c=texture2D(uTexture,vec2(uv.x,1.0-uv.y));
                if(uStraight>0.5 && c.a>0.0) c.rgb/=c.a;  // decoded photos arrive premultiplied
                return c;
            }
            float boxDistance(vec2 p,vec2 low,vec2 high) {
                vec2 d=abs(p-(low+high)*0.5)-(high-low)*0.5;
                return length(max(d,0.0))+min(max(d.x,d.y),0.0);
            }
            vec4 over(vec4 a,vec4 b) {
                float alpha=a.a+b.a*(1.0-a.a);
                return vec4((a.rgb*a.a+b.rgb*b.a*(1.0-a.a))/max(alpha,0.00001),alpha);
            }
            float hash(vec2 p) {return fract(sin(dot(p,vec2(127.1,311.7)))*43758.5453);}
            vec3 tone(vec3 color,float warmth,float tint,float fade) {
                color+=vec3(warmth*0.12+tint*0.025,-tint*0.065,-warmth*0.12+tint*0.025);
                return mix(color,vec3(0.14)+color*0.72,fade);
            }
            void main() {
                float aspect=uSize.x/uSize.y;
                vec2 p=(vec2(vUv.x,1.0-vUv.y)*2.0-1.0)-vec2(uPose.y,-uPose.z);
                p.x*=aspect;
                float c=cos(-uPose.w), s=sin(-uPose.w);
                p=mat2(c,s,-s,c)*p/max(uPose.x,0.001);
                p.x/=aspect;
                vec2 localUv=(p/uStretch/uFit+1.0)*0.5;
                vec2 uv=(localUv-0.5)*uFlip+0.5;
                if(uTransitionMotion.x>0.5) uv=abs(mod(uv+1.0,2.0)-1.0);  // mirrored edges keep a moving frame full
                float extent=step(0.0,uv.x)*step(uv.x,1.0)*step(0.0,uv.y)*step(uv.y,1.0);
                if(uMirror==1) uv.x=min(uv.x,1.0-uv.x);
                if(uMirror==2) uv.x=max(uv.x,1.0-uv.x);
                if(uMirror==3) uv.y=min(uv.y,1.0-uv.y);
                if(uMirror==4) uv.y=max(uv.y,1.0-uv.y);
                uv=uCrop.xy+clamp(uv,0.0,1.0)*uCrop.zw;
                float effect=uFx.x;
                float clock=uFx.y;
                if(effect>0.0 && uFxType!=0) {
                    if(uFxType==8 || uFxType==11) {
                        float band=floor(uv.y*(uFxType==8 ? 28.0 : 80.0));
                        float tick=floor(clock*12.0);
                        float jump=step(0.77,hash(vec2(band,tick)));
                        uv.x+=(hash(vec2(tick,band))-0.5)*0.12*effect*jump;
                    }
                    if(uFxType==17) {vec2 q=uv-0.5;uv=0.5+q*(1.0+dot(q,q)*effect*1.7);}
                    if(uFxType==18) uv+=sin(uv.yx*35.0+clock*3.0)*effect*0.015;
                    if(uFxType==2) {vec2 cell=(2.0+effect*54.0)/uSize;uv=(floor(uv/cell)+0.5)*cell;}
                }
                if(uTransitionFx.y>1.0) {
                    vec2 cell=uTransitionFx.y/uSize;
                    uv=(floor(uv/cell)+0.5)*cell;
                }
                vec4 color=sampleSource(uv);
                if(uKeyBlur>0.0) {
                    vec2 d=vec2(uKeyBlur*32.0)/uSize;
                    color=(color*4.0+sampleSource(uv+d)+sampleSource(uv-d)+sampleSource(uv+vec2(d.x,-d.y))+sampleSource(uv+vec2(-d.x,d.y)))/8.0;
                }
                if(uFxType==1 && effect>0.0) {
                    vec2 d=vec2(1.0+effect*18.0)/uSize;
                    color=(color*4.0+sampleSource(uv+vec2(d.x,0.0))+sampleSource(uv-vec2(d.x,0.0))+
                        sampleSource(uv+vec2(0.0,d.y))+sampleSource(uv-vec2(0.0,d.y)))/8.0;
                }
                if((uFxType==8 || uFxType==9 || uFxType==11) && effect>0.0) {
                    float spread=effect*(uFxType==9 ? 0.025 : 0.008);
                    color.r=sampleSource(uv+vec2(spread,0.0)).r;color.b=sampleSource(uv-vec2(spread,0.0)).b;
                }
                if(uTransitionFx.x>0.0) {
                    vec2 offset=uTransitionFx.xx/uSize;
                    color=(color*4.0+sampleSource(uv+vec2(offset.x,0.0))+sampleSource(uv-vec2(offset.x,0.0))+
                        sampleSource(uv+vec2(0.0,offset.y))+sampleSource(uv-vec2(0.0,offset.y)))/8.0;
                }
                if(uTransitionFx.z>0.0) {
                    color.r=sampleSource(uv+vec2(uTransitionFx.z,0.0)).r;
                    color.b=sampleSource(uv-vec2(uTransitionFx.z,0.0)).b;
                }
                if(uTransitionMotion.y+uTransitionMotion.z+uTransitionMotion.w>0.0) {
                    vec2 streak=uTransitionMotion.yz+(uv-0.5)*uTransitionMotion.w;
                    vec4 sum=color;
                    for(int i=1;i<=5;i++) {
                        vec2 d=streak*float(i)/5.0;
                        sum+=sampleSource(uv+d)+sampleSource(uv-d);
                    }
                    color=sum/11.0;
                }
                if(uSceneType!=0) {
                    float position=clamp(0.5+dot(uv-0.5,uSceneDirection)/(abs(uSceneDirection.x)+abs(uSceneDirection.y)),0.0,1.0);
                    color=vec4(uSceneType==1 ? uSceneStart : mix(uSceneStart,uSceneEnd,position),1.0);
                }
                vec3 rgb=(color.rgb-0.5)*uGrade.y+0.5+uGrade.x;
                float luma=dot(rgb,vec3(0.2126,0.7152,0.0722));
                rgb=mix(vec3(luma),rgb,uGrade.z);
                rgb=pow(clamp(rgb,0.0,1.0),vec3(1.0/uGrade.w));
                if(uLookAmount>0.0) {
                vec3 styled=(rgb-0.5)*uLookGrade.y+0.5+uLookGrade.x;
                styled=mix(vec3(dot(styled,vec3(0.2126,0.7152,0.0722))),styled,uLookGrade.z);
                styled=pow(clamp(styled,0.0,1.0),vec3(1.0/uLookGrade.w));
                vec3 sepia=vec3(dot(styled,vec3(0.393,0.769,0.189)),dot(styled,vec3(0.349,0.686,0.168)),dot(styled,vec3(0.272,0.534,0.131)));
                styled=mix(styled,sepia,uLookTone.w);
                styled=tone(styled,uLookTone.x,uLookTone.y,uLookTone.z);
                rgb=mix(rgb,styled,uLookAmount);
                }
                rgb=tone(rgb,uTone.x,uTone.y,uTone.z);
                if(effect>0.0 && uFxType!=0) {
                    float lum=dot(rgb,vec3(0.2126,0.7152,0.0722));
                    if(uFxType==3) rgb=mix(rgb,1.0-rgb,effect);
                    if(uFxType==4) {float levels=12.0-effect*9.0;rgb=mix(rgb,floor(rgb*levels+0.5)/levels,effect);}
                    if(uFxType==5) rgb=mix(rgb,mix(vec3(0.025,0.07,0.2),vec3(1.0,0.7,0.28),lum),effect);
                    if(uFxType==6 || uFxType==7) {
                        vec2 d=(1.0+effect*2.0)/uSize;
                        vec3 dx=sampleSource(uv+vec2(d.x,0.0)).rgb-sampleSource(uv-vec2(d.x,0.0)).rgb;
                        vec3 dy=sampleSource(uv+vec2(0.0,d.y)).rgb-sampleSource(uv-vec2(0.0,d.y)).rgb;
                        float edge=clamp((length(dx)+length(dy))*1.5,0.0,1.0);
                        vec3 result=uFxType==7 ? vec3(1.0-edge) : edge*vec3(0.2,1.0,0.85);
                        rgb=mix(rgb,result,effect);
                    }
                    if(uFxType==10 || uFxType==11) rgb+=(hash(floor(vUv*uSize)+floor(clock*24.0))-0.5)*effect*0.28;
                    if(uFxType==11 || uFxType==12) rgb*=1.0-effect*0.3*(0.5+0.5*sin(vUv.y*uSize.y*1.57));
                    if(uFxType==14) rgb*=1.0-effect*0.25*(0.5+0.5*sin(clock*6.283185));
                    if(uFxType==16) rgb=mix(rgb,vec3(1.0),effect*pow(max(0.0,sin(clock*6.283185)),8.0)*0.8);
                    if(uFxType==19) {
                        float glow=pow(max(0.0,1.0-length((vUv-vec2(0.05+sin(clock)*0.15,0.5))*vec2(1.5,0.8))),3.0);
                        rgb+=vec3(1.0,0.25,0.06)*glow*effect*0.8;
                    }
                    if(uFxType>=20 && uFxType<=22) {
                        vec2 flow=vUv;
                        flow.y+=clock*(uFxType==21 ? 0.9 : 0.12);
                        flow.x+=clock*(uFxType==21 ? 0.25 : 0.025);
                        vec2 grid=flow*vec2(uFxType==21 ? 45.0 : 22.0,16.0);
                        vec2 cell=floor(grid);vec2 part=fract(grid)-0.5;
                        float rnd=hash(cell);float particle=0.0;
                        if(uFxType==20) particle=1.0-smoothstep(0.035,0.08,length(part));
                        if(uFxType==21) particle=(1.0-smoothstep(0.01,0.035,abs(part.x)))*(1.0-smoothstep(0.15,0.38,abs(part.y)));
                        if(uFxType==22) particle=(1.0-step(0.045,abs(part.x)))*(1.0-step(0.11,abs(part.y)));
                        particle*=step(0.35,rnd)*effect;
                        vec3 tint=uFxType==22 ? 0.5+0.5*cos(vec3(0.0,2.1,4.2)+rnd*6.28) : vec3(0.9,0.95,1.0);
                        rgb=mix(rgb,tint,particle);
                    }
                }
                rgb=mix(clamp(rgb,0.0,1.0),vec3(1.0),uPointFlash);
                rgb*=1.0-uVignette*smoothstep(0.25,0.72,length((uTransparent>0.5 ? localUv : vUv)-0.5));
                float coverage=1.0;
                float ring=0.0;
                if(uShape!=0) {
                    vec2 maskUv=uMaskLocal>0.5 ? localUv : vec2(vUv.x,1.0-vUv.y);
                    vec2 delta=(maskUv-uMask.xy)*uMaskSize;
                    float mc=cos(uAngle), ms=sin(uAngle);
                    vec2 q=mat2(mc,-ms,ms,mc)*delta;
                    float small=min(uMaskSize.x,uMaskSize.y);
                    float d=0.0;
                    if(uShape==1) d=small*uMask.z*0.5-length(q);
                    if(uShape==2) d=min(uMaskSize.x*uMask.z*0.5-abs(q.x),uMaskSize.y*uMask.z*0.5-abs(q.y));
                    if(uShape==3) {
                        float r=small*uMask.z*0.15;
                        vec2 a=abs(q)-uMaskSize*uMask.z*0.5+r;
                        d=r-length(max(a,0.0))-min(max(a.x,a.y),0.0);
                    }
                    if(uShape==4) d=-q.x;
                    if(uShape==5) d=(small*uMask.z*0.5-abs(q.x)-abs(q.y))*0.70710678;
                    coverage=uMask.w==0.0 ? step(0.0,d) : clamp(0.5+d/(small*uMask.w),0.0,1.0);
                    coverage=mix(coverage,1.0-coverage,uInvert);
                    if(uMaskRing.x>0.0) {  // a ring on the visible side of the edge
                        float side=uInvert>0.5 ? -d : d;
                        ring=smoothstep(-0.7,0.7,side)*(1.0-smoothstep(uMaskRing.x-0.7,uMaskRing.x+0.7,side));
                    }
                }
                vec4 foreground=vec4(rgb,extent*color.a);
                if(uFrame.x>0.0 || uFrame.y>0.0 || uFrame.z>0.0) {
                    vec2 px=localUv*uFrameSize;
                    vec2 low=vec2(-uFrame.x);vec2 high=uFrameSize+vec2(uFrame.x,uFrame.x+uFrame.y);
                    float distance=boxDistance(px,low,high);
                    float card=(uFrame.x>0.0 || uFrame.y>0.0) ? 1.0-smoothstep(-0.7,0.7,distance) : 0.0;
                    float shadowDistance=boxDistance(px-uShadowOffset,low,high);
                    float shadow=(1.0-smoothstep(0.0,max(0.01,uFrame.w),shadowDistance))*uFrame.z;
                    foreground=over(foreground,over(vec4(uFrameColor,card),vec4(uShadowColor,shadow)));
                }
                foreground=vec4(mix(foreground.rgb,uMaskRing.yzw,ring),max(foreground.a,ring));
                float alpha=foreground.a*max(coverage,ring)*uAlpha*uOpacity;
                rgb=foreground.rgb;
                float reveal=1.0;
                if(uReveal!=0 && uRevealProgress>0.0) {
                    vec2 screen=vec2(vUv.x,1.0-vUv.y);
                    float coordinate=0.0;
                    if(uReveal==1) coordinate=screen.x;
                    if(uReveal==2) coordinate=1.0-screen.x;
                    if(uReveal==3) coordinate=screen.y;
                    if(uReveal==4) coordinate=1.0-screen.y;
                    if(uReveal==5) coordinate=length((screen-0.5)*uSize)/(length(uSize)*0.5);
                    if(uReveal==6) coordinate=abs(screen.y-0.5)*2.0;
                    if(uReveal==7) coordinate=abs(screen.x-0.5)*2.0;
                    float edge=1.0-uRevealProgress;
                    reveal=uRevealProgress>=1.0 ? 0.0 : 1.0-smoothstep(edge-0.005,edge+0.005,coordinate);
                }
                vec3 backdrop=uBackground;
                if(uBlurFill.x>0.5) {
                    vec2 screen=vec2(vUv.x,1.0-vUv.y);
                    vec2 backUv=uCrop.xy+((screen-0.5)/uBackgroundFit+0.5)*uCrop.zw;
                    vec2 stepUv=vec2(4.0+uBlurFill.y*70.0)/uSize;
                    vec3 blurred=sampleSource(backUv).rgb*4.0;
                    blurred+=sampleSource(backUv+stepUv).rgb+sampleSource(backUv-stepUv).rgb;
                    blurred+=sampleSource(backUv+vec2(stepUv.x,-stepUv.y)).rgb+sampleSource(backUv+vec2(-stepUv.x,stepUv.y)).rgb;
                    blurred+=sampleSource(backUv+vec2(stepUv.x,0.0)).rgb+sampleSource(backUv-vec2(stepUv.x,0.0)).rgb;
                    blurred+=sampleSource(backUv+vec2(0.0,stepUv.y)).rgb+sampleSource(backUv-vec2(0.0,stepUv.y)).rgb;
                    backdrop=blurred/12.0*(1.0-uBlurFill.z);
                }
                vec3 scene=mix(mix(backdrop,rgb,alpha)*reveal,vec3(uTransition.y),uTransition.x);
                gl_FragColor=uGhost.x>0.5 ? vec4(scene,uGhost.y) : (uTransparent>0.5 ? vec4(rgb,alpha) : vec4(scene,1.0));
            }
        """
    }
}
