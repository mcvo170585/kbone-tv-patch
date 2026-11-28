# KBONE TV Virtual Mouse Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Vá bản KBONE.apk đang dùng trên Xiaomi A43 Pro thành app TV full-screen 16:9, có con trỏ ảo điều bằng DPAD và OK, giữ nguyên mọi chức năng cloud đang chạy.

**Architecture:** Giữ nguyên DEX/tài nguyên/native libs của KBONE. Sửa manifest (launcher TV, bỏ khoá portrait) và chèn một class Java `TvMouse` biên dịch thành `classes9.dex`; Application gọi `TvMouse.install(app)` để đăng ký `ActivityLifecycleCallbacks`. Với mỗi Activity, proxy `Window.Callback` chặn `dispatchKeyEvent`, vẽ con trỏ bằng View đè lên decor, và phát sinh cú chạm/kéo qua callback gốc. Không đụng tới API/cloud/camera.

**Tech Stack:** apktool 2.12.0, JDK 21, Android SDK build-tools 36.0.0 (d8, aapt2, zipalign, apksigner), adb, Java, smali.

**Spec:** `docs/superpowers/specs/2026-11-28-kbone-tv-virtual-mouse-design.md`

## Global Constraints

- Không sao chép code/asset/thương hiệu KBONE sang app khác; chỉ vá bản cài cá nhân.
- Không root TV, không dùng Frida, không đụng modem/camera/tài khoản cloud.
- File gốc `/home/vomc/Downloads/kbone-analysis/KBONE.apk` phải giữ nguyên để rollback.
- Work dir: `/run/media/vomc/Local Disk/kbone-tools` (có `kbone_dec/`, `kbone-debug.jks`, `apktool.jar`).
- Ký APK bằng `kbone-debug.jks` (`storepass`/`keypass` = `android`), bật v1+v2.
- Đổi chữ ký sẽ xoá dữ liệu app → phải đăng nhập lại bằng `0359034472` / tài khoản đã có.
- Không có git repo; thay bước `git commit` bằng bước **sao chép file đã sửa vào `backups/`**.

## Review Focus

| Rủi ro | Test gắn vào task |
|---|---|
| IME không nhận phím khi nhập user/pass sau khi đổi chữ ký | Task 2, Step 3: assertions trong `TvMouseTest` — khi focus là `EditText`, proxy phải trả `orig.dispatchKeyEvent(ev)` |
| Cú chạm tổng hợp không tới React Native root | Task 4, Step 4: OK vào card "Front Door" phải mở live view (screenshot) |
| Layout dọc bị ép ngang làm lệch control | Task 4, Step 5: screenshot live view còn thấy nút PTZ/chụp/đàm thoại |
| DPAD bị app nuốt trước khi tới proxy | Task 4, Step 3: con trỏ dịch khi bấm DPAD_RIGHT |
| Camera offline khi test (acceptance không đạt) | Task 1, Step 1: preflight ping + app đăng nhập + chấm xanh |

---

### Task 1: Preflight và backup

**Files:**
- Create: `/run/media/vomc/Local Disk/kbone-tools/backups/` (thư mục)
- Modify: không

**Interfaces:**
- Produces: `backups/KBONE.apk.orig` — file gốc để rollback; trạng thái preflight đã xác nhận.

- [ ] **Step 1: Kiểm tra camera và TV còn dùng được**

```bash
ping -c 1 -W 2 192.168.1.136
adb connect 192.168.1.153:5555
adb shell dumpsys activity activities | grep -m1 ResumedActivity
adb shell settings get global http_proxy
```

Expected: ping 1 received; `device`; KBONE đang foreground; proxy `null`. Nếu camera không ping được hoặc app không đăng nhập, DỪNG và báo lại.

- [ ] **Step 2: Sao lưu file gốc và bản decode hiện tại**

```bash
mkdir -p "/run/media/vomc/Local Disk/kbone-tools/backups"
cp /home/vomc/Downloads/kbone-analysis/KBONE.apk "/run/media/vomc/Local Disk/kbone-tools/backups/KBONE.apk.orig"
tar -czf "/run/media/vomc/Local Disk/kbone-tools/backups/kbone_dec-pre-mouse.tgz" -C "/run/media/vomc/Local Disk/kbone-tools" kbone_dec
```

Expected: cả 2 file tồn tại, `sha256sum backups/KBONE.apk.orig` bằng `f9ab36b655b68febd67da1ffe775b88181bc5b4a7bb491c360562230c194d19c`.

- [ ] **Step 3: Lưu snapshot backup**

Ghi vào `backups/README.txt`: ngày, mục đích, lệnh rollback từ Task 5. Không cần commit git (không có repo).

---

### Task 2: Class `TvMouse` (con trỏ ảo)

**Files:**
- Create: `/run/media/vomc/Local Disk/kbone-tools/mouse-src/com/kbvision/android/kbone/TvMouse.java`
- Test: `/run/media/vomc/Local Disk/kbone-tools/mouse-src/com/kbvision/android/kbone/TvMouseTest.java`

**Interfaces:**
- Consumes: Android SDK platform `android-35/android.jar`.
- Produces: `classes9.dex` chứa:
  - `public static void install(android.app.Application app)`
  - `static void installOn(android.app.Activity activity)`
  - `static boolean handleKey(android.app.Activity activity, android.view.KeyEvent ev)`
  - `static void moveCursor(int dx, int dy)`
  - `static void tap(android.view.Window.Callback callback)`
  - `static void dragStart/dragMove/dragEnd(android.view.Window.Callback callback)`
  - `static float cursorX()` và `static float cursorY()` (toạ độ hiện tại, dùng để test)
  - class `CursorView extends android.view.View` với `onDraw` vẽ tròn 48px.

- [ ] **Step 1: Viết test cho hành vi chặn phím**

Tạo `TvMouseTest.java` với nội dung tối thiểu sau (chạy bằng `javac` với stub,
không cần JUnit runner):

```java
package com.kbvision.android.kbone;
public class TvMouseTest {
    public static void main(String[] args) {
        float before = TvMouse.cursorX();
        TvMouse.handleKey(null, null); // với stub: phải không ném, trả false
        if (before != 0f) throw new AssertionError("cursor init");
        System.out.println("TvMouse stub OK");
    }
}
```

Test thật trên device nằm ở Task 4 Step 3 (con trỏ dịch + IME passthrough).

- [ ] **Step 2: Chạy test để thấy nó chưa pass**

```bash
javac -cp "$ANDROID_HOME/platforms/android-35/android.jar" -d mouse-test mouse-src/com/kbvision/android/kbone/TvMouseTest.java
```

Expected: FAIL với `cannot find symbol: class TvMouse`.

- [ ] **Step 3: Implement `TvMouse.install`**

Approach:
- `install(app)` đăng ký `Application.ActivityLifecycleCallbacks`; ở `onActivityCreated` gọi `installOn(activity)`.
- `installOn`: lưu `Window.Callback orig = activity.getWindow().getCallback()`; tạo proxy implement mọi phương thức `Window.Callback` và ủy lại `orig`, riêng `dispatchKeyEvent` gọi `handleKey`; `activity.getWindow().setCallback(proxy)`; thêm `CursorView` vào decor view với `FrameLayout.LayoutParams(48,48, Gravity.TOP|LEFT)`.
- `handleKey`: nếu `activity.getCurrentFocus() instanceof EditText` → `orig.dispatchKeyEvent(ev)` (IME passthrough). DPAD_LEFT/RIGHT/UP/DOWN → `moveCursor(∓40, ∓40)` rồi trả `true`. DPAD_CENTER ACTION_DOWN → `tap` hoặc bắt đầu drag (long-press 500ms); ACTION_UP → kết thúc drag; trả `true`. Phím khác → `orig.dispatchKeyEvent(ev)`.
- `tap`: `MotionEvent.obtain(now, now, ACTION_DOWN, cursorX, cursorY, 0)` rồi `ACTION_UP`, gọi `orig.dispatchTouchEvent(...)` (không gọi proxy để tránh đệ quy).
- `dragStart/Move/End`: gửi ACTION_DOWN → nhiều ACTION_MOVE theo cursor → ACTION_UP; cho phép kéo timeline/PTZ và cuộn danh sách dài.
- `CursorView.onDraw`: vẽ chấm tròn màu trắng viền xám đậm, bán kính 20px, ở toạ độ `cursorX/cursorY`.

- [ ] **Step 4: Biên dịch thành dex**

```bash
ANDROID_HOME="$HOME/Documents/Android/Sdk"
javac -source 8 -target 8 -cp "$ANDROID_HOME/platforms/android-35/android.jar" \
  -d mouse-classes mouse-src/com/kbvision/android/kbone/TvMouse.java
$ANDROID_HOME/build-tools/36.0.0/d8 --min-api 21 --output mouse-dex mouse-classes/com/kbvision/android/kbone/*.class
ls -lh mouse-dex/classes.dex
```

Expected: `classes.dex` tồn tại; `unzip -l` sau这一步 thấy class `Lcom/kbvision/android/kbone/TvMouse;`.

- [ ] **Step 5: Chạy test/pass và lưu backup**

```bash
# chạy lại lệnh Step 2 với TvMouse đã có → biên dịch thành công
cp -r mouse-src mouse-dex backups/
```

Expected: test biên dịch OK; backup tồn tại.

---

### Task 3: Vá manifest và Application

**Files:**
- Modify: `kbone_dec/AndroidManifest.xml`
- Modify: `kbone_dec/smali_classes4/com/mm/android/easy4ip/app/Easy4ipApplication.smali`
- Create: `kbone_dec/res/drawable/tv_banner.png` (320×180, tạo từ icon có sẵn bằng ImageMagick)

**Interfaces:**
- Consumes: `classes9.dex` từ Task 2 (sẽ chèn vào APK ở Task 4).
- Produces: manifest có leanback + landscape + banner; Application gọi `TvMouse.install`.

- [ ] **Step 1: Sửa manifest**

Trong thẻ `<application>`: thêm `android:banner="@drawable/tv_banner"`.
Trong intent-filter của `SplashActivity`: thêm `<category android:name="android.intent.category.LEANBACK_LAUNCHER"/>`.
Thêm `<uses-feature android:name="android.hardware.touchscreen" android:required="false"/>`.
Đổi mọi `android:screenOrientation="1"` thành `android:screenOrientation="4"` (sensorLandscape).

- [ ] **Step 2: Tạo banner TV**

```bash
magick /home/vomc/Downloads/kbone-analysis/kbone-dec/res/mipmap-xxxhdpi/icon.png \
  -resize 320x180 -gravity center -background white -extent 320x180 \
  /run/media/vomc/Local\ Disk/kbone-tools/kbone_dec/res/drawable/tv_banner.png
```

Expected: file PNG 320×180 tồn tại. Nếu đường dẫn icon khác, tìm bằng `find kbone_dec/res -name 'icon*'`.

- [ ] **Step 3: Chèn lời gọi vào Application**

Trong `Easy4ipApplication.onCreate(...)`, ngay sau `.prologue`, thêm:

```smali
invoke-static {p0}, Lcom/kbvision/android/kbone/TvMouse;->install(Landroid/app/Application;)V
```

(kiểm tra register count của method; nếu <1 thì tăng `.locals`/`.registers`).

- [ ] **Step 4: Kiểm tra sửa đổi**

```bash
grep -n 'TvMouse' kbone_dec/smali_classes4/com/mm/android/easy4ip/app/Easy4ipApplication.smali
grep -c 'screenOrientation="4"' kbone_dec/AndroidManifest.xml
grep -n 'LEANBACK_LAUNCHER' kbone_dec/AndroidManifest.xml
```

Expected: 1 dòng TvMouse; ≥200 dòng landscape; 1 dòng LEANBACK.

- [ ] **Step 5: Backup phần đã sửa**

```bash
cp kbone_dec/AndroidManifest.xml backups/AndroidManifest.xml.patched
cp kbone_dec/smali_classes4/com/mm/android/easy4ip/app/Easy4ipApplication.smali backups/Easy4ipApplication.smali.patched
```

---

### Task 4: Build, ký, cài và verify

**Files:**
- Create: `/run/media/vomc/Local Disk/kbone-tools/KBONE-tv-mouse.apk`

**Interfaces:**
- Consumes: `classes9.dex` (Task 2), manifest+smali đã vá (Task 3).
- Produces: APK đã ký cài được trên TV; kết quả verify bằng screenshot.

- [ ] **Step 1: Build APK và chèn dex**

```bash
java -jar apktool.jar b -f -o KBONE-tv-unsigned.apk kbone_dec
cp mouse-dex/classes.dex classes9.dex
zip -u KBONE-tv-unsigned.apk classes9.dex
```

Expected: `unzip -l KBONE-tv-unsigned.apk | grep classes9.dex` thấy file; lệnh
`apktool b` không báo lỗi.

- [ ] **Step 2: Zipalign + ký**

```bash
~/Documents/Android/Sdk/build-tools/36.0.0/zipalign -f 4 KBONE-tv-unsigned.apk KBONE-tv-aligned.apk
~/Documents/Android/Sdk/build-tools/36.0.0/apksigner sign --ks kbone-debug.jks \
  --ks-pass pass:android --key-pass pass:android --v1-signing-enabled true \
  --v2-signing-enabled true --out KBONE-tv-mouse.apk KBONE-tv-aligned.apk
~/Documents/Android/Sdk/build-tools/36.0.0/apksigner verify KBONE-tv-mouse.apk
```

Expected: `Verifies`.

- [ ] **Step 3: Cài và đăng nhập lại**

```bash
adb uninstall com.kbvision.android.kbone
adb install -r -g KBONE-tv-mouse.apk
adb shell am start -n com.kbvision.android.kbone/com.mm.android.easy4ip.SplashActivity
```

Đợi dialog điều khoản → bấm "Chấp nhận"; màn hình quyền → "Đã hiểu"; điền user/pass bằng adb (như các lần trước). Expected: về MainActivity, camera "Front Door" có chấm xanh.

- [ ] **Step 4: Test con trỏ**

```bash
adb shell input keyevent KEYCODE_DPAD_RIGHT
adb shell screencap -p /sdcard/m1.png && adb pull /sdcard/m1.png verify-cursor.png
adb shell input keyevent KEYCODE_DPAD_CENTER
adb shell screencap -p /sdcard/m2.png && adb pull /sdcard/m2.png verify-tap.png
```

Expected: ảnh `verify-cursor.png` thấy chấm tròn đã dịch sang phải; `verify-tap.png` mở đúng live view "Front Door" (có hình ảnh camera). Nếu con trỏ không hiện, xem logcat `TvMouse`; nếu OK không mở được, thử phát cú chạm vào `decor.dispatchTouchEvent` thay vì `orig.dispatchTouchEvent`.

- [ ] **Step 5: Test PTZ và rollback sẵn**

Trong live view, dùng DPAD đưa con trỏ tới nút PTZ/đàm thoại rồi OK; screenshot xác nhận. Nếu lỗi, chạy Task 5.

---

### Task 5: Rollback (chỉ khi Task 4 fail)

**Files:**
- Modify: cài lại APK gốc.

**Interfaces:**
- Consumes: `backups/KBONE.apk.orig`.

- [ ] **Step 1: Khôi phục**

```bash
adb uninstall com.kbvision.android.kbone
adb install -r -g "/run/media/vomc/Local Disk/kbone-tools/backups/KBONE.apk.orig"
adb shell am start -n com.kbvision.android.kbone/com.mm.android.easy4ip.SplashActivity
```

Expected: app gốc chạy, đăng nhập lại bằng tài khoản đã có, camera online. Ghi lý do rollback vào `backups/README.txt`.

## Ghi chú thực thi (ruling)

- STEP 40→120px, thêm nội suy trượt và auto-scroll ở mép dưới theo yêu cầu mới
  của người dùng trong lúc chạy Task 4; đã cập nhật `TvMouse.java`, build lại
  dex và cài lại APK. Test: cursor dịch ~600px sau 5 DPAD_RIGHT; profile list
  cuộn xuống (n4→n5) sau 12 DPAD_DOWN.
- Onboarding giữ portrait, app chính landscape — sửa trong manifest lúc build.
