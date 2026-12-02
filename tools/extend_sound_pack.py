"""Add seven CC0 cues without replacing the six original published sounds.

Five unmodified WAVs come from the user's local procedural motion project.
Crowd cheer and bat crack are synthetic originals, not licensed recordings.
Run with --source PATH_TO_DATA_SFX on first generation; committed assets need no source.
"""
from pathlib import Path
import argparse
import hashlib
import io
import json
import math
import random
import shutil
import struct
import wave

ROOT = Path(__file__).resolve().parents[1]
DEST = ROOT / "app/src/main/assets/sounds"
RATE = 44100
COPIES = [
    ("shutter", "Camera shutter", "Two crisp mechanical camera clacks."),
    ("typing", "Typing", "A short irregular sequence of keyboard clicks."),
    ("boom", "Boom", "A deep hit for a stat, reveal or dramatic cut."),
    ("ding", "Ding", "A bright chime for a result or product benefit."),
    ("swoosh_up", "Swoosh up", "A rising sweep for a photo or text entrance."),
]


def synth(ident, seconds):
    count = round(seconds * RATE)
    rng = random.Random(20261026 + (1 if ident == "bat_crack" else 0))
    samples, low, phase = [], 0.0, 0.0
    for i in range(count):
        t, x = i / RATE, i / (count - 1)
        noise = rng.uniform(-1, 1)
        low += (noise - low) * .14
        if ident == "bat_crack":
            # Broad wooden impact, resonating body, then a short airy decay.
            signal = noise * math.exp(-90*t) + .5*math.sin(2*math.pi*680*t)*math.exp(-33*t)
            signal += .3*math.sin(2*math.pi*1650*t)*math.exp(-52*t) + low*.25*math.exp(-13*t)
        else:
            # Diffuse crowd-like wash with overlapping, pitch-varying vowel tones.
            signal = low * .9
            for k in range(9):
                f = 190 + 41*k + 35*math.sin(t*(2+k*.11)+k)
                signal += .045*math.sin(2*math.pi*f*t)*(0.6+0.4*math.sin(t*5+k))
            signal *= .65+.35*math.sin(math.pi*x)
        edge = min(1.0, t/(.001 if ident == "bat_crack" else .2), (seconds-t)/(.05 if ident == "bat_crack" else .35))
        samples.append(signal*edge)
    peak = max(abs(s) for s in samples)
    pcm = [round(s/peak*.78*32767) for s in samples]
    pcm[0] = pcm[-1] = 0
    buffer=io.BytesIO()
    with wave.open(buffer, "wb") as out:
        out.setparams((1, 2, RATE, count, "NONE", "not compressed"))
        out.writeframes(struct.pack(f"<{count}h", *pcm))
    path=DEST / (ident+".wav");data=buffer.getvalue()
    if path.exists():
        assert path.read_bytes()==data, "Refusing to replace published bytes: "+ident
    else:
        path.write_bytes(data)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path)
    args = parser.parse_args()
    catalog_file = DEST / "catalog.json"
    catalog = json.loads(catalog_file.read_text())
    additions = []
    for ident, name, description in COPIES:
        target = DEST / (ident+".wav")
        if args.source:
            src = args.source / target.name
            assert src.is_file(), str(src)
            if target.exists():
                assert target.read_bytes() == src.read_bytes(), "Refusing to replace published bytes: "+ident
            else:
                shutil.copyfile(src, target)
        assert target.is_file(), "First run needs --source PATH_TO_DATA_SFX"
        additions.append((ident, name, description))
    synth("crowd_cheer", 2.2)
    synth("bat_crack", .42)
    additions += [("crowd_cheer", "Crowd cheer", "A synthetic crowd-like cheer wash; no recorded audience."),
                  ("bat_crack", "Bat crack", "A synthetic wooden bat impact for cricket highlights.")]
    for ident, name, description in additions:
        path = DEST / (ident+".wav")
        with wave.open(str(path), "rb") as cue:
            assert cue.getnchannels()==1 and cue.getsampwidth()==2 and cue.getframerate()==RATE
            duration = cue.getnframes()*1_000_000//RATE
        entry = dict(id=ident, name=name, description=description, asset="sounds/"+path.name,
                     durationUs=duration, sha256=hashlib.sha256(path.read_bytes()).hexdigest(), defaultVolume=.7)
        existing = next((s for s in catalog['sounds'] if s['id']==ident), None)
        if existing:
            assert existing == entry, "Refusing to change a published cue: "+ident
        else:
            catalog['sounds'].append(entry)
    catalog['packVersion'] = 2
    catalog['license'] = "CC0-1.0: original procedural CutAgent and user motion-project cues; no third-party recordings."
    catalog_file.write_text(json.dumps(catalog, indent=2)+"\n", encoding="utf-8")
    print(f"Pack v2: {len(catalog['sounds'])} cues, {sum(p.stat().st_size for p in DEST.glob('*.wav')):,} bytes")


if __name__ == '__main__':
    main()
