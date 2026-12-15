# Katha – Emotional Storyteller (Android)

Reads stories aloud in **English, Hindi (हिन्दी) and Bengali (বাংলা)**. It detects the language and the emotion of every sentence automatically and shapes the voice (speed, pitch, loudness, pause length) to match: joy, sadness, anger, fear, surprise, calm, curiosity.

Two voice engines, chosen per sentence:
1. **Offline neural voices** (open source, no internet): Piper/VITS models running on [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx). Natural, human-sounding.
2. **System voice**: the phone's built-in text-to-speech. Used automatically for any language that has no offline voice pack.

## How it works
- `EmotionDetector` – language from the Unicode script; emotion from a keyword lexicon in all three languages plus `!`, `?`, `…`, ALL CAPS.
- `OfflineVoice` – loads a voice pack per language, synthesizes a sentence to PCM, plays it with `AudioTrack`. Emotion pitch is applied by playing at a slightly different sample rate while the model speed compensates.
- `Storyteller` – picks the engine per sentence, synthesizes the next sentence while the current one plays (no gaps), falls back to the system voice if an offline voice fails.

## Get the APK from GitHub (no Android Studio needed)
This repository contains a GitHub Actions workflow (`.github/workflows/build-apk.yml`) that builds the APK automatically.
1. Push the project to GitHub (the `.github` folder must be included).
2. Open the **Actions** tab → the latest **Build APK** run → download **Katha-debug-apk** from *Artifacts* (a zip with `Katha-debug.apk`).
3. For a permanent download link, push a version tag; the APK is then attached to a **Release**:
   ```bash
   git tag v1.0 && git push origin v1.0
   ```
4. Install the APK on your phone (allow "install unknown apps"). It is signed with the debug key, which is fine for personal use.

The workflow downloads the sherpa-onnx engine (`sherpa-onnx-1.11.4.aar`, Apache-2.0) by itself. If a run fails, open it and read the red step.

## Build locally
1. Put the official **sherpa-onnx Android AAR** (for example `sherpa-onnx-1.11.4.aar`) into `app/libs/`:
   https://huggingface.co/csukuangfj/sherpa-onnx-libs/resolve/main/android/aar/sherpa-onnx-1.11.4.aar
2. Open the folder in **Android Studio** (Koala or newer), sync, run on a device (Android 7.0+, ARM).
3. Command line, once the wrapper exists: `./gradlew assembleDebug`

If the AAR does not include the Kotlin classes `com.k2fsa.sherpa.onnx.*`, copy them from `sherpa-onnx/kotlin-api` in the sherpa-onnx repo into the project.

## Install offline voice packs
A voice pack is a **.zip** holding three things (any folder layout inside the zip):
- the voice model `*.onnx`
- `tokens.txt`
- the `espeak-ng-data` folder

Then in the app: **Import offline voice pack (.zip)** → choose the language → pick the zip. The status line shows ✓ for each installed language. (You can also copy the files to `Android/data/com.katha.storyteller/files/voices/<en|hi|bn>/` as `model.onnx`, `tokens.txt`, `espeak-ng-data/`.)

Where to get voices:
- **English**: the ready-made sherpa-onnx pack `vits-piper-en_US-lessac-medium` from the sherpa-onnx `tts-models` releases already contains all three parts.
- **Hindi and Bengali**: Piper has Hindi voices (`hi_IN`: pratham, priyamvada, rohan) and Bengali voices (`bn_BD`: google, mike) in [rhasspy/piper-voices](https://huggingface.co/rhasspy/piper-voices). Check the sherpa-onnx `tts-models` releases first for a ready-made pack; if there is none, convert the Piper voice to sherpa-onnx format with the Piper guide in the sherpa-onnx documentation (it produces `tokens.txt`), and add `espeak-ng-data` (it ships inside any sherpa-onnx Piper pack).

## Licenses to know about
- Katha code: MIT. sherpa-onnx: Apache-2.0. Piper: MIT.
- Every voice keeps the licence of the dataset it was trained on (see its MODEL_CARD). For example the `bn_BD` google voice is CC BY-SA 4.0, so credit it and share alike.
- `espeak-ng-data` is **GPL-3.0**. Katha does not bundle it (users import it), so the repository stays MIT. If you ship it inside your own APK, that APK becomes subject to GPL-3.0.

## Voice quality notes
- Emotion is expressed through speed, pitch, volume and pauses. It is expressive, but the Piper models are not trained to act emotions.
- Bengali `google` voice has 16 speakers; `OfflineVoice.kt` uses speaker 0 (`sid = 0`). Change it to pick another.
- Offline synthesis speed depends on the phone. Medium models run faster than real time on recent devices; the next sentence is prepared in advance to hide the wait.

## Customise
- Words: `EmotionDetector.kt`. Voice shaping per emotion: `Emotion.kt`.
- For cloud neural voices instead, replace `speakOffline` in `Storyteller.kt`.

## Publish to GitHub
```bash
cd Katha
git init
git add .
git commit -m "Katha: emotional multilingual storyteller with offline neural voices"
git branch -M main
git remote add origin https://github.com/<your-username>/katha.git
git push -u origin main
```
(`app/libs/*.aar` is git-ignored on purpose: GitHub Actions downloads it for you.)

Licensed under MIT.
