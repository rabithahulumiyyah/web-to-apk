package id.webtoapk.template;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.StatFs;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.AlarmClock;
import android.provider.CalendarContract;
import android.provider.ContactsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.telephony.SmsManager;
import android.telephony.TelephonyManager;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.Toast;
import androidx.core.app.NotificationCompat;
import androidx.core.content.FileProvider;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Bridge Fitur Pro: window.AndroidAPI.<method>(...args) -> Promise.
 *
 * 158 method dalam 13 kelompok. Kelompok yang tidak dipilih saat build
 * (BuildConfig.PRO_GROUPS, dari features_json.pro_groups) membuat method-nya
 * reject dengan code "pro_group_not_enabled". Izin manifest dan dependensi
 * juga hanya dimasukkan untuk kelompok terpilih (lihat configure-template.py
 * dan template-app/build.gradle).
 *
 * Event dikirim ke halaman sebagai:
 *   window.addEventListener('androidapi:location', e => e.detail.data)
 *   window.addEventListener('androidapi', e => {e.detail.event, e.detail.data})
 * atau AndroidAPI.on('location', data => {...}) (helper non-enumerable,
 * tidak termasuk 158 method).
 */
public final class ProBridge {
    interface Cb {
        void ok(Object value);
        void err(String code, String message);
    }

    interface ResultHandler {
        void onResult(int resultCode, Intent data);
    }

    // ---- Registri 159 method -> kelompok ----
    static final Map<String, String> METHODS = new LinkedHashMap<>();
    static {
        reg("notifications", "showToast", "vibrate", "vibratePattern", "cancelVibrate",
                "showNotification", "cancelNotification", "cancelAllNotifications",
                "requestNotificationPermission", "scheduleNotification",
                "cancelScheduledNotification", "canScheduleExactAlarms", "getPushToken",
                "openExactAlarmSettings", "openNotificationSettings", "getDndStatus");
        reg("permissions", "hasPermission", "requestPermission", "requestPermissions",
                "requestPermissionsDetailed", "getPermissionStatus", "getDeclaredPermissions",
                "shouldShowRequestPermissionRationale", "canUseSpecialAccess",
                "openSpecialAccessSettings", "openAppSettings", "openSettings");
        reg("device", "getDeviceInfo", "getAppInfo", "getBatteryLevel", "isOnline",
                "getNetworkType", "getWifiInfo", "getTelephonyInfo", "getScreenBrightness",
                "setScreenBrightness", "keepScreenOn", "watchScreenCapture",
                "getLaunchDeepLink", "requestPinShortcut", "setWallpaper", "copyToClipboard",
                "pasteFromClipboard", "clearCookies", "clearWebData");
        reg("sharing", "shareText", "shareFile", "shareFileFromBase64", "printPage", "dial",
                "callNumber", "composeSms", "sendSms", "composeEmail", "pickContact",
                "insertCalendarEvent", "setAlarmClock", "setTimer", "openMap",
                "openAppStorePage");
        reg("location", "getLocation", "startLocationUpdates", "stopLocationUpdates",
                "getAddress");
        reg("camera_audio", "capturePhoto", "compressImage", "startCameraPreview",
                "stopCameraPreview", "setTorch", "startAudioRecording", "stopAudioRecording",
                "getAudioFileBase64", "speak", "stopSpeaking", "getVoices");
        reg("files", "pickFile", "writeFile", "saveToGallery", "pickMedia", "queryMedia",
                "readMediaFile", "readAppFile", "writeAppFile", "deleteAppFile", "listAppFiles",
                "lastAppFileError", "httpGet", "downloadBlobUrl", "downloadDataUri");
        reg("sensors", "startSensor", "stopSensor", "stopAllSensors", "irStatus", "irTransmit");
        reg("bluetooth", "bluetoothState", "requestEnableBluetooth", "bleStartScan",
                "bleStopScan", "bleConnect", "bleDisconnect", "bleDiscover", "bleRead",
                "bleWrite", "bleSubscribe", "bleUnsubscribe", "bleRequestMtu",
                "btBondedDevices", "btConnect", "btWrite", "btDisconnect");
        reg("nfc_biometric", "nfcState", "nfcStartReading", "nfcStopReading", "nfcWriteNdef",
                "nfcCancelWrite", "biometricStatus", "biometricAuthenticate", "secureStore",
                "secureLoad", "secureDelete");
        reg("contacts_calendar", "queryContacts", "insertContact", "updateContact",
                "deleteContact", "listCalendars", "queryEvents", "insertEvent", "updateEvent",
                "deleteEvent");
        reg("network", "nsdDiscover", "nsdStop", "tcpConnect", "tcpSend", "tcpClose", "udpSend",
                "udpListen", "udpClose");
        reg("admob", "adsInitialize", "adsCanRequestAds", "adsGetConsentStatus",
                "adsIsPrivacyOptionsRequired", "adsShowPrivacyOptionsForm", "adsResetConsent",
                "adsLoadBanner", "adsShowBanner", "adsHideBanner", "loadBannerAd",
                "showBannerAd", "hideBannerAd", "isBannerAdLoaded", "adsLoadInterstitial",
                "adsShowInterstitial", "loadInterstitialAd", "showInterstitialAd",
                "isInterstitialAdLoaded", "adsLoadRewarded", "adsShowRewarded",
                "loadRewardedAd", "showRewardedAd", "isRewardedAdLoaded");
    }

    private static void reg(String group, String... names) {
        for (String n : names) METHODS.put(n, group);
    }

    static final String CHANNEL_ID = "vexnesia_pro";
    static final String PREFS = "vexnesia_pro";
    static final String KEY_SCHEDULED = "scheduled_notifications";

    final Activity act;
    final WebView web;
    final FrameLayout root;
    final Handler main = new Handler(Looper.getMainLooper());
    final ExecutorService io = Executors.newCachedThreadPool();
    final Set<String> groups = new HashSet<>();
    final ProMediaFiles media;
    final ProConnectivity conn;
    final AdsEngine ads;

    private final AtomicInteger requestSeq = new AtomicInteger(2100);
    private final Map<Integer, ResultHandler> resultHandlers = new ConcurrentHashMap<>();
    private final Map<Integer, Runnable> permissionHandlers = new ConcurrentHashMap<>();
    private Set<String> declaredPermissions;
    String launchDeepLink;
    private LocationListener locationListener;
    private boolean locationUpdatesActive;
    private ScreenCapture screenCapture;

    ProBridge(Activity act, WebView web, FrameLayout root) {
        this.act = act;
        this.web = web;
        this.root = root;
        for (String g : BuildConfig.PRO_GROUPS.split(",")) {
            String v = g.trim();
            if (!v.isEmpty()) groups.add(v);
        }
        this.media = new ProMediaFiles(this);
        this.conn = new ProConnectivity(this);
        this.ads = new AdsEngineImpl(this);
        captureLaunchIntent(act.getIntent());
    }

    boolean enabled(String group) {
        return groups.contains(group);
    }

    void attach() {
        web.addJavascriptInterface(new Native(), "__AndroidNative");
    }

    void captureLaunchIntent(Intent intent) {
        if (intent == null) return;
        String deep = intent.getStringExtra("deep_link");
        if (deep == null && intent.getData() != null
                && Intent.ACTION_VIEW.equals(intent.getAction())) {
            deep = intent.getData().toString();
        }
        if (deep != null && !deep.isEmpty()) {
            launchDeepLink = deep;
            emit("deepLink", BridgeUtil.json("url", deep));
        }
    }

    public final class Native {
        @JavascriptInterface
        public void call(final String method, final String argsJson, final String id) {
            main.post(() -> dispatch(method, argsJson, id));
        }
    }

    private void dispatch(String method, String argsJson, final String id) {
        Cb cb = new Cb() {
            @Override public void ok(Object value) { resolveJs(id, true, value); }
            @Override public void err(String code, String message) {
                JSONObject e = BridgeUtil.json("code", code, "message", message,
                        "method", method, "group", METHODS.get(method));
                resolveJs(id, false, e);
            }
        };
        String group = METHODS.get(method);
        if (group == null) {
            cb.err("unknown_method", "Method tidak dikenal: " + method);
            return;
        }
        if (!enabled(group)) {
            cb.err("pro_group_not_enabled",
                    "Kelompok Fitur Pro '" + group + "' tidak diaktifkan untuk aplikasi ini.");
            return;
        }
        JSONArray raw;
        try {
            raw = new JSONArray(argsJson == null || argsJson.isEmpty() ? "[]" : argsJson);
        } catch (Exception e) {
            cb.err("invalid_arguments", "Argumen bukan JSON yang valid.");
            return;
        }
        BridgeUtil.Args args = new BridgeUtil.Args(raw);
        try {
            boolean handled;
            switch (group) {
                case "camera_audio":
                case "files":
                    handled = media.handle(method, args, cb);
                    break;
                case "sensors":
                case "bluetooth":
                case "nfc_biometric":
                case "contacts_calendar":
                case "network":
                    handled = conn.handle(method, args, cb);
                    break;
                case "admob":
                    handled = ads.handle(method, args, cb);
                    break;
                default:
                    handled = handleCore(method, args, cb);
                    break;
            }
            if (!handled) cb.err("not_implemented", "Method belum terimplementasi: " + method);
        } catch (SecurityException e) {
            cb.err("permission_denied", BridgeUtil.errMessage(e));
        } catch (Exception e) {
            cb.err("native_error", BridgeUtil.errMessage(e));
        }
    }

    private void resolveJs(String id, boolean ok, Object payload) {
        String json;
        if (payload == null) json = "null";
        else if (payload instanceof JSONObject || payload instanceof JSONArray) {
            json = payload.toString();
        } else if (payload instanceof Number || payload instanceof Boolean) {
            json = String.valueOf(payload);
        } else {
            json = JSONObject.quote(String.valueOf(payload));
        }
        String script = "window.__AndroidAPIResolve&&window.__AndroidAPIResolve("
                + JSONObject.quote(id) + "," + ok + "," + json + ");";
        main.post(() -> {
            try { web.evaluateJavascript(script, null); } catch (Exception ignored) {}
        });
    }

    void emit(String event, JSONObject data) {
        JSONObject detail = BridgeUtil.json("event", event, "data", data);
        String script = "(function(d){try{window.dispatchEvent(new CustomEvent('androidapi',"
                + "{detail:d}));window.dispatchEvent(new CustomEvent('androidapi:'+d.event,"
                + "{detail:d}));}catch(e){}})(" + detail.toString() + ");";
        main.post(() -> {
            try { web.evaluateJavascript(script, null); } catch (Exception ignored) {}
        });
    }

    /** Suntik window.AndroidAPI. Idempoten per halaman. */
    void injectJs() {
        JSONArray names = new JSONArray(METHODS.keySet());
        String script = "(function(){if(window.AndroidAPI&&window.AndroidAPI.__v)return;"
                + "var METHODS=" + names.toString() + ";"
                + "var seq=0,pending={},handlers={};"
                + "window.__AndroidAPIResolve=function(id,ok,payload){var p=pending[id];"
                + "if(!p)return;delete pending[id];if(ok){p.res(payload);}else{"
                + "var e=new Error((payload&&payload.message)||(payload&&payload.code)"
                + "||'android_api_error');e.code=payload&&payload.code;"
                + "e.group=payload&&payload.group;e.method=payload&&payload.method;p.rej(e);}};"
                + "function call(m,args){return new Promise(function(res,rej){"
                + "var id='c'+(++seq)+'_'+Date.now();pending[id]={res:res,rej:rej};"
                + "try{window.__AndroidNative.call(m,JSON.stringify(args),id);}"
                + "catch(e){delete pending[id];rej(e);}});}"
                + "var api={};"
                + "METHODS.forEach(function(m){api[m]=function(){"
                + "var args=Array.prototype.slice.call(arguments);"
                // blob: URL hanya bisa dibaca di halaman; ambil isinya di JS
                // lalu kirim base64 ke native untuk disimpan.
                + "if(m==='downloadBlobUrl'){"
                + "var o=(args[0]&&typeof args[0]==='object')?args[0]:{url:args[0],name:args[1]};"
                + "return fetch(o.url).then(function(r){return r.blob();}).then(function(bl){"
                + "return new Promise(function(res,rej){var fr=new FileReader();"
                + "fr.onload=function(){var s=String(fr.result);"
                + "call(m,[{name:o.name||'download',mime:o.mime||bl.type"
                + "||'application/octet-stream',directory:o.directory,"
                + "base64:s.substring(s.indexOf(',')+1)}]).then(res,rej);};"
                + "fr.onerror=function(){rej(fr.error);};fr.readAsDataURL(bl);});});}"
                + "return call(m,args);};});"
                + "Object.defineProperty(api,'__v',{value:1});"
                + "Object.defineProperty(api,'methods',{value:METHODS.slice()});"
                + "Object.defineProperty(api,'on',{value:function(ev,fn){"
                + "var h=function(e){fn(e.detail.data,e.detail);};"
                + "(handlers[ev]=handlers[ev]||[]).push({fn:fn,h:h});"
                + "window.addEventListener('androidapi:'+ev,h);"
                + "return function(){api.off(ev,fn);};}});"
                + "Object.defineProperty(api,'off',{value:function(ev,fn){"
                + "var list=handlers[ev]||[];handlers[ev]=list.filter(function(x){"
                + "if(fn&&x.fn!==fn)return true;"
                + "window.removeEventListener('androidapi:'+ev,x.h);return false;});}});"
                + "window.AndroidAPI=api;})();";
        try { web.evaluateJavascript(script, null); } catch (Exception ignored) {}
    }

    // ---- Routing hasil activity & izin dari MainActivity ----
    void startForResult(Intent intent, ResultHandler handler) {
        int code = requestSeq.incrementAndGet();
        resultHandlers.put(code, handler);
        try {
            act.startActivityForResult(intent, code);
        } catch (Exception e) {
            resultHandlers.remove(code);
            handler.onResult(Activity.RESULT_CANCELED, null);
        }
    }

    boolean onActivityResult(int requestCode, int resultCode, Intent data) {
        ResultHandler h = resultHandlers.remove(requestCode);
        if (h == null) return false;
        h.onResult(resultCode, data);
        return true;
    }

    boolean onRequestPermissionsResult(int requestCode) {
        Runnable r = permissionHandlers.remove(requestCode);
        if (r == null) return false;
        r.run();
        return true;
    }

    void destroy() {
        stopLocationUpdatesInternal();
        if (screenCapture != null) screenCapture.stop();
        media.destroy();
        conn.destroy();
        ads.destroy();
        io.shutdownNow();
    }

    // ---- Izin ----
    Set<String> declaredPermissions() {
        if (declaredPermissions == null) {
            declaredPermissions = new HashSet<>();
            try {
                PackageInfo info = act.getPackageManager().getPackageInfo(
                        act.getPackageName(), PackageManager.GET_PERMISSIONS);
                if (info.requestedPermissions != null) {
                    for (String p : info.requestedPermissions) declaredPermissions.add(p);
                }
            } catch (Exception ignored) {}
        }
        return declaredPermissions;
    }

    boolean hasPerm(String permission) {
        if (permission == null) return true;
        return act.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Minta izin runtime yang belum diberikan, lalu jalankan granted.
     * Izin yang tidak dideklarasikan di manifest (kelompok tidak dipilih)
     * langsung reject permission_not_declared, tidak pernah diminta ke user.
     */
    void ensurePermissions(String[] permissions, Cb cb, Runnable granted) {
        List<String> missing = new ArrayList<>();
        for (String p : permissions) {
            if (p == null || hasPerm(p)) continue;
            if (!declaredPermissions().contains(p)) {
                cb.err("permission_not_declared",
                        "Izin " + p + " tidak dideklarasikan untuk aplikasi ini.");
                return;
            }
            missing.add(p);
        }
        if (missing.isEmpty()) {
            granted.run();
            return;
        }
        int code = requestSeq.incrementAndGet();
        permissionHandlers.put(code, () -> {
            for (String p : missing) {
                if (!hasPerm(p)) {
                    cb.err("permission_denied", "Izin ditolak: " + p);
                    return;
                }
            }
            granted.run();
        });
        act.requestPermissions(missing.toArray(new String[0]), code);
    }

    /** Nama izin ramah -> konstanta Android. Null bila tidak perlu runtime. */
    static String mapPermission(String name) {
        if (name == null) return null;
        String n = name.trim();
        if (n.startsWith("android.permission.")) return n;
        switch (n.toLowerCase(Locale.US).replace('-', '_')) {
            case "camera": return Manifest.permission.CAMERA;
            case "microphone": case "record_audio": case "audio_record":
                return Manifest.permission.RECORD_AUDIO;
            case "location": case "fine_location": case "gps":
                return Manifest.permission.ACCESS_FINE_LOCATION;
            case "coarse_location": return Manifest.permission.ACCESS_COARSE_LOCATION;
            case "notifications": case "notification": case "post_notifications":
                return Build.VERSION.SDK_INT >= 33
                        ? Manifest.permission.POST_NOTIFICATIONS : null;
            case "contacts": case "read_contacts": return Manifest.permission.READ_CONTACTS;
            case "write_contacts": return Manifest.permission.WRITE_CONTACTS;
            case "calendar": case "read_calendar": return Manifest.permission.READ_CALENDAR;
            case "write_calendar": return Manifest.permission.WRITE_CALENDAR;
            case "sms": case "send_sms": return Manifest.permission.SEND_SMS;
            case "read_sms": return Manifest.permission.READ_SMS;
            case "phone": case "call_phone": case "call": return Manifest.permission.CALL_PHONE;
            case "read_phone_state": return Manifest.permission.READ_PHONE_STATE;
            case "bluetooth_connect":
                return Build.VERSION.SDK_INT >= 31
                        ? Manifest.permission.BLUETOOTH_CONNECT : null;
            case "bluetooth_scan":
                return Build.VERSION.SDK_INT >= 31
                        ? Manifest.permission.BLUETOOTH_SCAN : null;
            case "bluetooth_advertise":
                return Build.VERSION.SDK_INT >= 31
                        ? Manifest.permission.BLUETOOTH_ADVERTISE : null;
            case "bluetooth": return Build.VERSION.SDK_INT >= 31
                    ? Manifest.permission.BLUETOOTH_CONNECT : null;
            case "nearby_wifi": case "nearby_wifi_devices":
                return Build.VERSION.SDK_INT >= 33
                        ? Manifest.permission.NEARBY_WIFI_DEVICES : null;
            case "body_sensors": return Manifest.permission.BODY_SENSORS;
            case "activity_recognition":
                return Build.VERSION.SDK_INT >= 29
                        ? Manifest.permission.ACTIVITY_RECOGNITION : null;
            case "media_images": case "read_media_images":
                return Build.VERSION.SDK_INT >= 33
                        ? Manifest.permission.READ_MEDIA_IMAGES
                        : Manifest.permission.READ_EXTERNAL_STORAGE;
            case "media_video": case "read_media_video":
                return Build.VERSION.SDK_INT >= 33
                        ? Manifest.permission.READ_MEDIA_VIDEO
                        : Manifest.permission.READ_EXTERNAL_STORAGE;
            case "media_audio": case "read_media_audio":
                return Build.VERSION.SDK_INT >= 33
                        ? Manifest.permission.READ_MEDIA_AUDIO
                        : Manifest.permission.READ_EXTERNAL_STORAGE;
            case "storage": case "read_external_storage":
                return Manifest.permission.READ_EXTERNAL_STORAGE;
            case "write_external_storage":
                return Manifest.permission.WRITE_EXTERNAL_STORAGE;
            case "nfc": return Manifest.permission.NFC;
            case "vibrate": return Manifest.permission.VIBRATE;
            case "biometric": case "use_biometric": return Manifest.permission.USE_BIOMETRIC;
            case "exact_alarm": case "schedule_exact_alarm":
                return Build.VERSION.SDK_INT >= 31
                        ? Manifest.permission.SCHEDULE_EXACT_ALARM : null;
            case "ad_id": return "com.google.android.gms.permission.AD_ID";
            default: return "__unknown__:" + n;
        }
    }

    private JSONObject permissionStatus(String input) {
        String perm = mapPermission(input);
        JSONObject o = BridgeUtil.json("permission", input, "androidPermission", perm);
        if (perm == null) {
            BridgeUtil.put(o, "granted", true);
            BridgeUtil.put(o, "status", "granted");
            BridgeUtil.put(o, "declared", true);
            return o;
        }
        if (perm.startsWith("__unknown__")) {
            BridgeUtil.put(o, "granted", false);
            BridgeUtil.put(o, "status", "unknown_permission");
            BridgeUtil.put(o, "declared", false);
            return o;
        }
        boolean declared = declaredPermissions().contains(perm);
        boolean granted = hasPerm(perm);
        BridgeUtil.put(o, "declared", declared);
        BridgeUtil.put(o, "granted", granted);
        BridgeUtil.put(o, "status", !declared ? "not_declared"
                : granted ? "granted" : "denied");
        BridgeUtil.put(o, "shouldShowRationale",
                declared && !granted
                        && act.shouldShowRequestPermissionRationale(perm));
        return o;
    }

    private List<String> permissionInputs(BridgeUtil.Args a) {
        List<String> out = new ArrayList<>();
        JSONArray arr = a.arr("permissions", 0);
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) out.add(arr.optString(i));
        } else {
            String one = a.s("permission", 0, null);
            if (one != null) out.add(one);
            else if (a.raw.length() > 0) {
                for (int i = 0; i < a.raw.length(); i++) out.add(a.raw.optString(i));
            }
        }
        return out;
    }

    private void requestPermissionsImpl(BridgeUtil.Args a, Cb cb, boolean detailed) {
        List<String> inputs = permissionInputs(a);
        if (inputs.isEmpty()) {
            cb.err("invalid_arguments", "Sebutkan izin yang diminta.");
            return;
        }
        List<String> toRequest = new ArrayList<>();
        for (String input : inputs) {
            String perm = mapPermission(input);
            if (perm == null || perm.startsWith("__unknown__")) continue;
            if (declaredPermissions().contains(perm) && !hasPerm(perm)
                    && !toRequest.contains(perm)) {
                toRequest.add(perm);
            }
        }
        Runnable finish = () -> {
            if (detailed) {
                JSONArray arr = new JSONArray();
                for (String input : inputs) arr.put(permissionStatus(input));
                cb.ok(arr);
            } else if (inputs.size() == 1 && a.arr("permissions", 0) == null
                    && a.raw.length() <= 1) {
                // requestPermission tunggal: kembalikan objek status.
                cb.ok(permissionStatus(inputs.get(0)));
            } else {
                JSONObject map = new JSONObject();
                for (String input : inputs) {
                    BridgeUtil.put(map, input,
                            permissionStatus(input).optBoolean("granted"));
                }
                cb.ok(map);
            }
        };
        if (toRequest.isEmpty()) {
            finish.run();
            return;
        }
        int code = requestSeq.incrementAndGet();
        permissionHandlers.put(code, finish);
        act.requestPermissions(toRequest.toArray(new String[0]), code);
    }

    // ---- Akses khusus (special access) ----
    private boolean canUseSpecial(String type) {
        if (type == null) return false;
        switch (type.toLowerCase(Locale.US).replace('-', '_')) {
            case "exact_alarm": case "schedule_exact_alarm": return canScheduleExact();
            case "overlay": case "draw_over_apps": case "system_alert_window":
                return Settings.canDrawOverlays(act);
            case "write_settings": case "modify_system_settings":
                return Settings.System.canWrite(act);
            case "dnd": case "notification_policy": case "do_not_disturb": {
                NotificationManager nm = (NotificationManager)
                        act.getSystemService(Context.NOTIFICATION_SERVICE);
                return nm != null && nm.isNotificationPolicyAccessGranted();
            }
            case "install_unknown_apps": case "request_install_packages":
                return Build.VERSION.SDK_INT < 26
                        || act.getPackageManager().canRequestPackageInstalls();
            case "manage_storage": case "all_files_access":
                return Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager();
            case "battery_optimization": case "ignore_battery_optimizations": {
                PowerManager pm = (PowerManager) act.getSystemService(Context.POWER_SERVICE);
                return pm != null && pm.isIgnoringBatteryOptimizations(act.getPackageName());
            }
            case "usage_access": case "usage_stats": {
                android.app.AppOpsManager ops = (android.app.AppOpsManager)
                        act.getSystemService(Context.APP_OPS_SERVICE);
                if (ops == null) return false;
                int mode = ops.checkOpNoThrow(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                        android.os.Process.myUid(), act.getPackageName());
                return mode == android.app.AppOpsManager.MODE_ALLOWED;
            }
            case "notifications": {
                NotificationManager nm = (NotificationManager)
                        act.getSystemService(Context.NOTIFICATION_SERVICE);
                return nm != null && nm.areNotificationsEnabled();
            }
            default: return false;
        }
    }

    private Intent specialAccessIntent(String type) {
        String pkg = act.getPackageName();
        if (type == null) return null;
        switch (type.toLowerCase(Locale.US).replace('-', '_')) {
            case "exact_alarm": case "schedule_exact_alarm":
                if (Build.VERSION.SDK_INT >= 31) {
                    return new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:" + pkg));
                }
                return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + pkg));
            case "overlay": case "draw_over_apps": case "system_alert_window":
                return new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + pkg));
            case "write_settings": case "modify_system_settings":
                return new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                        Uri.parse("package:" + pkg));
            case "dnd": case "notification_policy": case "do_not_disturb":
                return new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
            case "install_unknown_apps": case "request_install_packages":
                if (Build.VERSION.SDK_INT >= 26) {
                    return new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + pkg));
                }
                return new Intent(Settings.ACTION_SECURITY_SETTINGS);
            case "manage_storage": case "all_files_access":
                if (Build.VERSION.SDK_INT >= 30) {
                    return new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:" + pkg));
                }
                return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + pkg));
            case "battery_optimization": case "ignore_battery_optimizations":
                return new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + pkg));
            case "usage_access": case "usage_stats":
                return new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
            case "notifications":
                return notificationSettingsIntent();
            case "accessibility":
                return new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            case "notification_listener":
                return new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            case "vpn":
                return new Intent(Settings.ACTION_VPN_SETTINGS);
            default: return null;
        }
    }

    private Intent notificationSettingsIntent() {
        if (Build.VERSION.SDK_INT >= 26) {
            Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            i.putExtra(Settings.EXTRA_APP_PACKAGE, act.getPackageName());
            return i;
        }
        return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + act.getPackageName()));
    }

    boolean canScheduleExact() {
        if (Build.VERSION.SDK_INT < 31) return true;
        AlarmManager am = (AlarmManager) act.getSystemService(Context.ALARM_SERVICE);
        return am != null && am.canScheduleExactAlarms();
    }

    // ---- Notifikasi ----
    static void ensureChannel(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager)
                ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || nm.getNotificationChannel(CHANNEL_ID) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                "Notifikasi Aplikasi", NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("Notifikasi dari aplikasi ini");
        nm.createNotificationChannel(ch);
    }

    static void postNotification(Context ctx, int id, String title, String body,
                                 String deepLink) {
        ensureChannel(ctx);
        Intent open = new Intent(ctx, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (deepLink != null && !deepLink.isEmpty()) open.putExtra("deep_link", deepLink);
        PendingIntent pi = PendingIntent.getActivity(ctx, id, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title == null || title.isEmpty()
                        ? BuildConfig.APP_NAME : title)
                .setContentText(body == null ? "" : body)
                .setStyle(new NotificationCompat.BigTextStyle()
                        .bigText(body == null ? "" : body))
                .setAutoCancel(true)
                .setContentIntent(pi)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT);
        NotificationManager nm = (NotificationManager)
                ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(id, b.build());
    }

    private Vibrator vibrator() {
        if (Build.VERSION.SDK_INT >= 31) {
            VibratorManager vm = (VibratorManager)
                    act.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            return vm == null ? null : vm.getDefaultVibrator();
        }
        return (Vibrator) act.getSystemService(Context.VIBRATOR_SERVICE);
    }

    private JSONObject scheduledStore() {
        SharedPreferences prefs = act.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        try {
            return new JSONObject(prefs.getString(KEY_SCHEDULED, "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private void saveScheduledStore(JSONObject store) {
        act.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_SCHEDULED, store.toString()).apply();
    }

    static PendingIntent scheduledPendingIntent(Context ctx, int id, String title,
                                                String body, String deepLink) {
        Intent i = new Intent(ctx, ScheduledNotificationReceiver.class);
        i.setAction("id.webtoapk.template.SCHEDULED_NOTIFICATION");
        i.putExtra("id", id);
        i.putExtra("title", title);
        i.putExtra("body", body);
        i.putExtra("deep_link", deepLink);
        return PendingIntent.getBroadcast(ctx, id, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Pasang ulang semua jadwal tersimpan (dipakai sesudah reboot). */
    static void rescheduleAll(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        JSONObject store;
        try {
            store = new JSONObject(prefs.getString(KEY_SCHEDULED, "{}"));
        } catch (Exception e) {
            return;
        }
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        long now = System.currentTimeMillis();
        JSONArray names = store.names();
        if (names == null) return;
        for (int i = 0; i < names.length(); i++) {
            String key = names.optString(i);
            JSONObject item = store.optJSONObject(key);
            if (item == null) continue;
            long at = item.optLong("at", 0);
            if (at <= now) continue;
            int id = item.optInt("id", 0);
            PendingIntent pi = scheduledPendingIntent(ctx, id,
                    item.optString("title"), item.optString("body"),
                    item.optString("deepLink"));
            boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
            try {
                if (exact && Build.VERSION.SDK_INT >= 23) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                } else if (Build.VERSION.SDK_INT >= 23) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                } else {
                    am.set(AlarmManager.RTC_WAKEUP, at, pi);
                }
            } catch (Exception ignored) {}
        }
    }

    // ---- Dispatch kelompok inti ----
    private boolean handleCore(String method, BridgeUtil.Args a, Cb cb) {
        switch (method) {
            // notifications
            case "showToast": {
                String text = a.s("text", 0, a.s("message", ""));
                boolean isLong = a.b("long", 1, false)
                        || "long".equalsIgnoreCase(a.s("duration", ""));
                Toast.makeText(act, text,
                        isLong ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
                cb.ok(true);
                return true;
            }
            case "vibrate": {
                Vibrator v = vibrator();
                if (v == null || !v.hasVibrator()) {
                    cb.err("not_supported", "Perangkat tidak punya vibrator.");
                    return true;
                }
                long ms = Math.max(1, Math.min(10000, a.l("durationMs", 0, 200)));
                int amp = a.i("amplitude", -1);
                if (Build.VERSION.SDK_INT >= 26) {
                    int amplitude = amp >= 1 && amp <= 255 ? amp
                            : VibrationEffect.DEFAULT_AMPLITUDE;
                    v.vibrate(VibrationEffect.createOneShot(ms, amplitude));
                } else {
                    v.vibrate(ms);
                }
                cb.ok(true);
                return true;
            }
            case "vibratePattern": {
                Vibrator v = vibrator();
                if (v == null || !v.hasVibrator()) {
                    cb.err("not_supported", "Perangkat tidak punya vibrator.");
                    return true;
                }
                JSONArray arr = a.arr("pattern", 0);
                if (arr == null || arr.length() == 0) {
                    cb.err("invalid_arguments", "pattern harus array milidetik.");
                    return true;
                }
                long[] pattern = new long[arr.length()];
                for (int i = 0; i < arr.length(); i++) {
                    pattern[i] = Math.max(0, Math.min(10000, arr.optLong(i)));
                }
                int repeat = a.i("repeat", -1);
                if (Build.VERSION.SDK_INT >= 26) {
                    v.vibrate(VibrationEffect.createWaveform(pattern, repeat));
                } else {
                    v.vibrate(pattern, repeat);
                }
                cb.ok(true);
                return true;
            }
            case "cancelVibrate": {
                Vibrator v = vibrator();
                if (v != null) v.cancel();
                cb.ok(true);
                return true;
            }
            case "getPushToken": {
                String token = act.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .getString("push_token", "");
                JSONObject o = new JSONObject();
                o.put("enabled", BuildConfig.PUSH_ENABLED);
                o.put("token", token == null ? "" : token);
                cb.ok(o);
                break;
            }
            case "showNotification": {
                int id = a.i("id", 1);
                postNotification(act, id, a.s("title", 0, BuildConfig.APP_NAME),
                        a.s("body", 1, a.s("text", "")),
                        a.s("deepLink", a.s("url", null)));
                NotificationManager nm = (NotificationManager)
                        act.getSystemService(Context.NOTIFICATION_SERVICE);
                cb.ok(BridgeUtil.json("id", id, "shown",
                        nm != null && nm.areNotificationsEnabled()));
                return true;
            }
            case "cancelNotification": {
                NotificationManager nm = (NotificationManager)
                        act.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) nm.cancel(a.i("id", 0, 1));
                cb.ok(true);
                return true;
            }
            case "cancelAllNotifications": {
                NotificationManager nm = (NotificationManager)
                        act.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) nm.cancelAll();
                cb.ok(true);
                return true;
            }
            case "requestNotificationPermission": {
                if (Build.VERSION.SDK_INT < 33) {
                    NotificationManager nm = (NotificationManager)
                            act.getSystemService(Context.NOTIFICATION_SERVICE);
                    cb.ok(BridgeUtil.json("granted",
                            nm != null && nm.areNotificationsEnabled(),
                            "status", "not_required"));
                    return true;
                }
                if (!declaredPermissions().contains(Manifest.permission.POST_NOTIFICATIONS)) {
                    cb.err("permission_not_declared",
                            "Izin notifikasi tidak dideklarasikan untuk aplikasi ini.");
                    return true;
                }
                if (hasPerm(Manifest.permission.POST_NOTIFICATIONS)) {
                    cb.ok(BridgeUtil.json("granted", true, "status", "granted"));
                    return true;
                }
                int code = requestSeq.incrementAndGet();
                permissionHandlers.put(code, () -> {
                    boolean granted = hasPerm(Manifest.permission.POST_NOTIFICATIONS);
                    cb.ok(BridgeUtil.json("granted", granted,
                            "status", granted ? "granted" : "denied"));
                });
                act.requestPermissions(
                        new String[]{Manifest.permission.POST_NOTIFICATIONS}, code);
                return true;
            }
            case "scheduleNotification": {
                int id = a.i("id", (int) (System.currentTimeMillis() % 100000) + 1000);
                String title = a.s("title", BuildConfig.APP_NAME);
                String body = a.s("body", a.s("text", ""));
                String deep = a.s("deepLink", a.s("url", null));
                long at = a.l("at", a.l("timestamp", 0));
                long delay = a.l("delayMs", a.l("delay", 0));
                if (at <= 0 && delay > 0) at = System.currentTimeMillis() + delay;
                if (at <= System.currentTimeMillis()) {
                    cb.err("invalid_arguments",
                            "Waktu jadwal harus di masa depan (at/timestamp/delayMs).");
                    return true;
                }
                AlarmManager am = (AlarmManager) act.getSystemService(Context.ALARM_SERVICE);
                if (am == null) {
                    cb.err("not_supported", "AlarmManager tidak tersedia.");
                    return true;
                }
                PendingIntent pi = scheduledPendingIntent(act, id, title, body, deep);
                boolean exact = canScheduleExact() && a.b("exact", true);
                try {
                    if (exact && Build.VERSION.SDK_INT >= 23) {
                        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                    } else if (Build.VERSION.SDK_INT >= 23) {
                        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                    } else {
                        am.set(AlarmManager.RTC_WAKEUP, at, pi);
                    }
                } catch (SecurityException e) {
                    // Izin alarm tepat dicabut di tengah jalan: jatuh ke tidak tepat.
                    exact = false;
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                }
                JSONObject store = scheduledStore();
                BridgeUtil.put(store, String.valueOf(id), BridgeUtil.json(
                        "id", id, "title", title, "body", body,
                        "deepLink", deep, "at", at));
                saveScheduledStore(store);
                cb.ok(BridgeUtil.json("id", id, "at", at, "exact", exact));
                return true;
            }
            case "cancelScheduledNotification": {
                int id = a.i("id", 0, -1);
                AlarmManager am = (AlarmManager) act.getSystemService(Context.ALARM_SERVICE);
                JSONObject store = scheduledStore();
                if (id >= 0) {
                    if (am != null) {
                        am.cancel(scheduledPendingIntent(act, id, "", "", null));
                    }
                    store.remove(String.valueOf(id));
                } else {
                    JSONArray names = store.names();
                    if (am != null && names != null) {
                        for (int i = 0; i < names.length(); i++) {
                            int sid = store.optJSONObject(names.optString(i)) == null
                                    ? -1 : store.optJSONObject(names.optString(i)).optInt("id", -1);
                            if (sid >= 0) am.cancel(scheduledPendingIntent(act, sid, "", "", null));
                        }
                    }
                    store = new JSONObject();
                }
                saveScheduledStore(store);
                cb.ok(true);
                return true;
            }
            case "canScheduleExactAlarms":
                cb.ok(canScheduleExact());
                return true;
            case "openExactAlarmSettings": {
                Intent i = specialAccessIntent("exact_alarm");
                try {
                    act.startActivity(i);
                    cb.ok(true);
                } catch (Exception e) {
                    cb.err("settings_unavailable", BridgeUtil.errMessage(e));
                }
                return true;
            }
            case "openNotificationSettings":
                try {
                    act.startActivity(notificationSettingsIntent());
                    cb.ok(true);
                } catch (Exception e) {
                    cb.err("settings_unavailable", BridgeUtil.errMessage(e));
                }
                return true;
            case "getDndStatus": {
                NotificationManager nm = (NotificationManager)
                        act.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm == null) {
                    cb.err("not_supported", "NotificationManager tidak tersedia.");
                    return true;
                }
                int filter = nm.getCurrentInterruptionFilter();
                String name;
                switch (filter) {
                    case NotificationManager.INTERRUPTION_FILTER_ALL: name = "all"; break;
                    case NotificationManager.INTERRUPTION_FILTER_PRIORITY:
                        name = "priority"; break;
                    case NotificationManager.INTERRUPTION_FILTER_NONE: name = "none"; break;
                    case NotificationManager.INTERRUPTION_FILTER_ALARMS:
                        name = "alarms"; break;
                    default: name = "unknown"; break;
                }
                cb.ok(BridgeUtil.json(
                        "filter", name,
                        "filterCode", filter,
                        "dndActive", filter != NotificationManager.INTERRUPTION_FILTER_ALL
                                && filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN,
                        "policyAccessGranted", nm.isNotificationPolicyAccessGranted(),
                        "notificationsEnabled", nm.areNotificationsEnabled()));
                return true;
            }

            // permissions
            case "hasPermission": {
                String input = a.s("permission", 0, null);
                if (input == null) {
                    cb.err("invalid_arguments", "Sebutkan nama izin.");
                    return true;
                }
                cb.ok(permissionStatus(input).optBoolean("granted"));
                return true;
            }
            case "requestPermission":
            case "requestPermissions":
                requestPermissionsImpl(a, cb, false);
                return true;
            case "requestPermissionsDetailed":
                requestPermissionsImpl(a, cb, true);
                return true;
            case "getPermissionStatus": {
                String input = a.s("permission", 0, null);
                if (input == null) {
                    JSONArray arr = new JSONArray();
                    for (String p : declaredPermissions()) arr.put(permissionStatus(p));
                    cb.ok(arr);
                } else {
                    cb.ok(permissionStatus(input));
                }
                return true;
            }
            case "getDeclaredPermissions": {
                JSONArray arr = new JSONArray();
                List<String> sorted = new ArrayList<>(declaredPermissions());
                java.util.Collections.sort(sorted);
                for (String p : sorted) arr.put(p);
                cb.ok(arr);
                return true;
            }
            case "shouldShowRequestPermissionRationale": {
                String input = a.s("permission", 0, null);
                String perm = mapPermission(input);
                if (perm == null || perm.startsWith("__unknown__")) {
                    cb.ok(false);
                } else {
                    cb.ok(act.shouldShowRequestPermissionRationale(perm));
                }
                return true;
            }
            case "canUseSpecialAccess": {
                String type = a.s("type", 0, a.s("access", null));
                if (type == null) {
                    cb.err("invalid_arguments", "Sebutkan jenis akses khusus.");
                    return true;
                }
                cb.ok(BridgeUtil.json("type", type, "granted", canUseSpecial(type)));
                return true;
            }
            case "openSpecialAccessSettings": {
                String type = a.s("type", 0, a.s("access", null));
                Intent i = specialAccessIntent(type);
                if (i == null) {
                    cb.err("invalid_arguments", "Jenis akses khusus tidak dikenal: " + type);
                    return true;
                }
                try {
                    act.startActivity(i);
                    cb.ok(true);
                } catch (Exception e) {
                    cb.err("settings_unavailable", BridgeUtil.errMessage(e));
                }
                return true;
            }
            case "openAppSettings":
                try {
                    act.startActivity(new Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + act.getPackageName())));
                    cb.ok(true);
                } catch (Exception e) {
                    cb.err("settings_unavailable", BridgeUtil.errMessage(e));
                }
                return true;
            case "openSettings": {
                String page = a.s("page", 0, "main");
                Intent i;
                switch (page == null ? "main" : page.toLowerCase(Locale.US)) {
                    case "wifi": i = new Intent(Settings.ACTION_WIFI_SETTINGS); break;
                    case "bluetooth": i = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS); break;
                    case "location": i = new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS); break;
                    case "display": i = new Intent(Settings.ACTION_DISPLAY_SETTINGS); break;
                    case "sound": i = new Intent(Settings.ACTION_SOUND_SETTINGS); break;
                    case "battery":
                        i = new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS); break;
                    case "apps": i = new Intent(Settings.ACTION_APPLICATION_SETTINGS); break;
                    case "app": case "app_details":
                        i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + act.getPackageName())); break;
                    case "notifications": i = notificationSettingsIntent(); break;
                    case "date": i = new Intent(Settings.ACTION_DATE_SETTINGS); break;
                    case "security": i = new Intent(Settings.ACTION_SECURITY_SETTINGS); break;
                    case "nfc":
                        i = new Intent(Settings.ACTION_NFC_SETTINGS); break;
                    default: i = new Intent(Settings.ACTION_SETTINGS); break;
                }
                try {
                    act.startActivity(i);
                    cb.ok(true);
                } catch (Exception e) {
                    cb.err("settings_unavailable", BridgeUtil.errMessage(e));
                }
                return true;
            }
            default:
                return handleDeviceSharingLocation(method, a, cb);
        }
    }

    // ---- device / sharing / location ----
    private boolean handleDeviceSharingLocation(String method, BridgeUtil.Args a, Cb cb) {
        switch (method) {
            case "getDeviceInfo": {
                DisplayMetrics dm = act.getResources().getDisplayMetrics();
                ActivityManager am = (ActivityManager)
                        act.getSystemService(Context.ACTIVITY_SERVICE);
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                if (am != null) am.getMemoryInfo(mi);
                StatFs stat = new StatFs(act.getFilesDir().getAbsolutePath());
                String androidId = Settings.Secure.getString(
                        act.getContentResolver(), Settings.Secure.ANDROID_ID);
                JSONObject o = BridgeUtil.json(
                        "manufacturer", Build.MANUFACTURER,
                        "brand", Build.BRAND,
                        "model", Build.MODEL,
                        "device", Build.DEVICE,
                        "product", Build.PRODUCT,
                        "hardware", Build.HARDWARE,
                        "androidVersion", Build.VERSION.RELEASE,
                        "sdkInt", Build.VERSION.SDK_INT,
                        "securityPatch", Build.VERSION.SECURITY_PATCH,
                        "fingerprint", Build.FINGERPRINT,
                        "androidId", androidId,
                        "language", Locale.getDefault().toLanguageTag(),
                        "timezone", TimeZone.getDefault().getID(),
                        "screenWidthPx", dm.widthPixels,
                        "screenHeightPx", dm.heightPixels,
                        "density", (double) dm.density,
                        "densityDpi", dm.densityDpi,
                        "cpuCores", Runtime.getRuntime().availableProcessors(),
                        "totalMemoryBytes", mi.totalMem,
                        "availableMemoryBytes", mi.availMem,
                        "storageTotalBytes", stat.getTotalBytes(),
                        "storageAvailableBytes", stat.getAvailableBytes(),
                        "isEmulator", Build.FINGERPRINT.startsWith("generic")
                                || Build.MODEL.contains("Emulator"));
                JSONArray abis = new JSONArray();
                for (String abi : Build.SUPPORTED_ABIS) abis.put(abi);
                BridgeUtil.put(o, "supportedAbis", abis);
                cb.ok(o);
                return true;
            }
            case "getAppInfo": {
                try {
                    PackageInfo info = act.getPackageManager()
                            .getPackageInfo(act.getPackageName(), 0);
                    long versionCode = Build.VERSION.SDK_INT >= 28
                            ? info.getLongVersionCode() : info.versionCode;
                    String installer = null;
                    try {
                        if (Build.VERSION.SDK_INT >= 30) {
                            installer = act.getPackageManager()
                                    .getInstallSourceInfo(act.getPackageName())
                                    .getInstallingPackageName();
                        } else {
                            installer = act.getPackageManager()
                                    .getInstallerPackageName(act.getPackageName());
                        }
                    } catch (Exception ignored) {}
                    cb.ok(BridgeUtil.json(
                            "appName", BuildConfig.APP_NAME,
                            "packageName", act.getPackageName(),
                            "versionName", info.versionName,
                            "versionCode", versionCode,
                            "minSdk", info.applicationInfo.minSdkVersion,
                            "targetSdk", info.applicationInfo.targetSdkVersion,
                            "firstInstallTime", info.firstInstallTime,
                            "lastUpdateTime", info.lastUpdateTime,
                            "installerPackage", installer,
                            "websiteUrl", BuildConfig.WEBSITE_URL,
                            "proGroups", new JSONArray(groups),
                            "methods", new JSONArray(METHODS.keySet())));
                } catch (Exception e) {
                    cb.err("native_error", BridgeUtil.errMessage(e));
                }
                return true;
            }
            case "getBatteryLevel": {
                Intent battery = act.registerReceiver(null,
                        new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                if (battery == null) {
                    cb.err("not_supported", "Status baterai tidak tersedia.");
                    return true;
                }
                int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                int status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                int plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                int temp = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
                cb.ok(BridgeUtil.json(
                        "level", level >= 0 && scale > 0 ? level * 100 / scale : -1,
                        "charging", status == BatteryManager.BATTERY_STATUS_CHARGING
                                || status == BatteryManager.BATTERY_STATUS_FULL,
                        "plugged", plugged != 0,
                        "temperatureCelsius", temp / 10.0,
                        "technology", battery.getStringExtra(
                                BatteryManager.EXTRA_TECHNOLOGY)));
                return true;
            }
            case "isOnline": {
                cb.ok(networkCapabilities() != null);
                return true;
            }
            case "getNetworkType": {
                NetworkCapabilities caps = networkCapabilities();
                if (caps == null) {
                    cb.ok(BridgeUtil.json("type", "none", "online", false));
                    return true;
                }
                String type = "other";
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) type = "wifi";
                else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                    type = "cellular";
                } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                    type = "ethernet";
                } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    type = "vpn";
                } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) {
                    type = "bluetooth";
                }
                cb.ok(BridgeUtil.json(
                        "type", type,
                        "online", caps.hasCapability(
                                NetworkCapabilities.NET_CAPABILITY_INTERNET),
                        "validated", caps.hasCapability(
                                NetworkCapabilities.NET_CAPABILITY_VALIDATED),
                        "metered", !caps.hasCapability(
                                NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
                        "downstreamKbps", caps.getLinkDownstreamBandwidthKbps(),
                        "upstreamKbps", caps.getLinkUpstreamBandwidthKbps()));
                return true;
            }
            case "getWifiInfo": {
                WifiManager wm = (WifiManager) act.getApplicationContext()
                        .getSystemService(Context.WIFI_SERVICE);
                if (wm == null) {
                    cb.err("not_supported", "Wi-Fi tidak tersedia.");
                    return true;
                }
                WifiInfo info = wm.getConnectionInfo();
                JSONObject o = BridgeUtil.json("enabled", wm.isWifiEnabled());
                if (info != null) {
                    String ssid = info.getSSID();
                    if (ssid != null) ssid = ssid.replaceAll("^\"|\"$", "");
                    BridgeUtil.put(o, "ssid", ssid);
                    BridgeUtil.put(o, "bssid", info.getBSSID());
                    BridgeUtil.put(o, "rssi", info.getRssi());
                    BridgeUtil.put(o, "linkSpeedMbps", info.getLinkSpeed());
                    BridgeUtil.put(o, "frequencyMhz", info.getFrequency());
                    int ip = info.getIpAddress();
                    BridgeUtil.put(o, "ipAddress", ip == 0 ? null
                            : (ip & 0xff) + "." + ((ip >> 8) & 0xff) + "."
                                    + ((ip >> 16) & 0xff) + "." + ((ip >> 24) & 0xff));
                    BridgeUtil.put(o, "networkId", info.getNetworkId());
                }
                cb.ok(o);
                return true;
            }
            case "getTelephonyInfo": {
                TelephonyManager tm = (TelephonyManager)
                        act.getSystemService(Context.TELEPHONY_SERVICE);
                if (tm == null) {
                    cb.err("not_supported", "Teleponi tidak tersedia.");
                    return true;
                }
                JSONObject o = BridgeUtil.json(
                        "networkOperatorName", tm.getNetworkOperatorName(),
                        "networkOperator", tm.getNetworkOperator(),
                        "simOperatorName", tm.getSimOperatorName(),
                        "simCountryIso", tm.getSimCountryIso(),
                        "networkCountryIso", tm.getNetworkCountryIso(),
                        "phoneType", tm.getPhoneType(),
                        "simState", tm.getSimState(),
                        "isNetworkRoaming", tm.isNetworkRoaming());
                try {
                    BridgeUtil.put(o, "dataNetworkType", tm.getDataNetworkType());
                } catch (SecurityException ignored) {
                    BridgeUtil.put(o, "dataNetworkType", null);
                }
                if (hasPerm(Manifest.permission.READ_PHONE_STATE)) {
                    try {
                        BridgeUtil.put(o, "line1Number", tm.getLine1Number());
                    } catch (SecurityException ignored) {}
                }
                cb.ok(o);
                return true;
            }
            case "getScreenBrightness": {
                float windowBrightness = act.getWindow().getAttributes().screenBrightness;
                int system = -1;
                try {
                    system = Settings.System.getInt(act.getContentResolver(),
                            Settings.System.SCREEN_BRIGHTNESS);
                } catch (Exception ignored) {}
                cb.ok(BridgeUtil.json(
                        "windowBrightness", windowBrightness < 0
                                ? null : (double) windowBrightness,
                        "systemBrightness", system,
                        "systemBrightnessPercent", system < 0 ? null : system * 100 / 255,
                        "canWriteSystemSettings", Settings.System.canWrite(act)));
                return true;
            }
            case "setScreenBrightness": {
                double value = a.d("brightness", 0, a.d("value", -1));
                if (value < 0) {
                    // -1 = kembalikan ke bawaan sistem.
                    WindowManager.LayoutParams lp = act.getWindow().getAttributes();
                    lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
                    act.getWindow().setAttributes(lp);
                    cb.ok(BridgeUtil.json("brightness", null, "scope", "window"));
                    return true;
                }
                if (value > 1) value = value / 100.0; // terima persen 0-100
                value = Math.max(0.01, Math.min(1.0, value));
                if (a.b("system", false) && Settings.System.canWrite(act)) {
                    Settings.System.putInt(act.getContentResolver(),
                            Settings.System.SCREEN_BRIGHTNESS, (int) Math.round(value * 255));
                    cb.ok(BridgeUtil.json("brightness", value, "scope", "system"));
                } else {
                    WindowManager.LayoutParams lp = act.getWindow().getAttributes();
                    lp.screenBrightness = (float) value;
                    act.getWindow().setAttributes(lp);
                    cb.ok(BridgeUtil.json("brightness", value, "scope", "window"));
                }
                return true;
            }
            case "keepScreenOn": {
                boolean on = a.b("enabled", 0, a.b("on", true));
                if (on) {
                    act.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                } else {
                    act.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                }
                cb.ok(on);
                return true;
            }
            case "watchScreenCapture": {
                boolean stop = a.b("stop", false) || !a.b("enabled", true);
                if (stop) {
                    if (screenCapture != null) screenCapture.stop();
                    screenCapture = null;
                    cb.ok(BridgeUtil.json("watching", false));
                    return true;
                }
                if (Build.VERSION.SDK_INT < 26) {
                    cb.err("not_supported",
                            "Tangkap layar butuh Android 8 (API 26) ke atas.");
                    return true;
                }
                if (screenCapture != null && screenCapture.active) {
                    cb.ok(BridgeUtil.json("watching", true, "alreadyActive", true));
                    return true;
                }
                MediaProjectionManager mpm = (MediaProjectionManager)
                        act.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
                if (mpm == null) {
                    cb.err("not_supported", "MediaProjection tidak tersedia.");
                    return true;
                }
                final int maxWidth = Math.max(160, Math.min(1920, a.i("maxWidth", 720)));
                final int quality = Math.max(10, Math.min(95, a.i("quality", 60)));
                final long interval = Math.max(250, Math.min(10000, a.l("intervalMs", 1000)));
                startForResult(mpm.createScreenCaptureIntent(), (resultCode, data) -> {
                    if (resultCode != Activity.RESULT_OK || data == null) {
                        cb.err("cancelled", "Izin tangkap layar ditolak pengguna.");
                        return;
                    }
                    // Android 10+: service foreground tipe mediaProjection
                    // harus jalan sebelum getMediaProjection.
                    Intent svc = new Intent(act, ScreenCaptureService.class);
                    try {
                        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc);
                        else act.startService(svc);
                    } catch (Exception e) {
                        cb.err("native_error", BridgeUtil.errMessage(e));
                        return;
                    }
                    main.postDelayed(() -> {
                        try {
                            MediaProjection projection =
                                    mpm.getMediaProjection(resultCode, data);
                            if (projection == null) throw new IllegalStateException(
                                    "MediaProjection kosong");
                            screenCapture = new ScreenCapture(projection,
                                    maxWidth, quality, interval);
                            screenCapture.start();
                            cb.ok(BridgeUtil.json("watching", true,
                                    "maxWidth", maxWidth, "intervalMs", interval));
                        } catch (Exception e) {
                            act.stopService(new Intent(act, ScreenCaptureService.class));
                            cb.err("native_error", BridgeUtil.errMessage(e));
                        }
                    }, 350);
                });
                return true;
            }
            case "getLaunchDeepLink":
                cb.ok(launchDeepLink);
                return true;
            case "requestPinShortcut": {
                if (Build.VERSION.SDK_INT < 26) {
                    cb.err("not_supported", "Pin shortcut butuh Android 8 ke atas.");
                    return true;
                }
                ShortcutManager sm = (ShortcutManager)
                        act.getSystemService(Context.SHORTCUT_SERVICE);
                if (sm == null || !sm.isRequestPinShortcutSupported()) {
                    cb.err("not_supported", "Launcher tidak mendukung pin shortcut.");
                    return true;
                }
                String label = a.s("label", 0, BuildConfig.APP_NAME);
                String deep = a.s("deepLink", a.s("url", BuildConfig.WEBSITE_URL));
                Intent open = new Intent(act, MainActivity.class);
                open.setAction(Intent.ACTION_VIEW);
                open.putExtra("deep_link", deep);
                ShortcutInfo info = new ShortcutInfo.Builder(act,
                        "pro-" + Math.abs(deep.hashCode()))
                        .setShortLabel(label)
                        .setLongLabel(label)
                        .setIcon(Icon.createWithResource(act, R.mipmap.ic_launcher))
                        .setIntent(open)
                        .build();
                boolean requested = sm.requestPinShortcut(info, null);
                cb.ok(BridgeUtil.json("requested", requested, "label", label));
                return true;
            }
            case "setWallpaper": {
                String base64 = a.s("base64", 0, null);
                String uriText = a.s("uri", null);
                io.execute(() -> {
                    try {
                        Bitmap bitmap;
                        if (base64 != null) {
                            byte[] bytes = BridgeUtil.unb64(base64);
                            bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                        } else if (uriText != null) {
                            try (java.io.InputStream in = act.getContentResolver()
                                    .openInputStream(Uri.parse(uriText))) {
                                bitmap = BitmapFactory.decodeStream(in);
                            }
                        } else {
                            cb.err("invalid_arguments",
                                    "Berikan base64 atau uri gambar wallpaper.");
                            return;
                        }
                        if (bitmap == null) {
                            cb.err("invalid_arguments", "Gambar tidak bisa dibaca.");
                            return;
                        }
                        android.app.WallpaperManager wm =
                                android.app.WallpaperManager.getInstance(act);
                        String target = a.s("target", "both");
                        if (Build.VERSION.SDK_INT >= 24 && !"both".equals(target)) {
                            int which = "lock".equals(target)
                                    ? android.app.WallpaperManager.FLAG_LOCK
                                    : android.app.WallpaperManager.FLAG_SYSTEM;
                            wm.setBitmap(bitmap, null, true, which);
                        } else {
                            wm.setBitmap(bitmap);
                        }
                        cb.ok(BridgeUtil.json("set", true, "target", target,
                                "width", bitmap.getWidth(), "height", bitmap.getHeight()));
                    } catch (Exception e) {
                        cb.err("native_error", BridgeUtil.errMessage(e));
                    }
                });
                return true;
            }
            case "copyToClipboard": {
                ClipboardManager cm = (ClipboardManager)
                        act.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm == null) {
                    cb.err("not_supported", "Clipboard tidak tersedia.");
                    return true;
                }
                cm.setPrimaryClip(ClipData.newPlainText(
                        a.s("label", BuildConfig.APP_NAME), a.s("text", 0, "")));
                cb.ok(true);
                return true;
            }
            case "pasteFromClipboard": {
                ClipboardManager cm = (ClipboardManager)
                        act.getSystemService(Context.CLIPBOARD_SERVICE);
                String text = null;
                if (cm != null && cm.hasPrimaryClip()
                        && cm.getPrimaryClip() != null
                        && cm.getPrimaryClip().getItemCount() > 0) {
                    CharSequence cs = cm.getPrimaryClip().getItemAt(0)
                            .coerceToText(act);
                    text = cs == null ? null : cs.toString();
                }
                cb.ok(text);
                return true;
            }
            case "clearCookies": {
                CookieManager cm = CookieManager.getInstance();
                cm.removeAllCookies(value -> {
                    cm.flush();
                    cb.ok(true);
                });
                return true;
            }
            case "clearWebData": {
                web.clearCache(true);
                web.clearHistory();
                web.clearFormData();
                WebStorage.getInstance().deleteAllData();
                CookieManager cm = CookieManager.getInstance();
                cm.removeAllCookies(value -> {
                    cm.flush();
                    cb.ok(true);
                });
                return true;
            }

            // sharing
            case "shareText": {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("text/plain");
                String title = a.s("title", a.s("subject", null));
                if (title != null) send.putExtra(Intent.EXTRA_SUBJECT, title);
                send.putExtra(Intent.EXTRA_TEXT, a.s("text", 0, ""));
                try {
                    act.startActivity(Intent.createChooser(send,
                            a.s("chooserTitle", "Bagikan")));
                    cb.ok(true);
                } catch (Exception e) {
                    cb.err("no_app_found", BridgeUtil.errMessage(e));
                }
                return true;
            }
            case "shareFile": {
                String uriText = a.s("uri", 0, null);
                String path = a.s("path", null);
                Uri uri = null;
                if (uriText != null) uri = Uri.parse(uriText);
                else if (path != null) {
                    File f = new File(path);
                    if (!f.exists()) {
                        cb.err("file_not_found", "File tidak ditemukan: " + path);
                        return true;
                    }
                    uri = FileProvider.getUriForFile(act,
                            act.getPackageName() + ".fileprovider", f);
                }
                if (uri == null) {
                    cb.err("invalid_arguments", "Berikan uri atau path file.");
                    return true;
                }
                shareUri(uri, a.s("mime", act.getContentResolver().getType(uri)),
                        a.s("text", null), cb);
                return true;
            }
            case "shareFileFromBase64": {
                String name = BridgeUtil.sanitizeFileName(
                        a.s("name", a.s("fileName", "berkas")), "berkas");
                String base64 = a.s("base64", 1, null);
                if (base64 == null) {
                    cb.err("invalid_arguments", "base64 wajib diisi.");
                    return true;
                }
                io.execute(() -> {
                    try {
                        File dir = new File(act.getCacheDir(), "shared");
                        File f = new File(dir, name);
                        BridgeUtil.writeFile(f, BridgeUtil.unb64(base64));
                        Uri uri = FileProvider.getUriForFile(act,
                                act.getPackageName() + ".fileprovider", f);
                        main.post(() -> shareUri(uri,
                                a.s("mime", BridgeUtil.mimeOf(name, null)),
                                a.s("text", null), cb));
                    } catch (Exception e) {
                        cb.err("native_error", BridgeUtil.errMessage(e));
                    }
                });
                return true;
            }
            case "printPage": {
                android.print.PrintManager pm = (android.print.PrintManager)
                        act.getSystemService(Context.PRINT_SERVICE);
                if (pm == null) {
                    cb.err("not_supported", "Layanan cetak tidak tersedia.");
                    return true;
                }
                String job = a.s("jobName", 0, BuildConfig.APP_NAME);
                pm.print(job, web.createPrintDocumentAdapter(job), null);
                cb.ok(true);
                return true;
            }
            case "dial": {
                String number = a.s("number", 0, a.s("phone", ""));
                try {
                    act.startActivity(new Intent(Intent.ACTION_DIAL,
                            Uri.parse("tel:" + Uri.encode(number))));
                    cb.ok(true);
                } catch (Exception e) {
                    cb.err("no_app_found", BridgeUtil.errMessage(e));
                }
                return true;
            }
            case "callNumber": {
                String number = a.s("number", 0, a.s("phone", ""));
                ensurePermissions(new String[]{Manifest.permission.CALL_PHONE}, cb, () -> {
                    try {
                        act.startActivity(new Intent(Intent.ACTION_CALL,
                                Uri.parse("tel:" + Uri.encode(number))));
                        cb.ok(true);
                    } catch (Exception e) {
                        cb.err("no_app_found", BridgeUtil.errMessage(e));
                    }
                });
                return true;
            }
            case "composeSms": {
                String number = a.s("number", 0, a.s("phone", ""));
                Intent i = new Intent(Intent.ACTION_SENDTO,
                        Uri.parse("smsto:" + Uri.encode(number)));
                i.putExtra("sms_body", a.s("message", 1, a.s("body", "")));
                try {
                    act.startActivity(i);
                    cb.ok(true);
                } catch (Exception e) {
                    cb.err("no_app_found", BridgeUtil.errMessage(e));
                }
                return true;
            }
            case "sendSms": {
                String number = a.s("number", 0, a.s("phone", ""));
                String message = a.s("message", 1, a.s("body", ""));
                if (number.isEmpty() || message.isEmpty()) {
                    cb.err("invalid_arguments", "Nomor dan pesan SMS wajib diisi.");
                    return true;
                }
                ensurePermissions(new String[]{Manifest.permission.SEND_SMS}, cb, () -> {
                    try {
                        SmsManager sms = Build.VERSION.SDK_INT >= 31
                                ? act.getSystemService(SmsManager.class)
                                : SmsManager.getDefault();
                        if (sms == null) throw new IllegalStateException("SmsManager kosong");
                        ArrayList<String> parts = sms.divideMessage(message);
                        Intent sentIntent = new Intent(
                                "id.webtoapk.template.SMS_SENT." + System.nanoTime());
                        final android.content.BroadcastReceiver receiver =
                                new android.content.BroadcastReceiver() {
                                    int remaining = parts.size();
                                    boolean failed;
                                    @Override public void onReceive(Context c, Intent i) {
                                        if (getResultCode() != Activity.RESULT_OK) {
                                            failed = true;
                                        }
                                        if (--remaining <= 0) {
                                            try { act.unregisterReceiver(this); }
                                            catch (Exception ignored) {}
                                            if (failed) {
                                                cb.err("sms_failed",
                                                        "SMS gagal terkirim.");
                                            } else {
                                                cb.ok(BridgeUtil.json("sent", true,
                                                        "parts", parts.size()));
                                            }
                                        }
                                    }
                                };
                        if (Build.VERSION.SDK_INT >= 33) {
                            act.registerReceiver(receiver,
                                    new IntentFilter(sentIntent.getAction()),
                                    Context.RECEIVER_NOT_EXPORTED);
                        } else {
                            act.registerReceiver(receiver,
                                    new IntentFilter(sentIntent.getAction()));
                        }
                        PendingIntent sentPi = PendingIntent.getBroadcast(act, 0,
                                sentIntent, PendingIntent.FLAG_UPDATE_CURRENT
                                        | PendingIntent.FLAG_IMMUTABLE);
                        ArrayList<PendingIntent> sentList = new ArrayList<>();
                        for (int i = 0; i < parts.size(); i++) sentList.add(sentPi);
                        sms.sendMultipartTextMessage(number, null, parts, sentList, null);
                    } catch (Exception e) {
                        cb.err("sms_failed", BridgeUtil.errMessage(e));
                    }
                });
                return true;
            }
            case "composeEmail": {
                String to = a.s("to", 0, "");
                Intent i = new Intent(Intent.ACTION_SENDTO,
                        Uri.parse("mailto:" + Uri.encode(to)));
                i.putExtra(Intent.EXTRA_SUBJECT, a.s("subject", 1, ""));
                i.putExtra(Intent.EXTRA_TEXT, a.s("body", 2, a.s("text", "")));
                String cc = a.s("cc", null);
                if (cc != null) i.putExtra(Intent.EXTRA_CC, new String[]{cc});
                try {
                    act.startActivity(i);
                    cb.ok(true);
                } catch (Exception e) {
                    cb.err("no_app_found", BridgeUtil.errMessage(e));
                }
                return true;
            }
            case "pickContact": {
                Intent i = new Intent(Intent.ACTION_PICK,
                        ContactsContract.Contacts.CONTENT_URI);
                startForResult(i, (resultCode, data) -> {
                    if (resultCode != Activity.RESULT_OK || data == null
                            || data.getData() == null) {
                        cb.err("cancelled", "Pemilihan kontak dibatalkan.");
                        return;
                    }
                    io.execute(() -> {
                        JSONObject contact = readContact(data.getData());
                        if (contact == null) {
                            cb.err("native_error", "Kontak tidak bisa dibaca.");
                        } else {
                            cb.ok(contact);
                        }
                    });
                });
                return true;
            }
            case "insertCalendarEvent": {
                Intent i = new Intent(Intent.ACTION_INSERT)
                        .setData(CalendarContract.Events.CONTENT_URI);
                i.putExtra(CalendarContract.Events.TITLE, a.s("title", 0, ""));
                i.putExtra(CalendarContract.Events.DESCRIPTION,
                        a.s("description", ""));
                i.putExtra(CalendarContract.Events.EVENT_LOCATION, a.s("location", ""));
                long begin = a.l("beginMs", a.l("startMs", a.l("start", 0)));
                long end = a.l("endMs", a.l("end", begin + 3600000L));
                if (begin > 0) i.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin);
                if (end > 0) i.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end);
                i.putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, a.b("allDay", false));
                try {
                    act.startActivity(i);
                    cb.ok(true);
                } catch (Exception e) {
                    cb.err("no_app_found", BridgeUtil.errMessage(e));
                }
                return true;
            }
            case "setAlarmClock": {
                Intent i = new Intent(AlarmClock.ACTION_SET_ALARM);
                i.putExtra(AlarmClock.EXTRA_HOUR, a.i("hour", 0, 7));
                i.putExtra(AlarmClock.EXTRA_MINUTES, a.i("minute", 1, 0));
                i.putExtra(AlarmClock.EXTRA_MESSAGE, a.s("message", a.s("label", "")));
                i.putExtra(AlarmClock.EXTRA_SKIP_UI, a.b("skipUi", false));
                JSONArray days = a.arr("days", -1);
                if (days != null) {
                    ArrayList<Integer> list = new ArrayList<>();
                    for (int k = 0; k < days.length(); k++) list.add(days.optInt(k));
                    i.putExtra(AlarmClock.EXTRA_DAYS, list);
                }
                try {
                    act.startActivity(i);
                    cb.ok(true);
                } catch (Exception e) {
                    cb.err("no_app_found", BridgeUtil.errMessage(e));
                }
                return true;
            }
            case "setTimer": {
                int seconds = a.i("seconds", 0, a.i("lengthSeconds", 60));
                Intent i = new Intent(AlarmClock.ACTION_SET_TIMER);
                i.putExtra(AlarmClock.EXTRA_LENGTH, Math.max(1, seconds));
                i.putExtra(AlarmClock.EXTRA_MESSAGE, a.s("message", a.s("label", "")));
                i.putExtra(AlarmClock.EXTRA_SKIP_UI, a.b("skipUi", false));
                try {
                    act.startActivity(i);
                    cb.ok(true);
                } catch (Exception e) {
                    cb.err("no_app_found", BridgeUtil.errMessage(e));
                }
                return true;
            }
            case "openMap": {
                double lat = a.d("latitude", 0, a.d("lat", Double.NaN));
                double lng = a.d("longitude", 1, a.d("lng", Double.NaN));
                String query = a.s("query", 2, a.s("label", ""));
                String uriText;
                if (!Double.isNaN(lat) && !Double.isNaN(lng)) {
                    uriText = "geo:" + lat + "," + lng + "?q=" + lat + "," + lng
                            + (query.isEmpty() ? "" : "(" + Uri.encode(query) + ")");
                } else if (!query.isEmpty()) {
                    uriText = "geo:0,0?q=" + Uri.encode(query);
                } else {
                    cb.err("invalid_arguments",
                            "Berikan latitude/longitude atau query peta.");
                    return true;
                }
                try {
                    act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(uriText)));
                    cb.ok(true);
                } catch (Exception e) {
                    try {
                        act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
                                "https://www.google.com/maps/search/?api=1&query="
                                        + Uri.encode(query.isEmpty()
                                                ? lat + "," + lng : query))));
                        cb.ok(true);
                    } catch (Exception e2) {
                        cb.err("no_app_found", BridgeUtil.errMessage(e2));
                    }
                }
                return true;
            }
            case "openAppStorePage": {
                String pkg = a.s("packageName", 0, act.getPackageName());
                try {
                    act.startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse("market://details?id=" + pkg)));
                    cb.ok(true);
                } catch (Exception e) {
                    try {
                        act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
                                "https://play.google.com/store/apps/details?id=" + pkg)));
                        cb.ok(true);
                    } catch (Exception e2) {
                        cb.err("no_app_found", BridgeUtil.errMessage(e2));
                    }
                }
                return true;
            }

            // location
            case "getLocation":
                getLocation(a, cb);
                return true;
            case "startLocationUpdates":
                startLocationUpdates(a, cb);
                return true;
            case "stopLocationUpdates":
                stopLocationUpdatesInternal();
                cb.ok(true);
                return true;
            case "getAddress": {
                double lat = a.d("latitude", 0, a.d("lat", Double.NaN));
                double lng = a.d("longitude", 1, a.d("lng", Double.NaN));
                if (Double.isNaN(lat) || Double.isNaN(lng)) {
                    getLocation(a, new Cb() {
                        @Override public void ok(Object value) {
                            JSONObject loc = (JSONObject) value;
                            geocode(loc.optDouble("latitude"),
                                    loc.optDouble("longitude"), a, cb);
                        }
                        @Override public void err(String code, String message) {
                            cb.err(code, message);
                        }
                    });
                } else {
                    geocode(lat, lng, a, cb);
                }
                return true;
            }
            default:
                return false;
        }
    }

    private NetworkCapabilities networkCapabilities() {
        ConnectivityManager cm = (ConnectivityManager)
                act.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return null;
        Network network = cm.getActiveNetwork();
        if (network == null) return null;
        NetworkCapabilities caps = cm.getNetworkCapabilities(network);
        if (caps == null
                || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return null;
        }
        return caps;
    }

    private void shareUri(Uri uri, String mime, String text, Cb cb) {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType(mime == null ? "*/*" : mime);
        send.putExtra(Intent.EXTRA_STREAM, uri);
        if (text != null) send.putExtra(Intent.EXTRA_TEXT, text);
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            act.startActivity(Intent.createChooser(send, "Bagikan file"));
            cb.ok(true);
        } catch (Exception e) {
            cb.err("no_app_found", BridgeUtil.errMessage(e));
        }
    }

    private JSONObject readContact(Uri contactUri) {
        try (Cursor c = act.getContentResolver().query(contactUri,
                new String[]{ContactsContract.Contacts._ID,
                        ContactsContract.Contacts.DISPLAY_NAME,
                        ContactsContract.Contacts.HAS_PHONE_NUMBER},
                null, null, null)) {
            if (c == null || !c.moveToFirst()) return null;
            long id = c.getLong(0);
            JSONObject o = BridgeUtil.json("id", id, "name", c.getString(1),
                    "uri", contactUri.toString());
            JSONArray phones = new JSONArray();
            try (Cursor p = act.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER,
                            ContactsContract.CommonDataKinds.Phone.TYPE},
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID + "=?",
                    new String[]{String.valueOf(id)}, null)) {
                if (p != null) {
                    while (p.moveToNext()) {
                        phones.put(BridgeUtil.json("number", p.getString(0),
                                "type", p.getInt(1)));
                    }
                }
            } catch (SecurityException ignored) {}
            JSONArray emails = new JSONArray();
            try (Cursor e = act.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                    new String[]{ContactsContract.CommonDataKinds.Email.ADDRESS},
                    ContactsContract.CommonDataKinds.Email.CONTACT_ID + "=?",
                    new String[]{String.valueOf(id)}, null)) {
                if (e != null) while (e.moveToNext()) emails.put(e.getString(0));
            } catch (SecurityException ignored) {}
            BridgeUtil.put(o, "phones", phones);
            BridgeUtil.put(o, "emails", emails);
            return o;
        } catch (Exception e) {
            return null;
        }
    }

    // ---- Lokasi ----
    static JSONObject locationJson(Location loc) {
        JSONObject o = BridgeUtil.json(
                "latitude", loc.getLatitude(),
                "longitude", loc.getLongitude(),
                "accuracy", loc.hasAccuracy() ? (double) loc.getAccuracy() : null,
                "altitude", loc.hasAltitude() ? loc.getAltitude() : null,
                "speed", loc.hasSpeed() ? (double) loc.getSpeed() : null,
                "bearing", loc.hasBearing() ? (double) loc.getBearing() : null,
                "provider", loc.getProvider(),
                "timestamp", loc.getTime());
        return o;
    }

    private String[] locationPermissions(BridgeUtil.Args a) {
        boolean fine = a.b("highAccuracy", true);
        return fine
                ? new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION}
                : new String[]{Manifest.permission.ACCESS_COARSE_LOCATION};
    }

    private boolean hasAnyLocationPermission() {
        return hasPerm(Manifest.permission.ACCESS_FINE_LOCATION)
                || hasPerm(Manifest.permission.ACCESS_COARSE_LOCATION);
    }

    private void getLocation(BridgeUtil.Args a, Cb cb) {
        // Izin kasar saja cukup untuk lokasi perkiraan; minta yang presisi
        // hanya bila highAccuracy, tetapi jangan gagal bila user memberi kasar.
        if (hasAnyLocationPermission()) {
            fetchLocation(a, cb);
            return;
        }
        ensurePermissions(locationPermissions(a), cb, () -> fetchLocation(a, cb));
    }

    private void fetchLocation(BridgeUtil.Args a, Cb cb) {
        LocationManager lm = (LocationManager)
                act.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) {
            cb.err("not_supported", "Layanan lokasi tidak tersedia.");
            return;
        }
        boolean high = a.b("highAccuracy", true);
        long maxAge = a.l("maximumAgeMs", 60000);
        Location best = null;
        List<String> providers = new ArrayList<>();
        if (high && hasPerm(Manifest.permission.ACCESS_FINE_LOCATION)) {
            providers.add(LocationManager.GPS_PROVIDER);
        }
        providers.add(LocationManager.NETWORK_PROVIDER);
        providers.add(LocationManager.PASSIVE_PROVIDER);
        for (String provider : providers) {
            try {
                Location loc = lm.getLastKnownLocation(provider);
                if (loc != null && (best == null || loc.getTime() > best.getTime())) {
                    best = loc;
                }
            } catch (Exception ignored) {}
        }
        if (best != null && System.currentTimeMillis() - best.getTime() <= maxAge
                && !a.b("fresh", false)) {
            cb.ok(locationJson(best));
            return;
        }
        long timeout = Math.max(1000, Math.min(60000, a.l("timeoutMs", 15000)));
        final boolean[] done = {false};
        LocationListener listener = new LocationListener() {
            @Override public void onLocationChanged(Location loc) {
                if (done[0]) return;
                done[0] = true;
                try { lm.removeUpdates(this); } catch (Exception ignored) {}
                cb.ok(locationJson(loc));
            }
            @Override public void onProviderDisabled(String provider) {}
            @Override public void onProviderEnabled(String provider) {}
            @Override public void onStatusChanged(String provider, int status,
                                                  Bundle extras) {}
        };
        boolean anyProvider = false;
        for (String provider : providers) {
            try {
                if (lm.isProviderEnabled(provider)) {
                    lm.requestLocationUpdates(provider, 0, 0, listener,
                            Looper.getMainLooper());
                    anyProvider = true;
                }
            } catch (Exception ignored) {}
        }
        if (!anyProvider) {
            if (best != null) cb.ok(locationJson(best));
            else cb.err("location_unavailable",
                    "GPS/lokasi perangkat mati. Nyalakan lokasi lalu coba lagi.");
            return;
        }
        final Location fallback = best;
        main.postDelayed(() -> {
            if (done[0]) return;
            done[0] = true;
            try { lm.removeUpdates(listener); } catch (Exception ignored) {}
            if (fallback != null) cb.ok(locationJson(fallback));
            else cb.err("location_timeout", "Lokasi tidak didapat dalam batas waktu.");
        }, timeout);
    }

    private void startLocationUpdates(BridgeUtil.Args a, Cb cb) {
        Runnable begin = () -> {
            LocationManager lm = (LocationManager)
                    act.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) {
                cb.err("not_supported", "Layanan lokasi tidak tersedia.");
                return;
            }
            stopLocationUpdatesInternal();
            long interval = Math.max(0, a.l("intervalMs", 5000));
            float distance = (float) Math.max(0, a.d("distanceMeters", 0));
            locationListener = new LocationListener() {
                @Override public void onLocationChanged(Location loc) {
                    emit("location", locationJson(loc));
                }
                @Override public void onProviderDisabled(String provider) {
                    emit("locationProvider", BridgeUtil.json(
                            "provider", provider, "enabled", false));
                }
                @Override public void onProviderEnabled(String provider) {
                    emit("locationProvider", BridgeUtil.json(
                            "provider", provider, "enabled", true));
                }
                @Override public void onStatusChanged(String provider, int status,
                                                      Bundle extras) {}
            };
            boolean any = false;
            List<String> providers = new ArrayList<>();
            if (hasPerm(Manifest.permission.ACCESS_FINE_LOCATION)) {
                providers.add(LocationManager.GPS_PROVIDER);
            }
            providers.add(LocationManager.NETWORK_PROVIDER);
            for (String provider : providers) {
                try {
                    lm.requestLocationUpdates(provider, interval, distance,
                            locationListener, Looper.getMainLooper());
                    any = true;
                } catch (Exception ignored) {}
            }
            locationUpdatesActive = any;
            if (any) cb.ok(BridgeUtil.json("watching", true, "intervalMs", interval));
            else cb.err("location_unavailable", "Tidak ada penyedia lokasi aktif.");
        };
        if (hasAnyLocationPermission()) begin.run();
        else ensurePermissions(locationPermissions(a), cb, begin);
    }

    private void stopLocationUpdatesInternal() {
        if (locationListener != null) {
            LocationManager lm = (LocationManager)
                    act.getSystemService(Context.LOCATION_SERVICE);
            if (lm != null) {
                try { lm.removeUpdates(locationListener); } catch (Exception ignored) {}
            }
            locationListener = null;
        }
        locationUpdatesActive = false;
    }

    private void geocode(double lat, double lng, BridgeUtil.Args a, Cb cb) {
        if (!Geocoder.isPresent()) {
            cb.err("not_supported", "Geocoder tidak tersedia di perangkat ini.");
            return;
        }
        int max = Math.max(1, Math.min(5, a.i("maxResults", 1)));
        io.execute(() -> {
            try {
                Geocoder geocoder = new Geocoder(act, Locale.getDefault());
                List<Address> list;
                if (Build.VERSION.SDK_INT >= 33) {
                    final List<Address>[] holder = new List[1];
                    final Object lock = new Object();
                    geocoder.getFromLocation(lat, lng, max,
                            new Geocoder.GeocodeListener() {
                                @Override public void onGeocode(List<Address> addresses) {
                                    synchronized (lock) {
                                        holder[0] = addresses;
                                        lock.notifyAll();
                                    }
                                }
                                @Override public void onError(String errorMessage) {
                                    synchronized (lock) {
                                        holder[0] = new ArrayList<>();
                                        lock.notifyAll();
                                    }
                                }
                            });
                    synchronized (lock) {
                        if (holder[0] == null) lock.wait(10000);
                    }
                    list = holder[0];
                } else {
                    @SuppressWarnings("deprecation")
                    List<Address> sync = geocoder.getFromLocation(lat, lng, max);
                    list = sync;
                }
                if (list == null || list.isEmpty()) {
                    cb.err("address_not_found", "Alamat tidak ditemukan untuk titik ini.");
                    return;
                }
                JSONArray arr = new JSONArray();
                for (Address addr : list) {
                    StringBuilder line = new StringBuilder();
                    for (int i = 0; i <= addr.getMaxAddressLineIndex(); i++) {
                        if (line.length() > 0) line.append(", ");
                        line.append(addr.getAddressLine(i));
                    }
                    arr.put(BridgeUtil.json(
                            "address", line.toString(),
                            "locality", addr.getLocality(),
                            "subLocality", addr.getSubLocality(),
                            "adminArea", addr.getAdminArea(),
                            "subAdminArea", addr.getSubAdminArea(),
                            "postalCode", addr.getPostalCode(),
                            "countryName", addr.getCountryName(),
                            "countryCode", addr.getCountryCode(),
                            "latitude", addr.getLatitude(),
                            "longitude", addr.getLongitude()));
                }
                JSONObject first = arr.optJSONObject(0);
                BridgeUtil.put(first, "results", arr);
                cb.ok(first);
            } catch (Exception e) {
                cb.err("geocode_failed", BridgeUtil.errMessage(e));
            }
        });
    }

    // ---- Tangkap layar (watchScreenCapture) ----
    private final class ScreenCapture {
        private final MediaProjection projection;
        private final int maxWidth;
        private final int quality;
        private final long intervalMs;
        private android.media.ImageReader reader;
        private android.hardware.display.VirtualDisplay display;
        private long lastSent;
        boolean active;

        ScreenCapture(MediaProjection projection, int maxWidth, int quality,
                      long intervalMs) {
            this.projection = projection;
            this.maxWidth = maxWidth;
            this.quality = quality;
            this.intervalMs = intervalMs;
        }

        void start() {
            DisplayMetrics dm = act.getResources().getDisplayMetrics();
            int width = dm.widthPixels;
            int height = dm.heightPixels;
            reader = android.media.ImageReader.newInstance(width, height,
                    android.graphics.PixelFormat.RGBA_8888, 2);
            projection.registerCallback(new MediaProjection.Callback() {
                @Override public void onStop() {
                    active = false;
                    emit("screenCapture", BridgeUtil.json("stopped", true));
                }
            }, main);
            display = projection.createVirtualDisplay("vexnesia-capture",
                    width, height, dm.densityDpi,
                    android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.getSurface(), null, main);
            active = true;
            reader.setOnImageAvailableListener(r -> {
                android.media.Image image = null;
                try {
                    image = r.acquireLatestImage();
                    if (image == null || !active) return;
                    long now = System.currentTimeMillis();
                    if (now - lastSent < intervalMs) return;
                    lastSent = now;
                    final android.media.Image frame = image;
                    image = null; // kepemilikan pindah ke thread IO
                    io.execute(() -> {
                        try {
                            JSONObject payload = encodeFrame(frame);
                            if (payload != null) emit("screenCapture", payload);
                        } finally {
                            frame.close();
                        }
                    });
                } catch (Exception ignored) {
                    if (image != null) image.close();
                }
            }, main);
        }

        private JSONObject encodeFrame(android.media.Image image) {
            try {
                int width = image.getWidth();
                int height = image.getHeight();
                android.media.Image.Plane plane = image.getPlanes()[0];
                java.nio.ByteBuffer buffer = plane.getBuffer();
                int pixelStride = plane.getPixelStride();
                int rowStride = plane.getRowStride();
                int rowPadding = rowStride - pixelStride * width;
                Bitmap bitmap = Bitmap.createBitmap(
                        width + rowPadding / pixelStride, height,
                        Bitmap.Config.ARGB_8888);
                bitmap.copyPixelsFromBuffer(buffer);
                if (rowPadding > 0) {
                    Bitmap cropped = Bitmap.createBitmap(bitmap, 0, 0, width, height);
                    bitmap.recycle();
                    bitmap = cropped;
                }
                if (width > maxWidth) {
                    int scaledHeight = Math.max(1, height * maxWidth / width);
                    Bitmap scaled = Bitmap.createScaledBitmap(
                            bitmap, maxWidth, scaledHeight, true);
                    bitmap.recycle();
                    bitmap = scaled;
                }
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out);
                JSONObject o = BridgeUtil.json(
                        "width", bitmap.getWidth(),
                        "height", bitmap.getHeight(),
                        "mime", "image/jpeg",
                        "timestamp", System.currentTimeMillis(),
                        "base64", BridgeUtil.b64(out.toByteArray()));
                bitmap.recycle();
                return o;
            } catch (Exception e) {
                return null;
            }
        }

        void stop() {
            active = false;
            try { if (display != null) display.release(); } catch (Exception ignored) {}
            try { if (reader != null) reader.close(); } catch (Exception ignored) {}
            try { projection.stop(); } catch (Exception ignored) {}
            act.stopService(new Intent(act, ScreenCaptureService.class));
        }
    }
}
