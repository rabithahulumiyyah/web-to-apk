package id.webtoapk.template;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Pasang ulang notifikasi terjadwal sesudah perangkat reboot.
 * Dideklarasikan hanya bila kelompok notifications dipilih.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            ProBridge.rescheduleAll(context);
        }
    }
}
