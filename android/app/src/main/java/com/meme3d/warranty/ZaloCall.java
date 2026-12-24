package com.meme3d.warranty;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.app.Person;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 1 cuộc gọi Zalo đang đổ chuông (dữ liệu trong tin FCM type = "call", máy chủ: psh_call_data trong app/data/webpush.php của Portal).
 * t = hội thoại, call = mã cuộc gọi, u + k = tài khoản + chữ ký để hỏi / từ chối mà không cần đăng nhập (?zring=).
 */
final class ZaloCall {
    static final String PORTAL = BuildConfig.PORTAL;
    static final String CH_RING = "zalo_call";
    static final String CH_TALK = "zalo_talk";
    static final int ID_RING = 4101, ID_TALK = 4102;

    private static final String[] KEYS = {"call", "t", "u", "k", "url", "name", "avatar", "nick", "cust", "code", "mc", "st", "sym"};

    final Bundle b;
    /** Lúc hết đổ chuông, theo đồng hồ chạy máy (không phụ thuộc giờ trên điện thoại) */
    final long end;

    private ZaloCall(Bundle b) {
        this.b = b;
        this.end = b.getLong("end");
    }

    static ZaloCall of(Map<String, String> d) {
        Bundle b = new Bundle();
        for (String k : KEYS) b.putString(k, d.get(k) == null ? "" : d.get(k));
        if (!b.getString("call").matches("\\d{1,30}") || !b.getString("t").matches("\\d{1,18}")) return null;
        b.putBoolean("video", "1".equals(d.get("video")));
        b.putBoolean("can", "1".equals(d.get("can")));
        long left = 45000;
        try { left = Long.parseLong(d.get("left")); } catch (Exception ignored) { }
        b.putLong("end", SystemClock.elapsedRealtime() + Math.max(1000, Math.min(left, 90000)));
        return new ZaloCall(b);
    }

    static ZaloCall of(Bundle b) {
        return b == null || b.getString("call") == null ? null : new ZaloCall(b);
    }

    String s(String k) { return b.getString(k, ""); }
    String id() { return s("call"); }
    boolean can() { return b.getBoolean("can"); }
    boolean video() { return b.getBoolean("video"); }
    String who() { return !s("name").isEmpty() ? s("name") : !s("cust").isEmpty() ? s("cust") : "Khách Zalo"; }
    String url() { String u = s("url"); return u.startsWith("/") && !u.startsWith("//") ? u : "/"; }

    // ---- Hỏi máy chủ ----

    /** 1 = còn đổ chuông, 0 = đã hết (khách cúp, người khác đã nghe / từ chối), -1 = không hỏi được */
    int ask() { return http(false); }
    int decline() { return http(true); }

    private int http(boolean no) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(PORTAL + "/?zring=" + s("t") + "&c=" + id()
                + "&u=" + URLEncoder.encode(s("u"), "UTF-8") + "&k=" + URLEncoder.encode(s("k"), "UTF-8")).openConnection();
            c.setConnectTimeout(4000);
            c.setReadTimeout(no ? 12000 : 4000);
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            if (no) {
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                try (OutputStream o = c.getOutputStream()) { o.write("do=no".getBytes(StandardCharsets.UTF_8)); }
            }
            int code = c.getResponseCode();
            if (code == 403) return 0;
            if (code != 200) return -1;
            byte[] buf = new byte[256];
            int n;
            try (InputStream in = c.getInputStream()) { n = in.read(buf); }
            String r = new String(buf, 0, Math.max(n, 0), StandardCharsets.UTF_8);
            return r.contains("\"ring\":1") ? 1 : r.contains("\"ring\":0") ? 0 : -1;
        } catch (Exception e) {
            Log.w("M3Call", "hỏi máy chủ: " + e);
            return -1;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ---- Kênh thông báo ----

    static void channels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        // Chuông + rung do CallService tự phát (để tắt được bằng phím âm lượng), nên kênh này không có tiếng
        NotificationChannel r = new NotificationChannel(CH_RING, "Khách gọi Zalo", NotificationManager.IMPORTANCE_HIGH);
        r.setDescription("Màn hình gọi đến khi khách của bạn gọi Zalo. Tắt mục này là không còn thấy khách gọi khi đã đóng app");
        r.setSound(null, null);
        r.enableVibration(false);
        r.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(r);
        NotificationChannel t = new NotificationChannel(CH_TALK, "Đang nói chuyện Zalo", NotificationManager.IMPORTANCE_LOW);
        t.setDescription("Giữ cuộc gọi khi tắt màn hình hoặc sang app khác");
        nm.createNotificationChannel(t);
    }

    private static final int PI = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;

    Intent answerIntent(Context c) {
        return new Intent(c, MainActivity.class).setAction("m3.answer." + id()).putExtra("m3call", b)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    Notification ringing(Context c) {
        Intent full = new Intent(c, IncomingCallActivity.class).putExtra("m3call", b)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_USER_ACTION);
        PendingIntent open = PendingIntent.getActivity(c, 1, full, PI);
        PendingIntent no = PendingIntent.getService(c, 2, new Intent(c, CallService.class).setAction(can() ? CallService.NO : CallService.HIDE).putExtra("m3call", b), PI);
        PendingIntent yes = can() ? PendingIntent.getActivity(c, 3, answerIntent(c), PI) : open;
        String sub = (video() ? "Gọi video Zalo" : "Gọi Zalo") + (s("mc").isEmpty() ? "" : " · " + s("mc")) + (s("code").isEmpty() ? "" : " · " + s("code"));
        return new NotificationCompat.Builder(c, CH_RING)
            .setSmallIcon(R.drawable.ic_stat_notify).setColor(c.getColor(R.color.notify_color))
            .setContentTitle(who()).setContentText(sub)
            .setCategory(NotificationCompat.CATEGORY_CALL).setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true).setAutoCancel(false).setShowWhen(false)
            .setTimeoutAfter(Math.max(1000, end - SystemClock.elapsedRealtime()))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open).setFullScreenIntent(open, true)
            .setStyle(NotificationCompat.CallStyle.forIncomingCall(new Person.Builder().setName(who()).setImportant(true).build(), no, yes).setIsVideo(video()))
            .build();
    }
}
