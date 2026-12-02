# Hosted Whisper for CutAgent

This optional service runs Whisper on **your server**, never on the phone. It
implements the exact multipart endpoint used by the Android app. Nothing has been
deployed, no account has been changed and no speech weights have been downloaded
by adding these files.

## Configure and run

Use Python 3.11 and install `requirements.txt` in an isolated environment, or build
the Dockerfile. Set these environment variables on the server:

| Variable | Value |
| --- | --- |
| `CAPTION_ACCESS_TOKEN` | A private random token of at least 24 characters; use the same token in the phone's Caption settings. Generate with `python -c "import secrets; print(secrets.token_urlsafe(32))"` on your machine. |
| `WHISPER_MODEL` | `small` by default; `medium` or `large-v3` for better translation if resources allow. A local CTranslate2 model directory also works. |
| `WHISPER_DEVICE` | `cpu` (default), or `cuda` with a suitable CUDA/cuDNN environment. |
| `WHISPER_COMPUTE_TYPE` | `int8` on CPU; choose a type supported by your GPU, such as `float16`. |
| `WHISPER_CPU_THREADS` | `2` by default. |
| `PORT` | Hosting platform's port; Docker defaults to `10000`. |

Run `uvicorn app:app --host 0.0.0.0 --port 10000 --workers 1 --no-access-log`.
Place it behind managed **HTTPS**. The first translation loads/downloads the model;
warm it with your own short audio before phone testing. `/health` means HTTP is
available, not that the model has loaded or inference fits in memory. Never put
the token in a public notebook cell, source file, URL or APK.

On the phone: **Home → gear → Caption settings**, enter the complete URL
`https://YOUR-HOST/v1/audio/translations` and your Server access token. Auto mode
prefers Groq if its key is present, then this configured server, otherwise Gemini.
Choose Hosted explicitly to prefer your server even when Groq is configured.
If the primary fails, only enabled/configured Gemini is called as backup.
Paid OpenAI requires explicit selection; Auto never selects it.

## Kaggle and Render

- Kaggle notebooks are experimental, session-bound compute, not a persistent
  public API deployment. They are useful for testing the model/translation first.
  An externally reachable HTTPS endpoint still needs platform-supported ingress;
  the app cannot call a private notebook's `localhost`. Check Kaggle's current
  terms and quotas before exposing a service. No tunnel or keepalive workaround
  is configured here.
- Render web services provide HTTPS ingress. Set the service root to
  `server/whisper_api` and deploy this Dockerfile on a machine with sufficient RAM.
  **Do not assume a small free instance can run Whisper small.** Account for model,
  runtime and peak inference memory and measure it before choosing an instance.
  Free services sleep after 15 minutes without traffic; cold starts and lost local
  model caches can cause phone timeouts. Start with a short clip. GPU deployment
  needs a different CUDA-capable image; this Dockerfile is CPU-only.

## Contract and limits

`POST /v1/audio/translations` with `Authorization: Bearer TOKEN`, form fields
`model=whisper-1`, `response_format=verbose_json`, `temperature=0`, and `file`.
`model=whisper-1` is a compatibility field; the actual model is selected by the
server's `WHISPER_MODEL`. The service always translates to English, with phrase
timestamps. It does not claim translated word alignment.

Input is at most 3 MiB and 62 seconds of mono 16-bit PCM WAV at 16 kHz. The app
handles longer material in 60-second chunks with up to one second of context at
each edge. One inference runs at a time; busy requests receive 429. No audio file
or caption result is saved by this service. Runtime/provider infrastructure may
still keep its own logs; configure those separately. Disconnecting the phone may
not immediately stop an already running server inference.

```json
{"language":"english","duration":3.0,"text":"Hello there.",
 "segments":[{"start":0.3,"end":2.8,"text":"Hello there."}]}
```

Return `segments: []` for silence. Return a non-2xx response for failure; do not
return untimed plain text. Do not use English-only `.en`, distilled English models
or `turbo` for Telugu → English translation.

Contract tests use a stub recognizer without downloading or invoking Whisper:
`python -m unittest discover -s tests -v` (also install `httpx==0.28.1`). Actual
Telugu accuracy, model startup, sustained memory and deployment reachability need
a real server test after you configure hosting.

References checked 18 October 2026:
[faster-whisper](https://github.com/SYSTRAN/faster-whisper),
[Whisper translation models](https://github.com/openai/whisper),
[Kaggle notebooks](https://www.kaggle.com/docs/notebooks),
[Render free limits](https://render.com/docs/free),
[Render web services](https://render.com/docs/web-services).
