package com.katha.storyteller

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.zip.ZipInputStream

/** A synthesized sentence, ready to play. */
class Clip(val samples: FloatArray, val sampleRate: Int)

/**
 * Offline neural voices (Piper / VITS models) running through sherpa-onnx (Apache-2.0).
 *
 * Voice packs live in  <app files>/voices/<en|hi|bn>/  :
 *     model.onnx, tokens.txt, espeak-ng-data/   (espeak-ng-data may also sit in voices/ and be shared)
 *
 * Emotion is applied offline: playing a clip at a slightly different sample rate changes pitch,
 * and the model's own speed setting compensates, so tempo stays what the emotion asks for.
 */
class OfflineVoice(private val context: Context) {

    private val root = File(context.getExternalFilesDir(null), "voices")
    private val engines = HashMap<Lang, OfflineTts>()
    private val genExec = Executors.newSingleThreadExecutor()
    private val playExec = Executors.newSingleThreadExecutor()
    @Volatile private var playToken = 0
    @Volatile private var track: AudioTrack? = null

    val voicesPath: String get() = root.absolutePath

    private fun dir(lang: Lang) = File(root, lang.name.lowercase())

    private fun espeakDir(lang: Lang): File? =
        listOf(File(dir(lang), "espeak-ng-data"), File(root, "espeak-ng-data")).firstOrNull { it.isDirectory }

    fun isInstalled(lang: Lang): Boolean =
        File(dir(lang), "model.onnx").isFile && File(dir(lang), "tokens.txt").isFile && espeakDir(lang) != null

    @Synchronized
    private fun engine(lang: Lang): OfflineTts? {
        engines[lang]?.let { return it }
        if (!isInstalled(lang)) return null
        return try {
            val d = dir(lang)
            val vits = OfflineTtsVitsModelConfig(
                model = File(d, "model.onnx").absolutePath,
                tokens = File(d, "tokens.txt").absolutePath,
                dataDir = espeakDir(lang)!!.absolutePath
            )
            val config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(vits = vits, numThreads = 2, debug = false, provider = "cpu"),
                maxNumSentences = 1
            )
            OfflineTts(config = config).also { engines[lang] = it }
        } catch (e: Throwable) {
            null
        }
    }

    /** Synthesizes one sentence on a background thread. Returns null if the voice cannot be used. */
    fun prepare(s: Sentence, speed: Float, pitch: Float, volume: Float): Future<Clip?> =
        genExec.submit(Callable<Clip?> {
            val tts = engine(s.lang) ?: return@Callable null
            try {
                // speed / pitch: the clip is played `pitch` times faster, so the model speaks slower to compensate
                val audio = tts.generate(text = s.text, sid = 0, speed = (speed / pitch).coerceIn(0.3f, 3.0f))
                val out = FloatArray(audio.samples.size) { (audio.samples[it] * volume).coerceIn(-1f, 1f) }
                Clip(out, (audio.sampleRate * pitch).toInt())
            } catch (e: Throwable) {
                null
            }
        })

    /** Plays a clip. onDone(true) when it finished, onDone(false) when it was stopped. */
    fun play(clip: Clip, onDone: (Boolean) -> Unit) {
        val token = ++playToken
        playExec.execute {
            val sr = clip.sampleRate
            val minBuf = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            val t = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(sr)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
                )
                .setBufferSizeInBytes(maxOf(minBuf, 16384))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track = t
            t.play()
            var off = 0
            while (off < clip.samples.size && token == playToken) {
                val n = t.write(clip.samples, off, minOf(4096, clip.samples.size - off), AudioTrack.WRITE_BLOCKING)
                if (n <= 0) break
                off += n
            }
            val deadline = System.currentTimeMillis() + clip.samples.size * 1000L / sr + 700
            while (token == playToken && t.playbackHeadPosition < clip.samples.size &&
                System.currentTimeMillis() < deadline) Thread.sleep(15)
            val completed = token == playToken
            try { t.stop() } catch (_: Exception) {}
            t.release()
            if (track === t) track = null
            onDone(completed)
        }
    }

    fun stop() {
        playToken++
        try { track?.pause(); track?.flush() } catch (_: Exception) {}
    }

    /**
     * Installs a voice pack from a .zip containing a *.onnx model, tokens.txt and an espeak-ng-data folder.
     * Folder names inside the zip do not matter. Returns true when the voice is ready.
     */
    fun importZip(lang: Lang, uri: Uri): Boolean {
        val d = dir(lang).apply { mkdirs() }
        val base = d.canonicalPath
        context.contentResolver.openInputStream(uri)?.use { raw ->
            ZipInputStream(raw.buffered()).use { zip ->
                var e = zip.nextEntry
                while (e != null) {
                    if (!e.isDirectory) {
                        val name = e.name.replace('\\', '/')
                        val leaf = name.substringAfterLast('/')
                        val rel = when {
                            name.contains("espeak-ng-data/") -> "espeak-ng-data/" + name.substringAfter("espeak-ng-data/")
                            leaf.endsWith(".onnx") -> "model.onnx"
                            leaf == "tokens.txt" -> "tokens.txt"
                            else -> null
                        }
                        if (rel != null) {
                            val out = File(d, rel).canonicalFile
                            if (out.path.startsWith(base)) { // blocks zip-slip paths
                                out.parentFile?.mkdirs()
                                out.outputStream().use { zip.copyTo(it) }
                            }
                        }
                    }
                    e = zip.nextEntry
                }
            }
        }
        synchronized(this) { engines.remove(lang)?.release() }
        return isInstalled(lang)
    }

    fun release() {
        stop()
        genExec.shutdownNow()
        playExec.shutdownNow()
        synchronized(this) { engines.values.forEach { it.release() }; engines.clear() }
    }
}
