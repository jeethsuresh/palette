package cool.gravitas.palette.sounds

import android.media.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SoundCodecTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun tone(): PcmSound {
        val bytes = ByteBuffer.allocate(16000 * 2 * 2).order(ByteOrder.LITTLE_ENDIAN)
        repeat(16000 * 2) { bytes.putShort((sin(it * 2 * Math.PI * 440 / 16000) * 16000).toInt().toShort()) }
        return PcmSound(16000, 1, bytes.array())
    }
    @Test fun actualWavExtractorAndFrameTrimProducePlayablePcm() {
        val source = File.createTempFile("tone", ".wav", context.cacheDir)
        try {
            val input = tone(); source.writeBytes(input.wav())
            val decoded = SoundImport.decode(source)
            assertEquals(2000L, decoded.durationMs); assertArrayEquals(input.pcm, decoded.pcm)
            val clip = decoded.trim(500, 1500)
            source.writeBytes(clip.wav())
            val retriever = MediaMetadataRetriever()
            try { retriever.setDataSource(source.path); assertEquals("1000", retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)) } finally { retriever.release() }
        } finally { source.delete() }
    }
    @Test fun actualAacDecoderImportsAudioFromM4a() {
        val file = File.createTempFile("tone", ".m4a", context.cacheDir)
        val encoder = MediaCodec.createEncoderByType("audio/mp4a-latm")
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxStarted = false
        try {
            encoder.configure(MediaFormat.createAudioFormat("audio/mp4a-latm",16000,1).apply {
                setInteger(MediaFormat.KEY_BIT_RATE,64000); setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            },null,null,MediaCodec.CONFIGURE_FLAG_ENCODE); encoder.start()
            val pcm=tone().pcm;var offset=0;var inputEnd=false;var outputEnd=false;var track=-1
            val info=MediaCodec.BufferInfo();val deadline=android.os.SystemClock.elapsedRealtime()+15000
            while(!outputEnd) {
                check(android.os.SystemClock.elapsedRealtime()<deadline)
                if(!inputEnd) {
                    val i=encoder.dequeueInputBuffer(10000)
                    if(i>=0){val b=encoder.getInputBuffer(i)!!;b.clear();val count=minOf(b.remaining(),pcm.size-offset)/2*2
                        if(count==0){encoder.queueInputBuffer(i,0,0,offset.toLong()*1000000/32000,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputEnd=true}
                        else{b.put(pcm,offset,count);encoder.queueInputBuffer(i,0,count,offset.toLong()*1000000/32000,0);offset+=count}}
                }
                val i=encoder.dequeueOutputBuffer(info,10000)
                if(i==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){track=muxer.addTrack(encoder.outputFormat);muxer.start();muxStarted=true}
                if(i>=0){try{if(info.size>0&&info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG==0){val b=encoder.getOutputBuffer(i)!!;b.position(info.offset);b.limit(info.offset+info.size);muxer.writeSampleData(track,b,info)};outputEnd=info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0}finally{encoder.releaseOutputBuffer(i,false)}}
            }
            muxer.stop();muxStarted=false
            val result=SoundImport.decode(file)
            assertTrue(result.durationMs in 1900..2200);assertTrue(result.waveform().maxOrNull()!!>.1f)
        } finally {runCatching{encoder.stop()};encoder.release();if(muxStarted)runCatching{muxer.stop()};muxer.release();file.delete()}
    }
    @Test fun malformedAndOverlongAudioAreRejected() {
        val file=File.createTempFile("invalid", ".wav",context.cacheDir)
        try {
            file.writeText("not audio")
            try{SoundImport.decode(file);fail("Reject invalid audio")}catch(_:Exception){}
            val base=PcmSound(8000,1,ByteArray(8000*60*2)).wav()
            val tooLong=base.copyOf(44+8000*61*2)
            ByteBuffer.wrap(tooLong).order(ByteOrder.LITTLE_ENDIAN).putInt(4,tooLong.size-8).putInt(40,tooLong.size-44)
            file.writeBytes(tooLong)
            try{SoundImport.decode(file);fail("Reject >60s")}catch(_:IllegalArgumentException){}
        }finally{file.delete()}
    }
}
