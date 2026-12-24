package com.meme3d.warranty;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

/**
 * Tin FCM chỉ có data (type = "call") → màn hình gọi đến. Các thông báo khác có khối notification nên Android tự hiện khi app đóng
 * (đang mở app thì chuông trong Portal đã báo, không làm gì thêm).
 */
public class PushService extends FirebaseMessagingService {
    @Override
    public void onMessageReceived(RemoteMessage m) {
        if (!"call".equals(m.getData().get("type"))) return;
        ZaloCall c = ZaloCall.of(m.getData());
        if (c != null) CallService.ring(this, c);
    }
}
