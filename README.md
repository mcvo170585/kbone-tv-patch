# KBONE TV Patch

Make a phone-only KBONE camera app usable on an Android TV with a normal remote — full-screen 16:9, a virtual mouse driven by DPAD, and standard BACK/HOME exit.

> Personal-use patch for a KBONE app **you already own**. This repository contains only the patch source, notes and docs. It does **not** contain KBONE's APK, DEX, resources, icons or any proprietary asset. You must supply your own `KBONE.apk` to build.
<img width="1920" height="1080" alt="tv-fixed-20261129-203638" src="https://github.com/user-attachments/assets/8a07c446-2fed-4ee1-be1e-0332a9edfd79" />

## Quick start

1. Put your official `KBONE.apk` somewhere safe (it is not committed here).
2. Read [PATCHES.md](PATCHES.md) — every change this patch makes.
3. Build following [scripts/build.sh](scripts/build.sh) (apktool + JDK + Android SDK build-tools).
4. Install on your own TV:

```bash
adb connect <TV-IP>:5555
adb install -r -g KBONE-tv-patched.apk
```

No agent, no root, no "set as default HOME" step. BACK and HOME behave like a normal TV app.

## How it works

- **REA / jadx** reads the original APK statically. The real sizing bug was found in `DeviceSmallItem.setLayoutParam()`: `width = (screenWidth - 20dp)/2; height = width*9/16`.
- **Manifest + resource patches** make every activity `sensorLandscape`, hide the phone-only header/tab bar, and give the camera preview the whole screen.
- **`TvMouse`** (this repo's Java source) is compiled to `classes9.dex` and loaded from `Easy4ipApplication`. It wraps `Window.Callback`: DPAD moves a cursor, OK taps, long-press drags, hitting the top/bottom edge auto-scrolls.
- **Gate**: verify with real screenshots that the home preview and live view fill 1920x1080, the camera is online, and BACK/HOME exit the app.

## What counts as done

Behaviour, not a unit test:

- home camera preview and live view fill the TV screen;
- virtual cursor moves with DPAD and taps with OK;
- long-press + DPAD drags; top/bottom edge scrolls both ways;
- BACK: live view → MainActivity → TV launcher;
- HOME → TV launcher (default HOME is never changed by this patch);
- camera online and stream playing.

## Verified on

| Device | Android | Result |
|---|---|---|
| Xiaomi A43 Pro (MiTV-MOOR2) | 11 | full-screen live view, virtual mouse, camera online |
| Sony BRAVIA 4K GB ATV3 | 9 | same; runtime portrait override in `MediaPlayBaseFragment.h1()` neutered |

## Commands

| Command | What it does |
|---|---|
| `java -jar apktool.jar d KBONE.apk` | decode your own APK |
| `javac` + `d8` on `src/` | build `classes9.dex` |
| `java -jar apktool.jar b` | rebuild patched APK |
| `zipalign` + `apksigner` | align and sign |
| `adb install -r -g` | install on TV |

## Layout

```
src/com/kbvision/android/kbone/TvMouse.java   virtual mouse (Java, compiled to dex)
src/com/kbvision/android/kbone/TvMouseTest.java
PATCHES.md                              exact smali/resource changes
FINDINGS.md                             reverse-engineering notes (REA)
2026-11-28-*-design.md / 2026-11-28-*-plan.md   design and implementation plan
scripts/build.sh                             build checklist
```

## Safety and licence

- The code in this repo (patch source, scripts, docs) is MIT licensed — see [LICENSE](LICENSE).
- KBONE's APK, DEX, layouts, icons and brand belong to KBVISION. Do not redistribute them.
- Use this only on equipment and accounts you own. Repacking an app may violate its terms of service.

## Read more

- [PATCHES.md](PATCHES.md)
- [FINDINGS.md](FINDINGS.md)
