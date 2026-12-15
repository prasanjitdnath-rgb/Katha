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
import java.io.InputStream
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
 *     model.onnx, tokens.txt, espeak-ng-data/, pack.txt (id of the installed pack)
 *
 * One shared instance is used by the whole app (see [get]).
 */
class OfflineVoice private constructor(private val context: Context) {

    companion object {
        @Volatile private var instance: OfflineVoice? = null
        fun get(context: Context): OfflineVoice = instance ?: synchronized(this) {
            instance ?: OfflineVoice(context.applicationContext).also { instance = it }
        }
    }

    private val root = File(context.getExternalFilesDir(null), "voices")
    private val engines = HashMap<Lang, OfflineTts>()
    private val genExec = Executors.newSingleThreadExecutor()
    private val playExec = Executors.newSingleThreadExecutor()
    @Volatile private var playToken = 0
    @Volatile private var track: AudioTrack? = null

    private fun dir(lang: Lang) = File(root, lang.name.lowercase())

    private fun espeakDir(lang: Lang): File? =
        listOf(File(dir(lang), "espeak-ng-data"), File(root, "espeak-ng-data")).firstOrNull { it.isDirectory }

    fun isInstalled(lang: Lang): Boolean =
        File(dir(lang), "model.onnx").isFile && File(dir(lang), "tokens.txt").isFile && espeakDir(lang) != null

    /** Id of the pack installed for this language (from the voice library), or null. */
    fun installedPack(lang: Lang): String? =
        if (!isInstalled(lang)) null
        else File(dir(lang), "pack.txt").takeIf { it.isFile }?.readText()?.trim()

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
                // The clip is played `pitch` times faster, so the model speaks slower to compensate.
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

    // ---- installing voice packs ------------------------------------------------------------

    /** Clears the language folder so a new pack can be written into it. */
    @Synchronized
    fun beginInstall(lang: Lang): File {
        engines.remove(lang)?.release()
        val d = dir(lang)
        d.deleteRecursively()
        d.mkdirs()
        return d
    }

    /**
     * Writes one archive entry into the pack folder. Only the model (*.onnx), tokens.txt and
     * espeak-ng-data are kept; folder names inside the archive do not matter.
     */
    fun installEntry(dir: File, rawName: String, input: InputStream) {
        val name = rawName.replace('\\', '/')
        val leaf = name.substringAfterLast('/')
        val rel = when {
            name.contains("espeak-ng-data/") -> "espeak-ng-data/" + name.substringAfter("espeak-ng-data/")
            leaf.endsWith(".onnx") -> "model.onnx"
            leaf == "tokens.txt" -> "tokens.txt"
            else -> return
        }
        val out = File(dir, rel).canonicalFile
        if (!out.path.startsWith(dir.canonicalPath)) return // blocks zip-slip paths
        out.parentFile?.mkdirs()
        out.outputStream().use { input.copyTo(it) }
    }

    fun finishInstall(lang: Lang, packId: String): Boolean {
        if (isInstalled(lang)) File(dir(lang), "pack.txt").writeText(packId)
        return isInstalled(lang)
    }

    fun importZip(lang: Lang, uri: Uri): Boolean {
        val d = beginInstall(lang)
        context.contentResolver.openInputStream(uri)?.use { raw ->
            ZipInputStream(raw.buffered()).use { zip ->
                var e = zip.nextEntry
                while (e != null) {
                    if (!e.isDirectory) installEntry(d, e.name, zip)
                    e = zip.nextEntry
                }
            }
        }
        return finishInstall(lang, "custom")
    }

    @Synchronized
    fun remove(lang: Lang) {
        engines.remove(lang)?.release()
        dir(lang).deleteRecursively()
    }
}
