package com.cutagent.editor.captions

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.cutagent.editor.model.Source
import com.cutagent.editor.model.SECOND
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/** Bounded mono PCM window. No video frames, speech model or full-edit audio buffer. */
internal class PcmWindow(private val fromUs: Long,durationUs: Long) {
    private val samples=FloatArray(ceil(durationUs*RATE.toDouble()/SECOND).toInt())
    private var next=0
    private var previousTime=Double.NaN
    private var previousValue=0f
    fun frame(timeUs: Double,value: Float,sourceRate: Int) {
        if(!timeUs.isFinite() || (previousTime.isFinite() && timeUs<=previousTime)) return
        // Missing/discontinuous packets stay silent rather than stretching their last sample.
        val gapLimit=2.5*SECOND/sourceRate
        if(!previousTime.isFinite() || timeUs-previousTime>gapLimit) {
            next=maxOf(next,ceil((timeUs-fromUs)*RATE/SECOND).toInt().coerceAtLeast(0))
        }
        while(next<samples.size) {
            val target=fromUs+next*SECOND.toDouble()/RATE
            if(target>timeUs+.0001) break
            val fraction=if(previousTime.isFinite() && timeUs>previousTime) ((target-previousTime)/(timeUs-previousTime)).coerceIn(0.0,1.0).toFloat() else 1f
            samples[next++]=(previousValue+(value-previousValue)*fraction).coerceIn(-1f,1f)
        }
        previousTime=timeUs;previousValue=value
    }
    fun buffer(buffer: ByteBuffer,ptsUs: Long,rate: Int,channels: Int,encoding: Int) {
        require(rate in 8000..384000 && channels in 1..32) {"Unsupported audio format"}
        require(encoding==AudioFormat.ENCODING_PCM_16BIT || encoding==AudioFormat.ENCODING_PCM_FLOAT) {"Caption extraction requires PCM16 or float audio"}
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        val frameBytes=channels*if(encoding==AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
        var index=0
        while(buffer.remaining()>=frameBytes) {
            var sum=0f
            repeat(channels) {sum+=if(encoding==AudioFormat.ENCODING_PCM_FLOAT) buffer.float else buffer.short/32768f}
            frame(ptsUs+index++*SECOND.toDouble()/rate,(sum/channels).takeIf {it.isFinite()} ?: 0f,rate)
        }
    }
    fun wav(): ByteArray {
        val size=samples.size*2
        return ByteBuffer.allocate(44+size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray());putInt(36+size);put("WAVEfmt ".toByteArray());putInt(16)
            putShort(1);putShort(1);putInt(RATE);putInt(RATE*2);putShort(2);putShort(16)
            put("data".toByteArray());putInt(size)
            samples.forEach {putShort((it*32767).roundToInt().coerceIn(-32768,32767).toShort())}
        }.array()
    }
    companion object {const val RATE=16000}
}

object CaptionAudio {
    suspend fun extract(source: Source,chunk: SpeechChunk): ByteArray=withContext(Dispatchers.IO) {
        require(chunk.durationUs in 1..Captioning.CHUNK_US+2*Captioning.CONTEXT_US)
        val extractor=MediaExtractor()
        var codec: MediaCodec?=null
        try {
            extractor.setDataSource(source.path)
            val track=(0 until extractor.trackCount).firstOrNull {extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true}
                ?:error("This source has no decodable audio")
            val format=extractor.getTrackFormat(track)
            val mime=requireNotNull(format.getString(MediaFormat.KEY_MIME))
            extractor.selectTrack(track);extractor.seekTo(chunk.fromUs,MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val window=PcmWindow(chunk.fromUs,chunk.durationUs)
            var rate=format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels=format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var encoding=if(format.containsKey(MediaFormat.KEY_PCM_ENCODING)) format.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
            if(mime=="audio/raw") {
                val data=ByteBuffer.allocate(1024*1024)
                while(extractor.sampleTime>=0 && extractor.sampleTime<chunk.toUs) {
                    currentCoroutineContext().ensureActive()
                    data.clear();val count=extractor.readSampleData(data,0);if(count<0) break
                    data.position(0);data.limit(count);window.buffer(data,extractor.sampleTime,rate,channels,encoding);extractor.advance()
                }
            } else {
                val decoder=MediaCodec.createDecoderByType(mime);codec=decoder
                decoder.configure(format,null,null,0);decoder.start()
                var inputEnded=false;var outputEnded=false
                var lastProgress=System.nanoTime()
                val info=MediaCodec.BufferInfo()
                while(!outputEnded) {
                    currentCoroutineContext().ensureActive()
                    if(!inputEnded) {
                        val input=decoder.dequeueInputBuffer(10_000)
                        if(input>=0) {
                            val pts=extractor.sampleTime
                            val buffer=requireNotNull(decoder.getInputBuffer(input));buffer.clear()
                            val count=if(pts<0 || pts>=chunk.toUs) -1 else extractor.readSampleData(buffer,0)
                            if(count<0) {decoder.queueInputBuffer(input,0,0,maxOf(0,pts),MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputEnded=true}
                            else {decoder.queueInputBuffer(input,0,count,pts,0);extractor.advance()}
                            lastProgress=System.nanoTime()
                        }
                    }
                    val output=decoder.dequeueOutputBuffer(info,10_000)
                    if(output==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val decoded=decoder.outputFormat
                        rate=decoded.getInteger(MediaFormat.KEY_SAMPLE_RATE);channels=decoded.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        encoding=if(decoded.containsKey(MediaFormat.KEY_PCM_ENCODING)) decoded.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
                        lastProgress=System.nanoTime()
                    } else if(output>=0) {
                        try {
                            if(info.size>0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG==0) {
                                val data=requireNotNull(decoder.getOutputBuffer(output)).duplicate()
                                data.position(info.offset);data.limit(info.offset+info.size)
                                window.buffer(data.slice(),info.presentationTimeUs,rate,channels,encoding)
                            }
                            outputEnded=info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0 || info.presentationTimeUs>=chunk.toUs
                        } finally {decoder.releaseOutputBuffer(output,false)}
                        lastProgress=System.nanoTime()
                    }
                    require(System.nanoTime()-lastProgress<30_000_000_000L) {"Audio decoder stalled. Try importing the source again."}
                }
            }
            window.wav()
        } finally {runCatching {codec?.stop()};runCatching {codec?.release()};extractor.release()}
    }
}
