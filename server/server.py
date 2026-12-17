"""Katha server for AI4Bharat Indic Parler-TTS.

Run:   uvicorn server:app --host 0.0.0.0 --port 8000
Env:   API_TOKEN  optional; if set, the app must send it (Settings -> Access token)
       HF_TOKEN   Hugging Face token (the model is gated: accept its terms once on huggingface.co)
       MODEL_ID   defaults to ai4bharat/indic-parler-tts
"""
import io
import os
import threading

import soundfile as sf
import torch
from fastapi import FastAPI, Header, HTTPException
from fastapi.responses import Response
from parler_tts import ParlerTTSForConditionalGeneration
from pydantic import BaseModel
from transformers import AutoTokenizer

MODEL_ID = os.getenv("MODEL_ID", "ai4bharat/indic-parler-tts")
API_TOKEN = os.getenv("API_TOKEN", "")
DEVICE = "cuda:0" if torch.cuda.is_available() else "cpu"
DTYPE = torch.bfloat16 if DEVICE.startswith("cuda") else torch.float32

print(f"Loading {MODEL_ID} on {DEVICE} ...")
model = ParlerTTSForConditionalGeneration.from_pretrained(MODEL_ID, torch_dtype=DTYPE).to(DEVICE)
tokenizer = AutoTokenizer.from_pretrained(MODEL_ID)
description_tokenizer = AutoTokenizer.from_pretrained(model.config.text_encoder._name_or_path)
lock = threading.Lock()  # one generation at a time
print("Model ready.")

app = FastAPI(title="Katha Indic Parler-TTS server")


class TtsRequest(BaseModel):
    text: str
    description: str


def check(authorization: str):
    if API_TOKEN and authorization != f"Bearer {API_TOKEN}":
        raise HTTPException(status_code=401, detail="Invalid access token")


@app.get("/health")
def health(authorization: str = Header(default="")):
    check(authorization)
    return {"ok": True, "model": MODEL_ID, "device": DEVICE, "sampling_rate": model.config.sampling_rate}


@app.post("/tts")
def tts(req: TtsRequest, authorization: str = Header(default="")):
    check(authorization)
    if not req.text.strip():
        raise HTTPException(status_code=400, detail="Empty text")
    with lock, torch.no_grad():
        desc = description_tokenizer(req.description, return_tensors="pt").to(DEVICE)
        prompt = tokenizer(req.text, return_tensors="pt").to(DEVICE)
        generation = model.generate(
            input_ids=desc.input_ids,
            attention_mask=desc.attention_mask,
            prompt_input_ids=prompt.input_ids,
            prompt_attention_mask=prompt.attention_mask,
        )
    audio = generation.float().cpu().numpy().squeeze()
    buf = io.BytesIO()
    sf.write(buf, audio, model.config.sampling_rate, format="WAV", subtype="PCM_16")
    return Response(content=buf.getvalue(), media_type="audio/wav")
