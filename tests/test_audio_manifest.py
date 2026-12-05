import hashlib
import json
from pathlib import Path
import tempfile
import unittest
import wave
from tools.validate_audio_manifest import validate

class ManifestTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.audio = self.root / "a.wav"
        with wave.open(str(self.audio), "wb") as w:
            w.setparams((1, 2, 16000, 0, "NONE", "not compressed"))
            w.writeframes(bytes(32000))
        self.row = dict(id="a", audio="a.wav", sha256=hashlib.sha256(self.audio.read_bytes()).hexdigest(), reference="", split="eval", license="synthetic fixture", source="generated", category="silence")
        self.manifest = self.root / "manifest.jsonl"

    def run_rows(self, *rows):
        self.manifest.write_text("\n".join(map(json.dumps, rows)) + "\n", encoding="utf-8")
        return validate(self.manifest, self.root)

    def test_valid_silence(self):
        self.assertEqual(self.run_rows(self.row)[0]["seconds"], 1)

    def test_duplicate_audio(self):
        with self.assertRaises(ValueError):
            self.run_rows(self.row, dict(self.row, id="b", split="tune"))

    def test_duplicate_id(self):
        with self.assertRaises(ValueError):
            self.run_rows(self.row, self.row)

    def test_invalid_hash(self):
        with self.assertRaises(ValueError):
            self.run_rows(dict(self.row, sha256="0"*64))

    def test_missing_license(self):
        with self.assertRaises(ValueError):
            self.run_rows(dict(self.row, license=""))

    def test_invalid_split(self):
        with self.assertRaises(ValueError):
            self.run_rows(dict(self.row, split="unknown"))

    def test_escape(self):
        with self.assertRaises(ValueError):
            self.run_rows(dict(self.row, audio="../a.wav"))

    def test_empty_manifest(self):
        with self.assertRaises(ValueError):
            self.run_rows()

if __name__ == "__main__":
    unittest.main()
