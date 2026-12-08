# Bundled font families — licenses

All families below are free for redistribution. Static TTFs bundled for the
Compose (wasm/desktop) inspector; the design-tokens type scale references them
by role (see `SnapbugTypography.kt`).

| Family | Files | Weights | License | Source |
|--------|-------|---------|---------|--------|
| Manrope | `manrope_*.ttf` | 400 / 700 / 800 | OFL 1.1 | google/fonts `ofl/manrope` variable font, instanced to static weights |
| Inter | `inter_*.ttf` | 400 / 600 / 700 | OFL 1.1 | rsms/inter release v4.1 (`extras/ttf`) |
| Space Grotesk | `space_grotesk_*.ttf` | 400 / 700 | OFL 1.1 | floriankarsten/space-grotesk release 2.0.0 (`ttf/static`) — Latin only |
| JetBrains Mono | `jetbrains_mono_*.ttf` | 400 / 700 | OFL 1.1 | JetBrains/JetBrainsMono `fonts/ttf` |

OFL 1.1 full text: https://openfontlicense.org/. Each upstream project ships the
license alongside its sources at the URLs above. Manrope/Inter/JetBrains Mono
include Cyrillic; Space Grotesk is Latin-only (Cyrillic falls back to Inter in
`SnapbugFonts`).
