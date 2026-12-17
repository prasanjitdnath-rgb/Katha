package com.katha.storyteller

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.ImageButton
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.EditTextPreference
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
                    Toast.makeText(ctx, R.string.open_tts_manually, Toast.LENGTH_LONG).show()
                }
                true
            }

            findPreference<EditTextPreference>("parler_url")?.apply {
                setOnBindEditTextListener {
                    it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                    it.hint = "https://…"
                }
                summaryProvider = Preference.SummaryProvider<EditTextPreference> { p ->
                    p.text?.takeIf { t -> t.isNotBlank() } ?: getString(R.string.parler_url_empty)
                }
            }
            findPreference<EditTextPreference>("parler_token")?.apply {
                setOnBindEditTextListener {
                    it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                summaryProvider = Preference.SummaryProvider<EditTextPreference> { p ->
                    if (p.text.isNullOrBlank()) getString(R.string.parler_token_empty) else "••••••••"
                }
            }
            findPreference<Preference>("parler_test")?.setOnPreferenceClickListener { testParler(); true }
            findPreference<Preference>("parler_help")?.setOnPreferenceClickListener {
                AlertDialog.Builder(ctx).setTitle(R.string.pref_parler_help).setMessage(R.string.parler_help_text)
                    .setPositiveButton(R.string.close, null).show(); true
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

        private fun testParler() {
            val ctx = requireContext()
            val p = Prefs(ctx)
            if (!p.parlerConfigured) {
                Toast.makeText(ctx, R.string.parler_url_empty, Toast.LENGTH_LONG).show()
                return
            }
            Toast.makeText(ctx, R.string.parler_testing, Toast.LENGTH_SHORT).show()
            val url = p.parlerUrl
            val token = p.parlerToken
            Thread {
                val message = try {
                    getString(R.string.parler_ok, ParlerClient.health(url, token))
                } catch (e: Exception) {
                    getString(R.string.parler_fail, e.message ?: e.javaClass.simpleName)
                }
                activity?.runOnUiThread { Toast.makeText(ctx, message, Toast.LENGTH_LONG).show() }
            }.start()
        }
    }
}
