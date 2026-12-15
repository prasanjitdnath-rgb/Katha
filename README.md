# Katha – Emotional Storyteller (Android)

Reads stories aloud in **English, Hindi (हिन्दी) and Bengali (বাংলা)** with feeling. Every sentence is checked for its language and emotion (joy, sadness, anger, fear, surprise, calm, curiosity) and the voice changes to match.

## Features
- **Offline human voices** (open source Piper voices on sherpa-onnx), downloaded in one tap from the **Voice library**, with a system-voice fallback.
- **Save audio** as `.m4a` (AAC): the whole story, with emotions and pauses, saved where you choose and shareable.
- **Settings**: theme (system/light/dark), offline voices on/off, Wi-Fi-only downloads, story language (auto or fixed), emotion strength, pause length, audio quality, privacy, licenses, share, reset, version.
- Material 3 design with an adaptive app icon (including themed/monochrome icon on Android 13+).
- Your story is remembered between launches. Everything runs on the phone.

## Get the APK from GitHub (no Android Studio needed)
1. Push this folder to GitHub (the hidden `.github` folder must be included).
2. Open the **Actions** tab, open the latest **Build APK** run and download **Katha-debug-apk** from *Artifacts*.
3. For a permanent link push a tag: `git tag v1.2 && git push origin v1.2` – the APK appears under **Releases**.
4. Install the APK on your phone (allow "install unknown apps"). It is signed with the debug key, fine for personal use.

The workflow downloads the sherpa-onnx engine (`sherpa-onnx-1.11.4.aar`, Apache-2.0) by itself.

## Build locally
1. Put the sherpa-onnx AAR into `app/libs/`:
   https://huggingface.co/csukuangfj/sherpa-onnx-libs/resolve/main/android/aar/sherpa-onnx-1.11.4.aar
2. Open in **Android Studio** (Koala or newer) and run on an ARM device (Android 7.0+).
3. Command line, once the wrapper exists: `./gradlew assembleDebug`

If the AAR lacks the Kotlin classes `com.k2fsa.sherpa.onnx.*`, copy them from `sherpa-onnx/kotlin-api` in the sherpa-onnx repo.

## Voices
Open **Voices** in the app and tap **Download**. Voices come from the sherpa-onnx `tts-models` releases:
- English: Lessac, Ryan (Piper)
- Hindi: Pratham, Priyamvada, Rohan (Piper)
- Bengali: Mimic3 multi-speaker (experimental; the release link is unverified, so if it fails use *Download from link* or *Import voice pack*)

A pack is a `.tar.bz2` or `.zip` with a `*.onnx` model, `tokens.txt` and an `espeak-ng-data` folder. You can also paste any https link to such a pack, or import a zip from storage.

## Audio files
Saved audio is **M4A (AAC)**. Android has no built-in MP3 encoder; MP3 would need an extra library such as LAME.

## Licenses
- Katha code: MIT. sherpa-onnx: Apache-2.0. Piper: MIT. Apache Commons Compress, AndroidX, Material: Apache-2.0.
- Each voice keeps the licence of its training data (see its model card).
- `espeak-ng-data` is GPL-3.0. Katha does not bundle it; users download it with a voice pack.

## Code map
`EmotionDetector` (language + emotion) · `Storyteller` (playback, emotion shaping) · `OfflineVoice` (neural voices) · `VoiceLibrary` (catalog + downloader) · `AudioExporter` (M4A) · `MainActivity`, `VoicesActivity`, `SettingsActivity`, `Prefs`.

## Publish to GitHub
```bash
cd Katha
git init
git add .
git commit -m "Katha 1.2"
git branch -M main
git remote add origin https://github.com/<your-username>/katha.git
git push -u origin main
```
