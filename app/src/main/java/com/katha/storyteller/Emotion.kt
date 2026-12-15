package com.katha.storyteller

/** How each emotion changes the voice: speed, pitch, loudness and the pause after the sentence. */
enum class Emotion(
    val label: String,
    val emoji: String,
    val color: Int,
    val rate: Float,
    val pitch: Float,
    val volume: Float,
    val pauseMs: Long
) {
    NEUTRAL("Neutral", "🙂", 0xFF8E8AA3.toInt(), 1.00f, 1.00f, 0.90f, 350),
    JOY("Joy", "😄", 0xFFFFB020.toInt(), 1.10f, 1.25f, 1.00f, 300),
    SAD("Sadness", "😢", 0xFF5B8DEF.toInt(), 0.78f, 0.80f, 0.75f, 750),
    ANGER("Anger", "😠", 0xFFE5484D.toInt(), 1.20f, 0.90f, 1.00f, 300),
    FEAR("Fear", "😨", 0xFF8E4EC6.toInt(), 1.20f, 1.35f, 0.80f, 400),
    SURPRISE("Surprise", "😲", 0xFFFF7A3D.toInt(), 1.05f, 1.45f, 1.00f, 450),
    CALM("Calm", "😌", 0xFF2BB5A0.toInt(), 0.85f, 0.90f, 0.70f, 650),
    CURIOUS("Curious", "🤔", 0xFF3E9BF7.toInt(), 1.00f, 1.20f, 0.95f, 350)
}

enum class Lang(val label: String) { EN("English"), HI("हिन्दी"), BN("বাংলা") }
