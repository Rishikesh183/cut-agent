# CutAgent 0.44.0 overlay check on Galaxy A15 5G

The editor and AI exporter allow 64 photo and video overlays per project. Up to 32 can be videos. Each instant can contain up to eight overlays and titles combined, including at most three overlay videos. These are validation limits. The change does not reserve memory, create decoder streams or change preview quality.

## Device run

An isolated debug build on a Samsung SM-A156E imported two synthetic projects through the AI bundle importer. Both used the same 16-second 1080 × 1920 AVC clip at 30 fps, the default preview resolution, and 64 titles. Four titles changed each second. Four photos were visible at a time, filling all eight slots with the titles. The smaller edit kept the same four photos throughout. The larger one replaced all four each second. Each run used a fresh process.

| Measurement | 4 photos | 64 photos |
|---|---:|---:|
| Play to end | 16.31 s | 16.10 s |
| Median recorded preview frame interval | 33.3 ms | 33.3 ms |
| Longest observed interval during playback | 101 ms | 67 ms |
| Highest sampled app PSS during playback | 341 MiB | 464 MiB |
| Highest sampled app PSS during export | 656 MiB | 786 MiB |
| Export through save | 25.04 s | 27.90 s |
| Output frames | 480 | 480 |

The test compared the moving part of each screen recording against the corresponding encoded frames. The interval check excluded the first and last 80 ms. At each one-second group's midpoint, all four photo regions in the 64-photo export differed from the plain source and matched the preview more closely. The phone reported no thermal throttling at the end.

These are single runs with screen recording active. Android PSS samples were taken roughly every 1.5 seconds and can miss short peaks. This compares light and heavy photo use within the updated build. It does not measure a speedup over an older build or predict performance for 60 fps, several moving videos or a long project.
