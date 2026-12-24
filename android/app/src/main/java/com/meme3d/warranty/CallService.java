package com.meme3d.warranty;

import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;

import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

import java.util.ArrayDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Giữ cuộc gọi đang đổ chuông: thông báo gọi đến (mở IncomingCallActivity khi khoá máy), chuông + rung, 2 giây hỏi máy chủ 1 lần
 * → khách cúp / người khác đã nghe / từ chối thì tự tắt. Chỉ sống trong lúc đổ chuông (tối đa 90 giây).
 */
public class CallService extends Service {
    static final String RING = "m3.ring", NO = "m3.no", HIDE = "m3.hide";
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static final ExecutorService NET = Executors.newCachedThreadPool();
    /** Các cuộc gọi đã xử lý trên máy này: tin tới trễ / gửi lặp thì bỏ qua */
    private static final ArrayDeque<String> DONE = new ArrayDeque<>();

    /** Cuộc gọi đang đổ chuông (null = không có). Chỉ đọc / ghi ở luồng chính. */
    static ZaloCall now;
    /** Màn hình gọi đến đang mở, để tự đóng */
    static Runnable onEnd;

    private static MediaPlayer player;
    private static Vibrator vib;
    private static PowerManager.WakeLock wake;
    private static CallService self;

    // ---- Vào / ra ----

    static void ring(Context ctx, ZaloCall c) {
        final Context app = ctx.getApplicationContext();
        H.post(() -> {
            if (now != null || DONE.contains(c.id())) return;   // đang có cuộc khác thì chuông trong Portal lo
            if (MainActivity.visible || TalkService.on) return;  // đang mở app: màn hình gọi của Portal (ringcall.js) tự hiện
            ZaloCall.channels(app);
            if (!canShow(app)) return;   // người dùng đã tắt thông báo của app: không reo chuông mà không có gì trên màn hình
            now = c;
            hold(app);
            try {
                ContextCompat.startForegroundService(app, new Intent(app, CallService.class).setAction(RING));
            } catch (Exception e) {
                // Android không cho chạy dịch vụ nền lúc này (hiếm: tin bị hạ mức ưu tiên) → vẫn hiện thông báo gọi đến
                app.getSystemService(NotificationManager.class).notify(ZaloCall.ID_RING, c.ringing(app));
            }
            sound(app);
            poll(app, c, 0);
        });
    }

    static boolean canShow(Context app) {
        NotificationManager nm = app.getSystemService(NotificationManager.class);
        return nm.areNotificationsEnabled() && nm.getNotificationChannel(ZaloCall.CH_RING).getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    /** Hết đổ chuông vì bất kỳ lý do gì */
    static void stop(Context ctx, String call) {
        if (now == null || (call != null && !call.equals(now.id()))) return;
        DONE.add(now.id());
        while (DONE.size() > 20) DONE.poll();
        now = null;
        quiet();
        ctx.getApplicationContext().getSystemService(NotificationManager.class).cancel(ZaloCall.ID_RING);
        if (self != null) {
            ServiceCompat.stopForeground(self, ServiceCompat.STOP_FOREGROUND_REMOVE);
            self.stopSelf();
        }
        if (onEnd != null) onEnd.run();
        if (wake != null) { try { wake.release(); } catch (Exception ignored) { } wake = null; }
    }

    static void decline(Context ctx, ZaloCall c) {
        stop(ctx, c.id());
        NET.execute(() -> { if (c.decline() < 0) c.decline(); });   // rớt mạng thoáng qua: thử lại 1 lần
    }

    private static void poll(Context app, ZaloCall c, int fails) {
        if (now != c) return;
        if (SystemClock.elapsedRealtime() >= c.end) { stop(app, c.id()); return; }
        NET.execute(() -> {
            int r = c.ask();
            H.post(() -> {
                if (now != c) return;
                if (r == 0) { stop(app, c.id()); return; }
                H.postDelayed(() -> poll(app, c, r < 0 ? fails + 1 : 0), 2000);
            });
        });
    }

    private static void hold(Context app) {
        try {
            wake = app.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "meme3d:ring");
            wake.setReferenceCounted(false);
            wake.acquire(95000);
        } catch (Exception ignored) { }
    }

    // ---- Chuông + rung (theo chế độ chuông của máy) ----

    private static void sound(Context app) {
        int mode = app.getSystemService(AudioManager.class).getRingerMode();
        AudioAttributes at = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
        if (mode != AudioManager.RINGER_MODE_SILENT) {
            vib = app.getSystemService(Vibrator.class);
            if (vib != null && vib.hasVibrator()) vib.vibrate(VibrationEffect.createWaveform(new long[]{0, 900, 900}, 0), at);
        }
        if (mode != AudioManager.RINGER_MODE_NORMAL) return;
        Uri u = null;
        try { u = RingtoneManager.getActualDefaultRingtoneUri(app, RingtoneManager.TYPE_RINGTONE); } catch (Exception ignored) { }
        if (u == null || !play(app, u, at)) play(app, Uri.parse("android.resource://" + app.getPackageName() + "/" + R.raw.goi_den), at);   // máy không đặt nhạc chuông: chuông riêng của app
    }

    private static boolean play(Context app, Uri u, AudioAttributes at) {
        MediaPlayer p = new MediaPlayer();
        try {
            p.setAudioAttributes(at);
            p.setDataSource(app, u);
            p.setLooping(true);
            p.setOnPreparedListener(x -> { if (player == x) x.start(); });
            p.setOnErrorListener((x, w, e) -> true);
            player = p;
            p.prepareAsync();
            return true;
        } catch (Exception e) {
            player = null;
            p.release();
            return false;
        }
    }

    /** Tắt chuông + rung, cuộc gọi vẫn còn trên màn hình */
    static void quiet() {
        if (player != null) { try { player.stop(); } catch (Exception ignored) { } player.release(); player = null; }
        if (vib != null) { vib.cancel(); vib = null; }
    }

    // ---- Dịch vụ ----

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        String a = i == null ? "" : String.valueOf(i.getAction());
        ZaloCall c = i == null ? null : ZaloCall.of(i.getBundleExtra("m3call"));
        if (NO.equals(a) && c != null) decline(this, c);
        else if (HIDE.equals(a) && c != null) stop(this, c.id());
        else if (RING.equals(a)) {
            self = this;
            // startForegroundService bắt buộc phải lên thông báo, kể cả khi cuộc gọi vừa tắt trước khi dịch vụ kịp chạy
            ZaloCall x = now;
            try {
                ServiceCompat.startForeground(this, ZaloCall.ID_RING, x != null ? x.ringing(this) : TalkService.note(this, "Cuộc gọi đã kết thúc"),
                    Build.VERSION.SDK_INT >= 34 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE : 0);
            } catch (Exception e) {
                if (x != null) getSystemService(NotificationManager.class).notify(ZaloCall.ID_RING, x.ringing(this));
            }
            if (x == null) ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
        }
        if (now == null) stopSelf();
        return START_NOT_STICKY;
    }

    @Override
    public void onTimeout(int startId) { stop(this, null); stopSelf(); }

    @Override
    public void onDestroy() {
        if (self == this) self = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent i) { return null; }
}
