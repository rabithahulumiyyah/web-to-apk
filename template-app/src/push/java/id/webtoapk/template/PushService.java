package id.webtoapk.template;

import android.content.Context;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;

/**
 * Push FCM milik pengguna (google-services.json mereka sendiri).
 * Token disimpan untuk AndroidAPI.getPushToken(); pengiriman push dilakukan
 * server pengguna dengan kunci service account di server mereka sendiri —
 * Vexnesia tidak pernah menerima kunci rahasia itu.
 */
public class PushService extends FirebaseMessagingService {
    @Override
    public void onNewToken(String token) {
        getSharedPreferences(ProBridge.PREFS, Context.MODE_PRIVATE)
                .edit().putString("push_token", token == null ? "" : token).apply();
    }

    @Override
    public void onMessageReceived(RemoteMessage message) {
        String title = BuildConfig.APP_NAME;
        String body = "";
        String deepLink = "";
        if (message.getNotification() != null) {
            if (message.getNotification().getTitle() != null)
                title = message.getNotification().getTitle();
            if (message.getNotification().getBody() != null)
                body = message.getNotification().getBody();
        }
        Map<String, String> data = message.getData();
        if (data != null) {
            if (body.isEmpty() && data.containsKey("body")) body = data.get("body");
            if (data.containsKey("title")) title = data.get("title");
            if (data.containsKey("deep_link")) deepLink = data.get("deep_link");
            else if (data.containsKey("url")) deepLink = data.get("url");
        }
        int id = (int) (System.currentTimeMillis() % 100000);
        ProBridge.postNotification(this, id, title, body, deepLink);
    }
}
