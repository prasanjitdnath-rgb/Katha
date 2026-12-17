# Katha server for Indic Parler-TTS

[AI4Bharat Indic Parler-TTS](https://huggingface.co/ai4bharat/indic-parler-tts) (Apache-2.0, about 0.9 billion parameters) gives the most realistic and emotional Hindi, Bengali and English voices, but it is too large to run on a phone. Run this small server and point the Katha app at it.

**Before you start:** the model is gated. Log in to Hugging Face, open the model page once and accept its terms, then create a read token at https://huggingface.co/settings/tokens.

## Option A: Google Colab (free GPU, easiest)
1. Open `Katha_Parler_Server.ipynb` in Google Colab.
2. Runtime → Change runtime type → **T4 GPU**.
3. Run all cells. Paste your Hugging Face token when asked.
4. Wait for the message `Paste into Katha: https://….trycloudflare.com` and the access token.
5. In Katha: Settings → Indic Parler-TTS → Server address (and Access token) → **Test connection**.

The address changes every time the notebook is restarted.

## Option B: your own computer with an NVIDIA GPU
```bash
cd server
pip install -r requirements.txt
export HF_TOKEN=hf_xxx            # your Hugging Face token
export API_TOKEN=choose-a-secret  # optional
uvicorn server:app --host 0.0.0.0 --port 8000
```
Use `http://<your-computer-ip>:8000` in the app (same Wi-Fi), or expose it through an https tunnel.

## Option C: Docker
```bash
docker build -t katha-parler server
docker run --gpus all -p 8000:8000 -e HF_TOKEN=hf_xxx -e API_TOKEN=secret katha-parler
```

## Notes
- A GPU makes each sentence take about 1–3 seconds. On a CPU it can take tens of seconds, which is too slow for live listening (saving audio still works).
- Katha sends one sentence at a time and a caption such as "Divya speaks in a happy, warm and cheerful tone at a moderate pace …". The model detects the language from the text.
- The Indic Parler-TTS model card says emotion prompts are tested officially for Bengali and eight other languages; Hindi and English emotion control exists but is less tested.
- The model card also points to a newer model, Indic-Speak, which you can try by setting `MODEL_ID` if it loads with the same code.
