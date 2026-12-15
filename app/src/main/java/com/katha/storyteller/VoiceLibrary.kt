package com.katha.storyteller

import android.content.Context
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

data class VoicePack(
    val id: String,
    val lang: Lang,
    val title: String,
    val detail: String,
    val sizeMb: Int,
    val url: String,
    val experimental: Boolean = false
)

/** Open-source voices published as ready-to-use packs by the sherpa-onnx project. */
object VoiceCatalog {
    private const val BASE = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/"

    val packs: List<VoicePack> = listOf(
        VoicePack("en-lessac", Lang.EN, "English · Lessac", "Clear, warm narrator. Piper, medium quality.", 65,
            BASE + "vits-piper-en_US-lessac-medium.tar.bz2"),
        VoicePack("en-ryan", Lang.EN, "English · Ryan", "Friendly male storyteller. Piper, medium quality.", 65,
            BASE + "vits-piper-en_US-ryan-medium.tar.bz2"),
        VoicePack("hi-pratham", Lang.HI, "हिन्दी · Pratham", "Male voice. Piper, medium quality.", 65,
            BASE + "vits-piper-hi_IN-pratham-medium.tar.bz2"),
        VoicePack("hi-priyamvada", Lang.HI, "हिन्दी · Priyamvada", "Female voice. Piper, medium quality.", 65,
            BASE + "vits-piper-hi_IN-priyamvada-medium.tar.bz2"),
        VoicePack("hi-rohan", Lang.HI, "हिन्दी · Rohan", "Male voice. Piper, medium quality.", 65,
            BASE + "vits-piper-hi_IN-rohan-medium.tar.bz2"),
        VoicePack("bn-mimic3", Lang.BN, "বাংলা · Mimic3", "Multi-speaker Bengali voice, lower quality. If the download fails, use a link below.", 0,
            BASE + "vits-mimic3-bn-multi_low.tar.bz2", experimental = true)
    )
}

object VoiceDownloader {
    /**
     * Downloads a voice pack (.tar.bz2 or .zip) and installs it. Returns false if cancelled,
     * throws IOException with a readable message on failure. Progress is 0..90 while downloading, then -1 while installing.
     */
    fun download(
        context: Context, offline: OfflineVoice, lang: Lang, url: String, packId: String,
        cancelled: () -> Boolean, onProgress: (Int) -> Unit
    ): Boolean {
        val tmp = File(context.cacheDir, "voice-download.tmp")
        try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Katha/1.2")
            }
            if (conn.responseCode !in 200..299) {
                throw IOException("the server answered ${conn.responseCode}. The link may be outdated.")
            }
            val total = conn.contentLengthLong
            conn.inputStream.use { ins ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var last = -1
                    while (true) {
                        if (cancelled()) return false
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val p = (done * 90 / total).toInt()
                            if (p != last) { last = p; onProgress(p) }
                        }
                    }
                }
            }
            onProgress(-1)
            val dir = offline.beginInstall(lang)
            val path = url.lowercase().substringBefore('?')
            if (path.endsWith(".zip")) {
                ZipInputStream(tmp.inputStream().buffered()).use { z ->
                    var e = z.nextEntry
                    while (e != null) {
                        if (!e.isDirectory) offline.installEntry(dir, e.name, z)
                        e = z.nextEntry
                    }
                }
            } else {
                TarArchiveInputStream(BZip2CompressorInputStream(tmp.inputStream().buffered())).use { t ->
                    var e = t.nextEntry
                    while (e != null) {
                        if (!e.isDirectory) offline.installEntry(dir, e.name, t)
                        e = t.nextEntry
                    }
                }
            }
            if (!offline.finishInstall(lang, packId)) {
                throw IOException("the pack needs a .onnx model, tokens.txt and an espeak-ng-data folder.")
            }
            return true
        } finally {
            tmp.delete()
        }
    }
}
