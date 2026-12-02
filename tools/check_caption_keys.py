"""Validate personal caption keys without printing keys or uploading audio.

Reads caption-api.local.env (ignored by Git), then checks model availability.
These developer-only credentials are never included in an Android build.
"""
import argparse
import json
import os
from pathlib import Path
import re
import sys
import urllib.error
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
KNOWN = {"GROQ_API_KEY", "GEMINI_API_KEY", "GEMINI_MODEL"}


def configuration(path):
    values = {key: os.environ.get(key, "") for key in KNOWN}
    if path.is_file():
        for line in path.read_text(encoding="utf-8-sig").splitlines():
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            name, separator, value = line.partition("=")
            name = name.strip()
            if not separator or name not in KNOWN:
                raise ValueError("Use only GROQ_API_KEY, GEMINI_API_KEY and GEMINI_MODEL assignments in the local key file.")
            value = value.strip()
            if value.startswith(("'", '"')):
                if len(value) < 2 or value[-1] != value[0]:
                    raise ValueError("A value has an unmatched quote in the local key file.")
                value = value[1:-1]
            if value:
                values[name] = value
    if not values["GROQ_API_KEY"]:
        raise ValueError("Add GROQ_API_KEY to caption-api.local.env or your environment first.")
    for key in ("GROQ_API_KEY", "GEMINI_API_KEY"):
        if len(values[key]) > 4096 or any(c in values[key] for c in "\r\n"):
            raise ValueError("An API key has an invalid length or newline.")
    values["GEMINI_MODEL"] = values["GEMINI_MODEL"] or "gemini-3.1-flash-lite"
    if not re.fullmatch(r"gemini-[a-zA-Z0-9.-]+", values["GEMINI_MODEL"]):
        raise ValueError("Enter a valid Gemini model ID.")
    return values


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def get_json(url, headers):
    # Groq's edge protection can reject urllib's default Python User-Agent.
    request = urllib.request.Request(url, headers={"User-Agent": "CutAgent-CaptionCheck/0.12", **headers})
    opener = urllib.request.build_opener(NoRedirect())
    with opener.open(request, timeout=30) as response:
        body = response.read(1_048_577)
        if len(body) > 1_048_576:
            raise ValueError("Provider returned an oversized response.")
        return json.loads(body)


def verify(values, request=get_json):
    groq = request("https://api.groq.com/openai/v1/models", {"Authorization": "Bearer " + values["GROQ_API_KEY"]})
    if "whisper-large-v3" not in {model.get("id") for model in groq.get("data", [])}:
        raise ValueError("Groq key was accepted but whisper-large-v3 is unavailable to this account.")
    messages = ["Groq key accepted; whisper-large-v3 is available."]
    if values["GEMINI_API_KEY"]:
        request("https://generativelanguage.googleapis.com/v1beta/models/" + values["GEMINI_MODEL"], {"x-goog-api-key": values["GEMINI_API_KEY"]})
        messages.append("Gemini backup key and model accepted.")
    else:
        messages.append("Gemini backup key is not configured (optional).")
    messages.append("No audio uploaded. This checks credentials/model access, not speech accuracy or remaining quota.")
    return messages


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--env-file", type=Path, default=ROOT / "caption-api.local.env")
    parser.add_argument("--check-config-only", action="store_true", help="Validate local values without any network request")
    args = parser.parse_args()
    try:
        values = configuration(args.env_file)
        messages = ["Local key configuration is valid. No network request made."] if args.check_config_only else verify(values)
        for message in messages:
            print(message)
        return 0
    except urllib.error.HTTPError as exc:
        print(f"Provider rejected the check (HTTP {exc.code}). Check key permissions, account status and model access.", file=sys.stderr)
    except (urllib.error.URLError, TimeoutError, OSError):
        print("Could not contact the provider. Check your internet connection and retry.", file=sys.stderr)
    except (ValueError, KeyError, TypeError):
        print("Caption key check failed. Check the local key file and provider model access. Keys and provider responses are not printed.", file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main())
