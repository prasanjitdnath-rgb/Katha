package com.katha.storyteller

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import kotlin.random.Random

data class Sentence(val text: String, val lang: Lang, val emotion: Emotion)

/**
 * Reads a story sentence by sentence. Each sentence is spoken with the offline neural voice for its
 * language when a voice pack is installed (and enabled in Settings), otherwise with the system text-to-speech.
 * Speed, pitch, volume and pause length follow the sentence's detected emotion and the user's emotion-strength setting.
 */
class Storyteller(context: Context, private val listener: Listener) : TextToSpeech.OnInitListener {

    interface Listener {
        fun onReady(ok: Boolean)
        fun onSentence(index: Int, total: Int, sentence: Sentence, offline: Boolean)
        fun onFinished()
        fun onMissingVoice(lang: Lang)
    }

    val prefs = Prefs(context)
    val offline = OfflineVoice.get(context)

    private val tts = TextToSpeech(context.applicationContext, this)
    private val main = Handler(Looper.getMainLooper())
    private val waiter = Executors.newSingleThreadExecutor()
    private val prepared = HashMap<Int, Future<Clip?>>()
    private val exportLatches = ConcurrentHashMap<String, CountDownLatch>()
    private var sentences: List<Sentence> = emptyList()
    private var current = 0
    private var generation = 0
    private var ready = false
    private val warned = mutableSetOf<Lang>()

    /** 0.6 (slow) to 1.5 (fast) */
    var speed = 1.0f

    override fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (ready) {
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) = finished(id)
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) = finished(id)
            })
        }
        main.post { listener.onReady(ready) }
    }

    private fun finished(id: String?) {
        if (id == null) return
        if (id.startsWith("x")) { exportLatches[id]?.countDown(); return }
        val parts = id.removePrefix("u").split("-")
        val gen = parts.getOrNull(0)?.toIntOrNull() ?: return
        val idx = parts.getOrNull(1)?.toIntOrNull() ?: return
        main.post { advance(gen, idx) }
    }

    // ---- emotion shaping -----------------------------------------------------------------------

    private class Shape(val rate: Float, val pitch: Float, val volume: Float, val pauseMs: Long)

    private fun shape(e: Emotion): Shape {
        val k = prefs.emotionIntensity
        fun mix(v: Float) = 1f + (v - 1f) * k
        return Shape(
            rate = mix(e.rate).coerceAtLeast(0.5f),
            pitch = mix(e.pitch).coerceIn(0.6f, 1.8f),
            volume = (1f - (1f - e.volume) * k).coerceIn(0.3f, 1f),
            pauseMs = (e.pauseMs * prefs.pauseScale).toLong()
        )
    }

    fun pauseFor(e: Emotion): Long = shape(e).pauseMs

    private fun softPitch(pitch: Float) = 1f + (pitch - 1f) * 0.35f // gentle, so voices never sound squeaky

    private fun advance(gen: Int, idx: Int) {
        if (gen != generation) return
        val pause = (sentences.getOrNull(idx)?.emotion?.let { shape(it).pauseMs } ?: 300L) / speed
        main.postDelayed({ if (gen == generation) speakAt(idx + 1) }, pause.toLong())
    }

    // ---- analysis ------------------------------------------------------------------------------

    fun analyze(text: String): List<Sentence> {
        val forced = prefs.forcedLang
        return Regex("[^.!?।॥…\\n]+[.!?।॥…]*[\"'”’)]*").findAll(text)
            .map { it.value.trim() }
            .filter { it.any(Char::isLetter) }
            .map { Sentence(it, forced ?: EmotionDetector.detectLang(it), EmotionDetector.detect(it)) }
            .toList()
    }

    // ---- playback ------------------------------------------------------------------------------

    fun play(text: String) {
        stop()
        sentences = analyze(text)
        if (sentences.isEmpty()) { listener.onFinished(); return }
        speakAt(0)
    }

    fun pause() { halt() }
    fun resume() { speakAt(current) }
    fun stop() { halt(); current = 0 }

    private fun halt() {
        generation++
        tts.stop()
        offline.stop()
        prepared.values.forEach { it.cancel(true) }
        prepared.clear()
    }

    private fun usesOffline(s: Sentence) = prefs.useOffline && offline.isInstalled(s.lang)

    private fun speakAt(index: Int) {
        if (index >= sentences.size) { current = 0; listener.onFinished(); return }
        current = index
        val s = sentences[index]
        val useOffline = usesOffline(s)
        listener.onSentence(index, sentences.size, s, useOffline)
        if (useOffline) speakOffline(index, s) else speakSystem(index, s)
    }

    private fun prepare(index: Int): Future<Clip?> {
        val s = sentences[index]
        val sh = shape(s.emotion)
        return offline.prepare(s, speed * sh.rate, softPitch(sh.pitch), sh.volume)
    }

    private fun prefetch(index: Int) {
        val s = sentences.getOrNull(index) ?: return
        if (usesOffline(s) && !prepared.containsKey(index)) prepared[index] = prepare(index)
    }

    private fun speakOffline(index: Int, s: Sentence) {
        val gen = generation
        val job = prepared.remove(index) ?: prepare(index)
        prefetch(index + 1) // synthesize the next sentence while this one plays
        waiter.execute {
            val clip = try { job.get() } catch (_: Exception) { null }
            main.post {
                if (gen != generation) return@post
                if (clip == null) { speakSystem(index, s); return@post } // fall back to the system voice
                offline.play(clip) { completed -> if (completed) main.post { advance(gen, index) } }
            }
        }
    }

    private fun speakSystem(index: Int, s: Sentence) {
        if (!applyVoice(s.lang)) { advance(generation, index); return }
        val sh = shape(s.emotion)
        val quoted = s.text.startsWith("\"") || s.text.startsWith("“")
        tts.setSpeechRate((speed * sh.rate).coerceIn(0.3f, 2.0f))
        tts.setPitch((sh.pitch + (if (quoted) 0.08f else 0f) + Random.nextFloat() * 0.1f - 0.05f).coerceIn(0.5f, 2.0f))
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, sh.volume) }
        tts.speak(s.text, TextToSpeech.QUEUE_FLUSH, params, "u$generation-$index")
    }

    private fun applyVoice(lang: Lang): Boolean {
        if (!ready) return false
        val candidates = when (lang) {
            Lang.EN -> listOf(Locale("en", "IN"), Locale.US, Locale.ENGLISH)
            Lang.HI -> listOf(Locale("hi", "IN"))
            Lang.BN -> listOf(Locale("bn", "IN"), Locale("bn", "BD"))
        }
        val loc = candidates.firstOrNull { tts.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE }
        if (loc == null) {
            if (warned.add(lang)) main.post { listener.onMissingVoice(lang) }
            return false
        }
        tts.language = loc
        try {
            val best = tts.voices
                ?.filter { it.locale.language == loc.language && !it.features.contains("notInstalled") }
                ?.maxByOrNull { it.quality }
            if (best != null) tts.voice = best
        } catch (_: Exception) { }
        return true
    }

    // ---- saving audio ----------------------------------------------------------------------------

    /**
     * Renders one sentence to 16-bit PCM for saving. Call from a background thread while nothing is playing.
     * Returns the samples and their sample rate, or null if no voice could speak it.
     */
    fun renderSentence(s: Sentence, cacheDir: File): Pair<ShortArray, Int>? {
        val sh = shape(s.emotion)
        if (usesOffline(s)) {
            val clip = try { offline.prepare(s, speed * sh.rate, softPitch(sh.pitch), sh.volume).get() } catch (_: Exception) { null }
            if (clip != null) {
                val pcm = ShortArray(clip.samples.size) { (clip.samples[it] * 32767f).toInt().coerceIn(-32768, 32767).toShort() }
                return Pair(pcm, clip.sampleRate)
            }
        }
        if (!applyVoice(s.lang)) return null
        tts.setSpeechRate((speed * sh.rate).coerceIn(0.3f, 2.0f))
        tts.setPitch(sh.pitch.coerceIn(0.5f, 2.0f))
        val id = "x${System.nanoTime()}"
        val file = File(cacheDir, "$id.wav")
        val latch = CountDownLatch(1)
        exportLatches[id] = latch
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, sh.volume) }
        val r = tts.synthesizeToFile(s.text, params, file, id)
        if (r != TextToSpeech.SUCCESS) { exportLatches.remove(id); return null }
        latch.await(60, TimeUnit.SECONDS)
        exportLatches.remove(id)
        val pcm = AudioExporter.readWav(file)
        file.delete()
        return pcm
    }

    fun shutdown() {
        halt()
        tts.shutdown()
        waiter.shutdownNow()
    }
}
