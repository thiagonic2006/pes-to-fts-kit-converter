# PES 2021 → FTS 15 kit converter (Android, 64-bit)

Takes a PES 2021 kit texture (PNG, 2048×2048) and produces a 512×512 transparent PNG laid out
on the FTS 15 kit template. Club badge, league badge and kit logo (slots 6, 7, 8) are left empty on purpose,
as are the number-colour slots (9, 10).

## Get the APK from GitHub (no Android Studio needed)
1. Create a new repository on GitHub and upload / push the contents of this folder.
2. Open the **Actions** tab → workflow **Build APK** (it runs on every push; or press *Run workflow*).
3. When it finishes, open the run and download the artifact **PES-to-FTS-kit-apk** (a zip with `app-debug.apk`).
4. Unzip it and install the APK on your phone (allow "install unknown apps").

The APK is built for `arm64-v8a` (64-bit ARM) and needs Android 10 or newer.
Converted kits are saved to `Pictures/FTS15Kits`.

## Build locally
Android Studio (Ladybug or newer): open this folder → *Build > Build APK(s)*.
Or with Gradle 8.9+ and JDK 17: `gradle assembleDebug`.

## Python version (quick tests on a PC)
`python3 tools/convert.py kit_pes.png app/src/main/assets/fts_template.png out.png`
(needs `pillow`, `numpy`, `scipy`). Same algorithm as the app.

## Tuning
Every piece is defined in the `slots` list in `KitConverter.kt` (and `MAP` in `tools/convert.py`):
source box in the PES texture, destination box in the FTS template, and rotation.
