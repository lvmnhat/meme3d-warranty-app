package com.meme3d.warranty;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Tự cập nhật app.
 * Đọc file JSON ở R.string.update_url (do GitHub Actions phát hành cùng APK):
 *   {"versionCode": 105, "versionName": "2.0.5", "apk": "https://…/Meme3D-Warranty-2.0.5.apk",
 *    "notes": "Nội dung bản mới", "minVersionCode": 0}
 * versionCode lớn hơn bản đang cài → hỏi người dùng → tải bằng DownloadManager → mở trình cài đặt.
 * minVersionCode > bản đang cài → bắt buộc cập nhật (không cho bấm Để sau).
 */
class Updater {
    private static final long CHECK_EVERY_MS = 30 * 60 * 1000L; // tối đa 30 phút hỏi 1 lần
    private static final String PREF = "updater";

    private final Activity act;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private long lastCheck = 0;
    private long downloadId = -1;
    private File pendingApk;          // đã tải xong, chờ người dùng cho phép cài
    private AlertDialog shown;
    private BroadcastReceiver receiver;

    Updater(Activity act) {
        this.act = act;
        this.prefs = act.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    void onResume() {
        if (pendingApk != null && canInstall()) { File f = pendingApk; pendingApk = null; install(f); return; }
        long now = System.currentTimeMillis();
        if (now - lastCheck < CHECK_EVERY_MS || downloadId != -1) return;
        lastCheck = now;
        new Thread(this::check).start();
    }

    void onDestroy() {
        if (receiver != null) { try { act.unregisterReceiver(receiver); } catch (Exception ignored) {} receiver = null; }
    }

    private long currentCode() {
        try {
            PackageInfo p = act.getPackageManager().getPackageInfo(act.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
        } catch (Exception e) { return 0; }
    }

    private void check() {
        HttpURLConnection c = null;
        try {
            String u = act.getString(R.string.update_url);
            if (u.isEmpty()) return;
            c = (HttpURLConnection) new URL(u + (u.contains("?") ? "&" : "?") + "t=" + System.currentTimeMillis()).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            c.setInstanceFollowRedirects(true);
            c.setUseCaches(false);
            if (c.getResponseCode() != 200) return;
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0 && out.size() < 65536) out.write(buf, 0, n);
            JSONObject j = new JSONObject(out.toString("UTF-8"));
            long code = j.optLong("versionCode", 0);
            long min = j.optLong("minVersionCode", 0);
            String name = j.optString("versionName", "");
            String apk = j.optString("apk", "");
            String notes = j.optString("notes", "");
            long cur = currentCode();
            if (code <= cur || apk.isEmpty()) return;
            boolean force = min > cur;
            if (!force && prefs.getLong("skip", 0) == code) return; // đã bấm "Bỏ qua bản này"
            main.post(() -> ask(code, name, apk, notes, force));
        } catch (Exception ignored) {
            // mất mạng / máy chủ lỗi: lần sau hỏi lại
            lastCheck = 0;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private void ask(long code, String name, String apk, String notes, boolean force) {
        if (act.isFinishing() || (shown != null && shown.isShowing())) return;
        String msg = "Đã có phiên bản " + name + " của app Meme3D Warranty."
            + (notes.isEmpty() ? "" : "\n\n" + notes)
            + (force ? "\n\nBản này bắt buộc cập nhật để tiếp tục dùng app." : "");
        AlertDialog.Builder b = new AlertDialog.Builder(act)
            .setTitle("Có bản cập nhật mới")
            .setMessage(msg)
            .setCancelable(!force)
            .setPositiveButton("Cập nhật", (d, w) -> download(code, name, apk));
        if (!force) {
            b.setNegativeButton("Để sau", null);
            b.setNeutralButton("Bỏ qua bản này", (d, w) -> prefs.edit().putLong("skip", code).apply());
        }
        shown = b.show();
    }

    private void download(long code, String name, String apk) {
        try {
            File dir = act.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (dir == null) throw new Exception("không có bộ nhớ");
            File[] old = dir.listFiles((d, n) -> n.endsWith(".apk"));
            if (old != null) for (File f : old) f.delete();
            File target = new File(dir, "Meme3D-Warranty-" + code + ".apk");
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(apk));
            r.setTitle("Meme3D Warranty " + name);
            r.setDescription("Đang tải bản cập nhật");
            r.setMimeType("application/vnd.android.package-archive");
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE);
            r.setDestinationUri(Uri.fromFile(target));
            DownloadManager dm = (DownloadManager) act.getSystemService(Context.DOWNLOAD_SERVICE);
            if (receiver == null) {
                receiver = new BroadcastReceiver() {
                    @Override public void onReceive(Context ctx, Intent i) {
                        long id = i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                        if (id != downloadId) return;
                        downloadId = -1;
                        if (ok(dm, id) && target.length() > 0) install(target);
                        else Toast.makeText(act, "Tải bản cập nhật không thành công, mở lại app để thử lại", Toast.LENGTH_LONG).show();
                    }
                };
                ContextCompat.registerReceiver(act, receiver, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), ContextCompat.RECEIVER_EXPORTED);
            }
            downloadId = dm.enqueue(r);
            Toast.makeText(act, "Đang tải bản cập nhật…", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(act, "Không tải được bản cập nhật: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private boolean ok(DownloadManager dm, long id) {
        try (Cursor q = dm.query(new DownloadManager.Query().setFilterById(id))) {
            return q != null && q.moveToFirst()
                && q.getInt(q.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) == DownloadManager.STATUS_SUCCESSFUL;
        } catch (Exception e) { return false; }
    }

    private boolean canInstall() {
        return Build.VERSION.SDK_INT < 26 || act.getPackageManager().canRequestPackageInstalls();
    }

    private void install(File apk) {
        if (!canInstall()) {
            pendingApk = apk;
            new AlertDialog.Builder(act)
                .setTitle("Cho phép cài bản cập nhật")
                .setMessage("Bật \"Cho phép từ nguồn này\" cho Meme3D Warranty rồi quay lại app, bản mới sẽ được cài tiếp.")
                .setPositiveButton("Mở cài đặt", (d, w) -> act.startActivity(new Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.getPackageName()))))
                .setNegativeButton("Huỷ", (d, w) -> pendingApk = null)
                .show();
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(act, act.getPackageName() + ".fileprovider", apk);
            Intent i = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(act, "Không mở được trình cài đặt: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
