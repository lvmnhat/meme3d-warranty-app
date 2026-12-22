# Meme3D Warranty – app Android (Capacitor)

Vỏ app Android của Meme3D Warranty Portal (repo Portal riêng tư: lvmnhat/meme3d-portal – đọc CLAUDE.md ở đó, mục "App điện thoại").
Người dùng là chủ shop / quản lý kỹ thuật, nói tiếng Việt, không phải lập trình viên → **trả lời bằng tiếng Việt**, câu ngắn, dễ hiểu.

## Nguyên tắc
- Repo này CÔNG KHAI: KHÔNG BAO GIỜ đưa lên khoá ký (*.keystore), mật khẩu, keystore.properties, khoá Firebase "tài khoản dịch vụ", token, dữ liệu khách. `android/app/google-services.json` được phép (chỉ là cấu hình nhận dạng app).
- Giao diện + chức năng nằm ở Portal (tải từ https://portal.meme3d.com). Chỉ sửa repo này khi cần tính năng của điện thoại (thông báo, camera, tải file, cuộc gọi…). Việc gì làm được bằng web thì sửa ở Portal.
- Đẩy lên `main` = phát hành ngay cho mọi nhân viên (GitHub Actions build + app tự báo cập nhật). Chỉ đẩy khi người dùng đồng ý. **Dòng đầu commit = nội dung hộp "Có bản cập nhật mới"** → viết tiếng Việt cho nhân viên đọc hiểu.
- Không làm hỏng việc cài đè: giữ nguyên mã gói `com.meme3d.warranty` và khoá ký (alias meme3d, SHA-256 E8:B8:A0:86:53:41:67:93:51:55:3B:9B:50:85:D4:AE:C8:D6:D8:04:0F:64:2C:8F:77:8D:57:BA:43:39:FE:EA). versionCode phải luôn tăng (CI đặt = số lần build × 100).

## Cấu trúc
- `capacitor.config.json`: server.url = Portal, appendUserAgent `Meme3DApp/2` (Portal nhận biết đang chạy trong app), errorPath www/index.html (trang báo mất mạng).
- `android/app/src/main/java/com/meme3d/warranty/MainActivity.java`: edge-to-edge + chừa chỗ thanh trạng thái (tô theo meta theme-color của Portal) và bàn phím; Back = lùi trang, hết trang thì về nền; tải file bằng DownloadManager kèm cookie đăng nhập; thông báo đẩy (kênh 'portal', xin POST_NOTIFICATIONS Android 13+, lấy mã FCM → đưa vào trang bằng window.M3_FCM + sự kiện 'm3fcm', Portal tự lưu); bấm thông báo → mở PORTAL + extra "url".
- `Updater.java`: đọc R.string.update_url (= releases/latest/download/android.json) tối đa 30 phút / lần → hộp Cập nhật / Để sau / Bỏ qua bản này (minVersionCode > bản đang cài = bắt buộc) → DownloadManager → trình cài đặt (xin "cài từ nguồn này" nếu cần).
- `AndroidManifest.xml`: quyền INTERNET, CAMERA, RECORD_AUDIO, MODIFY_AUDIO_SETTINGS, POST_NOTIFICATIONS, REQUEST_INSTALL_PACKAGES; App Link https://portal.meme3d.com (autoVerify – cần .well-known/assetlinks.json trên Portal, đã có); meta-data Firebase (kênh portal, icon ic_stat_notify, màu notify_color #F26A21).
- `android/app/build.gradle`: versionCode / versionName / UPDATE_URL từ biến môi trường (CI), ký bằng KEYSTORE_FILE + KEYSTORE_PASSWORD (CI) hoặc android/keystore.properties (máy cá nhân, không đưa lên Git); Firebase BoM 35.3.0 + firebase-messaging.
- `.github/workflows/android.yml`: build + ký + gh release (APK + android.json). Secrets: KEYSTORE_BASE64, KEYSTORE_PASSWORD (đã thêm 20/12/2026).
- Icon / màn hình khởi động lấy từ logo Portal (assets/img/app/app-icon-512.png): mipmap-*, drawable/splash.xml + splash_logo.png, drawable-*/ic_stat_notify.png (trắng trên nền trong suốt).

## Build trên máy cá nhân
Node 24+, JDK 21, Android SDK API 37: `npm ci && npx cap sync android && cd android && ./gradlew assembleRelease`. Sửa capacitor.config.json hoặc thêm plugin thì phải `npx cap sync android`. Kiểm: apksigner verify --print-certs (đúng SHA-256 ở trên), aapt2 dump badging.

## Lịch sử
- 20/12/2026 (phiên Claude trên cloud): 2.0.0 (build tay để thử), 2.0.1 (bản đầu từ GitHub), 2.0.2 (đổi công cụ build), 2.0.3 (thông báo đẩy Firebase). Trước đó là bản TWA 1.0.0 (Chrome) cùng mã gói + khoá – đã thay bằng Capacitor.
- 22/12/2026: bấm ô nhập hiện khoảng trắng cao bằng bàn phím – SystemBars (có sẵn trong Capacitor 9) và setupInsets() cùng chừa chỗ bàn phím. Sửa: SystemBars.insetsHandling = "disable" (KHÔNG bật lại), thêm windowSoftInputMode adjustResize.
- CHƯA thử trên điện thoại thật / LDPlayer (môi trường cloud không có máy giả lập). Cần người dùng thử: hộp cập nhật 2.0.0 → 2.0.3, đăng nhập, Back, chụp ảnh, tải file, màu thanh trạng thái, thông báo (sau khi Portal 3.202.0 lên máy chủ + nạp khoá Firebase).
- Có thể làm sau: màn hình cuộc gọi Zalo đến kiểu app gọi điện (đổ chuông khi khoá máy, loa trong, tắt màn hình khi áp tai).
