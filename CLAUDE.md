# Meme3D Warranty – app Android (Capacitor)

Vỏ app Android của Meme3D Warranty Portal (repo Portal riêng tư: lvmnhat/meme3d-portal – đọc CLAUDE.md ở đó, mục "App điện thoại").
Người dùng là chủ shop / quản lý kỹ thuật, nói tiếng Việt, không phải lập trình viên → **trả lời bằng tiếng Việt**, câu ngắn, dễ hiểu.

## Nguyên tắc
- Repo này CÔNG KHAI: KHÔNG BAO GIỜ đưa lên khoá ký (*.keystore), mật khẩu, keystore.properties, khoá Firebase "tài khoản dịch vụ", token, dữ liệu khách. `android/app/google-services.json` được phép (chỉ là cấu hình nhận dạng app).
- Giao diện + chức năng nằm ở Portal (tải từ https://portal.meme3d.com). Chỉ sửa repo này khi cần tính năng của điện thoại (thông báo, camera, tải file, cuộc gọi…). Việc gì làm được bằng web thì sửa ở Portal.
- Đẩy lên `main` = phát hành ngay cho mọi nhân viên (GitHub Actions build + app tự báo cập nhật). Chỉ đẩy khi người dùng đồng ý. **Dòng đầu commit = nội dung hộp "Có bản cập nhật mới"** → viết tiếng Việt cho nhân viên đọc hiểu.
- Không làm hỏng việc cài đè: giữ nguyên mã gói `com.meme3d.warranty` và khoá ký (alias meme3d, SHA-256 E8:B8:A0:86:53:41:67:93:51:55:3B:9B:50:85:D4:AE:C8:D6:D8:04:0F:64:2C:8F:77:8D:57:BA:43:39:FE:EA). versionCode phải luôn tăng (CI đặt = số lần build × 100).

## Cấu trúc
- `capacitor.config.json`: server.url = Portal, appendUserAgent `Meme3DApp/3` (Portal nhận biết đang chạy trong app; số này lưu ở push_subs.appv, từ 3 = có màn hình gọi đến → Portal gửi tin cuộc gọi kiểu chỉ có data; đổi khả năng nhận tin của app thì tăng số), errorPath www/index.html (trang báo mất mạng).
- `android/app/src/main/java/com/meme3d/warranty/MainActivity.java`: edge-to-edge + chừa chỗ thanh trạng thái (tô theo meta theme-color của Portal) và bàn phím; Back = lùi trang, hết trang thì về nền; tải file bằng DownloadManager kèm cookie đăng nhập; thông báo đẩy (kênh 'portal', xin POST_NOTIFICATIONS Android 13+, lấy mã FCM → đưa vào trang bằng window.M3_FCM + sự kiện 'm3fcm', Portal tự lưu); bấm thông báo → mở PORTAL + extra "url".
- **Khách gọi Zalo (24/12/2026):** Portal gửi FCM chỉ có data, type = "call" (care_call_data trong app/data/wtycare.php của Portal) → `PushService` → `CallService` (dịch vụ shortService: thông báo gọi đến + full-screen intent, chuông / rung, 2 giây hỏi `?zring=` 1 lần, hết đổ chuông thì tự tắt; phím âm lượng = tắt chuông) → `IncomingCallActivity` (màn hình gọi khi khoá máy). Đang mở app (`MainActivity.visible`) thì không hiện, ringcall.js của Portal lo. `ZaloCall` = dữ liệu 1 cuộc gọi, tin lặp cùng mã cuộc gọi bị bỏ.
  - Bấm Nghe → MainActivity nhận extra "m3call" → che trang (`cover`) → đặt window.M3_ANSWER + sự kiện 'm3answer' → ringcall.js tự nghe → trang báo lại bằng `M3App.call('ring' | 'on' | 'end')`. Đang khoá máy: hiện đè lên màn hình khoá (`overLock`), trang ẩn nút đi vào Portal (html.m3-lock), hết cuộc gọi thì trả về màn hình khoá – KHÔNG để lộ trang Portal khi chưa mở khoá.
  - `TalkService` (dịch vụ microphone) giữ micro khi tắt màn hình / sang app khác. `CallSetup` xin quyền micro, thông báo, toàn màn hình (Android 14+), chỉ khi trang gọi `M3App.ready()` (kỹ thuật có nhận cuộc gọi).
  - `CallAudio`: loa trong (mặc định) / loa ngoài / tai nghe, tắt màn hình khi áp tai (PROXIMITY_SCREEN_OFF_WAKE_LOCK, chỉ khi loa trong). WebView luôn phát USAGE_MEDIA nên không ra loa trong được: loa trong / tai nghe thì trang gửi PCM qua M3App.pcm() → AudioTrack kiểu cuộc gọi; loa ngoài thì trang tự phát.
  - Bản thử cài song song: `gradlew assembleThu` (mã gói com.meme3d.warranty.thu, tên "Meme3D THỬ", ký khoá debug, không tự hỏi cập nhật). Thử với trang giả: PORTAL_URL=http://localhost:<cổng> + adb reverse (localhost mới dùng được micro); giả tin FCM trên máy ảo có root: am broadcast com.google.android.c2dm.intent.RECEIVE tới FirebaseInstanceIdReceiver.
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
- 24/12/2026: màn hình khách gọi Zalo. Đã thử trên máy ảo Android 14 với trang giả (khoá máy, app đã đóng, từ chối, nghe, tắt màn hình, khách cúp). Người dùng đã thử trên điện thoại thật với cuộc gọi Zalo thật: OK. Loa trong / loa ngoài + áp tai cũng đã thử trên điện thoại thật: OK. Phát hành 24/12/2026.

