package com.katha.storyteller

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Turns the whole story into one audio file: every sentence is spoken with its own emotion,
 * the pauses are added, and the result is encoded as AAC inside an .m4a container.
 * (Android has no built-in MP3 encoder, and M4A plays everywhere.)
 */
object AudioExporter {
    private const val RATE = 32000

    fun export(
        teller: Storyteller, text: String, out: File, cacheDir: File,
        cancelled: () -> Boolean, progress: (Int, Int) -> Unit
    ): Boolean {
        teller.resetParlerState()
        val list = teller.analyze(text)
        if (list.isEmpty()) return false
        val parts = ArrayList<ShortArray>()
        list.forEachIndexed { i, s ->
            if (cancelled()) return false
            progress(i + 1, list.size)
            val r = teller.renderSentence(s, cacheDir)
            if (r != null) parts.add(resample(r.first, r.second, RATE))
            val gap = (teller.pauseAfter(list, i) / teller.speed * RATE / 1000).toInt()
            parts.add(ShortArray(gap.coerceAtLeast(0)))
        }
        val total = parts.sumOf { it.size }
        if (total < RATE / 4) return false
        val pcm = ShortArray(total)
        var pos = 0
        for (p in parts) { p.copyInto(pcm, pos); pos += p.size }
        encodeM4a(pcm, RATE, teller.prefs.bitrate, out)
        return true
    }

    fun resample(src: ShortArray, from: Int, to: Int): ShortArray {
        if (from == to || src.isEmpty()) return src
        val n = (src.size.toLong() * to / from).toInt()
        val out = ShortArray(n)
        val ratio = from.toDouble() / to
        for (i in 0 until n) {
            val p = i * ratio
            val i0 = p.toInt().coerceAtMost(src.lastIndex)
            val i1 = (i0 + 1).coerceAtMost(src.lastIndex)
            val f = (p - i0).toFloat()
            out[i] = (src[i0] * (1 - f) + src[i1] * f).toInt().toShort()
        }
        return out
    }

    fun readWav(f: File): Pair<ShortArray, Int>? = if (f.isFile) parseWav(f.readBytes()) else null

    /** Parses a 16-bit PCM WAV (as written by Android's text-to-speech or the Parler server). */
    fun parseWav(b: ByteArray): Pair<ShortArray, Int>? {
        if (b.size < 44) return null
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var sr = 22050
        var ch = 1
        while (pos + 8 <= b.size) {
            val id = String(b, pos, 4, Charsets.US_ASCII)
            val size = bb.getInt(pos + 4)
            if (id == "fmt ") {
                ch = bb.getShort(pos + 10).toInt().coerceAtLeast(1)
                sr = bb.getInt(pos + 12)
            } else if (id == "data") {
                var len = size
                if (len <= 0 || pos + 8 + len > b.size) len = b.size - pos - 8
                val n = len / 2 / ch
                val out = ShortArray(n) { bb.getShort(pos + 8 + it * 2 * ch) }
                return Pair(out, sr)
            }
            pos += 8 + size + (size and 1)
        }
        return null
    }

    private fun encodeM4a(pcm: ShortArray, sampleRate: Int, bitrate: Int, out: File) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        val bytes = ByteArray(pcm.size * 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(pcm)

        val info = MediaCodec.BufferInfo()
        var track = -1
        var muxing = false
        var inPos = 0
        var ptsUs = 0L
        var inputDone = false
        var outputDone = false
        try {
            while (!outputDone) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i)!!
                        buf.clear()
                        val n = minOf(buf.remaining(), bytes.size - inPos) and 1.inv()
                        if (n <= 0) {
                            codec.queueInputBuffer(i, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            buf.put(bytes, inPos, n)
                            codec.queueInputBuffer(i, 0, n, ptsUs, 0)
                            inPos += n
                            ptsUs += (n / 2) * 1_000_000L / sampleRate
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxing = true
                    }
                    o >= 0 -> {
                        val ob = codec.getOutputBuffer(o)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0 && muxing) {
                            ob.position(info.offset)
                            ob.limit(info.offset + info.size)
                            muxer.writeSampleData(track, ob, info)
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
        } finally {
            try { codec.stop() } catch (_: Exception) {}
            codec.release()
            try { if (muxing) muxer.stop() } catch (_: Exception) {}
            muxer.release()
        }
    }
}
