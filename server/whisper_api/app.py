"""Small authenticated Whisper translation endpoint for CutAgent.

No model is loaded/downloaded on import. See README.md before deploying.
"""
import asyncio
import hmac
import io
import os
import threading
import wave
from email import policy
from email.parser import BytesParser

import numpy as np
from fastapi import FastAPI, HTTPException, Request
from starlette.concurrency import run_in_threadpool

app = FastAPI(title="CutAgent Whisper", docs_url=None, redoc_url=None)
MAX_BODY = 3 * 1024 * 1024
MAX_SECONDS = 62
inference_lock = threading.Lock()
_model = None


def authorize(authorization: str):
    secret = os.environ.get("CAPTION_ACCESS_TOKEN", "")
    if len(secret) < 24:
        raise HTTPException(503, "Server access token is not configured")
    if not hmac.compare_digest(authorization.encode(), ("Bearer " + secret).encode()):
        raise HTTPException(401, "Invalid server access token")


def parse_upload(content_type: str, body: bytes) -> bytes:
    if len(body) > MAX_BODY:
        raise HTTPException(413, "Audio upload exceeds 3 MiB")
    if not content_type.lower().startswith("multipart/form-data;"):
        raise HTTPException(415, "Use multipart/form-data")
    if "\r" in content_type or "\n" in content_type or not content_type.isascii():
        raise HTTPException(400, "Invalid content type")
    message = BytesParser(policy=policy.default).parsebytes(
        b"Content-Type: " + content_type.encode("ascii") + b"\r\nMIME-Version: 1.0\r\n\r\n" + body
    )
    if not message.is_multipart():
        raise HTTPException(400, "Missing multipart boundary")
    fields = {}
    for part in message.iter_parts():
        name = part.get_param("name", header="content-disposition")
        if name in fields:
            raise HTTPException(400, "Duplicate form field")
        fields[name] = part.get_payload(decode=True) or b""
    if fields.get("response_format", b"verbose_json") != b"verbose_json":
        raise HTTPException(400, "Use response_format=verbose_json")
    if "file" not in fields:
        raise HTTPException(400, "Missing audio file")
    return fields["file"]


def decode_wav(data: bytes):
    try:
        with wave.open(io.BytesIO(data), "rb") as audio:
            if (audio.getnchannels(), audio.getsampwidth(), audio.getframerate(), audio.getcomptype()) != (1, 2, 16000, "NONE"):
                raise ValueError("Expected mono PCM16 WAV at 16 kHz")
            frames = audio.getnframes()
            if not 0 < frames <= MAX_SECONDS * 16000:
                raise ValueError("Audio must be between 0 and 62 seconds")
            samples = audio.readframes(frames)
            if len(samples) != frames * 2:
                raise ValueError("Truncated WAV audio")
        return np.frombuffer(samples, dtype="<i2").astype(np.float32) / 32768.0
    except (wave.Error, EOFError, ValueError) as exc:
        raise HTTPException(400, str(exc)) from None


def translate(samples):
    global _model
    if _model is None:
        from faster_whisper import WhisperModel

        model_name = os.environ.get("WHISPER_MODEL", "small")
        if model_name.endswith(".en") or "turbo" in model_name or "distil" in model_name:
            raise RuntimeError("Choose a multilingual translation model, such as small, medium or large-v3")
        _model = WhisperModel(
            model_name,
            device=os.environ.get("WHISPER_DEVICE", "cpu"),
            compute_type=os.environ.get("WHISPER_COMPUTE_TYPE", "int8"),
            cpu_threads=int(os.environ.get("WHISPER_CPU_THREADS", "2")),
            num_workers=1,
        )
    segments, _ = _model.transcribe(
        samples, task="translate", beam_size=5, vad_filter=True,
        condition_on_previous_text=False, word_timestamps=False,
    )
    cues = [{"start": s.start, "end": s.end, "text": s.text.strip()} for s in segments if s.text.strip()]
    return {"language": "english", "duration": len(samples) / 16000, "text": " ".join(c["text"] for c in cues), "segments": cues}


@app.get("/health")
def health():
    return {"status": "ok", "model_loaded": _model is not None}


def translate_locked(samples):
    # Own the lock in the worker itself: a disconnected client must not release it
    # while the native inference thread is still using the shared model.
    if not inference_lock.acquire(blocking=False):
        raise HTTPException(429, "Whisper is busy; retry later")
    try:
        return translate(samples)
    finally:
        inference_lock.release()


@app.post("/v1/audio/translations")
async def translations(request: Request):
    authorize(request.headers.get("authorization", ""))
    # Reject large bodies while streaming, before multipart parsing or model allocation.
    body = bytearray()
    async for packet in request.stream():
        if len(body) + len(packet) > MAX_BODY:
            raise HTTPException(413, "Audio upload exceeds 3 MiB")
        body.extend(packet)
    samples = decode_wav(parse_upload(request.headers.get("content-type", ""), bytes(body)))
    try:
        # The phone handles job progress/caching. One server request is one bounded chunk.
        return await run_in_threadpool(translate_locked, samples)
    except asyncio.CancelledError:
        raise
    except HTTPException:
        raise
    except Exception:
        # Never return paths, credentials, uploaded text or model exception details.
        raise HTTPException(503, "Whisper is unavailable; check server model and memory") from None
