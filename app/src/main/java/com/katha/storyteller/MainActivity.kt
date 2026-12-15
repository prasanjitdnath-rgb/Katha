package com.katha.storyteller

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.slider.Slider
import com.google.android.material.snackbar.Snackbar
import java.io.File
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity(), Storyteller.Listener {

    private enum class State { IDLE, PLAYING, PAUSED }

    private lateinit var teller: Storyteller
    private lateinit var prefs: Prefs
    private lateinit var story: EditText
    private lateinit var play: MaterialButton
    private lateinit var emoji: TextView
    private lateinit var badge: View
    private lateinit var chips: View
    private lateinit var chipLang: Chip
    private lateinit var chipEmotion: Chip
    private lateinit var chipEngine: Chip
    private lateinit var now: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var progressLabel: TextView
    private lateinit var status: TextView
    private var state = State.IDLE

    private val saver = registerForActivityResult(ActivityResultContracts.CreateDocument("audio/mp4")) { uri ->
        if (uri != null) saveAudio(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)
        teller = Storyteller(this, this)

        story = findViewById(R.id.story)
        play = findViewById(R.id.btnPlay)
        emoji = findViewById(R.id.nowEmoji)
        badge = findViewById(R.id.badge)
        chips = findViewById(R.id.chips)
        chipLang = findViewById(R.id.chipLang)
        chipEmotion = findViewById(R.id.chipEmotion)
        chipEngine = findViewById(R.id.chipEngine)
        now = findViewById(R.id.nowText)
        progress = findViewById(R.id.progress)
        progressLabel = findViewById(R.id.progressLabel)
        status = findViewById(R.id.offlineStatus)

        story.setText(prefs.lastText ?: getString(R.string.sample_en))
        findViewById<Chip>(R.id.chipEn).setOnClickListener { story.setText(R.string.sample_en) }
        findViewById<Chip>(R.id.chipHi).setOnClickListener { story.setText(R.string.sample_hi) }
        findViewById<Chip>(R.id.chipBn).setOnClickListener { story.setText(R.string.sample_bn) }

        play.setOnClickListener {
            when (state) {
                State.IDLE -> {
                    if (story.text.isNullOrBlank()) { toast(R.string.empty_story); return@setOnClickListener }
                    teller.play(story.text.toString()); state = State.PLAYING
                }
                State.PLAYING -> { teller.pause(); state = State.PAUSED }
                State.PAUSED -> { teller.resume(); state = State.PLAYING }
            }
            refresh()
        }
        findViewById<MaterialButton>(R.id.btnStop).setOnClickListener { finishPlayback() }

        val slider = findViewById<Slider>(R.id.speed)
        val saved = (((prefs.speed - 0.6f) / 0.05f).roundToInt() * 0.05f + 0.6f).coerceIn(0.6f, 1.5f)
        slider.value = saved
        teller.speed = saved
        slider.setLabelFormatter { String.format("%.2f×", it) }
        slider.addOnChangeListener { _, v, _ -> teller.speed = v; prefs.speed = v }

        findViewById<MaterialButton>(R.id.btnSave).setOnClickListener {
            if (story.text.isNullOrBlank()) toast(R.string.empty_story) else saver.launch("Katha-story.m4a")
        }
        findViewById<MaterialButton>(R.id.btnVoices).setOnClickListener {
            startActivity(Intent(this, VoicesActivity::class.java))
        }
        findViewById<ImageButton>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        refresh()
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    override fun onPause() {
        prefs.lastText = story.text.toString()
        super.onPause()
    }

    private fun toast(res: Int) = Toast.makeText(this, res, Toast.LENGTH_SHORT).show()

    private fun updateStatus() {
        val voices = Lang.values().joinToString("   ") { l ->
            "${l.label} ${if (teller.offline.isInstalled(l)) "✓" else "✗"}"
        }
        val none = Lang.values().none { teller.offline.isInstalled(it) }
        status.text = getString(R.string.offline_status, voices) +
            if (none) "\n" + getString(R.string.offline_none_hint) else ""
    }

    private fun refresh() {
        play.setText(when (state) {
            State.IDLE -> R.string.play
            State.PLAYING -> R.string.pause
            State.PAUSED -> R.string.resume
        })
        play.setIconResource(if (state == State.PLAYING) R.drawable.ic_pause else R.drawable.ic_play)
    }

    private fun finishPlayback() {
        teller.stop(); state = State.IDLE
        emoji.text = "📖"
        chips.visibility = View.INVISIBLE
        now.setText(R.string.hint)
        progress.setProgressCompat(0, false)
        progressLabel.text = ""
        (badge.background.mutate() as GradientDrawable).setColor(ColorUtils.setAlphaComponent(0xFFFFB020.toInt(), 68))
        refresh()
    }

    // ---- Storyteller.Listener ---------------------------------------------------------------------------

    override fun onReady(ok: Boolean) {
        if (!ok) Toast.makeText(this, R.string.tts_failed, Toast.LENGTH_LONG).show()
    }

    override fun onSentence(index: Int, total: Int, sentence: Sentence, offline: Boolean) {
        emoji.text = sentence.emotion.emoji
        (badge.background.mutate() as GradientDrawable)
            .setColor(ColorUtils.setAlphaComponent(sentence.emotion.color, 70))
        chips.visibility = View.VISIBLE
        chipLang.text = sentence.lang.label
        chipEmotion.text = sentence.emotion.label
        chipEngine.setText(if (offline) R.string.engine_offline else R.string.engine_system)
        now.text = sentence.text
        progress.max = total
        progress.setProgressCompat(index + 1, true)
        progressLabel.text = "${index + 1} / $total"
    }

    override fun onFinished() = finishPlayback()

    override fun onMissingVoice(lang: Lang) {
        Toast.makeText(this, getString(R.string.missing_voice, lang.label), Toast.LENGTH_LONG).show()
    }

    // ---- saving audio -----------------------------------------------------------------------------------

    @Volatile private var cancelSave = false

    private fun saveAudio(uri: Uri) {
        finishPlayback()
        cancelSave = false
        val text = story.text.toString()
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.saving_audio)
            .setMessage(getString(R.string.saving_progress, 0, 0))
            .setCancelable(false)
            .setNegativeButton(R.string.cancel) { _, _ -> cancelSave = true }
            .show()

        Thread {
            val tmp = File(cacheDir, "export.m4a")
            val ok = try {
                AudioExporter.export(teller, text, tmp, cacheDir, { cancelSave }) { i, n ->
                    runOnUiThread { dialog.setMessage(getString(R.string.saving_progress, i, n)) }
                } && !cancelSave
            } catch (e: Exception) {
                false
            }
            if (ok) {
                try {
                    contentResolver.openOutputStream(uri)?.use { out -> tmp.inputStream().use { it.copyTo(out) } }
                } catch (e: Exception) { /* reported below */ }
            }
            val written = ok && tmp.length() > 0
            tmp.delete()
            if (!written) {
                try { DocumentsContract.deleteDocument(contentResolver, uri) } catch (_: Exception) {}
            }
            runOnUiThread {
                dialog.dismiss()
                if (written) {
                    Snackbar.make(findViewById(android.R.id.content), R.string.audio_saved, Snackbar.LENGTH_LONG)
                        .setAction(R.string.share) { shareAudio(uri) }.show()
                } else if (!cancelSave) {
                    Toast.makeText(this, R.string.audio_failed, Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun shareAudio(uri: Uri) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "audio/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, getString(R.string.share)))
    }

    override fun onDestroy() { teller.shutdown(); super.onDestroy() }
}
