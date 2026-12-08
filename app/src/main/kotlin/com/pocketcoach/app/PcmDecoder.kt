package com.pocketcoach.app

import android.content.res.AssetManager
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteOrder

/**
 * Decodes a compressed recording (an Ogg file in the app's assets, or an MP3/M4A/Ogg/WAV the player added) into mono 16-bit samples at [rate],
 * so [Sound] can mix it with the synthesized crowd in one audio stream. Returns null if the file is
 * missing or can't be decoded; the game then falls back to the synthesized sound.
 */
object PcmDecoder {
    fun decodeAsset(assets: AssetManager, path: String, rate: Int, maxSeconds: Float = 120f): ShortArray? =
        decode(rate, maxSeconds) { ex -> assets.openFd(path).use { ex.setDataSource(it.fileDescriptor, it.startOffset, it.length) } }

    fun decodeFile(file: File, rate: Int, maxSeconds: Float = 120f): ShortArray? =
        decode(rate, maxSeconds) { ex -> ex.setDataSource(file.absolutePath) }

    private fun decode(rate: Int, maxSeconds: Float, open: (MediaExtractor) -> Unit): ShortArray? = runCatching {
        val ex = MediaExtractor()
        try {
            open(ex)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: return null
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            // The decoder is a scarce system resource: released even when a bad file throws part way.
            try {
                codec.configure(fmt, null, null, 0)
                codec.start()
                var srcRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                val mono = ShortBuilder()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                val limit = (maxSeconds * srcRate).toInt()
                while (!outputDone && mono.size < limit) {
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val buf = codec.getInputBuffer(i)!!
                            val n = ex.readSampleData(buf, 0)
                            if (n < 0) {
                                codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                                ex.advance()
                            }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val f = codec.outputFormat
                            srcRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        o >= 0 -> {
                            val out = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                            out.position(info.offset / 2)
                            val frames = info.size / 2 / channels
                            for (k in 0 until frames) {
                                var sum = 0
                                for (c in 0 until channels) sum += out.get()
                                mono.add((sum / channels).toShort())
                            }
                            codec.releaseOutputBuffer(o, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        }
                    }
                }
                resample(mono.toArray(), srcRate, rate)
            } finally {
                runCatching { codec.stop() }
                codec.release()
            }
        } finally {
            ex.release()
        }
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** Linear resampling: plenty for crowd noise and a band heard through a phone speaker. */
    private fun resample(src: ShortArray, from: Int, to: Int): ShortArray {
        if (from == to || src.isEmpty()) return src
        val n = (src.size.toLong() * to / from).toInt()
        val step = from.toDouble() / to
        return ShortArray(n) { i ->
            val p = i * step
            val a = p.toInt().coerceAtMost(src.size - 1)
            val b = (a + 1).coerceAtMost(src.size - 1)
            val f = p - a
            (src[a] * (1 - f) + src[b] * f).toInt().toShort()
        }
    }

    private class ShortBuilder {
        private var data = ShortArray(1 shl 16)
        var size = 0
            private set
        fun add(s: Short) {
            if (size == data.size) data = data.copyOf(data.size * 2)
            data[size++] = s
        }
        fun toArray(): ShortArray = data.copyOf(size)
    }
}
