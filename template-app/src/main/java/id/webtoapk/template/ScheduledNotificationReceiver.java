package id.webtoapk.template;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import org.json.JSONObject;

/**
 * Penerima alarm scheduleNotification. Dideklarasikan di manifest hanya bila
 * kelompok notifications dipilih (exported=false; hanya PendingIntent aplikasi
 * sendiri yang bisa memicunya).
 */
public class ScheduledNotificationReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        int id = intent.getIntExtra("id", 1);
        String title = intent.getStringExtra("title");
        String body = intent.getStringExtra("body");
        String deepLink = intent.getStringExtra("deep_link");
        ProBridge.postNotification(context, id, title, body, deepLink);
        // Hapus dari daftar jadwal agar tidak dipasang ulang sesudah reboot.
        try {
            SharedPreferences prefs = context.getSharedPreferences(
                    ProBridge.PREFS, Context.MODE_PRIVATE);
            JSONObject store = new JSONObject(
                    prefs.getString(ProBridge.KEY_SCHEDULED, "{}"));
            store.remove(String.valueOf(id));
            prefs.edit().putString(ProBridge.KEY_SCHEDULED, store.toString()).apply();
        } catch (Exception ignored) {}
    }
}
