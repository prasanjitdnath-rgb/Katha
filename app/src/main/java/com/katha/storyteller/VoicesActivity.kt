package com.katha.storyteller

import android.content.Context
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
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText

/** The voice library: one-tap download of offline human voices, plus import from a zip or a link. */
class VoicesActivity : AppCompatActivity() {

    private class Job { @Volatile var cancelled = false }

    private lateinit var offline: OfflineVoice
    private lateinit var prefs: Prefs
    private lateinit var list: LinearLayout
    private val packs = VoiceCatalog.packs.toMutableList()
    private val jobs = HashMap<String, Job>()
    private val progress = HashMap<String, Int>() // 0..90 downloading, -1 installing
    private var importLang = Lang.EN

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        Toast.makeText(this, R.string.importing, Toast.LENGTH_SHORT).show()
        Thread {
            val ok = try { offline.importZip(importLang, uri) } catch (_: Exception) { false }
            runOnUiThread {
                val msg = if (ok) getString(R.string.import_ok, importLang.label) else getString(R.string.import_fail)
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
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
                    val pack = VoicePack("custom-${lang.name.lowercase()}", lang, "Custom voice · ${lang.label}",
                        url, 0, url)
                    packs.removeAll { it.id == pack.id }
                    packs.add(pack)
                    render()
                    startDownload(pack)
                }
            }
        }
        render()
    }

    private fun chooseLanguage(onChosen: (Lang) -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(R.string.import_for)
            .setItems(Lang.values().map { it.label }.toTypedArray()) { _, i -> onChosen(Lang.values()[i]) }
            .show()
    }

    private fun render() {
        list.removeAllViews()
        for (pack in packs) list.addView(buildRow(pack))
    }

    private fun buildRow(pack: VoicePack): View {
        val v = LayoutInflater.from(this).inflate(R.layout.item_voice, list, false)
        val title = v.findViewById<TextView>(R.id.title)
        val detail = v.findViewById<TextView>(R.id.detail)
        val status = v.findViewById<TextView>(R.id.status)
        val bar = v.findViewById<LinearProgressIndicator>(R.id.bar)
        val action = v.findViewById<MaterialButton>(R.id.action)

        title.text = pack.title
        detail.text = pack.detail
        val job = jobs[pack.id]
        when {
            job != null -> {
                val p = progress[pack.id] ?: 0
                bar.visibility = View.VISIBLE
                if (p < 0) {
                    bar.isIndeterminate = true
                    status.setText(R.string.installing)
                } else {
                    bar.isIndeterminate = false
                    bar.setProgressCompat(p * 100 / 90, false)
                    status.text = getString(R.string.downloading_pct, p * 100 / 90)
                }
                action.setText(R.string.cancel)
                action.setOnClickListener { job.cancelled = true }
            }
            offline.installedPack(pack.lang) == pack.id -> {
                status.setText(R.string.installed)
                action.setText(R.string.remove)
                action.setOnClickListener {
                    offline.remove(pack.lang)
                    render()
                }
            }
            else -> {
                status.text = if (pack.sizeMb > 0) getString(R.string.size_mb, pack.sizeMb) else getString(R.string.size_unknown)
                action.setText(R.string.download)
                action.setOnClickListener { startDownload(pack) }
            }
        }
        return v
    }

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
                render()
                when {
                    error != null -> Toast.makeText(this, getString(R.string.download_failed, error), Toast.LENGTH_LONG).show()
                    done -> Toast.makeText(this, getString(R.string.voice_installed, pack.lang.label), Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }
}
