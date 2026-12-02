"""Export guide articles as deterministic retrieval documents; no embeddings/services.

Usage: python tools/export_guide.py --output knowledge/editor-guide.jsonl
Run again after changing editor-guide.json; replace/upsert documents by id.
"""
from pathlib import Path
import argparse
import hashlib
import json

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "app/src/main/assets/guide/editor-guide.json"


def documents(catalog):
    assert catalog["schemaVersion"] == 1
    ids = {a["id"] for a in catalog["articles"]}
    assert len(ids) == len(catalog["articles"]), "Duplicate feature IDs"
    for article in catalog["articles"]:
        assert all(i in ids for i in article["related"]), "Unknown related feature"
        text = "\n".join([
            article["title"], article["summary"], "Location: " + article["location"],
            *["Requires: " + p for p in article["prerequisites"]],
            *[f"{i + 1}. {s}" for i, s in enumerate(article["steps"])],
            *["Note: " + t for t in article["tips"]],
        ])
        yield dict(id=f"cutagent.guide.{catalog['locale']}.{article['id']}", text=text,
                   metadata=dict(schemaVersion=1, contentVersion=catalog["contentVersion"],
                       appVersion=catalog["appVersion"], locale=catalog["locale"],
                       featureId=article["id"], category=article["category"],
                       title=article["title"], location=article["location"],
                       status=article.get("status", "available"), keywords=article["keywords"],
                       related=article["related"], source=SOURCE.relative_to(ROOT).as_posix(),
                       contentSha256=hashlib.sha256(text.encode()).hexdigest()))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=ROOT / "knowledge/editor-guide.jsonl")
    args = parser.parse_args()
    rows = list(documents(json.loads(SOURCE.read_text(encoding="utf-8"))))
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text("".join(json.dumps(r, ensure_ascii=False) + "\n" for r in rows), encoding="utf-8")
    print(f"Exported {len(rows)} guide documents to {args.output}")
