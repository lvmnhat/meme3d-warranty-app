package com.meme3d.warranty;

import android.Manifest;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

/** Đang nói chuyện: giữ micro khi tắt màn hình / sang app khác (Android 9+ cắt micro của app chạy nền nếu không có dịch vụ này) */
public class TalkService extends Service {
    static boolean on;

    static void start(Context c) {
        if (on || ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return;
        try { ContextCompat.startForegroundService(c, new Intent(c, TalkService.class)); on = true; } catch (Exception ignored) { }
    }

    static void stop(Context c) {
        if (!on) return;
        on = false;
        // Không dùng stopService: gọi trước khi dịch vụ kịp startForeground là Android tắt cả app
        try { c.startService(new Intent(c, TalkService.class).setAction("stop")); } catch (Exception e) { c.stopService(new Intent(c, TalkService.class)); }
    }

    static Notification note(Context c, String t) {
        ZaloCall.channels(c);
        PendingIntent p = PendingIntent.getActivity(c, 5, new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(c, ZaloCall.CH_TALK).setSmallIcon(R.drawable.ic_stat_notify).setColor(c.getColor(R.color.notify_color))
            .setContentTitle(t).setContentText("Bấm để quay lại cuộc gọi").setOngoing(true).setContentIntent(p)
            .setCategory(NotificationCompat.CATEGORY_CALL).setUsesChronometer(true).build();
    }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        try {
            ServiceCompat.startForeground(this, ZaloCall.ID_TALK, note(this, "Đang nói chuyện Zalo"),
                Build.VERSION.SDK_INT >= 30 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE : 0);
        } catch (Exception e) { on = false; }
        if (!on || (i != null && "stop".equals(i.getAction()))) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onTaskRemoved(Intent i) { on = false; stopSelf(); }   // vuốt bỏ app = trang Portal đóng, cuộc gọi cũng hết

    @Override
    public void onDestroy() { on = false; super.onDestroy(); }

    @Override
    public IBinder onBind(Intent i) { return null; }
}
