# KBONE (com.kbvision.android.kbone) — Kết quả phân tích

Ngày: 2026-11-26
APK: `KBONE.apk` — SHA-256 `f9ab36b655b68febd67da1ffe775b88181bc5b4a7bb491c360562230c194d19c`
Nguồn: https://kbvisiongroup.com/software/KBONE.apk (chính chủ KBVISION)

---

## 1. Nhận dạng gói

| Trường | Giá trị |
|---|---|
| package | `com.kbvision.android.kbone` |
| versionName / Code | 3.0.11 / 400109 |
| minSdk / targetSdk | 21 / 30 (Android 11) |
| Kích thước | 110 MB |
| DEX | 8 file, ~34 MB, **19.418 class** |
| Activity | 271 (251 khoá portrait) |
| ABI native | `arm64-v8a`, `armeabi-v7a` (không có x86) |
| Application class | `com.mm.android.easy4ip.app.Easy4ipApplication` |

**Bản chất:** đây là app **Imou Life / Lechange (Dahua) white-label**. Toàn bộ code
nằm trong `com.mm.android.*`, `com.lechange.*`, `com.hsview.*`; chỉ có class `R`
mang tên KBVISION. Không có `LEANBACK_LAUNCHER`, mọi màn hình thiết kế cho cảm ứng.

Thư viện native: `libnetsdk.so`, `libjninetsdk.so`, `libCommonSDK.so`,
`libconfigsdk.so`, `libEasy4IpComponent.so`, `libHsviewClient.so`,
`libnetsdk.so` (Dahua P2P / streaming SDK, đóng).

## 2. Thử nghiệm trên TV Xiaomi A43 Pro (MiTV-MOOR2, Android 11, armeabi-v7a)

- Cài đặt: **thành công** (`adb install -r -g`).
- Chạy: hiển thị **cửa sổ dọc 9:16** giữa màn hình 1920×1080, nội dung bị cắt.
- Điều hướng remote: focus kẹt ở `ScrollView`, DPAD_LEFT/RIGHT không di chuyển.
- Kết luận: **chạy được nhưng không dùng được** trên TV. Vá manifest chỉ sửa được
  vỏ ngoài, không sửa được 251 layout cảm ứng.

## 3. Hạ tầng cloud (giải mã từ `res/raw/oem_config_server.xml`)

| Mục | Giá trị |
|---|---|
| entry_server | `app-v2.easy4ipcloud.com` : 80 / **443** |
| P2P server | `www.easy4ipcloud.com` : **8800** |
| push server | `das.easy4ipcloud.com` : 15900 (Android) |
| share server | `share.easy4ipcloud.com` : 443 |
| report | `logreport-v2.easy4ipcloud.com` |
| trace report | `tracelogreport-v2.easy4ipcloud.com` |
| reset password | `mobileapi.dahuasecurity.com` |
| app_id | `Kbvisionphone9506` |
| project_id | `Kbvision001` |
| AK | `86f2289b501c4b01be114c6710b78375` |
| SK | `a2cd8e3ef21c4945aa1b6e3d8dbde61a` |
| protocol | `V7.0.3`, https_enable `true` |

Môi trường khác: `app-dev-v2.easy4ipcloud.com`, `app-testing-sz-v2.easy4ipcloud.com`.

## 4. Thuật toán mã hoá config OEM (đã dựng lại, chạy được)

`com.mm.android.oemconfigmodule.e.a`:

```
prefix "DHMOBILE" (8 byte) bị bỏ
ciphertext = hex-decode phần còn lại
password   = "118-39-98-17-78-97-28-61-29-22-32-122-85-116-120-1"
salt       = "GHIJKLMNOPQRSTUV"
key        = PBKDF2WithHmacSHA1(password, salt, 1000 vòng, 256 bit)
ivSeed     = packageName[0:8] + versionName[0:8]   (16 byte, zero-pad)
iv         = SHA1( saltBytes || ivSeed )[0:16]
AES/CBC/PKCS5Padding
```

Script: `tools/decrypt_oem.py`. Đã giải mã thành công 5 file `oem_config_*.xml`
(kết quả: `raw/*.plain.xml`).

## 5. Giao thức API

### 5.1 Civil API (cổ điển, `x-hs-*`)

- URL: `https://app-v2.easy4ipcloud.com/<method>` (vd. `/civil.user.UserLogin`)
- Body: `{"clientType","clientMac","clientPushId","clientVersion","clientTimezone","project","method","data"}`
- Header: `x-hs-apiver`, `x-hs-client-ua`, `x-hs-username`, `x-hs-signature`,
  `x-hs-contentmd5`, `x-hs-nonce`, `x-hs-date`

Chuỗi ký (`HttpHsSignature.sign`):

```
POST\n{uri}\n
x-hs-apiver:{ver}\n
[x-hs-client-ua:{b64}\n]
x-hs-contentmd5:{md5hex(body)}\n
x-hs-date:{RFC1123}\n
x-hs-nonce:{32 random}\n
x-hs-username:{user}\n
→ signature = base64(HMAC-SHA1(chuỗi trên, key = md5hex(password)))
```

### 5.2 SaaS API (`x-pcs-*`)

- Header: `Content-MD5` (base64), `x-pcs-username`, `x-pcs-apiver` (=svnRev),
  `x-pcs-nonce`, `x-pcs-date`, `x-pcs-session-id`, `x-pcs-client-ua`,
  `x-pcs-signature` = base64(HMAC-**SHA256**(canonical, SK))
- Canonical: `POST\n{uri}\n{contentMd5}\n{contentType}\n` + các header `x-pcs-*` theo thứ tự alphabet.

### 5.3 WSSE (bắt buộc ở gateway)

Gateway trả `{"Result":400,"Msg":"No WSSE MSG"}` nếu thiếu header:

```
X-WSSE: UsernameToken Username="%s", PasswordDigest="%s", Nonce="%s", Created="%s"
PasswordDigest = base64( SHA1( nonce_raw + created + password ) )
Nonce          = base64(16 byte random)
Created        = "yyyy-MM-ddTHH:mm:ssZ" (ISO-8601; có mili-giây bị từ chối)
```

Đã xác nhận: gửi đúng định dạng → server trả `40005 Token expired` (thay vì `400 No WSSE MSG`).
Chuỗi này nằm trong `libEasy4IpComponent.so` / `libWifiCheck.so`.

### 5.4 Luồng đăng nhập (từ DEX)

`com.hsview.client.api.civil.user.UserLogin` → method `civil.user.UserLogin`,
data chỉ gồm `{appId, clientName}` — **mật khẩu không nằm trong body**, nó là
khoá ký HMAC (`setAuth` lưu `md5hex(password)`).

API liên quan đã xác định:
`civil.user.GetAccessToken`, `civil.user.ValidateAccessToken`,
`civil.auth.VerifyAccessToken`, `civil.user.GetUserInfo`, `civil.user.GetToken`,
`civil.user.UserLogout`, `civil.user.GetLoginInfo`.

Luồng stream/playback có sẵn trong SDK:
`GetRealTransferStreamUrl`, `GetRealTransferStream`, `GetPlaybackTransferStreamUrlByTime`,
`GetPlaybackTransferStreamUrlByFile`, `GetTalkTransferStreamUrl`, `GenerateRecordUrlById`.
→ Đây là đường **cloud proxy stream** (không cần P2P), dùng được cho app TV.

Endpoint cấu hình thiết bị: 212 path dạng `/device/...` (PTZ: `/device/ptz/step/move`,
`/device/ptz/location/config|query`).

## 6. Trạng thái & điểm chặn

Đã xong:
- Nhận dạng, manifest, native libs, giải mã config, thuật toán ký 3 loại, danh sách API.

Đang chặn:
- Cần **1 tài khoản KBONE thật** để xác thực chuỗi login (gateway trả
  `Token expired` với tài khoản không tồn tại).
- Bắt traffic trên TV thất bại: app dùng `HttpURLConnection` qua native SDK,
  không đi qua proxy hệ thống; TV không root nên không cài CA/không chạy frida-server.

## 7. Hướng triển khai

1. **Xác thực API** bằng script Python với tài khoản thật (file `.env`, không gửi vào chat).
2. Chạy được chuỗi: login → device list → get stream URL → mở RTSP/FLV.
3. Đóng gói thành app Android TV (Kotlin + Media3) cho Xiaomi A43 Pro.
4. Fallback đã kiểm chứng: camera `192.168.1.136` mở RTSP (Digest) + cổng Dahua 37777,
   nên bản TV có thể chạy LAN trực tiếp nếu cloud bị chặn.

## 8. Ghi chú pháp lý

- Không sao chép code/asset/icon/thương hiệu KBONE vào sản phẩm mới.
- Việc dùng AK/SK và API cloud của KBVISION cho client tự viết có thể vi phạm
  điều khoản dịch vụ; chỉ dùng cho mục đích cá nhân, trên thiết bị của chính bạn.
- APK đã cài trên TV; gỡ bằng `adb uninstall com.kbvision.android.kbone` nếu cần.

---

## 9. Kết quả bổ sung (đã đăng nhập thật bằng tài khoản của người dùng)

Đăng nhập vào app trên TV **thành công**. Bật log OEM (`log_enable=true`, mã hoá lại
bằng script `tools/encrypt_oem.py`) và đọc logcat cho thấy:

```
proxy_log: svrAddr: 165.154.54.147, svrPort: 8800
           username: LeChange\Kbvision001\phone\Kbvisionphone9506\<vqs-token>
           clienType: Client/Imou_Android
proxy_log: LoginVQS begin, username[<vqs-token>], passwd[<vqs-password>]
proxy_log: device info request[...] return resp_code[404]
proxy_log: P2PLinkThroughTcpRelay state[1] resp code:[403, Forbidden]
proxy_log: server error [404 Not Found] ... device is offline
proxy_log: All Link failed!
```

→ Kết luận quan trọng: **thiết bị "Front Door" (deviceId `6B02BE4PAJ923CB`) bị offline
trên hạ tầng P2P của cloud**, không phải lỗi đăng nhập hay lỗi mạng TV. Dù clone được
API cloud thì stream cũng không lấy được khi thiết bị offline.

### Thử Frida trên TV

- Đã đóng gói gadget (`frida-gadget-17.27.6-android-arm.so`) vào APK, ký lại,
  cài và chạy được (`frida-ps` thấy tiến trình `Gadget`).
- **Không dùng được**: SELinux từ chối `execmod` trên linker / `ioctl` trên
  `/proc/<pid>/maps` → tiến trình bị chết ngay khi `Interceptor.attach` (Frida
  không patch được code trong ngữ cảnh `untrusted_app`). TV không root.
- Phương án MITM qua proxy hệ thống cũng thất bại: SDK dùng **libcurl native**
  trong `libHsviewClient.so`, không đi qua proxy Android.

### Xác nhận WSSE

Gateway `app-v2.easy4ipcloud.com` trả `400 No WSSE MSG` nếu thiếu header
`X-WSSE: UsernameToken Username="...", PasswordDigest="...", Nonce="...", Created="..."`.
Mọi tổ hợp digest/username/password đã thử (kể cả token P2P thật) đều trả
`40005 Token expired` → WSSE là token do một bước bootstrap khác cấp, chưa tái dựng được.

### RTSP LAN

`admin` + mật khẩu KBONE (`a12345678`) **không** mở được RTSP camera
(`401 Unauthorized`) → cần mật khẩu admin cục bộ của camera (khác mật khẩu app).

### Trạng thái TV sau phân tích

- Đã cài lại **APK gốc** `KBONE.apk` (bản chính thức, không gadget/log).
- `http_proxy = null`, screensaver bật lại, stay-awake tắt.
- Vẫn cần đăng nhập lại trên TV nếu bạn dùng app (dữ liệu app đã bị xoá khi cài lại).

