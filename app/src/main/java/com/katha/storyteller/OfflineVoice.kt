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
 * Offline neural voices (Piper / VITS models) running through sherpa-onnx, plus the shared audio player
 * used for every neural engine (offline packs and the Indic Parler-TTS server).
 *
 * Each voice pack lives in  <app files>/voices/<packId>/  :  model.onnx, tokens.txt, espeak-ng-data/, meta.txt
 */
class OfflineVoice private constructor(private val context: Context) {

    companion object {
        @Volatile private var instance: OfflineVoice? = null
        fun get(context: Context): OfflineVoice = instance ?: synchronized(this) {
            instance ?: OfflineVoice(context.applicationContext).also { instance = it }
        }
    }

    private val root = File(context.getExternalFilesDir(null), "voices")
    private val engines = HashMap<String, OfflineTts>()
    private val genExec = Executors.newSingleThreadExecutor()
    private val playExec = Executors.newSingleThreadExecutor()
    @Volatile private var playToken = 0
    @Volatile private var track: AudioTrack? = null

    init { migrateOldLayout() }

    /** Version 1.2 stored one pack per language in voices/<en|hi|bn>/. Move those into per-pack folders. */
    private fun migrateOldLayout() {
        for (lang in Lang.values()) {
            val old = File(root, lang.name.lowercase())
            if (!File(old, "model.onnx").isFile) continue
            val text = File(old, "pack.txt").takeIf { it.isFile }?.readText()?.trim()
            val id = text?.takeIf { it.isNotEmpty() && it != "custom" } ?: "custom-${lang.name.lowercase()}"
            val dest = File(root, id)
            if (!dest.exists() && old.renameTo(dest)) File(dest, "meta.txt").writeText("lang=${lang.name}")
        }
    }

    private fun dir(id: String) = File(root, id)

    private fun espeakDir(id: String): File? =
        listOf(File(dir(id), "espeak-ng-data"), File(root, "espeak-ng-data")).firstOrNull { it.isDirectory }

    private fun metaLang(id: String): Lang? {
        val line = File(dir(id), "meta.txt").takeIf { it.isFile }?.readText()?.trim() ?: return null
        return Lang.values().firstOrNull { line == "lang=${it.name}" }
    }

    fun isInstalled(id: String): Boolean =
        File(dir(id), "model.onnx").isFile && File(dir(id), "tokens.txt").isFile && espeakDir(id) != null

    /** Ids of the usable voice packs for a language, sorted. */
    fun installedPacks(lang: Lang): List<String> =
        root.listFiles()?.filter { it.isDirectory && isInstalled(it.name) && metaLang(it.name) == lang }
            ?.map { it.name }?.sorted() ?: emptyList()

    @Synchronized
    private fun engine(id: String): OfflineTts? {
        engines[id]?.let { return it }
        if (!isInstalled(id)) return null
        return try {
            val d = dir(id)
            val vits = OfflineTtsVitsModelConfig(
                model = File(d, "model.onnx").absolutePath,
                tokens = File(d, "tokens.txt").absolutePath,
                dataDir = espeakDir(id)!!.absolutePath
            )
            val config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(vits = vits, numThreads = 2, debug = false, provider = "cpu"),
                maxNumSentences = 1
            )
            OfflineTts(config = config).also { engines[id] = it }
        } catch (e: Throwable) {
            null
        }
    }

    /** Synthesizes one sentence with an installed pack on a background thread. Null if it cannot be used. */
    fun prepare(packId: String, s: Sentence, speed: Float, pitch: Float, volume: Float): Future<Clip?> =
        genExec.submit(Callable<Clip?> {
            val tts = engine(packId) ?: return@Callable null
            try {
                // A tiny pitch factor changes the sample rate; the model speaks slower to keep the tempo.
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

    /** Clears the pack folder so a new pack can be written into it. */
    @Synchronized
    fun beginInstall(id: String): File {
        engines.remove(id)?.release()
        val d = dir(id)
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

    fun finishInstall(id: String, lang: Lang): Boolean {
        if (isInstalled(id)) File(dir(id), "meta.txt").writeText("lang=${lang.name}")
        return isInstalled(id)
    }

    /** Imports a pack zip from storage. Returns the pack id, or null if the zip was not a valid pack. */
    fun importZip(lang: Lang, uri: Uri): String? {
        val id = "custom-${lang.name.lowercase()}"
        val d = beginInstall(id)
        context.contentResolver.openInputStream(uri)?.use { raw ->
            ZipInputStream(raw.buffered()).use { zip ->
                var e = zip.nextEntry
                while (e != null) {
                    if (!e.isDirectory) installEntry(d, e.name, zip)
                    e = zip.nextEntry
                }
            }
        }
        return if (finishInstall(id, lang)) id else null
    }

    @Synchronized
    fun remove(id: String) {
        engines.remove(id)?.release()
        dir(id).deleteRecursively()
    }
}
