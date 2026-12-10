// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.sounds

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.min

/** Canonical local PCM16 WAV. Trimming copies whole frames, never compressed packet boundaries. */
class PcmSound(val sampleRate: Int, val channels: Int, val pcm: ByteArray) {
    val frameSize = channels * 2
    val durationMs = (pcm.size.toLong() * 1000 + sampleRate * frameSize / 2) / (sampleRate * frameSize)
    init {
        require(sampleRate in 8000..48000 && channels in 1..2)
        require(pcm.isNotEmpty() && pcm.size % frameSize == 0 && pcm.size <= 12_000_000)
        require(durationMs in 50..60_000) { "Choose a sound between 0.05 and 60 seconds" }
    }
    fun trim(startMs: Int, endMs: Int): PcmSound {
        require(startMs >= 0 && endMs <= durationMs && endMs - startMs in 50..30_000) { "Choose a clip between 0.05 and 30 seconds" }
        val start = startMs.toLong() * sampleRate / 1000 * frameSize
        val end = if (endMs.toLong() == durationMs) pcm.size.toLong() else endMs.toLong() * sampleRate / 1000 * frameSize
        return PcmSound(sampleRate, channels, pcm.copyOfRange(start.toInt(), end.toInt()))
    }
    fun wav(): ByteArray = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVEfmt ".toByteArray()); putInt(16)
        putShort(1); putShort(channels.toShort()); putInt(sampleRate); putInt(sampleRate * frameSize)
        putShort(frameSize.toShort()); putShort(16); put("data".toByteArray()); putInt(pcm.size); put(pcm)
    }.array()
    fun waveform(count: Int = 96): FloatArray {
        val frames = pcm.size / frameSize
        return FloatArray(count) { bar ->
            var peak = 0
            val left = bar * frames / count; val right = ((bar + 1) * frames / count).coerceAtLeast(left + 1)
            for (frame in left until min(frames, right) step maxOf(1, frames / 24_000)) {
                for (channel in 0 until channels) {
                    val i = frame * frameSize + channel * 2
                    val sample = ((pcm[i].toInt() and 255) or (pcm[i + 1].toInt() shl 8)).toShort().toInt()
                    peak = maxOf(peak, abs(sample))
                }
            }
            peak / 32768f
        }
    }
    companion object {
        fun fromWav(bytes: ByteArray): PcmSound {
            require(bytes.size in 44..12_000_044)
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            require(String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 8) == "WAVEfmt ")
            require(b.getInt(16) == 16 && b.getShort(20).toInt() == 1 && b.getShort(34).toInt() == 16)
            require(String(bytes, 36, 4) == "data" && b.getInt(40) == bytes.size - 44 && b.getInt(4) == bytes.size - 8)
            require(b.getShort(32).toInt() == b.getShort(22).toInt() * 2 && b.getInt(28) == b.getInt(24) * b.getShort(32).toInt())
            return PcmSound(b.getInt(24), b.getShort(22).toInt(), bytes.copyOfRange(44, bytes.size))
        }
    }
}
