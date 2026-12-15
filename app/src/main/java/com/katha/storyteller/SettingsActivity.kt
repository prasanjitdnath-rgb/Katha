package com.katha.storyteller

import android.content.Intent
import android.os.Bundle
import android.widget.ImageButton
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat

class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.settings_container, SettingsFragment())
                .commit()
        }
    }

    class SettingsFragment : PreferenceFragmentCompat() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences, rootKey)
            val ctx = requireContext()

            findPreference<ListPreference>("theme")?.setOnPreferenceChangeListener { _, v ->
                Prefs(ctx).applyTheme(v as String); true
            }
            findPreference<Preference>("voice_library")?.setOnPreferenceClickListener {
                startActivity(Intent(ctx, VoicesActivity::class.java)); true
            }
            findPreference<Preference>("system_tts")?.setOnPreferenceClickListener {
                try { startActivity(Intent("com.android.settings.TTS_SETTINGS")) } catch (_: Exception) {
                    android.widget.Toast.makeText(ctx, R.string.open_tts_manually, android.widget.Toast.LENGTH_LONG).show()
                }
                true
            }
            findPreference<Preference>("privacy")?.setOnPreferenceClickListener {
                AlertDialog.Builder(ctx).setTitle(R.string.pref_privacy).setMessage(R.string.privacy_text)
                    .setPositiveButton(R.string.close, null).show(); true
            }
            findPreference<Preference>("licenses")?.setOnPreferenceClickListener {
                AlertDialog.Builder(ctx).setTitle(R.string.pref_licenses).setMessage(R.string.licenses_text)
                    .setPositiveButton(R.string.close, null).show(); true
            }
            findPreference<Preference>("share")?.setOnPreferenceClickListener {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, getString(R.string.share_text))
                }
                startActivity(Intent.createChooser(send, getString(R.string.pref_share))); true
            }
            findPreference<Preference>("reset")?.setOnPreferenceClickListener {
                AlertDialog.Builder(ctx).setTitle(R.string.reset_title).setMessage(R.string.reset_msg)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.reset) { _, _ ->
                        val p = Prefs(ctx)
                        p.resetAll(); p.applyTheme()
                        requireActivity().recreate()
                    }.show()
                true
            }
            findPreference<Preference>("version")?.summary = try {
                ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
            } catch (_: Exception) { "" }
        }
    }
}
