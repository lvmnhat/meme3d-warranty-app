package com.meme3d.warranty;

import android.Manifest;
import android.app.DownloadManager;
import android.app.KeyguardManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.TextView;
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
 * - Khách gọi Zalo: IncomingCallActivity bấm Nghe → mở màn hình này kèm "m3call" → trang Portal tự nghe máy (window.M3_ANSWER,
 *   assets/js/ringcall.js), trang báo lại bằng window.M3App.call('ring' | 'on' | 'end').
 */
public class MainActivity extends BridgeActivity {

    private static final String PORTAL = BuildConfig.PORTAL;

    private View statusBg;
    private Updater updater;
    private String fcmToken;
    private ActivityResultLauncher<String> notifPerm;

    /** App đang hiện trên màn hình → cuộc gọi đến do Portal tự hiện, không cần màn hình gọi riêng */
    static boolean visible;
    private static final Handler H = new Handler(Looper.getMainLooper());
    private ZaloCall answering;      // đang chờ trang Portal nghe cuộc này
    private boolean loaded;          // trang Portal đã tải xong ít nhất 1 lần
    private boolean overLock;        // đang hiện đè lên màn hình khoá để nói chuyện
    private boolean talking;
    private View cover;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        notifPerm = registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> {});
        if (ZaloCall.of(getIntent().getBundleExtra("m3call")) != null) overLock();   // phải đặt trước khi vẽ, không thì phải mở khoá mới thấy
        super.onCreate(savedInstanceState);
        getBridge().getWebView().addJavascriptInterface(new JsApi(), "M3App");
        EdgeToEdge.enable(this);
        setupInsets();
        setupBack();
        setupDownloads();
        setupPageHooks();
        setupPush();
        updater = new Updater(this);
        if (!answer(getIntent())) openFromNotification(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (!answer(intent)) openFromNotification(intent);
    }

    @Override
    public void onResume() {
        super.onResume();
        visible = true;
        if (answering == null && !overLock) cover(null);
        if (updater != null && answering == null && !talking) updater.onResume();
    }

    @Override
    public void onPause() {
        super.onPause();
        visible = false;
        CookieManager.getInstance().flush(); // giữ đăng nhập khi app bị tắt
    }

    @Override
    public void onDestroy() {
        if (updater != null) updater.onDestroy();
        H.removeCallbacksAndMessages(null);
        TalkService.stop(this);
        CallAudio.stop(this);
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
                if (overLock || talking || answering != null) { if (!overLock) moveTaskToBack(true); return; }   // đang gọi: lùi trang là mất cuộc gọi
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
                String u = webView.getUrl();
                loaded = u != null && u.startsWith(PORTAL);
                injectToken();
                if (answering != null) pass(0);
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
        ZaloCall.channels(this);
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

    // ---- Khách gọi Zalo ----

    /** Bấm Nghe ở màn hình / thông báo gọi đến: tắt chuông, che trang bằng màn hình chờ, giao cuộc gọi cho trang Portal */
    private boolean answer(Intent i) {
        ZaloCall c = i == null ? null : ZaloCall.of(i.getBundleExtra("m3call"));
        if (c == null) return false;
        i.removeExtra("m3call");
        if (CallService.now == null || !CallService.now.id().equals(c.id())) {   // bấm trễ, cuộc gọi đã hết
            if (SystemClock.elapsedRealtime() - c.end < 60000) Toast.makeText(this, "Cuộc gọi đã kết thúc", Toast.LENGTH_SHORT).show();
            if (overLock) offLock();
            return true;
        }
        if (getSystemService(KeyguardManager.class).isKeyguardLocked()) overLock(); else overLock = false;
        CallService.stop(this, c.id());
        answering = c;
        cover(c.who() + "\n\nĐang nối cuộc gọi…");
        H.removeCallbacks(late);
        H.postDelayed(late, 25000);
        WebView w = getBridge().getWebView();
        if (!loaded) w.post(() -> w.loadUrl(PORTAL + c.url()));      // app vừa mở: vào thẳng trang của khách
        else if (!overLock) pass(0);                                  // đang mở sẵn: giữ nguyên trang, không mất chữ đang nhập
        else w.evaluateJavascript("!!window.ZaRing", v -> {           // khoá máy + đang ở trang Zalo: trang đó để lộ hội thoại khác
            if (!"true".equals(v)) pass(0);
            else { loaded = false; w.loadUrl(PORTAL + "/"); }
        });
        return true;
    }

    /** Đưa cuộc gọi vào trang. Trang chưa chạy xong thì thử lại tới khi quá giờ (late), gặp trang đăng nhập thì báo ngay. */
    private void pass(int n) {
        final ZaloCall c = answering;
        if (c == null) return;
        String js = "(function(){if(!window.M3_RING)return document.readyState==='complete'&&document.querySelector('input[type=password]')&&!document.getElementById('crmBell')?2:0;"
            + "if(window.M3_GOT!=='" + c.id() + "'){window.M3_GOT='" + c.id() + "';window.M3_ANSWER={call:'" + c.id() + "',lock:" + (overLock ? 1 : 0)
            + "};document.dispatchEvent(new CustomEvent('m3answer'));}return 1;})()";
        getBridge().getWebView().evaluateJavascript(js, v -> {
            if (answering != c || "1".equals(v)) return;
            if ("2".equals(v) && loaded) fail("Chưa nghe được: hãy đăng nhập Portal trong app rồi gọi lại khách");
            else if (n < 40) H.postDelayed(() -> pass(n + 1), 600);
        });
    }

    private final Runnable late = () -> { if (answering != null) fail("Chưa nối được cuộc gọi, kiểm tra mạng rồi gọi lại khách"); };

    private void fail(String m) {
        answering = null;
        H.removeCallbacks(late);
        Toast.makeText(this, m, Toast.LENGTH_LONG).show();
        cover(null);
        if (overLock) offLock();
    }

    /** Trang Portal gọi: window.M3App.call('ring' = màn hình gọi đã hiện, 'on' = đang nói chuyện, 'end' = xong), .ready() = kỹ thuật có nhận cuộc gọi */
    private class JsApi {
        @JavascriptInterface public void call(String s) { H.post(() -> { if (fromPortal()) onCall(String.valueOf(s)); }); }
        /** Tiếng cuộc gọi đang ra đâu: ear | spk | head */
        @JavascriptInterface public String route() { return CallAudio.route; }
        /** Tiếng khách (16 bit, 48 kHz, base64, 20 ms / lần) khi ra loa trong / tai nghe – assets/js/zalocall.js */
        @JavascriptInterface public void pcm(String b64) { CallAudio.pcm(b64); }
        @JavascriptInterface public void speaker(boolean on) { H.post(() -> { if (fromPortal()) CallAudio.speaker(MainActivity.this, on); }); }
        @JavascriptInterface public void ready() { H.post(() -> { if (fromPortal()) CallSetup.ask(MainActivity.this); }); }
    }

    private boolean fromPortal() {
        String u = isDestroyed() ? null : getBridge().getWebView().getUrl();
        return u != null && (u.equals(PORTAL) || u.startsWith(PORTAL + "/"));
    }

    private void onCall(String s) {
        if ("end".equals(s)) {
            if (answering != null) Toast.makeText(this, "Cuộc gọi đã kết thúc", Toast.LENGTH_SHORT).show();   // khách cúp / người khác nghe trước khi nối xong
            talking = false;
            answering = null;
            H.removeCallbacks(late);
            TalkService.stop(this);
            CallAudio.stop(this);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (overLock) { cover("Cuộc gọi kết thúc"); H.postDelayed(this::offLock, 1500); } else cover(null);
            return;
        }
        answering = null;
        H.removeCallbacks(late);
        cover(null);
        if (!"on".equals(s)) return;
        talking = true;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        TalkService.start(this);
        CallAudio.start(this);
    }

    private void overLock() {
        overLock = true;
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
    }

    /** Hết cuộc gọi: Portal lại nằm sau màn hình khoá. Tấm che giữ tới khi người dùng mở khoá, không để lộ phiếu của khách. */
    private void offLock() {
        if (!overLock || talking || answering != null) return;
        overLock = false;
        boolean locked = getSystemService(KeyguardManager.class).isKeyguardLocked();
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(false); setTurnScreenOn(false); }
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        if (!locked) cover(null);
        else moveTaskToBack(true);
    }

    /** Tấm che toàn màn hình (null = bỏ) */
    private void cover(String t) {
        FrameLayout root = findViewById(android.R.id.content);
        if (t == null) { if (cover != null) { root.removeView(cover); cover = null; } return; }
        if (cover == null) {
            TextView v = new TextView(this);
            v.setBackgroundResource(R.drawable.call_bg);
            v.setTextColor(Color.WHITE);
            v.setTextSize(22);
            v.setGravity(Gravity.CENTER);
            v.setPadding(48, 48, 48, 48);
            v.setClickable(true);
            root.addView(cover = v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        ((TextView) cover).setText(t);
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
