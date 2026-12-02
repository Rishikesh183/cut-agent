# Offline font library

CutAgent 0.21.0 adds 14 Google Fonts families, bringing the picker to 22 choices
(19 bundled families and three system choices). Text → Style shows category chips,
swipeable font names rendered in their own typefaces and a selected-font sample.
The sample follows Bold. Saved caption groups use the same picker under
Captions → Caption styles.

| Category | Added families | Useful for |
| --- | --- | --- |
| Bold | Anton, Archivo Black, Barlow Condensed, Oswald, Teko | Cricket headlines, scores, strong captions |
| Modern | Outfit, Sora, Montserrat, Space Grotesk | Product names, clean explainers, brand text |
| Elegant | Playfair Display, DM Serif Display | Product titles, editorial accents |
| Handwritten | Permanent Marker, Caveat | Punchy callouts, informal notes |
| Telugu | Noto Sans Telugu | Editable Telugu titles and captions |

Essentials retains Roboto, Inter, Poppins, Bebas Neue, Lora, Dancing Script,
Serif and Monospace. Existing edits, font IDs and caption defaults stay unchanged.
Telugu font selection does not translate text; enter Telugu words yourself or use
existing caption recognition/translation features as appropriate.

## Custom fonts

**Text → Style → + Add custom font · TTF / OTF** still imports extracted files up
to 20 MB. They appear under **My fonts**, also in saved caption styles. Fonts are
copied into private device storage and referenced by content hash. Removing the
original file does not break the title. Keep imported font licenses yourself.
ZIP, WOFF and TTC collections are not supported; extract/download a TTF or OTF.

## Sources, licenses and performance

The added pack uses unmodified files from the official
[Google Fonts repository](https://github.com/google/fonts) at commit
`45e3d5269e4a17d823f6d84470bc084dc5ae46f6`. Each family has its original license
beside its font files in `app/src/main/assets/fonts/`. Permanent Marker uses
Apache License 2.0; the other new families use SIL Open Font License 1.1.
`google-pack.json` records each ID, name, category, file, immutable source URL,
license, exact byte size and SHA-256. Existing fonts retain their bundled OFLs.

The added font files and licenses total **3,855,745 bytes** before APK compression.
They require no download, account or API key at runtime. The categorized font row
composes visible previews lazily; fonts load on demand and cache by ID/weight.
Nine variable families use their actual 400/700 weight axis. Barlow Condensed
ships regular and bold files. Single-weight display faces can use Android's
synthetic Bold. Poppins retains its existing Semibold asset for Bold. Preview
and export share `FontBook`; unused fonts do not add video work per frame.

To verify the committed new pack without network access:

```powershell
python .\tools\fetch_google_fonts.py --verify
```

To restore the exact pinned pack, run the same script without `--verify`. It
checks the lock manifest before writing and refuses silently changed definitions.
When extending the library, retain published IDs/bytes, include each license,
update the manifest/catalog/guide together and test native regular/bold rendering.
No project-schema migration is needed: titles already store stable font IDs.
