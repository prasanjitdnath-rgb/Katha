package com.katha.storyteller

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.preference.PreferenceManager

/** Typed access to the values saved by the Settings screen. */
class Prefs(context: Context) {
    private val sp = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)

    val useOffline: Boolean get() = sp.getBoolean("use_offline", true)
    val wifiOnly: Boolean get() = sp.getBoolean("wifi_only", true)
    val emotionIntensity: Float get() = sp.getInt("emotion_intensity", 100) / 100f
    val pauseScale: Float
        get() = when (sp.getString("pause_length", "normal")) { "short" -> 0.6f; "long" -> 1.5f; else -> 1f }
    val forcedLang: Lang?
        get() = when (sp.getString("language", "auto")) { "en" -> Lang.EN; "hi" -> Lang.HI; "bn" -> Lang.BN; else -> null }
    val bitrate: Int get() = (sp.getString("audio_quality", "96")?.toIntOrNull() ?: 96) * 1000
    val theme: String get() = sp.getString("theme", "system") ?: "system"

    var speed: Float
        get() = sp.getFloat("speed", 1.0f)
        set(v) { sp.edit().putFloat("speed", v).apply() }

    var lastText: String?
        get() = sp.getString("last_text", null)
        set(v) { sp.edit().putString("last_text", v).apply() }

    fun applyTheme(value: String = theme) {
        AppCompatDelegate.setDefaultNightMode(
            when (value) {
                "light" -> AppCompatDelegate.MODE_NIGHT_NO
                "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }

    fun resetAll() { sp.edit().clear().apply() }
}
