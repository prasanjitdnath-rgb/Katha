package com.katha.storyteller

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import kotlin.random.Random

data class Sentence(val text: String, val lang: Lang, val emotion: Emotion, val paragraphEnd: Boolean = false)

enum class VoiceEngine { PARLER, OFFLINE, SYSTEM }

/**
 * Reads a story sentence by sentence. For every sentence the voice is chosen per language
 * (Indic Parler-TTS server, an offline voice pack, or the system voice) and shaped by the detected emotion.
 * With natural pacing on, pauses and speed vary slightly the way a human narrator's do.
 */
class Storyteller(context: Context, private val listener: Listener) : TextToSpeech.OnInitListener {

    interface Listener {
        fun onReady(ok: Boolean)
        fun onSentence(index: Int, total: Int, sentence: Sentence, engine: VoiceEngine)
        fun onFinished()
        fun onMissingVoice(lang: Lang)
        fun onNotice(message: String)
    }

    private val appContext = context.applicationContext
    val prefs = Prefs(appContext)
    val offline = OfflineVoice.get(appContext)

    private val tts = TextToSpeech(appContext, this)
    private val main = Handler(Looper.getMainLooper())
    private val waiter = Executors.newCachedThreadPool()
    private val net = Executors.newFixedThreadPool(2)
    private val prepared = HashMap<Int, Future<Clip?>>()
    private val exportLatches = ConcurrentHashMap<String, CountDownLatch>()
    private var sentences: List<Sentence> = emptyList()
    private var current = 0
    private var generation = 0
    private var ready = false
    @Volatile private var parlerFailed = false
    private val warned = mutableSetOf<Lang>()

    /** 0.6 (slow) to 1.5 (fast) */
    var speed = 0.95f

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

    // ---- which voice speaks -------------------------------------------------------------------------

    private class Plan(val engine: VoiceEngine, val packId: String? = null)

    private fun plan(lang: Lang): Plan {
        val choice = prefs.voiceChoice(lang)
        val parlerOk = prefs.parlerConfigured && !parlerFailed
        if (choice == "system") return Plan(VoiceEngine.SYSTEM)
        if (choice == "parler" && parlerOk) return Plan(VoiceEngine.PARLER)
        if (choice.startsWith("pack:")) {
            val id = choice.removePrefix("pack:")
            if (offline.isInstalled(id)) return Plan(VoiceEngine.OFFLINE, id)
        }
        if (choice == "auto" && parlerOk) return Plan(VoiceEngine.PARLER)
        val pack = offline.installedPacks(lang).firstOrNull()
        return if (pack != null) Plan(VoiceEngine.OFFLINE, pack) else Plan(VoiceEngine.SYSTEM)
    }

    /** Short text for the UI, e.g. "Indic Parler-TTS · Divya". */
    fun describe(lang: Lang): String {
        val p = plan(lang)
        return when (p.engine) {
            VoiceEngine.PARLER -> "${appContext.getString(R.string.engine_parler)} · ${prefs.speaker(lang)}"
            VoiceEngine.OFFLINE ->
                "${appContext.getString(R.string.engine_offline)} · ${VoiceCatalog.find(p.packId!!)?.title ?: p.packId}"
            VoiceEngine.SYSTEM -> appContext.getString(R.string.engine_system)
        }
    }

    // ---- emotion shaping and human pacing ---------------------------------------------------------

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

    // The neural voices only get a very small pitch change; larger shifts make them sound artificial.
    private fun softPitch(pitch: Float) = 1f + (pitch - 1f) * 0.12f

    private fun jitter(): Float = if (prefs.naturalPacing) 1f + (Random.nextFloat() - 0.5f) * 0.08f else 1f

    /** Pause after sentence i, in milliseconds (before dividing by the speed). */
    fun pauseAfter(list: List<Sentence>, i: Int): Long {
        val s = list.getOrNull(i) ?: return 300L
        val base = shape(s.emotion).pauseMs.toFloat()
        if (!prefs.naturalPacing) return base.toLong()
        var p = base * (0.8f + Random.nextFloat() * 0.5f)
        if (s.text.endsWith("…") || s.text.endsWith("...")) p *= 1.4f
        if (s.paragraphEnd) p += 550f * prefs.pauseScale
        if (i % 5 == 4) p += 120f // a small breath every few sentences
        return p.toLong()
    }

    private fun advance(gen: Int, idx: Int) {
        if (gen != generation) return
        val pause = pauseAfter(sentences, idx) / speed
        main.postDelayed({ if (gen == generation) speakAt(idx + 1) }, pause.toLong())
    }

    // ---- analysis ------------------------------------------------------------------------------------

    fun analyze(text: String): List<Sentence> {
        val forced = prefs.forcedLang
        val out = ArrayList<Sentence>()
        for (m in Regex("[^.!?।॥…\\n]+[.!?।॥…]*[\"'”’)]*").findAll(text)) {
            val t = m.value.trim()
            if (t.none(Char::isLetter)) continue
            val tail = text.substring(m.range.last + 1).take(6)
            val paragraphEnd = tail.trimStart(' ', '\t', '\r').startsWith("\n")
            out.add(Sentence(t, forced ?: EmotionDetector.detectLang(t), EmotionDetector.detect(t), paragraphEnd))
        }
        return out
    }

    // ---- playback ----------------------------------------------------------------------------------

    fun play(text: String) {
        stop()
        parlerFailed = false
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

    private fun speakAt(index: Int) {
        if (index >= sentences.size) { current = 0; listener.onFinished(); return }
        current = index
        val s = sentences[index]
        val p = plan(s.lang)
        listener.onSentence(index, sentences.size, s, p.engine)
        if (p.engine == VoiceEngine.SYSTEM) speakSystem(index, s) else speakClip(index, s, p)
    }

    private fun prepareFor(s: Sentence, p: Plan): Future<Clip?> {
        val sh = shape(s.emotion)
        return when (p.engine) {
            VoiceEngine.PARLER -> {
                val url = prefs.parlerUrl
                val token = prefs.parlerToken
                val caption = ParlerStyle.description(prefs.speaker(s.lang), s.emotion, speed, prefs.emotionIntensity)
                net.submit(Callable<Clip?> {
                    try { ParlerClient.synthesize(url, token, s.text, caption) } catch (e: Exception) { null }
                })
            }
            VoiceEngine.OFFLINE ->
                offline.prepare(p.packId!!, s, speed * sh.rate * jitter(), softPitch(sh.pitch), sh.volume)
            VoiceEngine.SYSTEM -> net.submit(Callable<Clip?> { null })
        }
    }

    private fun prefetch(from: Int, count: Int) {
        for (i in from until minOf(from + count, sentences.size)) {
            if (prepared.containsKey(i)) continue
            val p = plan(sentences[i].lang)
            if (p.engine != VoiceEngine.SYSTEM) prepared[i] = prepareFor(sentences[i], p)
        }
    }

    private fun speakClip(index: Int, s: Sentence, p: Plan) {
        val gen = generation
        val job = prepared.remove(index) ?: prepareFor(s, p)
        prefetch(index + 1, if (p.engine == VoiceEngine.PARLER) 2 else 1) // prepare ahead while this one plays
        waiter.execute {
            val clip = try { job.get() } catch (_: Exception) { null }
            main.post {
                if (gen != generation) return@post
                if (clip == null) {
                    if (p.engine == VoiceEngine.PARLER) {
                        parlerFailed = true
                        prepared.values.forEach { it.cancel(true) }
                        prepared.clear()
                        listener.onNotice(appContext.getString(R.string.parler_unreachable))
                        speakAt(index) // picks the next best voice
                    } else {
                        speakSystem(index, s)
                    }
                    return@post
                }
                offline.play(clip) { completed -> if (completed) main.post { advance(gen, index) } }
            }
        }
    }

    private fun speakSystem(index: Int, s: Sentence) {
        if (!applyVoice(s.lang)) { advance(generation, index); return }
        val sh = shape(s.emotion)
        val quoted = s.text.startsWith("\"") || s.text.startsWith("“")
        tts.setSpeechRate((speed * sh.rate * jitter()).coerceIn(0.3f, 2.0f))
        tts.setPitch((sh.pitch + (if (quoted) 0.06f else 0f) + Random.nextFloat() * 0.06f - 0.03f).coerceIn(0.5f, 2.0f))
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

    // ---- saving audio -------------------------------------------------------------------------------

    private fun toPcm(c: Clip): Pair<ShortArray, Int> =
        Pair(ShortArray(c.samples.size) { (c.samples[it] * 32767f).toInt().coerceIn(-32768, 32767).toShort() }, c.sampleRate)

    /**
     * Renders one sentence to 16-bit PCM for saving. Call from a background thread while nothing is playing.
     * Returns the samples and their sample rate, or null if no voice could speak it.
     */
    fun renderSentence(s: Sentence, cacheDir: File): Pair<ShortArray, Int>? {
        var p = plan(s.lang)
        if (p.engine != VoiceEngine.SYSTEM) {
            val clip = try { prepareFor(s, p).get() } catch (_: Exception) { null }
            if (clip != null) return toPcm(clip)
            if (p.engine == VoiceEngine.PARLER) {
                parlerFailed = true
                p = plan(s.lang)
                if (p.engine == VoiceEngine.OFFLINE) {
                    val c2 = try { prepareFor(s, p).get() } catch (_: Exception) { null }
                    if (c2 != null) return toPcm(c2)
                }
            }
        }
        if (!applyVoice(s.lang)) return null
        val sh = shape(s.emotion)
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

    fun resetParlerState() { parlerFailed = false }

    fun shutdown() {
        halt()
        tts.shutdown()
        waiter.shutdownNow()
        net.shutdownNow()
    }
}
