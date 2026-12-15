package com.katha.storyteller

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.random.Random

data class Sentence(val text: String, val lang: Lang, val emotion: Emotion)

/**
 * Reads a story sentence by sentence. Each sentence is spoken with the offline neural voice for its
 * language when a voice pack is installed, otherwise with the phone's system text-to-speech.
 * Speed, pitch, volume and pause length follow the sentence's detected emotion.
 */
class Storyteller(context: Context, private val listener: Listener) : TextToSpeech.OnInitListener {

    interface Listener {
        fun onReady(ok: Boolean)
        fun onSentence(index: Int, total: Int, sentence: Sentence, offline: Boolean)
        fun onFinished()
        fun onMissingVoice(lang: Lang)
    }

    val offline = OfflineVoice(context)
    var preferOffline = true

    private val tts = TextToSpeech(context, this)
    private val main = Handler(Looper.getMainLooper())
    private val waiter = Executors.newSingleThreadExecutor()
    private val prepared = HashMap<Int, Future<Clip?>>()
    private var sentences: List<Sentence> = emptyList()
    private var current = 0
    private var generation = 0
    private val warned = mutableSetOf<Lang>()

    /** 0.6 (slow) to 1.5 (fast) */
    var speed = 1.0f

    override fun onInit(status: Int) {
        val ok = status == TextToSpeech.SUCCESS
        if (ok) {
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) = systemFinished(id)
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) = systemFinished(id)
            })
        }
        main.post { listener.onReady(ok) }
    }

    private fun systemFinished(id: String?) {
        val parts = id?.removePrefix("u")?.split("-") ?: return
        val gen = parts.getOrNull(0)?.toIntOrNull() ?: return
        val idx = parts.getOrNull(1)?.toIntOrNull() ?: return
        main.post { advance(gen, idx) }
    }

    private fun advance(gen: Int, idx: Int) {
        if (gen != generation) return
        val pause = (sentences.getOrNull(idx)?.emotion?.pauseMs ?: 300L) / speed
        main.postDelayed({ if (gen == generation) speakAt(idx + 1) }, pause.toLong())
    }

    fun analyze(text: String): List<Sentence> =
        Regex("[^.!?।॥…\\n]+[.!?।॥…]*[\"'”’)]*").findAll(text)
            .map { it.value.trim() }
            .filter { it.any(Char::isLetter) }
            .map { Sentence(it, EmotionDetector.detectLang(it), EmotionDetector.detect(it)) }
            .toList()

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

    private fun usesOffline(s: Sentence) = preferOffline && offline.isInstalled(s.lang)

    private fun speakAt(index: Int) {
        if (index >= sentences.size) { current = 0; listener.onFinished(); return }
        current = index
        val s = sentences[index]
        val useOffline = usesOffline(s)
        listener.onSentence(index, sentences.size, s, useOffline)
        if (useOffline) speakOffline(index, s) else speakSystem(index, s)
    }

    // ---- offline neural voice -------------------------------------------------------------

    private fun softPitch(e: Emotion) = 1f + (e.pitch - 1f) * 0.35f   // gentle, so voices never sound chipmunk-like

    private fun prepare(index: Int): Future<Clip?> {
        val s = sentences[index]
        val e = s.emotion
        return offline.prepare(s, speed * e.rate, softPitch(e), e.volume)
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
                if (clip == null) { speakSystem(index, s); return@post }   // fall back to the system voice
                offline.play(clip) { completed -> if (completed) main.post { advance(gen, index) } }
            }
        }
    }

    // ---- system voice -----------------------------------------------------------------------

    private fun speakSystem(index: Int, s: Sentence) {
        if (!applyVoice(s.lang)) { advance(generation, index); return }
        val e = s.emotion
        val quoted = s.text.startsWith("\"") || s.text.startsWith("“")
        tts.setSpeechRate((speed * e.rate).coerceIn(0.3f, 2.0f))
        tts.setPitch((e.pitch + (if (quoted) 0.08f else 0f) + Random.nextFloat() * 0.1f - 0.05f).coerceIn(0.5f, 2.0f))
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, e.volume) }
        tts.speak(s.text, TextToSpeech.QUEUE_FLUSH, params, "u$generation-$index")
    }

    private fun applyVoice(lang: Lang): Boolean {
        val candidates = when (lang) {
            Lang.EN -> listOf(Locale("en", "IN"), Locale.US, Locale.ENGLISH)
            Lang.HI -> listOf(Locale("hi", "IN"))
            Lang.BN -> listOf(Locale("bn", "IN"), Locale("bn", "BD"))
        }
        val loc = candidates.firstOrNull { tts.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE }
        if (loc == null) {
            if (warned.add(lang)) listener.onMissingVoice(lang)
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

    fun shutdown() {
        halt()
        tts.shutdown()
        waiter.shutdownNow()
        offline.release()
    }
}
