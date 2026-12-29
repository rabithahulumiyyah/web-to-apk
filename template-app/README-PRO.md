# Fitur Pro — `window.AndroidAPI`

Bridge JavaScript ke Android untuk aplikasi hasil build. Semua method
mengembalikan Promise dan menerima argumen objek bernama atau posisional:

```js
const info = await AndroidAPI.getDeviceInfo();
await AndroidAPI.showToast({ text: "Halo" });
await AndroidAPI.showToast("Halo");
AndroidAPI.on("location", (data) => console.log(data));
window.addEventListener("androidapi:sensor", (e) => console.log(e.detail.data));
```

Kelompok yang tidak dipilih saat build membuat method-nya reject dengan
`error.code === "pro_group_not_enabled"` (plus `error.group`/`error.method`).
Izin manifest, komponen (receiver/service), meta-data AdMob, dan dependensi
SDK iklan hanya dimasukkan untuk kelompok terpilih.

## Kontrak `features_json`

```json
{
  "pro_groups": ["notifications", "device", "admob"],
  "admob": {
    "app_id": "ca-app-pub-...~...",
    "banner_id": "ca-app-pub-.../...",
    "interstitial_id": "",
    "rewarded_id": "",
    "tfcd": false, "tfua": false, "max_content_rating": "PG",
    "ump_test": false, "test_ads": false, "test_device_ids": [],
    "banner_enabled": true, "interstitial_enabled": false,
    "rewarded_enabled": false
  },
  "appearance": {
    "orientation": "auto",
    "status_bar": true, "action_bar": false,
    "camera_cutout": "default",
    "desktop_mode": false, "remove_watermark": false
  },
  "extra_permissions": ["CAMERA", "POST_NOTIFICATIONS"]
}
```

- `pro_groups`: subset dari 13 kelompok di bawah.
- `admob`: `app_id` wajib bila kelompok `admob` dipilih, kecuali
  `test_ads: true` (ID contoh Google dipakai untuk ID yang kosong).
  Format yang diaktifkan (`*_enabled`) wajib punya ID unit di mode nyata;
  tanpa toggle eksplisit, format aktif bila ID-nya diisi (atau semua aktif
  di mode uji). Format nonaktif menolak load/show dengan
  `ads_format_disabled`. `tfcd`/`tfua`/`max_content_rating`
  (`G|PG|T|MA`)/`test_device_ids` diterapkan ke `RequestConfiguration`;
  `ump_test` menyalakan `ConsentDebugSettings` geografi EEA + hashed ID
  perangkat uji. Consent memakai UMP: form ditampilkan bila wajib dan
  MobileAds hanya diinisialisasi bila `canRequestAds()`.
- `appearance.orientation`: `auto|portrait|landscape` (manifest;
  mengalahkan orientasi AAB bila bukan `auto`). `status_bar: false`
  menyembunyikan status bar. `action_bar: true` menampilkan action bar
  native (tombol kembali + judul aplikasi). `camera_cutout`:
  `default|short_edges|never|always`. `desktop_mode: true` memakai
  user-agent desktop + viewport lebar. Tanda air kecil
  "Dibuat dengan Vexnesia" tampil bila `remove_watermark: false`;
  tanpa objek `appearance` sama sekali, perilaku lama dipertahankan
  (tanpa tanda air).
- `extra_permissions`: nama izin Android dari katalog 52 (kamera/media,
  penyimpanan, telepon/SMS, kontak/kalender, sensor,
  Bluetooth/NFC/perangkat, notifikasi, alarm/latar, foreground service).
  Hanya yang dipilih yang masuk manifest;
  `READ_EXTERNAL_STORAGE` dibatasi `maxSdkVersion 32` dan
  `WRITE_EXTERNAL_STORAGE` `maxSdkVersion 28`.

## 158 method per kelompok

| Kelompok | Jumlah |
|---|---:|
| notifications | 14 |
| permissions | 11 |
| device | 18 |
| sharing | 15 |
| location | 4 |
| camera_audio | 11 |
| files | 14 |
| sensors | 5 |
| bluetooth | 16 |
| nfc_biometric | 10 |
| contacts_calendar | 9 |
| network | 8 |
| admob | 23 |
| **Total** | **158** |

- **notifications**: `showToast`, `vibrate`, `vibratePattern`,
  `cancelVibrate`, `showNotification`, `cancelNotification`,
  `cancelAllNotifications`, `requestNotificationPermission`,
  `scheduleNotification` (AlarmManager; tepat bila diizinkan, tersimpan
  dan dipasang ulang sesudah reboot oleh `BootReceiver`),
  `cancelScheduledNotification`, `canScheduleExactAlarms`,
  `openExactAlarmSettings`, `openNotificationSettings`, `getDndStatus`.
- **permissions**: `hasPermission`, `requestPermission`,
  `requestPermissions`, `requestPermissionsDetailed`,
  `getPermissionStatus`, `getDeclaredPermissions`,
  `shouldShowRequestPermissionRationale`, `canUseSpecialAccess`,
  `openSpecialAccessSettings` (`exact_alarm`, `overlay`, `write_settings`,
  `dnd`, `install_unknown_apps`, `manage_storage`, `battery_optimization`,
  `usage_access`, `notifications`, `accessibility`,
  `notification_listener`, `vpn`), `openAppSettings`, `openSettings`.
  Nama izin menerima bentuk ramah (`camera`, `location`, `notifications`,
  ...) atau `android.permission.X`. Izin yang tidak dideklarasikan tidak
  pernah diminta ke pengguna (`not_declared`).
- **device**: `getDeviceInfo`, `getAppInfo`, `getBatteryLevel`, `isOnline`,
  `getNetworkType`, `getWifiInfo`, `getTelephonyInfo`,
  `getScreenBrightness`, `setScreenBrightness` (jendela; `system: true`
  bila izin tulis pengaturan diberikan), `keepScreenOn`,
  `watchScreenCapture` (event `screenCapture` berisi frame JPEG base64;
  berhenti dengan `{stop: true}`; service foreground mediaProjection),
  `getLaunchDeepLink` (skema deep link = package name; event `deepLink`),
  `requestPinShortcut`, `setWallpaper`, `copyToClipboard`,
  `pasteFromClipboard`, `clearCookies`, `clearWebData`.
- **sharing**: `shareText`, `shareFile`, `shareFileFromBase64`,
  `printPage`, `dial`, `callNumber`, `composeSms`, `sendSms` (terkirim
  terkonfirmasi broadcast), `composeEmail`, `pickContact`,
  `insertCalendarEvent`, `setAlarmClock`, `setTimer`, `openMap`,
  `openAppStorePage`.
- **location**: `getLocation`, `startLocationUpdates` (event `location`),
  `stopLocationUpdates`, `getAddress` (Geocoder; tanpa koordinat memakai
  lokasi saat ini).
- **camera_audio**: `capturePhoto` (base64 terkompresi secara bawaan),
  `compressImage`, `startCameraPreview`/`stopCameraPreview` (overlay
  Camera2; `x/y/width/height` dp, `facing`, `position`), `setTorch`,
  `startAudioRecording`/`stopAudioRecording` (AAC .m4a),
  `getAudioFileBase64`, `speak`/`stopSpeaking`/`getVoices` (TTS; event
  `speech`).
- **files**: `pickFile`, `writeFile` (`directory`:
  `downloads|documents|pictures|movies|music|app`), `saveToGallery`,
  `pickMedia` (Photo Picker Android 13+), `queryMedia`, `readMediaFile`,
  `readAppFile`, `writeAppFile`, `deleteAppFile`, `listAppFiles`,
  `lastAppFileError`, `httpGet` (`method`, `headers`, `body`,
  `responseType: text|json|base64`), `downloadBlobUrl` (blob dibaca di
  halaman lalu disimpan native), `downloadDataUri`. File aplikasi berada
  di folder privat `pro-files/` dan path tidak bisa keluar darinya.
- **sensors**: `startSensor`/`stopSensor`/`stopAllSensors` (event
  `sensor`; nama seperti `accelerometer`, `gyroscope`, `light`,
  `heart_rate`, `step_counter`), `irStatus`, `irTransmit`
  (`carrierFrequency` + `pattern` mikrodetik).
- **bluetooth**: `bluetoothState`, `requestEnableBluetooth`,
  `bleStartScan` (event `bleScanResult`), `bleStopScan`, `bleConnect`
  (event `bleConnectionState`), `bleDisconnect`, `bleDiscover`,
  `bleRead`, `bleWrite` (`valueText|valueHex|valueBase64|value`),
  `bleSubscribe`/`bleUnsubscribe` (event `bleNotification`),
  `bleRequestMtu`, `btBondedDevices`, `btConnect` (RFCOMM/SPP; event
  `btData`, `btConnectionState`), `btWrite`, `btDisconnect`.
- **nfc_biometric**: `nfcState`, `nfcStartReading`/`nfcStopReading`
  (reader mode; event `nfcTag` berisi record NDEF terurai),
  `nfcWriteNdef` (menunggu tag ditempel; `text|uri|mime+base64`),
  `nfcCancelWrite`, `biometricStatus`, `biometricAuthenticate`
  (framework `BiometricPrompt`, API 28+), `secureStore`/`secureLoad`/
  `secureDelete` (AES-GCM AndroidKeyStore; `requireBiometric: true`
  mengikat kunci ke autentikasi biometrik).
- **contacts_calendar**: `queryContacts`, `insertContact`,
  `updateContact`, `deleteContact`, `listCalendars`, `queryEvents`,
  `insertEvent` (kalender utama bila `calendarId` kosong;
  `reminderMinutes`), `updateEvent`, `deleteEvent`.
- **network**: `nsdDiscover` (event `nsd`, hasil resolve host/port),
  `nsdStop`, `tcpConnect` (event `tcpData`), `tcpSend`, `tcpClose`,
  `udpSend`, `udpListen` (event `udpData`), `udpClose`. Koneksi diberi
  `id` agar bisa dipakai bersamaan.
- **admob**: `adsInitialize`, `adsCanRequestAds`, `adsGetConsentStatus`,
  `adsIsPrivacyOptionsRequired`, `adsShowPrivacyOptionsForm`,
  `adsResetConsent`, banner `adsLoadBanner`/`adsShowBanner`/
  `adsHideBanner` + alias `loadBannerAd`/`showBannerAd`/`hideBannerAd`/
  `isBannerAdLoaded`, interstitial `adsLoadInterstitial`/
  `adsShowInterstitial` + alias `loadInterstitialAd`/
  `showInterstitialAd`/`isInterstitialAdLoaded`, rewarded
  `adsLoadRewarded`/`adsShowRewarded` + alias `loadRewardedAd`/
  `showRewardedAd`/`isRewardedAdLoaded`. Event `ads` untuk
  loaded/shown/dismissed/clicked/impression/reward_earned. Show
  interstitial/rewarded resolve sesudah iklan ditutup (rewarded membawa
  `reward` bila diperoleh).

## Reject yang wajar (bukan stub)

Method tetap terdaftar dan terhubung; reject terjadi hanya karena keadaan
perangkat/izin/pengguna, misalnya: kelompok tidak dipilih
(`pro_group_not_enabled`), izin ditolak (`permission_denied`) atau tidak
dideklarasikan (`permission_not_declared`), hardware tidak ada
(`not_supported`: NFC/IR/senter/sensor/biometrik di bawah API 28),
Bluetooth/NFC mati (`bluetooth_off`/`nfc_off`), lokasi mati/timeout,
pengguna membatalkan picker/prompt (`cancelled`), format iklan nonaktif
(`ads_format_disabled`), consent belum diberikan
(`consent_not_granted`), atau target belum terhubung (`not_connected`).
