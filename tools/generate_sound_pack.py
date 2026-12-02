"""Reproduce CutAgent's original, CC0 procedural cues; no downloads/dependencies."""
from pathlib import Path
import hashlib
import json
import math
import random
import struct
import wave

ROOT = Path(__file__).resolve().parents[1]
DEST = ROOT / "app/src/main/assets/sounds"
RATE = 44100
DEFINITIONS = [
    ("whoosh", "Air whoosh", "A soft sweep for reveals and quick movement.", .65),
    ("whip", "Whip", "A fast, sharp swish for a snap cut.", .28),
    ("pop", "Pop", "A rounded pop for text and stickers.", .18),
    ("click", "Soft click", "A short tap for small highlights.", .09),
    ("impact", "Low impact", "A short low hit for a title or beat.", .65),
    ("riser", "Mini riser", "A rising sweep leading into the next moment.", 1.25),
]


def generate():
    DEST.mkdir(parents=True, exist_ok=True)
    sounds = []
    for index, (key, name, description, seconds) in enumerate(DEFINITIONS):
        rng = random.Random(20261018 + index)
        count = round(seconds * RATE)
        samples, low, phase = [], 0.0, 0.0
        for i in range(count):
            t = i / RATE
            x = i / (count - 1)
            noise = rng.uniform(-1, 1)
            low += (noise - low) * (.03 + .32 * math.sin(math.pi * x) ** 2)
            if key == "whoosh":
                signal = (noise - low) * math.sin(math.pi * x) ** 2 * (.45 + .55 * x)
            elif key == "whip":
                phase += 2 * math.pi * (220 + 2400 * (1 - x) ** 3) / RATE
                signal = (.7 * (noise - low) + .25 * math.sin(phase)) * math.sin(math.pi * x) ** 1.8
            elif key == "pop":
                phase += 2 * math.pi * (130 + 650 * math.exp(-35 * t)) / RATE
                signal = math.sin(phase) * math.exp(-28 * t) + noise * .08 * math.exp(-75 * t)
            elif key == "click":
                signal = (noise * .5 + math.sin(2 * math.pi * 1400 * t) * .3) * math.exp(-105 * t)
            elif key == "impact":
                phase += 2 * math.pi * (48 + 100 * math.exp(-25 * t)) / RATE
                signal = math.sin(phase) * math.exp(-7 * t) + noise * .3 * math.exp(-40 * t)
            else:
                phase += 2 * math.pi * (180 + 1800 * x ** 2) / RATE
                signal = ((noise - low) * .65 + math.sin(phase) * .2) * x ** 1.5
            # No abrupt waveform edges, including the rising sweep's final cutoff.
            fade = min(1., t / .004, (count - 1 - i) / (RATE * .015))
            samples.append(signal * fade)
        mean = sum(samples) / count
        samples = [s - mean for s in samples]
        peak = max(abs(s) for s in samples)
        pcm = [round(s / peak * .8 * 32767) for s in samples]
        pcm[0] = pcm[-1] = 0
        path = DEST / f"{key}.wav"
        with wave.open(str(path), "wb") as output:
            output.setparams((1, 2, RATE, count, "NONE", "not compressed"))
            output.writeframes(struct.pack(f"<{count}h", *pcm))
        sounds.append(dict(id=key, name=name, description=description, asset=f"sounds/{key}.wav",
                           durationUs=count * 1_000_000 // RATE,
                           sha256=hashlib.sha256(path.read_bytes()).hexdigest(), defaultVolume=.7))
    (DEST / "catalog.json").write_text(json.dumps(dict(schemaVersion=1, packVersion=1,
        license="CC0-1.0: original procedural CutAgent cues; no third-party recordings.", sounds=sounds),
        indent=2) + "\n", encoding="utf-8")
    print(f"Generated {len(sounds)} cues, {sum(p.stat().st_size for p in DEST.glob('*.wav')):,} WAV bytes")


if __name__ == "__main__":
    generate()
