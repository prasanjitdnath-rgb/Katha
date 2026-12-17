# Katha – Emotional Storyteller (Android)

Reads stories aloud in **English, Hindi (हिन्दी) and Bengali (বাংলা)**. Each sentence is checked for its language and emotion, then spoken with a voice that matches.

## What is new in 1.3
- **Indic Parler-TTS** (AI4Bharat, Apache-2.0): the most realistic, emotional voices, with named speakers such as Divya, Rohit, Aditi and Arjun. It is too large for a phone, so it runs on a server you control (`server/`, Colab notebook included).
- **Voice picker** per language: Automatic, Indic Parler-TTS, any installed offline voice, or the system voice. Tap the *Voice* card on the main screen.
- **Human pacing**: gentler emotion changes, varied pauses, longer pauses between paragraphs, small breaths, default pace 0.95×. Turn it off in Settings → Natural pacing.
- New professional look, new app icon, animated waveform while narrating.

## Voices at a glance
| Voice | Realism | Needs | Works offline |
|---|---|---|---|
| Indic Parler-TTS | Highest, real emotion | Your server (GPU) | No |
| Offline voice pack (Piper) | Good | One-time download | Yes |
| System voice | Basic | Nothing | Yes |

If the server is unreachable, Katha tells you and continues with the next best voice.

## Get the APK from GitHub (no Android Studio needed)
1. Push this folder to GitHub (the hidden `.github` folder must be included).
2. Open the **Actions** tab, open the latest **Build APK** run and download **Katha-debug-apk** from *Artifacts*.
3. For a permanent link push a tag: `git tag v1.3 && git push origin v1.3` – the APK appears under **Releases**.
4. Install it on your phone (allow "install unknown apps").

The workflow downloads the sherpa-onnx engine (`sherpa-onnx-1.11.4.aar`, Apache-2.0) by itself.

## Set up Indic Parler-TTS
See `server/README.md`. Short version: open `server/Katha_Parler_Server.ipynb` in Google Colab (T4 GPU), run all cells, paste the printed address and token into Katha → Settings → Indic Parler-TTS, tap **Test connection**.
Each sentence is sent to that server, so use your own server for private stories.

## Offline voices
Voices → pick a language → **Download** on an offline voice. Hindi and English packs come from the sherpa-onnx `tts-models` releases. The Bengali offline pack is experimental (its link is unverified): for Bengali prefer Indic Parler-TTS or the system voice. You can also paste an https link to a pack or import a `.zip` (model `*.onnx`, `tokens.txt`, `espeak-ng-data`).

## Save audio
The *Save audio* button renders the whole story (with the chosen voice, emotions and pauses) to an `.m4a` file. Android has no built-in MP3 encoder, so M4A (AAC) is used.

## Build locally
1. Put `sherpa-onnx-1.11.4.aar` into `app/libs/` (https://huggingface.co/csukuangfj/sherpa-onnx-libs/resolve/main/android/aar/sherpa-onnx-1.11.4.aar).
2. Open in Android Studio (Koala or newer), run on an ARM device (Android 7.0+).

## Licenses
Katha: MIT. Indic Parler-TTS and Parler-TTS: Apache-2.0. sherpa-onnx, Apache Commons Compress, AndroidX, Material: Apache-2.0. Piper: MIT; each voice keeps its training-data licence. `espeak-ng-data` is GPL-3.0 and is downloaded with voice packs, not bundled.

## Code map
`Storyteller` (voice choice, emotion, pacing) · `Parler` (server client and captions) · `OfflineVoice` (offline packs, player) · `VoiceLibrary` (catalog, downloader) · `AudioExporter` (M4A) · `WaveView` · `MainActivity`, `VoicesActivity`, `SettingsActivity`, `Prefs`.
