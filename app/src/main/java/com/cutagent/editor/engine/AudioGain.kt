@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.engine

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import kotlin.math.*

// Bounded PCM16 processing, sample count based. A new instance belongs to each render plan.
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
class AudioGain(private val gain: Float,private val durationUs: Long,
    private val fadeInUs: Long=0,private val fadeOutUs: Long=0): BaseAudioProcessor() {
    private var frames=0L
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if(inputAudioFormat.encoding!=C.ENCODING_PCM_16BIT) throw UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }
    override fun queueInput(inputBuffer: ByteBuffer) {
        val size=inputBuffer.remaining(); val output=replaceOutputBuffer(size)
        val channels=inputAudioFormat.channelCount
        while(inputBuffer.remaining()>=channels*2) {
            val us=frames*1_000_000L/inputAudioFormat.sampleRate
            val fade=min(if(fadeInUs==0L) 1f else (us.toFloat()/fadeInUs).coerceIn(0f,1f),
                if(fadeOutUs==0L) 1f else ((durationUs-us).toFloat()/fadeOutUs).coerceIn(0f,1f))
            repeat(channels) { output.putShort((inputBuffer.short*gain*fade).roundToInt().coerceIn(-32768,32767).toShort()) }
            frames++
        }
        output.flip()
    }
    override fun onFlush() { frames=0 }
    override fun onReset() { frames=0 }
}
