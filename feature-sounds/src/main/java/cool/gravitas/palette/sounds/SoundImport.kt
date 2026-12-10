// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.sounds

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Bounded platform decoding happens only in the studio, never in the keyboard. */
object SoundImport {
    fun read(context: Context, uri: Uri, folder: File): Pair<PcmSound, String> {
        require(uri.scheme == "content")
        check(folder.isDirectory || folder.mkdirs())
        val source = File(folder, "import.bin")
        try {
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Could not open this audio file" }
                source.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024); var total = 0
                    while (true) {
                        val count = input.read(buffer); if (count < 0) break
                        total += count; require(total <= 32_000_000) { "Choose an audio file under 32 MB" }; output.write(buffer, 0, count)
                    }
                }
            }
            val sound = decode(source)
            File(folder, "source.wav").writeBytes(sound.wav())
            val display = runCatching { context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull().orEmpty()
            return sound to display.substringBeforeLast('.', display).trim().take(80).ifBlank { "New sound" }
        } finally { source.delete() }
    }

    fun decode(file: File): PcmSound {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(file.path)
            val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: error("This file has no audio track")
            val format = extractor.getTrackFormat(track)
            val mime = requireNotNull(format.getString(MediaFormat.KEY_MIME))
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            fun validateFormat() { require(rate in 8000..48000 && channels in 1..2) { "Choose a standard mono or stereo audio file (8–48 kHz)" } }
            validateFormat()
            if (format.containsKey(MediaFormat.KEY_DURATION)) require(format.getLong(MediaFormat.KEY_DURATION) <= 60_100_000) { "Choose a sound up to 60 seconds long" }
            extractor.selectTrack(track)
            val pcm = ByteArrayOutputStream()
            var encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) format.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
            fun append(buffer: ByteBuffer) {
                val data = buffer.order(ByteOrder.LITTLE_ENDIAN)
                val bytes = when (encoding) {
                    AudioFormat.ENCODING_PCM_16BIT -> ByteArray(data.remaining()).also { data.get(it) }
                    AudioFormat.ENCODING_PCM_FLOAT -> ByteBuffer.allocate(data.remaining() / 2).order(ByteOrder.LITTLE_ENDIAN).apply {
                        while (data.remaining() >= 4) putShort((data.float.coerceIn(-1f, 1f) * 32767).toInt().toShort())
                    }.array()
                    AudioFormat.ENCODING_PCM_8BIT -> ByteBuffer.allocate(data.remaining() * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
                        while (data.hasRemaining()) putShort((((data.get().toInt() and 255) - 128) shl 8).toShort())
                    }.array()
                    else -> error("This audio format cannot be imported. Try MP3, M4A or a 16-bit WAV.")
                }
                require(pcm.size() + bytes.size <= 12_000_000) { "Choose a sound up to 60 seconds long" }
                pcm.write(bytes)
            }
            if (mime == "audio/raw") {
                val buffer = ByteBuffer.allocate(1024 * 1024)
                while (true) {
                    buffer.clear(); val size = extractor.readSampleData(buffer, 0); if (size < 0) break
                    require(size <= buffer.capacity()); buffer.position(0); buffer.limit(size); append(buffer); extractor.advance()
                }
            } else {
                format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                val codec = MediaCodec.createDecoderByType(mime).also { decoder = it }
                codec.configure(format, null, null, 0); codec.start()
                var inputEnded = false; var outputEnded = false
                val info = MediaCodec.BufferInfo(); val started = SystemClock.elapsedRealtime()
                while (!outputEnded) {
                    check(SystemClock.elapsedRealtime() - started < 30_000) { "Audio decoding timed out. Try a shorter file." }
                    if (!inputEnded) {
                        val index = codec.dequeueInputBuffer(10_000)
                        if (index >= 0) {
                            val input = requireNotNull(codec.getInputBuffer(index)); input.clear()
                            val size = extractor.readSampleData(input, 0)
                            if (size < 0) { codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputEnded = true }
                            else { codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0); extractor.advance() }
                        }
                    }
                    val index = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val output = codec.outputFormat
                            val newRate = output.getInteger(MediaFormat.KEY_SAMPLE_RATE); val newChannels = output.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            require(pcm.size() == 0 || newRate == rate && newChannels == channels) { "Changing audio formats are not supported" }
                            rate = newRate; channels = newChannels; validateFormat()
                            encoding = if (output.containsKey(MediaFormat.KEY_PCM_ENCODING)) output.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
                        }
                        index >= 0 -> {
                            try {
                                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                                    val output = requireNotNull(codec.getOutputBuffer(index)); output.position(info.offset); output.limit(info.offset + info.size); append(output.slice())
                                }
                                outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            } finally { codec.releaseOutputBuffer(index, false) }
                        }
                    }
                }
            }
            return PcmSound(rate, channels, pcm.toByteArray())
        } finally {
            runCatching { decoder?.stop() }; decoder?.release(); extractor.release()
        }
    }
}
