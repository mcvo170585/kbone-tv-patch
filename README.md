# KBONE TV Patch

Make a phone-only KBONE camera app usable on an Android TV with a normal remote — full-screen 16:9, a virtual mouse driven by DPAD, and standard BACK/HOME exit.

> Personal-use patch for a KBONE app **you already own**. This repository contains only the patch source, notes and docs. It does **not** contain KBONE's APK, DEX, resources, icons or any proprietary asset. You must supply your own `KBONE.apk` to build.

## Quick start

1. Put your official `KBONE.apk` somewhere safe (it is not committed here).
2. Read [PATCHES.md](PATCHES.md) — every change this patch makes.
3. Decode your own APK with apktool, apply the manifest/smali/resource changes from PATCHES.md, then run `./build.sh /path/to/KBONE.apk`.
4. Install on your own TV:

```bash
adb connect <TV-IP>:5555
adb install -r -g KBONE-tv-patched.apk
```

No agent, no root, no "set as default HOME" step. BACK and HOME behave like a normal TV app.

## How it works

- **REA / jadx** reads the original APK statically. The real sizing bug was found in `DeviceSmallItem.setLayoutParam()`: `width = (screenWidth - 20dp)/2; height = width*9/16`.
- **Manifest + resource patches** make every activity `sensorLandscape`, hide the phone-only header/tab bar, and give the camera preview the whole screen.
- **`TvMouse`** (this repo's Java source) is compiled to `classes9.dex` and loaded from `Easy4ipApplication`. It wraps `Window.Callback` and adds a cursor overlay on **every** Activity:
  - one short DPAD press = **10px**, holding a direction accelerates per display frame (0.8→1.9 × screen width per second), release stops at once;
  - the cursor only repaints its own dirty rects (`postOnAnimation` + partial `invalidate`);
  - holding UP/DOWN at the top/bottom edge scrolls the page continuously (one swipe every 90 ms);
  - on the live view the cursor **hides after 2.5 s** and comes back on the next DPAD/OK;
  - OK taps at the cursor, long-press + DPAD drags, BACK returns from live to the front door.
- **Front door fit**: after the app's own restart the camera card content is clamped to the visible height of `device_list` (16 px bottom margin), so the card no longer runs past the bottom edge of the TV.
- **White transitions**: BACK on the live view hides the video surface, covers the window in white and finishes 180 ms later, so the white frame reaches the screen before the surface is released. The front door is then covered in white for 700 ms while its camera preview reconnects, and a restart through `SplashActivity` (`CLEAR_TASK`) is painted white too, so no black frame appears.

## Updating only the mouse (fast path)

The manifest/smali/resource patches rarely change; `TvMouse` does. Instead of decoding the 110 MB APK again:

```bash
adb shell pm path com.kbvision.android.kbone      # find base.apk
adb pull <base.apk> build/installed-base.apk
# build classes9.dex (build.sh step 2; d8 needs *all* .class files)
zip -d build/patched-unsigned.apk classes9.dex 'META-INF/*.SF' 'META-INF/*.RSA' 'META-INF/*.MF'
zip -u build/patched-unsigned.apk classes9.dex
zipalign -f -p 4 ... && apksigner sign --ks keystore/debug.jks ...
adb install -r -g build/KBONE-tv-patched.apk
```

Keep `keystore/debug.jks` (gitignored): Android only allows an in-place update when the signing key matches, so reusing it keeps the app's login/camera data. `d8` must receive `build/classes/com/kbvision/android/kbone/*.class`; passing only `TvMouse.class` produces a dex that crashes on start with `NoClassDefFoundError: TvMouse$1`.

## What counts as done

Behaviour, not a unit test:

- home camera preview and live view fill 1920×1080, and the front-door camera card stays inside the screen (rounded bottom edge visible);
- virtual cursor moves with DPAD in 10 px steps, accelerates while held, taps with OK, long-press drags, edge scrolls both ways;
- cursor auto-hides on the live view after 2.5 s without input and reappears on DPAD/OK;
- BACK on live returns to the front door without a black frame and without the portrait splash;
- BACK: live view → front door → TV launcher; HOME → TV launcher (default HOME is never changed by this patch);
- camera online and stream playing.

## Verified on

| Device | Android | Result |
|---|---|---|
| Xiaomi A43 Pro (MiTV-MOOR2) | 11 | full-screen live view, virtual mouse, camera online; front-door card fitted, white frame on BACK instead of black |
| Sony BRAVIA 4K GB ATV3 | 9 | same; runtime portrait override in `MediaPlayBaseFragment.h1()` neutered |

## Commands

| Command | What it does |
|---|---|
| `java -jar apktool.jar d KBONE.apk` | decode your own APK |
| `./build.sh KBONE.apk` | `javac` + `d8` the mouse, rebuild, align and sign |
| `java -jar apktool.jar b` | rebuild patched APK manually |
| `zipalign` + `apksigner` | align and sign |
| `adb install -r -g` | install on TV |

## Layout

```
TvMouse.java        virtual mouse (Java, compiled to dex)
TvMouseTest.java    compile-time API test
PATCHES.md          exact smali/resource changes
FINDINGS.md         reverse-engineering notes (REA)
2026-11-28-kbone-tv-virtual-mouse-design.md
2026-11-28-kbone-tv-virtual-mouse.md
build.sh            build checklist
```

## Safety and licence

- The code in this repo (patch source, scripts, docs) is MIT licensed — see [LICENSE](LICENSE).
- KBONE's APK, DEX, layouts, icons and brand belong to KBVISION. Do not redistribute them.
- Use this only on equipment and accounts you own. Repacking an app may violate its terms of service.
