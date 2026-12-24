package com.meme3d.warranty;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.appcompat.app.AlertDialog;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

/**
 * Xin quyền để nhận cuộc gọi Zalo của khách, chỉ với kỹ thuật (trang Portal gọi M3App.ready()): micro, thông báo, hiện toàn màn hình
 * khi khoá máy (Android 14+ người dùng phải tự bật trong Cài đặt). Mỗi lần mở app hỏi tối đa 1 thứ, bấm Để sau thì 3 ngày sau mới hỏi lại.
 */
final class CallSetup {
    private static boolean asked;

    static void ask(Activity a) {
        if (asked || !MainActivity.visible) return;
        SharedPreferences sp = a.getSharedPreferences("call", Activity.MODE_PRIVATE);
        if (System.currentTimeMillis() - sp.getLong("later", 0) < 3 * 86400000L) return;
        NotificationManager nm = a.getSystemService(NotificationManager.class);
        if (ContextCompat.checkSelfPermission(a, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            box(a, sp, "Nghe khách gọi Zalo trong app", "Khách của bạn gọi Zalo thì app đổ chuông, bấm Nghe là nói chuyện được ngay. Cần cho phép app dùng micro.", "Cho phép micro", () -> {
                boolean no = sp.getBoolean("mic", false) && !ActivityCompat.shouldShowRequestPermissionRationale(a, Manifest.permission.RECORD_AUDIO);
                sp.edit().putBoolean("mic", true).apply();
                if (no) open(a, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg(a)));   // đã từ chối hẳn: chỉ còn bật trong Cài đặt
                else ActivityCompat.requestPermissions(a, new String[]{Manifest.permission.RECORD_AUDIO}, 71);
            });
        } else if (!CallService.canShow(a)) {
            box(a, sp, "Bật thông báo khách gọi", "Thông báo đang tắt nên khách gọi Zalo sẽ không đổ chuông khi bạn đã đóng app.", "Mở cài đặt", () ->
                open(a, new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.getPackageName())));
        } else if (Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent()) {
            box(a, sp, "Hiện cuộc gọi khi khoá máy", "Bật \"Cho phép thông báo toàn màn hình\" để khách gọi thì màn hình gọi đến hiện lên cả khi điện thoại đang khoá.", "Mở cài đặt", () ->
                open(a, new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg(a))));
        }
    }

    private static Uri pkg(Activity a) { return Uri.parse("package:" + a.getPackageName()); }

    private static void open(Activity a, Intent i) { try { a.startActivity(i); } catch (Exception ignored) { } }

    private static void box(Activity a, SharedPreferences sp, String t, String m, String ok, Runnable go) {
        asked = true;
        new AlertDialog.Builder(a).setTitle(t).setMessage(m).setCancelable(false)
            .setPositiveButton(ok, (d, w) -> go.run())
            .setNegativeButton("Để sau", (d, w) -> sp.edit().putLong("later", System.currentTimeMillis()).apply()).show();
    }

    private CallSetup() { }
}
