# Exact patches applied to a caller-supplied KBONE.apk

All paths are relative to an apktool-decoded copy of **your own** KBONE.apk.

## 1. `AndroidManifest.xml`

- every `android:screenOrientation="portrait"` → `"sensorLandscape"` (271 activities);
- `SplashActivity` intent-filter gains `android.intent.category.LEANBACK_LAUNCHER`;
- `<application android:banner="@drawable/tv_banner">`;
- `<uses-feature android:name="android.hardware.touchscreen" android:required="false">`;
- `res/drawable/tv_banner.png`: 320×180, built from an image you own;
- `res/drawable-{hdpi,xhdpi,xxhdpi}/icon.png`: same image.

**No `android.intent.category.HOME` is added.** The patch never appoints itself as the TV's default launcher.

## 2. `smali/.../easy4ip/app/Easy4ipApplication.smali`

In `onCreate()`, right after `invoke-super`:

```smali
invoke-static {p0}, Lcom/kbvision/android/kbone/TvMouse;->install(Landroid/app/Application;)V
```

## 3. `smali/.../easy4ip/SplashActivity.smali`, method `R4()`

The first-run terms dialog is auto-accepted by calling its accept callback directly with `i = 1`. Reason: the Material dialog's window overrides its content layout params, so the "Accept" button could not be brought into the visible TV area by layout or runtime hooks.

## 4. `smali/.../devicehomemodule/views/DeviceSmallItem.smali`, `setLayoutParam(I)V`

Original computed `width = (screenWidth - 20dp) / 2`, `height = width * 9 / 16`. Patched to set both layout dimensions to `-1` (`MATCH_PARENT`).

## 5. `res/layout/widget_device_small_item.xml`

`cover_img` scaleType `centerCrop` → `fitCenter`, so a non-16:9 camera image is not cropped.

## 6. `res/layout/device_home_fragment.xml`

The top bar and the scene/"Tất cả" header LinearLayouts get `android:visibility="gone"`, giving the ViewPager the full screen.

## 7. `res/layout/activity_main.xml`

The bottom `TabHost` FrameLayout gets `android:visibility="gone"`.

## 8. `smali/.../playmodule/fragment/MediaPlayBaseFragment.smali`, `h1(I)V`

Inserted `return-void` at the top. The original method called `getActivity().setRequestedOrientation(i)`, overriding the manifest and forcing portrait on Android 9 TVs.

## 9. `classes9.dex`

Compiled from `src/com/kbvision/android/kbone/TvMouse.java`; added to the rebuilt APK root with `zip -u`.

### TvMouse behaviour

- `Application.ActivityLifecycleCallbacks` installs a `Window.Callback` proxy and a full-screen
  `CursorView` overlay on **every** Activity of the app (login, home, device list, live view).
- One short DPAD press moves the cursor **10px** (fixed, not density-scaled); the same press
  starts a frame loop that accelerates while the key is held: 0.80×screen-width px/s up to
  1.90×screen-width px/s, +0.50×screen-width px/s². Releasing stops immediately.
- The loop runs on `View.postOnAnimation` (one step per display frame) and invalidates only the
  union of the old/new cursor discs — no full-screen redraw, like the Facebook Watch TV cursor.
- DPAD_CENTER dispatches ACTION_DOWN/UP at the cursor; long-press starts a drag with ACTION_MOVE each frame.
- At the top/bottom edge, holding DPAD_UP/DOWN dispatches a swipe every 90ms, scrolling content
  continuously in both directions (no longer one swipe per key repeat).
- On the live-view screen (`*MediaPlay*`) the cursor **hides itself after 2.5s without input** and
  reappears on the next DPAD/OK press; every other screen keeps it visible.
- BACK on live view is consumed on both DOWN and UP and only calls `finish()`.
- BACK on the live view consumes the key so the app's own leave-live routine is skipped, hides the
  video `SurfaceView`/`TextureView`, covers the window in white and finishes **180 ms later**, so the
  white frame actually reaches the screen before the surface is released.
- When the front door resumes after live, it is covered in white for 700 ms while its camera preview
  surface reconnects, so the disconnected (black) preview is never visible.
- The app still restarts itself through `SplashActivity` (`CLEAR_TASK`) after live ends; on such a
  restart (front door already shown once) the splash content is covered in white instead of hiding
  the decor view, which some TVs render as a black window.
- On the front door, every camera card's `content` is clamped to the visible height of
  `device_list` (16px bottom margin), so the card no longer runs past the bottom of the TV.
- When `EditText` has focus, all key events are delegated to the original callback so the IME still works.
- BACK on `MediaPlayActivity` and `MainActivity` finishes the Activity; every other key/button is delegated untouched.
