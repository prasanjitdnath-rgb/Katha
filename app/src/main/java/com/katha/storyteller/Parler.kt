package com.katha.storyteller

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Builds the natural-language "caption" that steers Indic Parler-TTS (speaker, emotion, pace, pitch). */
object ParlerStyle {
    private val paces = listOf("very slow", "slow", "moderate", "fairly fast", "fast")

    private class Style(val tone: String, val pitch: String, val expr: String, val paceShift: Int)

    fun description(speaker: String, e: Emotion, speed: Float, intensity: Float): String {
        val style = when (e) {
            Emotion.JOY -> Style("happy, warm and cheerful", "a slightly high pitch", "very expressive and animated", 0)
            Emotion.SAD -> Style("sad and sorrowful", "a low pitch", "expressive", -1)
            Emotion.ANGER -> Style("angry and forceful", "a low pitch", "very expressive and animated", 1)
            Emotion.FEAR -> Style("fearful and anxious", "a slightly high pitch", "expressive", 1)
            Emotion.SURPRISE -> Style("surprised and astonished", "a high pitch", "very expressive and animated", 0)
            Emotion.CALM -> Style("calm, soft and soothing", "a low pitch", "slightly expressive", -1)
            Emotion.CURIOUS -> Style("curious and conversational", "a slightly high pitch", "expressive", 0)
            Emotion.NEUTRAL -> Style("warm storytelling narration", "a balanced pitch", "slightly expressive", 0)
        }
        val base = when {
            speed < 0.78f -> 0
            speed < 0.9f -> 1
            speed < 1.1f -> 2
            speed < 1.3f -> 3
            else -> 4
        }
        val pace = paces[(base + style.paceShift).coerceIn(0, 4)]
        val expr = when {
            intensity < 0.5f -> "slightly expressive"
            intensity > 1.25f -> "very expressive and animated"
            else -> style.expr
        }
        return "$speaker speaks in a ${style.tone} tone at a $pace pace, with ${style.pitch} and $expr delivery. " +
            "The recording is very clear audio, very close-sounding, with no background noise."
    }
}

/** Talks to the Katha Indic Parler-TTS server (see the server folder). */
object ParlerClient {

    private fun open(url: String, token: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            if (token.isNotEmpty()) setRequestProperty("Authorization", "Bearer $token")
        }

    /** Returns the spoken sentence as a clip. Throws IOException on any problem. */
    fun synthesize(base: String, token: String, text: String, description: String): Clip {
        val conn = open("$base/tts", token)
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.readTimeout = 180_000
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        val body = JSONObject().put("text", text).put("description", description).toString()
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
        val bytes = conn.inputStream.use { it.readBytes() }
        val wav = AudioExporter.parseWav(bytes) ?: throw IOException("The server returned no audio")
        val pcm = wav.first
        return Clip(FloatArray(pcm.size) { pcm[it] / 32768f }, wav.second)
    }

    /** Returns a short description such as "ai4bharat/indic-parler-tts on cuda:0". */
    fun health(base: String, token: String): String {
        val conn = open("$base/health", token)
        if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
        val json = JSONObject(conn.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8))
        return "${json.optString("model")} on ${json.optString("device")}"
    }
}
