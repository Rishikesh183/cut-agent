import importlib.util
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("caption_keys", Path(__file__).resolve().parents[1] / "check_caption_keys.py")
keys = importlib.util.module_from_spec(spec)
spec.loader.exec_module(keys)


class KeyCheckTest(unittest.TestCase):
    def test_local_values_support_quotes_without_executing_code_and_missing_key_fails(self):
        with tempfile.TemporaryDirectory() as directory, patch.dict(keys.os.environ, {}, clear=True):
            path = Path(directory) / "test.env"
            path.write_text('# Private\nGROQ_API_KEY="test-secret"\nGEMINI_API_KEY=\n', encoding="utf-8")
            config = keys.configuration(path)
            self.assertEqual("test-secret", config["GROQ_API_KEY"])
            self.assertEqual("gemini-3.1-flash-lite", config["GEMINI_MODEL"])
            path.write_text("GROQ_API_KEY=\n", encoding="utf-8")
            with self.assertRaises(ValueError):
                keys.configuration(path)
            path.write_text("import os\n", encoding="utf-8")
            with self.assertRaises(ValueError):
                keys.configuration(path)

    def test_verification_uses_header_keys_no_audio_and_only_configured_backup(self):
        calls = []
        def request(url, headers):
            calls.append((url, headers))
            self.assertNotIn("secret", url)
            return {"data": [{"id": "whisper-large-v3"}]}
        values = {"GROQ_API_KEY": "groq-secret", "GEMINI_API_KEY": "", "GEMINI_MODEL": "gemini-test"}
        messages = keys.verify(values, request)
        self.assertEqual(1, len(calls))
        self.assertEqual("Bearer groq-secret", calls[0][1]["Authorization"])
        self.assertNotIn("groq-secret", " ".join(messages))
        values["GEMINI_API_KEY"] = "gemini-secret"
        keys.verify(values, request)
        self.assertEqual("gemini-secret", calls[-1][1]["x-goog-api-key"])

    def test_missing_translation_model_is_rejected(self):
        with self.assertRaises(ValueError):
            keys.verify({"GROQ_API_KEY": "test", "GEMINI_API_KEY": ""}, lambda *_: {"data": [{"id": "whisper-large-v3-turbo"}]})


if __name__ == "__main__":
    unittest.main()
