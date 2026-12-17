package com.katha.storyteller

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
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
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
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
    private lateinit var playLabel: TextView
    private lateinit var wave: WaveView
    private lateinit var chips: View
    private lateinit var chipLang: Chip
    private lateinit var chipEmotion: Chip
    private lateinit var chipEngine: Chip
    private lateinit var now: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var progressLabel: TextView
    private lateinit var paceValue: TextView
    private lateinit var voiceSummary: TextView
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
        playLabel = findViewById(R.id.playLabel)
        wave = findViewById(R.id.wave)
        chips = findViewById(R.id.chips)
        chipLang = findViewById(R.id.chipLang)
        chipEmotion = findViewById(R.id.chipEmotion)
        chipEngine = findViewById(R.id.chipEngine)
        now = findViewById(R.id.nowText)
        progress = findViewById(R.id.progress)
        progressLabel = findViewById(R.id.progressLabel)
        paceValue = findViewById(R.id.paceValue)
        voiceSummary = findViewById(R.id.voiceSummary)

        story.setText(prefs.lastText ?: getString(R.string.sample_en))
        story.doAfterTextChanged { updateVoiceSummary() }
        findViewById<Chip>(R.id.chipEn).setOnClickListener { story.setText(R.string.sample_en) }
        findViewById<Chip>(R.id.chipHi).setOnClickListener { story.setText(R.string.sample_hi) }
        findViewById<Chip>(R.id.chipBn).setOnClickListener { story.setText(R.string.sample_bn) }
        findViewById<Chip>(R.id.chipClear).setOnClickListener { story.setText("") }
        findViewById<Chip>(R.id.chipPaste).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)
            if (!text.isNullOrBlank()) story.setText(text)
        }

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
        findViewById<MaterialButton>(R.id.btnSave).setOnClickListener {
            if (story.text.isNullOrBlank()) toast(R.string.empty_story) else saver.launch("Katha-story.m4a")
        }
        findViewById<MaterialCardView>(R.id.voiceRow).setOnClickListener {
            startActivity(Intent(this, VoicesActivity::class.java))
        }
        findViewById<ImageButton>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        val slider = findViewById<Slider>(R.id.speed)
        val saved = (((prefs.speed - 0.6f) / 0.05f).roundToInt() * 0.05f + 0.6f).coerceIn(0.6f, 1.5f)
        slider.value = saved
        teller.speed = saved
        paceValue.text = paceText(saved)
        slider.setLabelFormatter { String.format("%.2f×", it) }
        slider.addOnChangeListener { _, v, _ ->
            teller.speed = v; prefs.speed = v; paceValue.text = paceText(v)
        }
        wave.barColor = Color.WHITE
        refresh()
    }

    override fun onResume() {
        super.onResume()
        teller.resetParlerState()
        updateVoiceSummary()
    }

    override fun onPause() {
        prefs.lastText = story.text.toString()
        super.onPause()
    }

    private fun toast(res: Int) = Toast.makeText(this, res, Toast.LENGTH_SHORT).show()

    private fun paceText(v: Float): String {
        val name = getString(when {
            v < 0.8f -> R.string.pace_slow
            v < 0.9f -> R.string.pace_relaxed
            v < 1.05f -> R.string.pace_natural
            v < 1.25f -> R.string.pace_brisk
            else -> R.string.pace_fast
        })
        return String.format("%s · %.2f×", name, v)
    }

    private fun updateVoiceSummary() {
        if (!::voiceSummary.isInitialized) return
        val lang = EmotionDetector.detectLang(story.text.toString())
        voiceSummary.text = "${lang.label} · ${teller.describe(lang)}"
    }

    private fun refresh() {
        val playing = state == State.PLAYING
        play.setIconResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        play.contentDescription = getString(if (playing) R.string.pause else R.string.play)
        playLabel.setText(when (state) {
            State.IDLE -> R.string.play
            State.PLAYING -> R.string.pause
            State.PAUSED -> R.string.resume
        })
        wave.active = playing
    }

    private fun finishPlayback() {
        teller.stop(); state = State.IDLE
        chips.visibility = View.INVISIBLE
        now.setText(R.string.hint)
        progress.setProgressCompat(0, false)
        progressLabel.text = ""
        wave.barColor = Color.WHITE
        refresh()
    }

    // ---- Storyteller.Listener ---------------------------------------------------------------------------

    override fun onReady(ok: Boolean) {
        if (!ok) Toast.makeText(this, R.string.tts_failed, Toast.LENGTH_LONG).show()
    }

    override fun onSentence(index: Int, total: Int, sentence: Sentence, engine: VoiceEngine) {
        chips.visibility = View.VISIBLE
        chipLang.text = sentence.lang.label
        chipEmotion.text = "${sentence.emotion.emoji} ${sentence.emotion.label}"
        chipEngine.setText(when (engine) {
            VoiceEngine.PARLER -> R.string.engine_parler
            VoiceEngine.OFFLINE -> R.string.engine_offline
            VoiceEngine.SYSTEM -> R.string.engine_system
        })
        wave.barColor = ColorUtils.blendARGB(sentence.emotion.color, Color.WHITE, 0.35f)
        now.text = sentence.text
        progress.max = total
        progress.setProgressCompat(index + 1, true)
        progressLabel.text = "${index + 1} / $total"
    }

    override fun onFinished() = finishPlayback()

    override fun onMissingVoice(lang: Lang) {
        Toast.makeText(this, getString(R.string.missing_voice, lang.label), Toast.LENGTH_LONG).show()
    }

    override fun onNotice(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        updateVoiceSummary()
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
