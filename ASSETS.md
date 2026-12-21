# Website assets

## STUDIO 2.0.0 · 2026-12-21

The six examples in `assets/200/` use the same owner-supplied photo and rights described below. STUDIO opened the selected JPEG in [2.0.0](https://github.com/Bongorian/5igna1-release/tree/e316bce3f1d74702a26adf4d331deb1ca7dc25d3) on Android Emulator API 35 at 1280 × 2772, 480 dpi. These are full Japanese app screens with no added effects or interface overlays. The gallery shows Worn cassette, clean input, Neon dusk and LED panel. The comparison toggles Neon dusk at 82% and the original. Encoded with WebP quality 91, no metadata.

## 1.8.0 development screenshots · 2026-12-21

The project owner supplied a 720 × 1280 photograph of sliced beef for the website. The photograph remains the copyright of its respective rights holder and is excluded from Apache-2.0. Only app screenshots are included in this branch. Keep the source photograph and original PNG captures out of the public repository.

The captures use [5igna1 at 5f2373e](https://github.com/Bongorian/5igna1-release/tree/5f2373e4854f80241871ddd48d2bc4ad0f81f20f), fdroidDebug. The Android emulator (API 37.1, Japanese) matched the owner's REDMI K80 Ultra display configuration of 1280 × 2772, 480 dpi, font scale 0.9 and three-button navigation. Hardware, camera optics and system UI differ from the phone.

The emulator rear camera used imagefile input with the original photograph at native size on a 1264 × 1280 canvas. The camera preview crops the source. Capture instrumentation operated the app, including the shutter, with a demo status bar and sample preset names. The app rendered the effects and UI. Each full screen in `assets/180/` was encoded from a PNG using `cwebp -q 91 -sharp_yuv -m 6 -mt -metadata none` at the original resolution. Only the thumbnail selectors use CSS cropping.

| Screen | State |
| --- | --- |
| clean | Camera with no faults |
| ghost | CHROMA ERROR → VHS → CRT at 92% |
| chain, catalog, mix, compare | ROW ERROR → BIT ERROR → CHROMA ERROR → VHS at 96%, including the catalog, open controls and hold-to-compare |
| color | ROW ERROR → COLOR MAP at 85% |
| level, lock, presets | ROW ERROR at 84% with LEVEL, SEED and readout displacement locked |

## Credits and history

- App interface and [icon](https://github.com/Bongorian/5igna1-release/blob/main/docs/audit/ASSETS.md) are from 5igna1. Android system UI is from the Android Open Source Project. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
- The [previous 1.3.1 captures and permissions](https://github.com/Bongorian/5igna1-release/blob/5498cff8af7cfb741880a9a8802e8ff7921e76cf/ASSETS.md) are preserved in Git history.
