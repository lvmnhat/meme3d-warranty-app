# Meme3D Warranty – app Android

Vỏ app Android (Capacitor) của **Meme3D Warranty Portal**. Giao diện và dữ liệu tải từ
https://portal.meme3d.com/, nên **sửa Portal là app đổi ngay**, không cần cập nhật app.
Repo này chỉ chứa phần vỏ app: không có code Portal, không có khoá hay mật khẩu.

## App làm được gì

- Mở Portal toàn màn hình, thanh trạng thái đổi màu theo theme của Portal.
- Nút Back lùi trang trong Portal, hết trang thì đưa app về nền.
- Chụp ảnh / quay video nhận máy, chọn tệp, micro cho cuộc gọi Zalo (hỏi quyền khi cần).
- Tải file (Excel, tệp đính kèm) vào thư mục Download, giữ phiên đăng nhập.
- Link `https://portal.meme3d.com/…` (Zalo, email…) mở thẳng trong app.
- **Thông báo đẩy** (Firebase, dự án `meme3d-warranty`): mọi mục mới trong chuông thông báo của Portal hiện lên
  điện thoại kể cả khi app đã tắt; bấm vào là mở đúng phiếu. App xin quyền thông báo lúc mở lần đầu (Android 13+),
  lấy mã máy rồi đưa vào trang, Portal tự lưu theo tài khoản đang đăng nhập (đăng xuất thì gỡ).
  Máy chủ cần khoá Firebase: Portal › Thiết lập quy trình › Thông báo trên app Android.
  `android/app/google-services.json` chỉ là cấu hình nhận dạng app (không phải khoá bí mật), được để trong repo.
- **Tự báo cập nhật**: mỗi lần mở app (tối đa 30 phút / lần) app đọc
  `releases/latest/download/android.json`, có bản mới thì hiện hộp **Cập nhật / Để sau / Bỏ qua bản này**.

## Cập nhật app

1. Sửa code trong repo này rồi đẩy lên nhánh `main`.
2. GitHub Actions (tab **Actions › Build APK**) tự build, ký và tạo bản phát hành mới
   (tab **Releases**), số phiên bản tự tăng: `2.0.<lần build>`.
3. Điện thoại nhân viên mở app → thấy hộp Cập nhật → bấm là tải và cài đè. Dữ liệu và đăng nhập giữ nguyên.

Muốn phát lại bản mới mà không sửa code, hoặc **bắt buộc** mọi máy cập nhật:
tab **Actions › Build APK › Run workflow**, ghi nội dung bản mới, tick *Bắt buộc*.

Lần đầu cài: tải file `.apk` ở bản mới nhất trong tab **Releases** rồi mở trên điện thoại.

## Thiết lập 1 lần: khoá ký trong GitHub Secrets

Mọi bản APK phải ký cùng một khoá thì mới cài đè được. Vào **Settings › Secrets and variables › Actions ›
New repository secret**, thêm 2 secret:

| Tên | Giá trị |
|---|---|
| `KEYSTORE_BASE64` | nội dung base64 của file `meme3d-warranty.keystore` |
| `KEYSTORE_PASSWORD` | mật khẩu khoá (trong `keystore.properties`) |

Lấy base64 của file khoá trên Windows (PowerShell):

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("meme3d-warranty.keystore")) | Set-Clipboard
```

**Giữ kỹ file khoá + mật khẩu ở nơi an toàn.** Mất khoá thì không cài đè được nữa, mọi người phải gỡ app cũ,
và file `.well-known/assetlinks.json` trên Portal phải đổi theo khoá mới.
SHA-256 của khoá: `E8:B8:A0:86:53:41:67:93:51:55:3B:9B:50:85:D4:AE:C8:D6:D8:04:0F:64:2C:8F:77:8D:57:BA:43:39:FE:EA`

## Build trên máy cá nhân (không bắt buộc)

Cần Node 24+, JDK 21, Android SDK (API 37).

```bash
npm ci
npx cap sync android
cd android
# keystore.properties (KHÔNG đưa lên Git):
#   storeFile=../meme3d-warranty.keystore
#   keystorePassword=<mật khẩu>
./gradlew assembleRelease     # → android/app/build/outputs/apk/release/app-release.apk
```

## Các file chính

- `capacitor.config.json` – địa chỉ Portal (`server.url`), tên app, mã gói `com.meme3d.warranty`.
- `android/app/src/main/java/com/meme3d/warranty/MainActivity.java` – thanh trạng thái, Back, tải file.
- `android/app/src/main/java/com/meme3d/warranty/Updater.java` – tự kiểm tra và cài bản mới.
- `android/app/src/main/AndroidManifest.xml` – quyền (camera, micro, cài cập nhật), mở link Portal trong app.
- `android/app/google-services.json` – cấu hình Firebase của app (dự án meme3d-warranty).
- `www/index.html` – trang báo khi không kết nối được Portal.
- `.github/workflows/android.yml` – tự build + phát hành.
