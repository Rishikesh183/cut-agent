"""Fetch the pinned, unmodified Google Fonts pack; --verify checks local hashes.

Run after intentionally reviewing source/license changes when updating the pack.
Existing published font bytes and IDs must stay available to saved edits.
"""
import argparse
import concurrent.futures
import hashlib
import json
from pathlib import Path
import urllib.parse
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets/fonts"
COMMIT = "45e3d5269e4a17d823f6d84470bc084dc5ae46f6"
# ID, display name, UI category, repository folder, regular file, bold file, variable weight.
FONTS = [
    ("anton", "Anton", "Bold", "ofl/anton", "Anton-Regular.ttf", None, False),
    ("archivo_black", "Archivo Black", "Bold", "ofl/archivoblack", "ArchivoBlack-Regular.ttf", None, False),
    ("barlow_condensed", "Barlow Condensed", "Bold", "ofl/barlowcondensed", "BarlowCondensed-Regular.ttf", "BarlowCondensed-Bold.ttf", False),
    ("oswald", "Oswald", "Bold", "ofl/oswald", "Oswald[wght].ttf", None, True),
    ("teko", "Teko", "Bold", "ofl/teko", "Teko[wght].ttf", None, True),
    ("outfit", "Outfit", "Modern", "ofl/outfit", "Outfit[wght].ttf", None, True),
    ("sora", "Sora", "Modern", "ofl/sora", "Sora[wght].ttf", None, True),
    ("montserrat", "Montserrat", "Modern", "ofl/montserrat", "Montserrat[wght].ttf", None, True),
    ("space_grotesk", "Space Grotesk", "Modern", "ofl/spacegrotesk", "SpaceGrotesk[wght].ttf", None, True),
    ("playfair", "Playfair Display", "Elegant", "ofl/playfairdisplay", "PlayfairDisplay[wght].ttf", None, True),
    ("dm_serif", "DM Serif Display", "Elegant", "ofl/dmserifdisplay", "DMSerifDisplay-Regular.ttf", None, False),
    ("permanent_marker", "Permanent Marker", "Handwritten", "apache/permanentmarker", "PermanentMarker-Regular.ttf", None, False),
    ("caveat", "Caveat", "Handwritten", "ofl/caveat", "Caveat[wght].ttf", None, True),
    ("noto_telugu", "Noto Sans Telugu", "Telugu", "ofl/notosanstelugu", "NotoSansTelugu[wdth,wght].ttf", None, True),
]


def download(path):
    url = "https://raw.githubusercontent.com/google/fonts/" + COMMIT + "/" + urllib.parse.quote(path)
    request = urllib.request.Request(url, headers={"User-Agent": "CutAgent-font-pack"})
    with urllib.request.urlopen(request, timeout=90) as response:
        return url, response.read()


def fetch_font(spec):
    ident, name, category, folder, regular, bold, variable = spec
    files = []
    license_name = "LICENSE.txt" if folder.startswith("apache/") else "OFL.txt"
    for filename in [regular] + ([bold] if bold else []) + [license_name]:
        url, data = download(folder + "/" + filename)
        if filename.endswith(".ttf"):
            assert data[:4] in (b"\x00\x01\x00\x00", b"OTTO"), "Not an SFNT font: " + filename
            local = filename.replace("[wght]", "").replace("[wdth,wght]", "")
        else:
            assert (b"SIL OPEN FONT LICENSE" in data or b"Apache License" in data), "Unknown license"
            local = folder.split("/")[-1] + "-" + license_name
        files.append((local, data, {"asset": local, "source": url, "bytes": len(data), "sha256": hashlib.sha256(data).hexdigest()}))
    return {
        "id": ident, "name": name, "category": category,
        "asset": files[0][0], "boldAsset": files[1][0] if bold else None,
        "variableWeight": variable, "license": "Apache-2.0" if folder.startswith("apache/") else "OFL-1.1",
        "licenseAsset": files[-1][0], "files": [f[2] for f in files],
    }, files


def verify(manifest):
    for font in manifest["fonts"]:
        for item in font["files"]:
            data = (ASSETS / item["asset"]).read_bytes()
            assert len(data) == item["bytes"], item["asset"]
            assert hashlib.sha256(data).hexdigest() == item["sha256"], item["asset"]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--verify", action="store_true", help="Check local assets without network access")
    args = parser.parse_args()
    lock = ASSETS / "google-pack.json"
    if not args.verify:
        with concurrent.futures.ThreadPoolExecutor(max_workers=5) as pool:
            results = list(pool.map(fetch_font, FONTS))
        manifest = {"schemaVersion": 1, "packVersion": 1, "repository": "https://github.com/google/fonts", "commit": COMMIT, "fonts": [r[0] for r in results]}
        # Refuse silent changes to already committed bytes, including upstream updates.
        if lock.exists():
            assert json.loads(lock.read_text(encoding="utf-8")) == manifest, "Pack changed: review and version it explicitly"
        ASSETS.mkdir(parents=True, exist_ok=True)
        for _, files in results:
            for local, data, _ in files:
                target = ASSETS / local
                pending = target.with_suffix(target.suffix + ".pending")
                pending.write_bytes(data)
                pending.replace(target)
        lock.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    manifest = json.loads(lock.read_text(encoding="utf-8"))
    verify(manifest)
    size = sum(f["bytes"] for font in manifest["fonts"] for f in font["files"])
    print(f"Verified {len(manifest['fonts'])} font families and licenses: {size:,} bytes")


if __name__ == "__main__":
    main()
