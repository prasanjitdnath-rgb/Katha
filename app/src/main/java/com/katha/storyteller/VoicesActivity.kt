package com.katha.storyteller

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.textfield.TextInputEditText

/**
 * The voice library. For each language you pick how it is spoken:
 * Automatic, Indic Parler-TTS (your server), an installed offline voice, or the system voice.
 */
class VoicesActivity : AppCompatActivity() {

    private class Job { @Volatile var cancelled = false }

    private lateinit var offline: OfflineVoice
    private lateinit var prefs: Prefs
    private lateinit var list: LinearLayout
    private val jobs = HashMap<String, Job>()
    private val progress = HashMap<String, Int>() // 0..90 downloading, -1 installing
    private val customPacks = HashMap<String, VoicePack>()
    private var importLang = Lang.EN

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        Toast.makeText(this, R.string.importing, Toast.LENGTH_SHORT).show()
        Thread {
            val id = try { offline.importZip(importLang, uri) } catch (_: Exception) { null }
            runOnUiThread {
                if (id != null) {
                    prefs.setVoiceChoice(importLang, "pack:$id")
                    Toast.makeText(this, getString(R.string.import_ok, importLang.label), Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this, R.string.import_fail, Toast.LENGTH_LONG).show()
                }
                render()
            }
        }.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_voices)
        offline = OfflineVoice.get(this)
        prefs = Prefs(this)
        list = findViewById(R.id.list)

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<MaterialButton>(R.id.btnImport).setOnClickListener {
            chooseLanguage { lang -> importLang = lang; picker.launch(arrayOf("*/*")) }
        }
        findViewById<MaterialButton>(R.id.btnUrl).setOnClickListener {
            val url = findViewById<TextInputEditText>(R.id.urlInput).text?.toString()?.trim().orEmpty()
            if (!url.startsWith("https://")) {
                Toast.makeText(this, R.string.custom_invalid, Toast.LENGTH_LONG).show()
            } else {
                chooseLanguage { lang ->
                    val pack = VoicePack("custom-${lang.name.lowercase()}", lang, "Custom voice", "From your link", 0, url)
                    customPacks[pack.id] = pack
                    render()
                    startDownload(pack)
                }
            }
        }
        render()
    }

    override fun onResume() {
        super.onResume()
        render() // the server may have been set up in Settings
    }

    private fun chooseLanguage(onChosen: (Lang) -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(R.string.import_for)
            .setItems(Lang.values().map { it.label }.toTypedArray()) { _, i -> onChosen(Lang.values()[i]) }
            .show()
    }

    private fun choose(lang: Lang, value: String) {
        prefs.setVoiceChoice(lang, value)
        render()
    }

    private fun packFor(id: String, lang: Lang): VoicePack =
        VoiceCatalog.find(id) ?: customPacks[id]
            ?: VoicePack(id, lang, "Custom voice", "Imported or downloaded from a link", 0, "")

    private fun render() {
        list.removeAllViews()
        val inflater = LayoutInflater.from(this)
        for (lang in Lang.values()) {
            val section = inflater.inflate(R.layout.item_section, list, false) as TextView
            section.text = lang.label
            list.addView(section)
            val choice = prefs.voiceChoice(lang)

            addRow(getString(R.string.voice_auto), getString(R.string.voice_auto_detail),
                choice == "auto", { choose(lang, "auto") })

            val ready = prefs.parlerConfigured
            val parlerSelect: (() -> Unit)? = if (ready) ({ choose(lang, "parler") }) else null
            addRow("${getString(R.string.engine_parler)} · ${prefs.speaker(lang)}", getString(R.string.parler_detail),
                choice == "parler" && ready, parlerSelect,
                status = getString(if (ready) R.string.parler_ready else R.string.parler_not_ready),
                actionText = getString(if (ready) R.string.speaker else R.string.setup),
                onAction = {
                    if (ready) pickSpeaker(lang) else startActivity(Intent(this, SettingsActivity::class.java))
                })

            val ids = LinkedHashSet<String>()
            VoiceCatalog.packs.filter { it.lang == lang }.forEach { ids.add(it.id) }
            offline.installedPacks(lang).forEach { ids.add(it) }
            customPacks.values.filter { it.lang == lang }.forEach { ids.add(it.id) }
            for (id in ids) addPackRow(lang, packFor(id, lang), choice)

            addRow(getString(R.string.engine_system), getString(R.string.voice_system_detail),
                choice == "system", { choose(lang, "system") })
        }
    }

    private fun addPackRow(lang: Lang, pack: VoicePack, choice: String) {
        val title = "${getString(R.string.engine_offline)} · ${pack.title}"
        val job = jobs[pack.id]
        val installed = offline.installedPacks(lang).contains(pack.id)
        when {
            job != null -> {
                val p = progress[pack.id] ?: 0
                addRow(title, pack.detail, false, null,
                    status = if (p < 0) getString(R.string.installing) else getString(R.string.downloading_pct, p * 100 / 90),
                    actionText = getString(R.string.cancel), onAction = { job.cancelled = true },
                    bar = if (p < 0) -1 else p * 100 / 90)
            }
            installed -> {
                val value = "pack:${pack.id}"
                addRow(title, pack.detail, choice == value, { choose(lang, value) },
                    status = getString(R.string.installed),
                    actionText = getString(R.string.remove),
                    onAction = {
                        offline.remove(pack.id)
                        if (choice == value) prefs.setVoiceChoice(lang, "auto")
                        render()
                    })
            }
            else -> {
                addRow(title, pack.detail, false, null,
                    status = if (pack.sizeMb > 0) getString(R.string.size_mb, pack.sizeMb) else getString(R.string.size_unknown),
                    actionText = getString(R.string.download), onAction = { startDownload(pack) })
            }
        }
    }

    private fun addRow(
        title: String, detail: String, selected: Boolean, onSelect: (() -> Unit)?,
        status: String = "", actionText: String? = null, onAction: (() -> Unit)? = null, bar: Int? = null
    ) {
        val v = LayoutInflater.from(this).inflate(R.layout.item_voice, list, false) as MaterialCardView
        val radio = v.findViewById<MaterialRadioButton>(R.id.radio)
        radio.isChecked = selected
        radio.isEnabled = onSelect != null
        radio.setOnClickListener { onSelect?.invoke() }
        v.setOnClickListener {
            if (onSelect != null) onSelect()
            else Toast.makeText(this, R.string.need_install, Toast.LENGTH_SHORT).show()
        }
        v.isChecked = selected
        v.findViewById<TextView>(R.id.title).text = title
        v.findViewById<TextView>(R.id.detail).text = detail
        val statusView = v.findViewById<TextView>(R.id.status)
        statusView.text = status
        val barView = v.findViewById<LinearProgressIndicator>(R.id.bar)
        if (bar == null) {
            barView.visibility = View.GONE
        } else {
            barView.visibility = View.VISIBLE
            if (bar < 0) barView.isIndeterminate = true else { barView.isIndeterminate = false; barView.setProgressCompat(bar, false) }
        }
        val action = v.findViewById<MaterialButton>(R.id.action)
        if (actionText == null) {
            action.visibility = View.GONE
        } else {
            action.text = actionText
            action.setOnClickListener { onAction?.invoke() }
        }
        list.addView(v)
    }

    private fun pickSpeaker(lang: Lang) {
        val names = resources.getStringArray(when (lang) {
            Lang.EN -> R.array.speakers_en
            Lang.HI -> R.array.speakers_hi
            Lang.BN -> R.array.speakers_bn
        })
        val current = names.indexOf(prefs.speaker(lang)).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(R.string.choose_speaker)
            .setSingleChoiceItems(names, current) { d, which ->
                prefs.setSpeaker(lang, names[which]); d.dismiss(); render()
            }.show()
    }

    // ---- downloading --------------------------------------------------------------------------------------

    private fun isOnline(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun startDownload(pack: VoicePack) {
        if (!isOnline()) { Toast.makeText(this, R.string.no_connection, Toast.LENGTH_LONG).show(); return }
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (prefs.wifiOnly && cm.isActiveNetworkMetered) {
            AlertDialog.Builder(this)
                .setTitle(R.string.mobile_data_title)
                .setMessage(R.string.mobile_data_msg)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.download_anyway) { _, _ -> doDownload(pack) }
                .show()
        } else {
            doDownload(pack)
        }
    }

    private fun doDownload(pack: VoicePack) {
        val job = Job()
        jobs[pack.id] = job
        progress[pack.id] = 0
        render()
        Thread {
            var error: String? = null
            var done = false
            try {
                done = VoiceDownloader.download(this, offline, pack.lang, pack.url, pack.id, { job.cancelled }) { p ->
                    runOnUiThread { if (progress[pack.id] != p) { progress[pack.id] = p; render() } }
                }
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            }
            runOnUiThread {
                jobs.remove(pack.id)
                progress.remove(pack.id)
                if (done) prefs.setVoiceChoice(pack.lang, "pack:${pack.id}")
                render()
                when {
                    error != null -> Toast.makeText(this, getString(R.string.download_failed, error), Toast.LENGTH_LONG).show()
                    done -> Toast.makeText(this, getString(R.string.voice_installed, pack.lang.label), Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }
}
