import io
import os
import unittest
import wave
from unittest.mock import patch

from fastapi.testclient import TestClient
import app as service


def wav(channels=1, rate=16000, seconds=1):
    buffer = io.BytesIO()
    with wave.open(buffer, "wb") as audio:
        audio.setnchannels(channels)
        audio.setsampwidth(2)
        audio.setframerate(rate)
        audio.writeframes(b"\0\0" * channels * rate * seconds)
    return buffer.getvalue()


class ContractTest(unittest.TestCase):
    def setUp(self):
        self.env = patch.dict(os.environ, {"CAPTION_ACCESS_TOKEN": "a" * 32})
        self.env.start()
        self.client = TestClient(service.app)

    def tearDown(self):
        self.env.stop()

    def post(self, audio=None, token="a" * 32, **data):
        return self.client.post("/v1/audio/translations", headers={"Authorization": "Bearer " + token},
                                files={"file": ("speech.wav", wav() if audio is None else audio, "audio/wav")},
                                data={"model": "whisper-1", "response_format": "verbose_json", **data})

    def test_auth_happens_before_model_loading(self):
        with patch.object(service, "translate") as recognize:
            self.assertEqual(401, self.post(token="wrong").status_code)
            recognize.assert_not_called()

    def test_missing_server_secret_fails_closed(self):
        with patch.dict(os.environ, {"CAPTION_ACCESS_TOKEN": ""}):
            self.assertEqual(503, self.post().status_code)

    def test_timed_translation_contract(self):
        result = {"language": "english", "duration": 1, "text": "Hello", "segments": [{"start": 0.1, "end": 0.9, "text": "Hello"}]}
        with patch.object(service, "translate", return_value=result) as recognize:
            response = self.post()
            self.assertEqual(200, response.status_code)
            self.assertEqual(result, response.json())
            self.assertEqual(16000, len(recognize.call_args.args[0]))

    def test_wrong_audio_shape_untimed_format_and_oversize_are_rejected(self):
        with patch.object(service, "translate") as recognize:
            for payload in (b"invalid", wav(channels=2), wav(rate=8000), wav(seconds=63)):
                self.assertEqual(400, self.post(payload).status_code)
            self.assertEqual(400, self.post(response_format="text").status_code)
            self.assertEqual(413, self.post(b"x" * service.MAX_BODY).status_code)
            recognize.assert_not_called()

    def test_busy_and_model_failure_are_actionable_and_do_not_expose_internals(self):
        service.inference_lock.acquire()
        try:
            self.assertEqual(429, self.post().status_code)
        finally:
            service.inference_lock.release()
        with patch.object(service, "translate", side_effect=RuntimeError("private path or secret")):
            response = self.post()
            self.assertEqual(503, response.status_code)
            self.assertNotIn("secret", response.text)
        self.assertFalse(service.inference_lock.locked())

    def test_health_does_not_load_model(self):
        with patch.object(service, "_model", None):
            self.assertEqual({"status": "ok", "model_loaded": False}, self.client.get("/health").json())


if __name__ == "__main__":
    unittest.main()
