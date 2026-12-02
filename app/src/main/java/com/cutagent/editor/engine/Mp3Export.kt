package com.cutagent.editor.engine

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import de.sciss.jump3r.mp3.BitStream
import de.sciss.jump3r.mp3.GainAnalysis
import de.sciss.jump3r.mp3.ID3Tag
import de.sciss.jump3r.mp3.Lame
import de.sciss.jump3r.mp3.LameGlobalFlags
import de.sciss.jump3r.mp3.MPEGMode
import de.sciss.jump3r.mp3.Presets
import de.sciss.jump3r.mp3.Quantize
import de.sciss.jump3r.mp3.QuantizePVT
import de.sciss.jump3r.mp3.Reservoir
import de.sciss.jump3r.mp3.Takehiro
import de.sciss.jump3r.mp3.VBRTag
import de.sciss.jump3r.mp3.VbrMode
import de.sciss.jump3r.mp3.Version
import de.sciss.jump3r.mpg.Common
import de.sciss.jump3r.mpg.Interface
import de.sciss.jump3r.mpg.MPGLib
import java.io.File
import java.io.OutputStream
import java.nio.ByteOrder
import java.nio.ShortBuffer
import kotlin.math.min

/** A plain MP3 stream from 16-bit PCM, by jump3r (a pure-Java port of LAME, LGPL): Android has no MP3 encoder. */
internal class Mp3Writer(private val channels: Int,sampleRate: Int,kbps: Int=192) {
    private val lame=Lame()
    private val flags: LameGlobalFlags
    private var left=IntArray(0);private var right=IntArray(0);private var encoded=ByteArray(0)
    init {
        require(channels in 1..2) {"MP3 holds mono or stereo"}
        // The same module wiring as jump3r's own LameEncoder, without its javax.sound front end (absent on Android).
        val ga=GainAnalysis();val bs=BitStream();val presets=Presets();val qupvt=QuantizePVT();val qu=Quantize()
        val vbr=VBRTag();val ver=Version();val id3=ID3Tag();val rv=Reservoir();val tak=Takehiro()
        val mpg=MPGLib();val intf=Interface();val common=Common()
        lame.setModules(ga,bs,presets,qupvt,qu,vbr,ver,id3,mpg)
        bs.setModules(ga,mpg,ver,vbr);id3.setModules(bs,ver);presets.setModules(lame)
        qu.setModules(bs,rv,qupvt,tak);qupvt.setModules(tak,rv,lame.enc.psy);rv.setModules(bs);tak.setModules(qupvt)
        vbr.setModules(lame,bs,ver);mpg.setModules(intf,common);intf.setModules(vbr,common)
        flags=lame.lame_init().apply {
            num_channels=channels;in_samplerate=sampleRate;brate=kbps
            mode=if(channels==1) MPEGMode.MONO else MPEGMode.JOINT_STEREO
            VBR=VbrMode.vbr_off;quality=2;write_id3tag_automatic=false
        }
        check(lame.lame_init_params(flags)>=0) {"The MP3 encoder does not support ${sampleRate} Hz"}
    }
    /** Interleaved 16-bit samples with `sourceChannels` channels (extra channels beyond two are ignored). */
    fun write(samples: ShortBuffer,sourceChannels: Int,out: OutputStream) {
        val frames=samples.remaining()/sourceChannels
        if(frames==0) return
        if(left.size<frames) {left=IntArray(frames);right=IntArray(frames);encoded=ByteArray(frames*5/4+7200)}
        val base=samples.position()
        for(i in 0 until frames) {
            val l=samples.get(base+i*sourceChannels).toInt() shl 16
            left[i]=l;right[i]=if(sourceChannels>1 && channels>1) samples.get(base+i*sourceChannels+1).toInt() shl 16 else l
        }
        val n=lame.lame_encode_buffer_int(flags,left,right,frames,encoded,0,encoded.size)
        check(n>=0) {"MP3 encoding failed ($n)"}
        out.write(encoded,0,n)
    }
    fun finish(out: OutputStream) {
        val tail=ByteArray(7200)
        val n=lame.lame_encode_flush(flags,tail,0,tail.size)
        if(n>0) out.write(tail,0,n)
        lame.lame_close(flags)
    }
}

internal object Mp3Export {
    /** Decodes the exported audio and writes it to `out` as MP3. `onProgress` gets 0-100. */
    fun transcode(input: File,out: OutputStream,keepGoing: ()->Unit,onProgress: (Int)->Unit) {
        val extractor=MediaExtractor()
        var codec: MediaCodec?=null
        try {
            extractor.setDataSource(input.path)
            val track=(0 until extractor.trackCount).first {extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true}
            extractor.selectTrack(track)
            val format=extractor.getTrackFormat(track)
            val duration=if(format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            var rate=format.getInteger(MediaFormat.KEY_SAMPLE_RATE);var channels=format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val decoder=MediaCodec.createDecoderByType(requireNotNull(format.getString(MediaFormat.KEY_MIME)));codec=decoder
            decoder.configure(format,null,null,0);decoder.start()
            val info=MediaCodec.BufferInfo()
            var writer: Mp3Writer?=null
            var inputDone=false;var outputDone=false
            while(!outputDone) {
                keepGoing()
                if(!inputDone) {
                    val i=decoder.dequeueInputBuffer(10_000)
                    if(i>=0) {
                        val size=extractor.readSampleData(requireNotNull(decoder.getInputBuffer(i)),0)
                        if(size<0) {decoder.queueInputBuffer(i,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputDone=true}
                        else {decoder.queueInputBuffer(i,0,size,extractor.sampleTime,0);extractor.advance()}
                    }
                }
                val o=decoder.dequeueOutputBuffer(info,10_000)
                if(o==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    rate=decoder.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE);channels=decoder.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else if(o>=0) {
                    if(info.size>0) {
                        val buffer=requireNotNull(decoder.getOutputBuffer(o))
                        buffer.position(info.offset);buffer.limit(info.offset+info.size)
                        val w=writer ?: Mp3Writer(min(channels,2),rate).also {writer=it}
                        w.write(buffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer(),channels,out)
                        if(duration>0) onProgress((info.presentationTimeUs*100/duration).toInt().coerceIn(0,99))
                    }
                    decoder.releaseOutputBuffer(o,false)
                    if(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0) outputDone=true
                }
            }
            requireNotNull(writer) {"The exported audio was empty"}.finish(out)
            onProgress(100)
        } finally {
            runCatching {codec?.stop()};runCatching {codec?.release()};extractor.release()
        }
    }
}
