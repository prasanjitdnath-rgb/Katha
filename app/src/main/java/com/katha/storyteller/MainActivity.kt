package com.katha.storyteller

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat

class MainActivity : AppCompatActivity(), Storyteller.Listener {

    private enum class State { IDLE, PLAYING, PAUSED }

    private lateinit var teller: Storyteller
    private lateinit var story: EditText
    private lateinit var play: Button
    private lateinit var emoji: TextView
    private lateinit var meta: TextView
    private lateinit var now: TextView
    private lateinit var status: TextView
    private var state = State.IDLE
    private var importLang = Lang.EN

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        Toast.makeText(this, R.string.importing, Toast.LENGTH_SHORT).show()
        Thread {
            val ok = try { teller.offline.importZip(importLang, uri) } catch (_: Exception) { false }
            runOnUiThread {
                val msg = if (ok) getString(R.string.import_ok, importLang.label) else getString(R.string.import_fail)
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                updateStatus()
            }
        }.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        story = findViewById(R.id.story)
        play = findViewById(R.id.btnPlay)
        emoji = findViewById(R.id.nowEmoji)
        meta = findViewById(R.id.nowMeta)
        now = findViewById(R.id.nowText)
        status = findViewById(R.id.offlineStatus)
        teller = Storyteller(this, this)

        story.setText(R.string.sample_en)
        findViewById<Button>(R.id.btnEn).setOnClickListener { story.setText(R.string.sample_en) }
        findViewById<Button>(R.id.btnHi).setOnClickListener { story.setText(R.string.sample_hi) }
        findViewById<Button>(R.id.btnBn).setOnClickListener { story.setText(R.string.sample_bn) }

        play.setOnClickListener {
            when (state) {
                State.IDLE -> { teller.play(story.text.toString()); state = State.PLAYING }
                State.PLAYING -> { teller.pause(); state = State.PAUSED }
                State.PAUSED -> { teller.resume(); state = State.PLAYING }
            }
            refresh()
        }
        findViewById<Button>(R.id.btnStop).setOnClickListener { finishPlayback() }
        findViewById<Button>(R.id.btnVoices).setOnClickListener {
            try { startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
            catch (_: Exception) { Toast.makeText(this, R.string.open_tts_manually, Toast.LENGTH_LONG).show() }
        }
        findViewById<SwitchCompat>(R.id.useOffline).setOnCheckedChangeListener { _, on -> teller.preferOffline = on }
        findViewById<Button>(R.id.btnImport).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(R.string.import_for)
                .setItems(Lang.values().map { it.label }.toTypedArray()) { _, i ->
                    importLang = Lang.values()[i]
                    picker.launch(arrayOf("*/*"))
                }.show()
        }
        findViewById<SeekBar>(R.id.speed).setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) { teller.speed = 0.6f + p * 0.009f }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        updateStatus()
        refresh()
    }

    private fun updateStatus() {
        val parts = Lang.values().joinToString("   ") { l ->
            "${l.label} ${if (teller.offline.isInstalled(l)) "✓" else "✗"}"
        }
        status.text = getString(R.string.offline_status, parts)
    }

    private fun refresh() {
        play.setText(when (state) {
            State.IDLE -> R.string.play
            State.PLAYING -> R.string.pause
            State.PAUSED -> R.string.resume
        })
    }

    private fun finishPlayback() {
        teller.stop(); state = State.IDLE
        emoji.text = "📖"; meta.text = ""; now.setText(R.string.hint)
        refresh()
    }

    override fun onReady(ok: Boolean) {
        if (!ok) Toast.makeText(this, R.string.tts_failed, Toast.LENGTH_LONG).show()
    }

    override fun onSentence(index: Int, total: Int, sentence: Sentence, offline: Boolean) {
        emoji.text = sentence.emotion.emoji
        val engine = getString(if (offline) R.string.engine_offline else R.string.engine_system)
        meta.text = "${sentence.lang.label} · ${sentence.emotion.label} · $engine · ${index + 1}/$total"
        now.text = sentence.text
    }

    override fun onFinished() = finishPlayback()

    override fun onMissingVoice(lang: Lang) {
        Toast.makeText(this, getString(R.string.missing_voice, lang.label), Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() { teller.shutdown(); super.onDestroy() }
}
