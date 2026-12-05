"""Validate local WAV benchmark manifests; no network or ASR dependencies."""
import argparse
import hashlib
import json
from pathlib import Path
import wave

def validate(manifest, root):
    root = Path(root).resolve()
    ids, hashes = set(), set()
    rows = []
    for line in Path(manifest).read_text(encoding="utf-8").splitlines():
        if not line.strip():
            continue
        row = json.loads(line)
        for key in ("id", "audio", "sha256", "reference", "split", "license", "source", "category"):
            if not isinstance(row.get(key), str) or (key != "reference" and not row[key].strip()):
                raise ValueError("Invalid field: " + key)
        if row["split"] not in ("tune", "eval"):
            raise ValueError("Invalid split")
        if row["id"] in ids:
            raise ValueError("Duplicate id")
        ids.add(row["id"])
        if Path(row["audio"]).is_absolute():
            raise ValueError("Absolute audio path")
        path = (root / row["audio"]).resolve()
        if not path.is_relative_to(root):
            raise ValueError("Audio outside root")
        with path.open("rb") as f:
            digest = hashlib.file_digest(f, "sha256").hexdigest()
        if digest != row["sha256"] or digest in hashes:
            raise ValueError("Hash mismatch or duplicate audio")
        hashes.add(digest)
        with wave.open(str(path), "rb") as wav:
            if (wav.getnchannels(), wav.getsampwidth(), wav.getframerate()) != (1, 2, 16000):
                raise ValueError("Expected mono PCM16 16 kHz WAV")
            frames = wav.getnframes()
            if not frames:
                raise ValueError("Empty audio")
            if len(wav.readframes(frames)) != frames * 2:
                raise ValueError("Truncated audio")
        rows.append({"id": row["id"], "split": row["split"], "seconds": frames / 16000})
    if not rows:
        raise ValueError("Empty manifest")
    return rows

if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("manifest")
    p.add_argument("audio_root")
    a = p.parse_args()
    print(json.dumps(validate(a.manifest, a.audio_root), ensure_ascii=False))
