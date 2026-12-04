# ColorTune

Android colour adjuster in the spirit of a PC graphics control panel.

**Media tab** — open a photo or video (or Share one to ColorTune from Gallery) and adjust live:
brightness, contrast, gamma, saturation, vibrance, hue, temperature, tint, R/G/B gains. Presets, custom presets,
hold-to-compare, and **Save copy** to `Pictures/ColorTune` or `Movies/ColorTune`.

**Screen tab** — a tint/dim layer over every app (night, reading, red night, cool, dim) with a notification toggle.

## Limits (honest)
- The screen filter can only lay colour over the screen. Whole-screen saturation/contrast/gamma needs root.
- Live gamma & vibrance need Android 13+ (AGSL). Saved photos always get the full pipeline.
- Saved videos get everything except gamma and vibrance (Media3 matrix effect).

## Install
Latest debug APK: https://github.com/COURAGEOUS1234/ColorTune/releases/download/latest/ColorTune-debug.apk

Built by GitHub Actions on every push to `main`.
