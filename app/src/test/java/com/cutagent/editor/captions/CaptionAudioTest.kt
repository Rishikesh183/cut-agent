package com.cutagent.editor.captions

import android.media.AudioFormat
import com.cutagent.editor.model.SECOND
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

class CaptionAudioTest {
    @Test fun `PCM window resamples stereo 48k to mono 16k without shifting source time`() {
        val window=PcmWindow(SECOND,SECOND)
        val input=ByteBuffer.allocate(48000*4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(48000) {input.putShort(16384);input.putShort(0)}
        input.flip();window.buffer(input,SECOND,48000,2,AudioFormat.ENCODING_PCM_16BIT)
        val wav=ByteBuffer.wrap(window.wav()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(32044,wav.capacity());assertEquals(16000,wav.getInt(24));assertEquals(1,wav.getShort(22).toInt())
        assertEquals(16,wav.getShort(34).toInt());assertEquals(32000,wav.getInt(40))
        for(i in listOf(0,100,15999)) assertTrue(abs(8192-wav.getShort(44+i*2).toInt())<=1)
    }
    @Test fun `upsampling and decoder gaps preserve duration and missing audio as silence`() {
        val window=PcmWindow(0,SECOND)
        repeat(4000) {window.frame(it*125.0,.5f,8000)}
        repeat(1000) {window.frame(875000+it*125.0,.25f,8000)}
        val wav=ByteBuffer.wrap(window.wav()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(32044,wav.capacity());assertEquals(0,wav.getShort(44+10000*2).toInt())
        assertTrue(wav.getShort(44+15000*2)>7000)
    }
}
