package com.meme3d.warranty;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Outline;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.SystemBarStyle;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Màn hình khách gọi Zalo: hiện cả khi khoá máy, tự đóng khi hết đổ chuông (CallService.onEnd). */
public class IncomingCallActivity extends AppCompatActivity {

    private ZaloCall call;
    private ObjectAnimator shake;
    private final Runnable end = this::finishAndRemoveTask;

    @Override
    protected void onCreate(Bundle st) {
        super.onCreate(st);
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        EdgeToEdge.enable(this, SystemBarStyle.dark(0), SystemBarStyle.dark(0));
        setContentView(R.layout.activity_call);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.callRoot), (v, in) -> {
            Insets i = in.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(i.left, i.top, i.right, i.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { CallService.quiet(); moveTaskToBack(true); }   // như app gọi điện: lùi ra thì im, cuộc gọi vẫn ở thanh thông báo
        });
        findViewById(R.id.callMute).setOnClickListener(v -> hush());
        findViewById(R.id.callNo).setOnClickListener(v -> { if (call.can()) CallService.decline(this, call); else CallService.stop(this, call.id()); });
        findViewById(R.id.callYes).setOnClickListener(v -> yes());
        CallService.onEnd = end;
        show(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); show(i); }

    @Override
    protected void onDestroy() {
        if (CallService.onEnd == end) CallService.onEnd = null;
        if (shake != null) shake.cancel();
        super.onDestroy();
    }

    @Override
    public boolean onKeyDown(int k, KeyEvent e) {   // phím âm lượng = tắt chuông, như app gọi điện
        if (k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_UP) { hush(); return true; }
        return super.onKeyDown(k, e);
    }

    private void hush() { CallService.quiet(); findViewById(R.id.callMute).setVisibility(View.INVISIBLE); }

    private void yes() {
        if (call.can()) startActivity(call.answerIntent(this));
        else {
            CallService.stop(this, call.id());
            startActivity(new Intent(this, MainActivity.class).putExtra("url", call.url()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        }
        finishAndRemoveTask();
    }

    private void text(int id, String s) { TextView t = findViewById(id); t.setText(s); t.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE); }

    private void show(Intent i) {
        ZaloCall c = ZaloCall.of(i.getBundleExtra("m3call"));
        if (c == null || CallService.now == null || !CallService.now.id().equals(c.id())) { finishAndRemoveTask(); if (call == null) call = c; return; }
        call = c;
        text(R.id.callNick, c.s("nick").isEmpty() ? "" : "Tới nick " + c.s("nick"));
        text(R.id.callName, c.who());
        ((TextView) findViewById(R.id.callLetter)).setText(new String(Character.toChars(c.who().codePointAt(0))).toUpperCase());
        text(R.id.callState, !c.can() ? "Đang gọi, bạn chưa được dùng nick này" : c.video() ? "Đang gọi video cho bạn…" : "Đang gọi cho bạn…");
        text(R.id.callMachine, c.s("mc").isEmpty() ? "Máy của khách" : c.s("mc"));
        text(R.id.callStage, c.s("st"));
        String cu = c.s("cust"), co = c.s("code");
        text(R.id.callTicket, cu + (cu.isEmpty() || co.isEmpty() ? "" : " · ") + co);
        text(R.id.callSym, c.s("sym").isEmpty() ? "" : "Khách báo: " + c.s("sym"));
        if (!c.can()) { text(R.id.callNoT, "Đóng"); text(R.id.callYesT, "Mở phiếu"); findViewById(R.id.callYes).setContentDescription("Mở phiếu"); }
        if (shake == null) {
            shake = ObjectAnimator.ofFloat(findViewById(R.id.callYes), View.ROTATION, 0, -12, 12, -12, 12, -12, 0, 0, 0, 0, 0, 0);
            shake.setDuration(1400);
            shake.setRepeatCount(ValueAnimator.INFINITE);
            shake.start();
        }
        photo(c.s("avatar"));
    }

    private void photo(String u) {
        if (!u.startsWith("https://")) return;
        new Thread(() -> {
            HttpURLConnection h = null;
            try {
                h = (HttpURLConnection) new URL(u).openConnection();
                h.setConnectTimeout(4000);
                h.setReadTimeout(6000);
                Bitmap b;
                try (InputStream in = h.getInputStream()) { b = BitmapFactory.decodeStream(in); }
                if (b == null) return;
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    ImageView v = findViewById(R.id.callPhoto);
                    v.setOutlineProvider(new ViewOutlineProvider() {
                        @Override public void getOutline(View x, Outline o) { o.setOval(0, 0, x.getWidth(), x.getHeight()); }
                    });
                    v.setClipToOutline(true);
                    v.setImageBitmap(b);
                    v.setVisibility(View.VISIBLE);
                });
            } catch (Exception ignored) {
            } finally { if (h != null) h.disconnect(); }
        }).start();
    }
}
