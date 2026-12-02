package com.cutagent.editor.engine

import java.io.ByteArrayOutputStream
import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class Mp3WriterTest {
    private fun tone(seconds: Int,rate: Int,channels: Int)=ShortArray(seconds*rate*channels) {i ->
        (sin(2*PI*440*(i/channels)/rate)*12000).toInt().toShort()
    }

    @Test fun stereo_pcm_becomes_a_real_mp3_stream() {
        val out=ByteArrayOutputStream()
        val writer=Mp3Writer(2,48000)
        val pcm=tone(2,48000,2)
        for(start in pcm.indices step 9600) writer.write(ShortBuffer.wrap(pcm,start,minOf(9600,pcm.size-start)).slice(),2,out)
        writer.finish(out)
        val bytes=out.toByteArray()
        val sync=bytes.indices.first {bytes[it]==0xFF.toByte() && (bytes[it+1].toInt() and 0xE0)==0xE0}
        assertTrue("an MP3 frame header is present",sync<4096)
        assertEquals(2.0*192_000/8,bytes.size.toDouble(),bytes.size*.15)  // 192 kbps for 2 s
    }

    @Test fun mono_and_extra_channels_are_handled() {
        val out=ByteArrayOutputStream()
        Mp3Writer(1,44100).apply {write(ShortBuffer.wrap(tone(1,44100,1)),1,out);finish(out)}
        assertTrue(out.size()>10_000)
        val five=ByteArrayOutputStream()
        Mp3Writer(2,48000).apply {write(ShortBuffer.wrap(tone(1,48000,6)),6,five);finish(five)}
        assertTrue(five.size()>10_000)
    }
}
