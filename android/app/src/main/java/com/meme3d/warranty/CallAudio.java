package com.meme3d.warranty;

import android.app.Activity;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Base64;
import android.util.Log;

import java.util.Arrays;
import java.util.List;

/**
 * Tiếng trong lúc nói chuyện: mặc định loa trong (áp tai) như gọi điện, có tai nghe thì ra tai nghe, nút Loa ngoài trên trang gọi speaker().
 * Đang loa trong thì màn hình tự tắt khi áp tai (cảm biến tiệm cận).
 * WebView luôn phát tiếng kiểu "nhạc" (USAGE_MEDIA) nên không ra loa trong được → loa trong / tai nghe thì trang gửi tiếng qua pcm() để app
 * tự phát kiểu cuộc gọi (AudioTrack); loa ngoài thì trang tự phát như cũ (WebView mới khử được tiếng vọng).
 * WebView cũng tự chọn loa mỗi khi mở micro / cắm tai nghe → đặt lại vài lần sau khi bắt đầu và mỗi khi thiết bị đổi.
 */
final class CallAudio {
    /** ear = loa trong, spk = loa ngoài, head = tai nghe */
    static volatile String route = "ear";

    private static final Handler H = new Handler(Looper.getMainLooper());
    private static boolean on, spk;
    private static PowerManager.WakeLock near;
    private static AudioFocusRequest focus;
    private static AudioDeviceCallback devs;
    private static AudioTrack track;
    private static int frames, peak;

    /** Chạy ở luồng JavaBridge của WebView */
    static void pcm(String b64) {
        byte[] b;
        try { b = Base64.decode(b64, Base64.DEFAULT); } catch (Exception e) { return; }
        synchronized (CallAudio.class) {
            if (!on || "spk".equals(route)) return;
            try {
                if (track == null) {
                    AudioFormat f = new AudioFormat.Builder().setSampleRate(48000).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();
                    int min = AudioTrack.getMinBufferSize(48000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), size = Math.max(min, 1920 * 7);   // đệm tối đa ~140 ms
                    track = new AudioTrack.Builder().setAudioFormat(f).setBufferSizeInBytes(size).setTransferMode(AudioTrack.MODE_STREAM)
                        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).build();
                    int head = size;                                                                       // Android cũ chỉ bắt đầu phát khi đệm đầy
                    if (Build.VERSION.SDK_INT >= 31) { track.setStartThresholdInFrames(2880); head = 5760; }   // đệm sẵn 60 ms im lặng
                    track.write(new byte[head], 0, head, AudioTrack.WRITE_NON_BLOCKING);
                    track.play();
                }
                track.write(b, 0, b.length, AudioTrack.WRITE_NON_BLOCKING);   // dồn quá đệm thì bỏ, không để trễ dần
            } catch (Exception e) { Log.w("M3Call", "phát tiếng: " + e); drop(); }
            if (BuildConfig.DEBUG) {
                for (int i = 0; i + 1 < b.length; i += 2) peak = Math.max(peak, Math.abs((short) ((b[i] & 255) | (b[i + 1] << 8))));
                if (++frames % 250 == 0) { Log.i("M3Call", "loa " + route + ": " + frames + " khung, đỉnh " + peak + ", hụt " + (track == null ? -1 : track.getUnderrunCount())); peak = 0; }
            }
        }
    }

    private static synchronized void drop() {
        if (track == null) return;
        try { track.pause(); track.flush(); } catch (Exception ignored) { }
        track.release();
        track = null;
    }

    static void start(Activity a) {
        if (on) return;
        on = true;
        AudioManager am = a.getSystemService(AudioManager.class);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).build();
        am.requestAudioFocus(focus);   // nhạc đang phát thì tạm dừng
        final Activity app = a;
        devs = new AudioDeviceCallback() {
            @Override public void onAudioDevicesAdded(AudioDeviceInfo[] d) { H.postDelayed(() -> apply(app), 300); }
            @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] d) { H.postDelayed(() -> apply(app), 300); }
        };
        am.registerAudioDeviceCallback(devs, H);
        apply(app);
        for (int ms : new int[]{400, 1200, 2500, 5000}) H.postDelayed(() -> apply(app), ms);
    }

    static void stop(Activity a) {
        spk = false;
        route = "ear";
        if (!on) return;
        on = false;
        H.removeCallbacksAndMessages(null);
        AudioManager am = a.getSystemService(AudioManager.class);
        if (devs != null) am.unregisterAudioDeviceCallback(devs);
        devs = null;
        near(a, false);
        drop();
        try {
            if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice();
            else { am.setSpeakerphoneOn(false); if (am.isBluetoothScoOn()) { am.setBluetoothScoOn(false); am.stopBluetoothSco(); } }
            am.setMode(AudioManager.MODE_NORMAL);
        } catch (Exception e) { Log.w("M3Call", "trả loa: " + e); }
        if (focus != null) am.abandonAudioFocusRequest(focus);
        focus = null;
        a.setVolumeControlStream(AudioManager.USE_DEFAULT_STREAM_TYPE);
    }

    /** Nút Loa ngoài (có thể bấm trước lúc nối xong) */
    static void speaker(Activity a, boolean want) {
        spk = want;
        route = want ? "spk" : "ear";
        apply(a);
    }

    private static final List<Integer> HEAD = Arrays.asList(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, 26 /* TYPE_BLE_HEADSET */,
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET);

    private static void apply(Activity c) {   // phím âm lượng chỉnh đúng loa đang dùng
        if (!on) return;
        AudioManager am = c.getSystemService(AudioManager.class);
        try {
            if (am.getMode() != AudioManager.MODE_IN_COMMUNICATION) am.setMode(AudioManager.MODE_IN_COMMUNICATION);
            if (Build.VERSION.SDK_INT >= 31) {
                AudioDeviceInfo head = null, ear = null, out = null;
                for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) {
                    int t = d.getType();
                    if (t == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) out = d;
                    else if (t == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) ear = d;
                    else if (HEAD.contains(t) && (head == null || HEAD.indexOf(t) < HEAD.indexOf(head.getType()))) head = d;
                }
                AudioDeviceInfo to = spk ? out : head != null ? head : ear != null ? ear : out;   // máy tính bảng không có loa trong → loa ngoài
                AudioDeviceInfo cur = am.getCommunicationDevice();
                if (to != null && (cur == null || cur.getId() != to.getId())) am.setCommunicationDevice(to);
                route = to == null || to == out ? "spk" : to == ear ? "ear" : "head";
            } else {
                boolean bt = false, wire = false, ear = false;
                for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                    int t = d.getType();
                    if (t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) bt = true;
                    else if (t == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) ear = true;
                    else if (HEAD.contains(t)) wire = true;
                }
                bt = bt && !spk;
                if (bt != am.isBluetoothScoOn()) { if (bt) am.startBluetoothSco(); else am.stopBluetoothSco(); am.setBluetoothScoOn(bt); }
                if (am.isSpeakerphoneOn() != spk) am.setSpeakerphoneOn(spk);
                route = spk || !(bt || wire || ear) ? "spk" : bt || wire ? "head" : "ear";
            }
        } catch (Exception e) { Log.w("M3Call", "đổi loa: " + e); }
        if (BuildConfig.DEBUG && !spk && "spk".equals(route)) route = "ear";   // máy ảo không có loa trong: vẫn thử được đường tiếng
        if ("spk".equals(route)) drop();
        c.setVolumeControlStream("spk".equals(route) ? AudioManager.STREAM_MUSIC : AudioManager.STREAM_VOICE_CALL);
        near(c, "ear".equals(route));
    }

    /** Áp tai thì tắt màn hình (chỉ khi loa trong), đưa ra xa thì sáng lại */
    private static void near(Context c, boolean want) {
        PowerManager pm = c.getSystemService(PowerManager.class);
        if (want == (near != null)) return;
        if (want) {
            if (!pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return;
            near = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "meme3d:tai");
            near.setReferenceCounted(false);
            near.acquire(4 * 3600000L);
        } else {
            try { near.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY); } catch (Exception ignored) { }   // còn áp tai thì chờ đưa ra mới sáng, khỏi bấm nhầm bằng má
            near = null;
        }
    }

    private CallAudio() { }
}
