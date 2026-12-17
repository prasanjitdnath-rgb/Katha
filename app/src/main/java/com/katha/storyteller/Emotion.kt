package com.katha.storyteller

/**
 * How each emotion changes the voice. Values stay close to 1.0 on purpose: real narrators change
 * pace and loudness gently, and big jumps sound robotic.
 */
enum class Emotion(
    val label: String,
    val emoji: String,
    val color: Int,
    val rate: Float,
    val pitch: Float,
    val volume: Float,
    val pauseMs: Long
) {
    NEUTRAL("Neutral", "🙂", 0xFF8E8AA3.toInt(), 0.97f, 1.00f, 0.92f, 350),
    JOY("Joy", "😄", 0xFFFFB020.toInt(), 1.05f, 1.12f, 1.00f, 300),
    SAD("Sadness", "😢", 0xFF5B8DEF.toInt(), 0.86f, 0.90f, 0.80f, 700),
    ANGER("Anger", "😠", 0xFFE5484D.toInt(), 1.08f, 0.95f, 1.00f, 280),
    FEAR("Fear", "😨", 0xFF8E4EC6.toInt(), 1.10f, 1.10f, 0.85f, 380),
    SURPRISE("Surprise", "😲", 0xFFFF7A3D.toInt(), 1.00f, 1.15f, 1.00f, 420),
    CALM("Calm", "😌", 0xFF2BB5A0.toInt(), 0.90f, 0.95f, 0.75f, 600),
    CURIOUS("Curious", "🤔", 0xFF3E9BF7.toInt(), 1.00f, 1.08f, 0.95f, 350)
}

enum class Lang(val label: String) { EN("English"), HI("हिन्दी"), BN("বাংলা") }
