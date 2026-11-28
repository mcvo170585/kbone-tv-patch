# KBONE TV UI — bản thiết kế ngắn (2026-11-28)

## Ý định

Bạn đang dùng app KBONE trên Xiaomi A43 Pro (Android 11). Camera đã online và
live view chạy tốt, nhưng app là bản điện thoại: cửa sổ dọc 9:16, khoá portrait,
remote bị kẹt focus. Mục tiêu: **giữ nguyên app đang chạy**, chỉ biến nó thành
giao diện TV 16:9 toàn màn hình và điều khiển bằng **con trỏ chuột ảo**
(phím điều hướng di chuyển, OK = chạm).

## Mục tiêu

- Appear trong launcher TV (LEANBACK_LAUNCHER + banner 320×180).
- Hiển thị toàn màn hình, hướng ngang.
- Có con trỏ nhìn thấy được, di bằng DPAD_LEFT/RIGHT/UP/DOWN, bấm OK phát sinh
  cú chạm tại vị trí con trỏ.
- Giữ nguyên mọi chức năng đang dùng: đăng nhập, danh sách thiết bị, live view,
  PTZ, playback, đàm thoại.
- Không cần root, không dùng Frida, không viết lại API cloud.

## Không làm

- Không sao chép code/asset/icon của KBONE sang app khác.
- Không tự viết lại cloud API (WSSE/P2P) — phần đó đang chạy, không đụng vào.
- Không đảm bảo mọi layout dọc khi kéo ngang đều đẹp; một số màn hình có thể
  giãn/cắt. Chấp nhận để đổi lấy việc giữ nguyên chức năng.
- Không chỉnh modem, camera hay tài khoản.

## Cách tiếp cận

- **A (đã chọn): vá chính APK KBONE** — thêm launcher/banner, bỏ khoá portrait,
  chèn overlay chuột ảo. Nhanh nhất, giữ 100% chức năng.
- B: viết app TV mới dùng API cloud — đẹp hơn nhưng phải tái dựng API, chậm và
  rủi ro; không chọn.
- C: app chuột ảo riêng đè lên KBONE — không sửa được cửa sổ dọc; không chọn.

## Thiết kế kỹ thuật (quyết định của người viết)

1. **Decode & đóng gói lại** `KBONE.apk` bằng apktool (đã có bản decode và khoá
   ký debug trong `kbone-tools`). File gốc được giữ nguyên để rollback.
2. **Manifest**:
   - thêm `android.intent.category.LEANBACK_LAUNCHER` cho `SplashActivity`;
   - thêm `uses-feature android.hardware.touchscreen required=false`;
   - tạo banner TV 320×180 từ icon có sẵn của app (không dùng asset mới);
   - đổi `screenOrientation=1` (portrait) ở tất cả activity thành
     `sensorLandscape`.
3. **Overlay chuột ảo** — chèn một lần tại `Easy4ipApplication.onCreate()`:
   - đăng ký `ActivityLifecycleCallbacks`;
   - ở `onActivityCreated`, lấy `Window.Callback` hiện tại, bọc bằng proxy;
     proxy chỉ can thiệp `dispatchKeyEvent`, mọi sự kiện khác ủy lại callback gốc;
   - thêm View full-screen trong suốt lên decor view để vẽ con trỏ (chấm tròn
     + viền); không chặn chạm (`setClickable(false)`);
   - DPAD_LEFT/RIGHT/UP/DOWN: dịch con trỏ ~40 px mỗi lần, clamp trong màn hình,
     vẽ lại;
   - DPAD_CENTER: tạo `MotionEvent ACTION_DOWN` rồi `ACTION_UP` tại toạ độ con
     trỏ, gửi vào `decorView` (không gửi vào overlay để tránh đệ quy);
   - BACK: để callback gốc xử lý bình thường.
4. **Ký & cài**: zipalign → apksigner (v1+v2) → `adb install -r`. Dữ liệu app sẽ
   bị xoá khi thay chữ ký; đăng nhập lại bằng tài khoản đã có.
5. **Kiểm tra**: tháy icon/banner trong launcher TV; app mở ngang toàn màn hình;
   con trỏ hiện và di được; bấm OK vào card camera mở được live view; nút PTZ
   trong live view bấm được bằng con trỏ.
6. **Rollback**: `adb uninstall com.kbvision.android.kbone` rồi cài lại file
   `KBONE.apk` gốc, đăng nhập lại.

## Rủi ro đã biết

- Một số view tùy biến của React Native có thể không nhận cú chạm tổng hợp;
  nếu xảy ra, sẽ thử lại bằng cách gửi `dispatchGesture` qua AccessibilityService
  (trở thành biến thể của A, không đổi mục tiêu).
- `Window.Callback` proxy có thể bị hidden-API chặn trên Android 11; nếu vậy
  thêm `android:debuggable` tạm để thử, rồi bỏ trước khi phát hành.
- Ép ngang có thể làm lệch layout dọc; đây là đánh đổi đã chấp nhận.

## Câu hỏi của reviewer và cách xử lý

1. **Đăng nhập sau khi đổi chữ ký (mất dữ liệu app)**: khi một `EditText` đang
   focus, proxy `Window.Callback` phải **ủy lại mọi phím cho callback gốc** để
   bàn phím trên TV hoạt động; con trỏ ảo tạm dừng trong lúc nhập text. Lần đầu
   mình tự đăng nhập bằng adb với tài khoản đã có, rồi mới test các thao tác
   bằng con trỏ. (Quyết định của người viết.)
2. **Ngoài cú chạm**: con trỏ ảo cần thêm (a) tự cuộn khi dừng ở mép màn hình,
   (b) long-press DPAD_CENTER rồi dịch DPAD để kéo (drag), dùng cho danh sách
   dài, thanh PTZ và timeline playback. (Quyết định của người viết.)
3. **Camera online**: đã kiểm chứng ngày 2026-11-28 — app đăng nhập thành công,
   "Front Door" có chấm xanh, mở live view thấy hình ảnh ~134 KB/s. Tuy nhiên
   kế hoạch vẫn thêm bước **preflight**: ping `192.168.1.136` + kiểm tra app
   đăng nhập trước khi test giao diện.
4. **Đường dẫn build**: bản decode ở `/run/media/vomc/Local Disk/kbone-tools/kbone_dec`,
   khoá ký ở `/run/media/vomc/Local Disk/kbone-tools/kbone-debug.jks` — đều đã
   tồn tại và dùng được trong các lần đóng gói trước. File gốc giữ tại
   `/home/vomc/Downloads/kbone-analysis/KBONE.apk`.

## Phần để lại cho người viết kế hoạch

Chia thành các bước: decode/manifest → smali overlay → build/ký/cài → verify;
mỗi bước có lệnh kiểm chứng cụ thể và điểm dừng nếu rủi ro xảy ra.

## Bổ sung theo yêu cầu trong lúc triển khai (2026-11-28)

Người dùng muốn con trỏ **mượt hơn, bước đi lớn hơn**, và **khi kéo xuống mép dưới
thì màn hình cuộn xuống**. Quyết định của người viết:
- Bước DPAD: 120px/lần (thay vì 40px).
- Chuyển động: mục tiêu `sTargetX/Y` + vòng lặp nội suy 16ms (0.35 mỗi khung)
  → trượt mượt, không giật từng bước.
- Khi con trỏ chạm mép dưới (`y >= screenH - 140`), mỗi DPAD_DOWN phát một cú
  vuốt lên (ACTION_DOWN → 8×ACTION_MOVE → ACTION_UP) để cuộn nội dung xuống.
- Vị trí ban đầu của con trỏ ở giữa màn hình.
- Onboarding (Splash/PermissionGuide/ModifyCountry/UserLogin) giữ **portrait**
  vì ép ngang làm cắt nút "Chấp nhận" và làm SDK chưa khởi tạo gây trống danh
  sách quốc gia; phần app chính (MainActivity...) vẫn sensorLandscape.

- Tự cuộn hai chiều: DPAD_DOWN ở mép dưới → vuốt lên (nội dung xuống);
  DPAD_UP ở mép trên → vuốt xuống (nội dung lên). Đã test trên màn hình profile.

## Quyết định cuối cùng

- Không còn màn hình dọc: mọi activity để `sensorLandscape` (kể cả onboarding).
- Dialog điều khoản bị bỏ qua trong smali (`SplashActivity.R4()` gọi trực tiếp
  callback chấp nhận) vì Material dialog ép content params, không thể đẩy nút
  vào màn hình bằng layout hay hook. Đây là bản vá dùng cá nhân.
- Home: item camera `fill_parent`; màn hình chủ full-screen 16:9.
- Live view: `LCVideoView` bị ép `MATCH_PARENT` → video full 1920×1080.
- Con trỏ ảo: bước 120px + nội suy 16ms; DPAD_CENTER chạm; long-press kéo
  (có ACTION_MOVE mỗi khung); chạm mép trên/dưới tự cuộn hai chiều.
- Callback theo từng Activity (sửa lỗi mất chạm sau khi BACK).

## Sửa lần cuối theo source (REA)

- `DeviceSmallItem.setLayoutParam()` là chỗ tính kích thước thẻ camera:
  `width=(screenW-20dp)/2`, `height=width*9/16`. Sửa smali thành `MATCH_PARENT`.
- Ẩn header (`device_home_fragment.xml`: thanh công cụ + vùng cảnh/"Tất cả")
  và thanh tab dưới (`activity_main.xml`) để item có toàn màn hình.
- Bỏ hook đoán `expandHomePreview` trong TvMouse; giữ lại con trỏ ảo,
  live view full màn, dialog bypass, auto-scroll 2 chiều.
- APK cuối: `KBONE-tv-mouse10.apk`.

- Icon TV: ảnh do người dùng cung cấp thay cho `icon.png` (mọi density) và
  `tv_banner.png` 320×180.
- Ảnh camera dùng `fitCenter` thay vì `centerCrop` để không bị cắt khi tỉ lệ
  khác 16:9 (trên TV 16:9 thì nhìn gần như đầy khung).
- APK cuối: `KBONE-tv-mouse11.apk`.
