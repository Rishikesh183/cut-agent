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

/** Android Bitmap textures contain premultiplied RGB; the video compositor uses straight RGB. */
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
class StraightAlphaEffect: GlEffect {
    override fun toGlShaderProgram(context: Context,useHdr: Boolean): GlShaderProgram=object: BaseGlShaderProgram(false,1) {
        private val program=GlProgram("""
            attribute vec2 aPosition; varying vec2 vUv;
            void main() {gl_Position=vec4(aPosition,0.0,1.0);vUv=aPosition*.5+.5;}
        ""","""
            precision highp float; uniform sampler2D uTexture; varying vec2 vUv;
            void main() {vec4 c=texture2D(uTexture,vUv);gl_FragColor=vec4(c.a>0.0 ? c.rgb/c.a : vec3(0.0),c.a);}
        """)
        init {program.setBufferAttribute("aPosition",floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f),2)}
        override fun configure(inputWidth: Int,inputHeight: Int)=Size(inputWidth,inputHeight)
        override fun drawFrame(inputTexId: Int,presentationTimeUs: Long) {
            program.use();program.setSamplerTexIdUniform("uTexture",inputTexId,0);program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);GlUtil.checkGlError()
        }
        override fun release() {super.release();program.delete()}
    }
}
