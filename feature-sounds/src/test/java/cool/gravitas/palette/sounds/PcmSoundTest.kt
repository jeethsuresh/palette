package cool.gravitas.palette.sounds

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class PcmSoundTest {
    private fun source(seconds: Int = 2): PcmSound {
        val data = ByteBuffer.allocate(8000 * seconds * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(8000 * seconds) { data.putShort((it % 30000).toShort()); data.putShort((-it % 30000).toShort()) }
        return PcmSound(8000, 2, data.array())
    }
    @Test fun wavRoundtripAndTrimPreserveStereoFramesWithoutChangingSource() {
        val original = source(); val before = original.wav()
        val clip = original.trim(250, 1250)
        assertEquals(1000L, clip.durationMs); assertEquals(2, clip.channels)
        assertArrayEquals(original.pcm.copyOfRange(2000 * 4, 10000 * 4), clip.pcm)
        val decoded = PcmSound.fromWav(clip.wav())
        assertArrayEquals(clip.pcm, decoded.pcm); assertEquals(8000, decoded.sampleRate)
        assertArrayEquals(before, original.wav())
    }
    @Test fun rangesMustBeBoundedAndShortWhileTheOriginalRemainsReusable() {
        val sound = source(40)
        for ((start, end) in listOf(-1 to 1000, 1000 to 999, 0 to 30_001, 0 to 40_001, 0 to 49)) {
            try { sound.trim(start, end); fail("Reject $start..$end") } catch (_: IllegalArgumentException) { }
        }
        assertEquals(30_000L, sound.trim(10_000, 40_000).durationMs)
        assertEquals(500L, sound.trim(0, 500).durationMs)
    }
    @Test fun malformedHeadersAndIncompleteFramesAreRejected() {
        val bytes = source().wav(); bytes[40] = (bytes[40].toInt() xor 1).toByte()
        try { PcmSound.fromWav(bytes); fail("Reject inconsistent data size") } catch (_: IllegalArgumentException) { }
        try { PcmSound(8000, 2, byteArrayOf(1,2,3)); fail("Reject partial stereo frame") } catch (_: IllegalArgumentException) { }
        try { PcmSound.fromWav(ByteArray(44)); fail("Reject non-WAV data") } catch (_: IllegalArgumentException) { }
    }
    @Test fun waveformShowsSilenceAndAudibleSamples() {
        val silence = PcmSound(8000, 1, ByteArray(16000))
        assertTrue(silence.waveform().all { it == 0f })
        assertTrue(source().waveform().any { it > .1f })
    }
    @Test fun minimumLengthRemainsValidAtFractionalMillisecondFrameRates() {
        val sound=PcmSound(11025,1,ByteArray(11025*2))
        assertEquals(50L,sound.trim(375,425).durationMs)
    }
}
