package com.katha.storyteller

/** Detects the language (by script) and the emotion (by words + punctuation) of one sentence. */
object EmotionDetector {

    fun detectLang(s: String): Lang {
        var bn = 0; var hi = 0; var en = 0
        for (c in s) when (c.code) {
            in 0x0980..0x09FF -> bn++
            in 0x0900..0x097F -> hi++
            in 0x41..0x5A, in 0x61..0x7A -> en++
        }
        return when {
            bn > hi && bn >= en -> Lang.BN
            hi >= bn && hi > en -> Lang.HI
            bn > 0 && bn >= hi -> Lang.BN
            hi > 0 -> Lang.HI
            else -> Lang.EN
        }
    }

    private fun rx(vararg w: String) =
        Regex("(?<![a-z])(" + w.joinToString("|") + ")", RegexOption.IGNORE_CASE)

    private val lexicon: Map<Emotion, Regex> = mapOf(
        Emotion.JOY to rx(
            "happy", "joy", "laugh", "smil", "delight", "wonderful", "celebrat", "love", "glad", "hooray", "cheer", "fun",
            "खुश", "हंस", "हँस", "मुस्कुर", "आनंद", "प्यार", "मज़ा", "उत्सव", "वाह",
            "খুশি", "হাস", "হেসে", "আনন্দ", "ভালোবাস", "মজা", "উৎসব"
        ),
        Emotion.SAD to rx(
            "sad", "cry", "tear", "lonely", "alone", "lost", "miss", "grief", "sorrow", "died", "death", "weep", "heartbroken",
            "उदास", "रोन", "रोय", "रोई", "आंसू", "आँसू", "दुख", "दुःख", "अकेल", "मौत", "बिछड़",
            "কান্না", "কাঁদ", "দুঃখ", "একা", "মৃত্যু", "মন খারাপ", "চোখে জল", "কষ্ট"
        ),
        Emotion.ANGER to rx(
            "angry", "furious", "rage", "hate", "shout", "yell", "curse", "damn", "how dare",
            "गुस्स", "क्रोध", "चिल्ल", "नफ़रत", "नफरत",
            "রাগ", "ক্রোধ", "চিৎকার", "ঘৃণা"
        ),
        Emotion.FEAR to rx(
            "afraid", "fear", "scared", "terrif", "dark", "ghost", "scream", "tremble", "shadow", "danger", "horror", "nightmare",
            "डर", "भय", "भूत", "अंधेर", "अँधेर", "कांप", "काँप", "खतरा",
            "ভয়", "অন্ধকার", "ভূত", "কাঁপ", "বিপদ"
        ),
        Emotion.SURPRISE to rx(
            "suddenly", "surprise", "wow", "amazing", "unbelievable", "gasp", "shocked", "miracle",
            "अचानक", "हैरान", "आश्चर्य", "चमत्कार", "अरे",
            "হঠাৎ", "অবাক", "আশ্চর্য", "বিস্মিত"
        ),
        Emotion.CALM to rx(
            "gentle", "peace", "quiet", "soft", "whisper", "sleep", "lullaby",
            "शांत", "धीरे", "चुप", "नींद", "लोरी",
            "শান্ত", "ধীরে", "চুপ", "ঘুম"
        )
    )

    fun detect(raw: String): Emotion {
        val s = raw.trim()
        val top = lexicon.mapValues { it.value.findAll(s).count() }.maxByOrNull { it.value }
        if (top != null && top.value > 0) return top.key

        return when {
            Regex("\\b[A-Z]{3,}\\b").containsMatchIn(s) -> Emotion.ANGER
            s.contains('!') -> Emotion.SURPRISE
            s.endsWith("?") || s.endsWith("？") -> Emotion.CURIOUS
            s.endsWith("…") || s.endsWith("...") -> Emotion.CALM
            else -> Emotion.NEUTRAL
        }
    }
}
