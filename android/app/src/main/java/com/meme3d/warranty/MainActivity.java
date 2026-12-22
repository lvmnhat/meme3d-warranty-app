package com.meme3d.warranty;

import android.Manifest;
import android.app.DownloadManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.URLUtil;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.getcapacitor.BridgeActivity;
import com.getcapacitor.WebViewListener;
import com.google.firebase.messaging.FirebaseMessaging;

/**
 * Vỏ app Meme3D Warranty: giao diện tải từ https://portal.meme3d.com/.
 * - Chừa chỗ thanh trạng thái (tô theo màu theme của Portal) + bàn phím.
 * - Nút Back = lùi trang trong Portal, hết trang mới thoát.
 * - Tải file (Excel, tệp đính kèm…) bằng trình tải của Android, giữ phiên đăng nhập.
 * - Tự kiểm tra bản mới (Updater).
 * - Thông báo đẩy (Firebase): lấy mã máy → đưa vào trang (window.M3_FCM + sự kiện 'm3fcm'),
 *   trang Portal tự gửi về máy chủ (assets/js/crm-notify.js). Bấm thông báo → mở đúng trang (data "url").
 */
public class MainActivity extends BridgeActivity {

    private static final String PORTAL = "https://portal.meme3d.com";

    private View statusBg;
    private Updater updater;
    private String fcmToken;
    private ActivityResultLauncher<String> notifPerm;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        notifPerm = registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> {});
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setupInsets();
        setupBack();
        setupDownloads();
        setupPageHooks();
        setupPush();
        updater = new Updater(this);
        openFromNotification(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        openFromNotification(intent);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (updater != null) updater.onResume();
    }

    @Override
    public void onPause() {
        super.onPause();
        CookieManager.getInstance().flush(); // giữ đăng nhập khi app bị tắt
    }

    @Override
    public void onDestroy() {
        if (updater != null) updater.onDestroy();
        super.onDestroy();
    }

    // ---- Thanh trạng thái + bàn phím ----
    // CHỈ chỗ này chừa chỗ cho bàn phím. Plugin SystemBars có sẵn trong Capacitor cũng làm việc đó, để cả hai thì bị
    // trừ 2 lần → khoảng trắng trên bàn phím. Vì vậy capacitor.config.json đặt SystemBars.insetsHandling = "disable".
    private void setupInsets() {
        FrameLayout content = findViewById(android.R.id.content);
        content.setBackgroundColor(Color.WHITE);
        statusBg = new View(this);
        statusBg.setBackgroundColor(Color.parseColor("#F26A21"));
        content.addView(statusBg, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0));

        WindowInsetsControllerCompat ctl = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        ctl.setAppearanceLightStatusBars(false);   // chữ / icon trắng trên nền cam
        ctl.setAppearanceLightNavigationBars(true); // icon tối trên nền trắng

        final View web = getBridge().getWebView();
        ViewCompat.setOnApplyWindowInsetsListener(content, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            ViewGroup.LayoutParams lp = statusBg.getLayoutParams();
            lp.height = bars.top;
            statusBg.setLayoutParams(lp);
            ViewGroup.MarginLayoutParams wl = (ViewGroup.MarginLayoutParams) web.getLayoutParams();
            wl.topMargin = bars.top;
            wl.bottomMargin = Math.max(bars.bottom, ime.bottom);
            wl.leftMargin = bars.left;
            wl.rightMargin = bars.right;
            web.setLayoutParams(wl);
            return WindowInsetsCompat.CONSUMED;
        });
    }

    // ---- Nút Back ----
    private void setupBack() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                WebView w = getBridge().getWebView();
                if (w.canGoBack()) w.goBack();
                else moveTaskToBack(true); // giữ app chạy nền như app thường
            }
        });
    }

    // ---- Tải file ----
    private void setupDownloads() {
        getBridge().getWebView().setDownloadListener((url, userAgent, contentDisposition, mimeType, length) -> {
            if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) {
                Toast.makeText(this, "Không tải được tệp này trong app", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                String name = URLUtil.guessFileName(url, contentDisposition, mimeType);
                DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null) r.addRequestHeader("Cookie", cookie);
                r.addRequestHeader("User-Agent", userAgent);
                r.setMimeType(mimeType);
                r.setTitle(name);
                r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                ((DownloadManager) getSystemService(DOWNLOAD_SERVICE)).enqueue(r);
                Toast.makeText(this, "Đang tải: " + name, Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "Lỗi tải tệp: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    // ---- Mỗi lần trang Portal tải xong: màu thanh trạng thái theo theme (meta theme-color) + đưa mã máy thông báo vào trang ----
    private void setupPageHooks() {
        getBridge().addWebViewListener(new WebViewListener() {
            @Override
            public void onPageLoaded(WebView webView) {
                webView.evaluateJavascript(
                    "(function(){var m=document.querySelector('meta[name=theme-color]');return m?m.content:'';})()",
                    v -> {
                        if (v == null) return;
                        String c = v.replace("\"", "").trim();
                        if (c.matches("#[0-9a-fA-F]{6}")) {
                            try { statusBg.setBackgroundColor(Color.parseColor(c)); } catch (Exception ignored) {}
                        }
                    });
                injectToken();
            }
        });
    }

    // ---- Thông báo đẩy ----
    private void setupPush() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel("portal", "Thông báo Portal", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Phiếu, ticket, tin Zalo, yêu cầu… mới trong chuông thông báo của Portal");
            getSystemService(NotificationManager.class).createNotificationChannel(ch);
        }
        if (Build.VERSION.SDK_INT >= 33
            && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS);
        }
        try {
            FirebaseMessaging.getInstance().getToken().addOnSuccessListener(t -> {
                fcmToken = t;
                injectToken();
            });
        } catch (Exception ignored) { }
    }

    private void injectToken() {
        final String t = fcmToken;
        if (t == null || !t.matches("[A-Za-z0-9_:\\-]+")) return;
        runOnUiThread(() -> {
            WebView w = getBridge().getWebView();
            String url = w.getUrl();
            if (url == null || !url.startsWith(PORTAL)) return;
            w.evaluateJavascript("(function(t){window.M3_FCM=t;document.dispatchEvent(new CustomEvent('m3fcm',{detail:t}));})('" + t + "')", null);
        });
    }

    /** Bấm vào thông báo: Firebase mở app kèm data "url" (đường dẫn trong Portal, vd /?view=warranty&t=5) */
    private void openFromNotification(Intent i) {
        if (i == null || i.getExtras() == null) return;
        String u = i.getStringExtra("url");
        if (u == null || u.isEmpty() || !u.startsWith("/") || u.startsWith("//")) return;
        i.removeExtra("url");
        final String target = PORTAL + u;
        getBridge().getWebView().post(() -> getBridge().getWebView().loadUrl(target));
    }
}
