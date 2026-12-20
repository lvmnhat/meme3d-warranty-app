package com.meme3d.warranty;

import android.app.DownloadManager;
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
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.getcapacitor.BridgeActivity;
import com.getcapacitor.WebViewListener;

/**
 * Vỏ app Meme3D Warranty: giao diện tải từ https://portal.meme3d.com/.
 * - Chừa chỗ thanh trạng thái (tô theo màu theme của Portal) + bàn phím.
 * - Nút Back = lùi trang trong Portal, hết trang mới thoát.
 * - Tải file (Excel, tệp đính kèm…) bằng trình tải của Android, giữ phiên đăng nhập.
 * - Tự kiểm tra bản mới (Updater).
 */
public class MainActivity extends BridgeActivity {

    private View statusBg;
    private Updater updater;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setupInsets();
        setupBack();
        setupDownloads();
        setupThemeColor();
        updater = new Updater(this);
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

    // ---- Màu thanh trạng thái theo theme của Portal (meta theme-color) ----
    private void setupThemeColor() {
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
            }
        });
    }
}
