#!/usr/bin/env python3
"""Validasi input workflow dan tulis konfigurasi template-app.
Input dibaca dari environment agar tidak ada shell injection."""
import base64, json, os, re, shutil, stat, sys, urllib.request, xml.sax.saxutils, zipfile
from pathlib import Path
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parent.parent
TPL = ROOT / "template-app"

def fail(msg):
    print(f"::error::{msg}"); sys.exit(1)

url = os.environ.get("WEBSITE_URL", "").strip()
name = os.environ.get("APP_NAME", "").strip() or "Web App"
package = os.environ.get("PACKAGE_NAME", "").strip() or "id.webtoapk.app"
version = os.environ.get("VERSION_NAME", "").strip() or "1.0.0"
icon_url = os.environ.get("ICON_URL", "").strip()
source_mode = os.environ.get("SOURCE_MODE", "link").strip().lower() or "link"
asset_zip_path = os.environ.get("ASSET_ZIP_PATH", "").strip()
icon_path = os.environ.get("ICON_PATH", "").strip()
source_name = os.environ.get("SOURCE_NAME", "").strip()[:120]
theme = os.environ.get("THEME_COLOR", "").strip() or "#0B3D36"
run_number = os.environ.get("GITHUB_RUN_NUMBER", "1").strip() or "1"
ALLOWED_PERMISSIONS = ["camera", "location", "microphone", "files"]
raw_permissions = [x.strip().lower() for x in os.environ.get("PERMISSIONS", "").split(",") if x.strip()]
if any(x not in ALLOWED_PERMISSIONS for x in raw_permissions):
    fail("permissions hanya boleh camera, location, microphone, files.")
permissions = [x for x in ALLOWED_PERMISSIONS if x in raw_permissions]

# Fitur aplikasi: hanya katalog aman yang benar-benar diterapkan template.
FEATURE_DEFAULTS = {
    "_vexnesia_source": None,
    "splash": True, "splash_color": "", "splash_duration": 2,
    "pull_refresh": True, "zoom": True, "share": False,
    "keep_awake": False, "external_browser": False,
    "exit_confirmation": False, "force_dark": False,
    "clear_cache": False, "immersive": False, "text_size": 100,
    "loading_style": "linear", "user_agent": "",
    "offline_title": "", "offline_message": "", "rate_prompt_after": 0,
    # Fitur Pro + tampilan + izin tambahan (divalidasi rinci di bawah).
    "pro_groups": [], "admob": {}, "appearance": None, "extra_permissions": [],
    "push": {"enabled": False},
}
try:
    raw_features = json.loads(os.environ.get("FEATURES_JSON") or "{}")
except Exception:
    fail("features_json bukan JSON yang valid.")
if not isinstance(raw_features, dict) or set(raw_features) - set(FEATURE_DEFAULTS):
    fail("features_json berisi fitur yang tidak dikenal.")
features = {**FEATURE_DEFAULTS, **raw_features}
for key in ["splash", "pull_refresh", "zoom", "share", "keep_awake",
            "external_browser", "exit_confirmation", "force_dark",
            "clear_cache", "immersive"]:
    if not isinstance(features[key], bool):
        fail(f"fitur {key} harus true/false.")
if features["splash_duration"] not in [1, 2, 3, 5]:
    fail("durasi splash hanya 1, 2, 3, atau 5 detik.")
if features["text_size"] not in [85, 100, 115, 130]:
    fail("ukuran teks hanya 85, 100, 115, atau 130.")
if features["loading_style"] not in ["linear", "circular", "both", "none"]:
    fail("gaya loading tidak dikenal.")
if features["rate_prompt_after"] not in [0, 3, 5, 10, 20]:
    fail("prompt nilai hanya 0, 3, 5, 10, atau 20 kali buka.")
for key, limit in [("user_agent", 200), ("offline_title", 80), ("offline_message", 240)]:
    if not isinstance(features[key], str) or len(features[key]) > limit or re.search(r"[\x00-\x1f<>]", features[key]):
        fail(f"fitur {key} tidak valid.")
if features["splash_color"] and not re.fullmatch(r"#[0-9a-fA-F]{6}", str(features["splash_color"])):
    fail("warna splash harus format #RRGGBB.")

# Kanal sumber internal dari server Vexnesia (workflow tidak berubah):
# mode HTML offline / ikon unggahan diunduh bertoken, lalu token dimusnahkan
# lewat endpoint consume sesudah berkas aman di runner.
_source = features.get("_vexnesia_source")
_consume_url = ""
_consume_token = ""
if _source is not None:
    if not isinstance(_source, dict) or set(_source) - {
            "mode", "asset_url", "icon_asset_url", "push_asset_url",
            "token", "name", "consume_url"}:
        fail("sumber internal tidak dikenal.")
    source_mode = str(_source.get("mode") or "link").lower()
    source_name = str(_source.get("name") or "")[:120]
    _consume_url = str(_source.get("consume_url") or "")
    _consume_token = str(_source.get("token") or "")
    def _download_asset(url, dest, limit):
        parsed = urlparse(url)
        if parsed.scheme != "https" and not (
                parsed.scheme == "http" and parsed.hostname in ("127.0.0.1", "localhost")):
            fail("URL berkas sumber harus https.")
        req = urllib.request.Request(url, headers={
            "User-Agent": "VexnesiaBuild/1.0", "x-asset-token": _consume_token})
        with urllib.request.urlopen(req, timeout=120) as r:
            data = r.read(limit + 1)
        if len(data) > limit:
            fail("berkas sumber melebihi batas ukuran.")
        Path(dest).write_bytes(data)
        return dest
    try:
        if _source.get("asset_url"):
            asset_zip_path = _download_asset(
                str(_source["asset_url"]), "/tmp/vexnesia-bundle.zip", 5 * 1024 * 1024)
        if _source.get("icon_asset_url"):
            icon_path = _download_asset(
                str(_source["icon_asset_url"]), "/tmp/vexnesia-icon.bin", 1024 * 1024)
        if _source.get("push_asset_url"):
            _download_asset(str(_source["push_asset_url"]),
                            "/tmp/vexnesia-google-services.json", 256 * 1024)
    except SystemExit:
        raise
    except Exception as e:
        fail(f"berkas sumber HTML/ikon/push tidak bisa diambil ({type(e).__name__}).")

# ---- Fitur Pro: 13 kelompok method window.AndroidAPI ----
PRO_GROUPS = ["notifications", "permissions", "device", "sharing", "location",
              "camera_audio", "files", "sensors", "bluetooth", "nfc_biometric",
              "contacts_calendar", "network", "admob"]
raw_pro_groups = features["pro_groups"]
if (not isinstance(raw_pro_groups, list)
        or any(not isinstance(x, str) or x not in PRO_GROUPS for x in raw_pro_groups)):
    fail("features.pro_groups hanya boleh berisi kelompok Fitur Pro yang dikenal.")
pro_groups = [g for g in PRO_GROUPS if g in raw_pro_groups]

# ---- Izin tambahan: katalog 52 nama izin Android ----
EXTRA_PERMISSION_CATALOG = [
    # Kamera & media
    "CAMERA", "RECORD_AUDIO", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO",
    "READ_MEDIA_AUDIO", "READ_MEDIA_VISUAL_USER_SELECTED", "ACCESS_MEDIA_LOCATION",
    "MODIFY_AUDIO_SETTINGS",
    # Penyimpanan
    "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "MANAGE_EXTERNAL_STORAGE",
    # Telepon & SMS
    "READ_PHONE_STATE", "READ_PHONE_NUMBERS", "CALL_PHONE", "READ_CALL_LOG",
    "WRITE_CALL_LOG", "PROCESS_OUTGOING_CALLS", "SEND_SMS", "RECEIVE_SMS",
    "READ_SMS", "RECEIVE_WAP_PUSH", "RECEIVE_MMS", "ANSWER_PHONE_CALLS",
    # Kontak & kalender
    "READ_CONTACTS", "WRITE_CONTACTS", "READ_CALENDAR", "WRITE_CALENDAR",
    # Sensor
    "BODY_SENSORS", "BODY_SENSORS_BACKGROUND", "ACTIVITY_RECOGNITION",
    "HIGH_SAMPLING_RATE_SENSORS",
    # Bluetooth/NFC/perangkat
    "BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "BLUETOOTH_ADVERTISE", "NFC",
    "NEARBY_WIFI_DEVICES",
    # Notifikasi
    "POST_NOTIFICATIONS", "USE_FULL_SCREEN_INTENT", "ACCESS_NOTIFICATION_POLICY",
    # Alarm & latar
    "SCHEDULE_EXACT_ALARM", "USE_EXACT_ALARM", "RECEIVE_BOOT_COMPLETED",
    "WAKE_LOCK", "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
    # Foreground service
    "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_DATA_SYNC",
    "FOREGROUND_SERVICE_MEDIA_PLAYBACK", "FOREGROUND_SERVICE_LOCATION",
    "FOREGROUND_SERVICE_CAMERA", "FOREGROUND_SERVICE_MICROPHONE",
    "FOREGROUND_SERVICE_CONNECTED_DEVICE", "FOREGROUND_SERVICE_PHONE_CALL",
]
assert len(EXTRA_PERMISSION_CATALOG) == 52
raw_extra = features["extra_permissions"]
if (not isinstance(raw_extra, list)
        or any(not isinstance(x, str) or x not in EXTRA_PERMISSION_CATALOG
               for x in raw_extra)):
    fail("features.extra_permissions hanya boleh berisi nama izin dari katalog 52.")
extra_permissions = [x for x in EXTRA_PERMISSION_CATALOG if x in raw_extra]

# ---- Tampilan ----
APPEARANCE_KEYS = {"orientation", "status_bar", "action_bar", "camera_cutout",
                   "desktop_mode", "remove_watermark"}
raw_appearance = features["appearance"]
if raw_appearance is not None and (not isinstance(raw_appearance, dict)
        or set(raw_appearance) - APPEARANCE_KEYS):
    fail("features.appearance berisi pengaturan tampilan yang tidak dikenal.")
# Tanpa objek appearance sama sekali = perilaku lama (tanpa tanda air).
# Bila objeknya ada, remove_watermark yang tidak disebut berarti tanda air tampil.
appearance = {"orientation": "auto", "status_bar": True, "action_bar": False,
              "camera_cutout": "default", "desktop_mode": False,
              "remove_watermark": raw_appearance is None}
if raw_appearance:
    appearance.update(raw_appearance)
for _k in ("status_bar", "action_bar"):
    if appearance[_k] == "show":
        appearance[_k] = True
    elif appearance[_k] == "hide":
        appearance[_k] = False
if appearance["orientation"] not in ["auto", "portrait", "landscape"]:
    fail("appearance.orientation hanya auto, portrait, atau landscape.")
if appearance["camera_cutout"] not in ["default", "short_edges", "never", "always"]:
    fail("appearance.camera_cutout hanya default, short_edges, never, atau always.")
for key in ["status_bar", "action_bar", "desktop_mode", "remove_watermark"]:
    if not isinstance(appearance[key], bool):
        fail(f"appearance.{key} harus true/false.")

# ---- AdMob ----
ADMOB_KEYS = {"app_id", "banner_id", "interstitial_id", "rewarded_id", "tfcd",
              "tfua", "max_content_rating", "ump_test", "test_ads",
              "test_device_ids", "banner_enabled", "interstitial_enabled",
              "rewarded_enabled"}
raw_admob = features["admob"]
if not isinstance(raw_admob, dict) or set(raw_admob) - ADMOB_KEYS:
    fail("features.admob berisi pengaturan AdMob yang tidak dikenal.")
admob = {"app_id": "", "banner_id": "", "interstitial_id": "", "rewarded_id": "",
         "tfcd": False, "tfua": False, "max_content_rating": "",
         "ump_test": False, "test_ads": False, "test_device_ids": []}
admob.update({k: v for k, v in raw_admob.items()
              if not k.endswith("_enabled")})
for key in ["app_id", "banner_id", "interstitial_id", "rewarded_id"]:
    if not isinstance(admob[key], str):
        fail(f"admob.{key} harus teks.")
    admob[key] = admob[key].strip()
for key in ["tfcd", "tfua", "ump_test", "test_ads"]:
    if not isinstance(admob[key], bool):
        fail(f"admob.{key} harus true/false.")
if admob["max_content_rating"] is None:
    admob["max_content_rating"] = ""
if admob["max_content_rating"] not in ["", "G", "PG", "T", "MA"]:
    fail("admob.max_content_rating hanya G, PG, T, atau MA.")
if (not isinstance(admob["test_device_ids"], list)
        or len(admob["test_device_ids"]) > 20
        or any(not isinstance(x, str)
               or not re.fullmatch(r"[A-Fa-f0-9]{32}", x.strip())
               for x in admob["test_device_ids"])):
    fail("admob.test_device_ids harus daftar ID perangkat uji 32 karakter heksadesimal.")
admob["test_device_ids"] = list(dict.fromkeys(
    x.strip().upper() for x in admob["test_device_ids"]))
for fmt in ["banner", "interstitial", "rewarded"]:
    toggle = raw_admob.get(f"{fmt}_enabled")
    if toggle is not None and not isinstance(toggle, bool):
        fail(f"admob.{fmt}_enabled harus true/false.")
    # Tanpa toggle eksplisit: format aktif bila ID-nya diisi, atau semua
    # format aktif dalam mode uji (ID contoh Google).
    admob[f"{fmt}_enabled"] = toggle if toggle is not None else bool(
        admob[f"{fmt}_id"] or admob["test_ads"])

# ID contoh resmi Google untuk mode uji; hanya dipakai bila test_ads dan
# ID pengguna kosong.
ADMOB_SAMPLE_IDS = {
    "app_id": "ca-app-pub-3940256099942544~3347511713",
    "banner_id": "ca-app-pub-3940256099942544/6300978111",
    "interstitial_id": "ca-app-pub-3940256099942544/1033173712",
    "rewarded_id": "ca-app-pub-3940256099942544/5224354917",
}
if admob["app_id"] and not re.fullmatch(r"ca-app-pub-\d{16}~\d{10}", admob["app_id"]):
    fail("admob.app_id tidak valid, contoh format ca-app-pub-1234567890123456~1234567890.")
for fmt in ["banner", "interstitial", "rewarded"]:
    unit = admob[f"{fmt}_id"]
    if unit and not re.fullmatch(r"ca-app-pub-\d{16}/\d{10}", unit):
        fail(f"admob.{fmt}_id tidak valid, contoh format ca-app-pub-1234567890123456/1234567890.")
if "admob" in pro_groups:
    if not admob["app_id"]:
        if admob["test_ads"]:
            admob["app_id"] = ADMOB_SAMPLE_IDS["app_id"]
        else:
            fail("admob.app_id wajib diisi bila kelompok admob dipilih "
                 "(atau nyalakan admob.test_ads untuk mode uji).")
    for fmt in ["banner", "interstitial", "rewarded"]:
        if admob[f"{fmt}_enabled"] and not admob[f"{fmt}_id"]:
            if admob["test_ads"]:
                admob[f"{fmt}_id"] = ADMOB_SAMPLE_IDS[f"{fmt}_id"]
            else:
                fail(f"admob.{fmt}_id wajib diisi bila format {fmt} diaktifkan "
                     "(atau nyalakan admob.test_ads untuk mode uji).")
else:
    # Kelompok tidak dipilih: tidak ada ID/meta-data/dependensi iklan di APK.
    admob = {"app_id": "", "banner_id": "", "interstitial_id": "",
             "rewarded_id": "", "tfcd": False, "tfua": False,
             "max_content_rating": "", "ump_test": False, "test_ads": False,
             "test_device_ids": [], "banner_enabled": False,
             "interstitial_enabled": False, "rewarded_enabled": False}

# Izin WebView lama ikut menyala dari kelompok/izin tambahan terkait, agar
# kamera/lokasi/mikrofon/upload di halaman tetap bekerja.
effective_permissions = list(permissions)
def _enable_legacy(token, condition):
    if condition and token not in effective_permissions:
        effective_permissions.append(token)
_enable_legacy("camera", "camera_audio" in pro_groups or "CAMERA" in extra_permissions)
_enable_legacy("location", "location" in pro_groups)
_enable_legacy("microphone", "camera_audio" in pro_groups
               or "RECORD_AUDIO" in extra_permissions)
_enable_legacy("files", "files" in pro_groups or any(
    x in extra_permissions for x in
    ["READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "MANAGE_EXTERNAL_STORAGE",
     "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO",
     "READ_MEDIA_VISUAL_USER_SELECTED", "ACCESS_MEDIA_LOCATION"]))
effective_permissions = [x for x in ALLOWED_PERMISSIONS if x in effective_permissions]

# Pengaturan khusus AAB. Metadata Play Store disimpan/diringkas; yang
# memengaruhi build (version code, SDK, orientasi) diterapkan di bawah.
AAB_DEFAULTS = {
    "version_code": 0, "min_sdk": 24, "target_sdk": 36,
    "orientation": "auto", "category": "Bisnis", "privacy_url": "",
    "support_email": "", "keystore_mode": "new", "signing_notes": "", "play_store": {},
}
try:
    raw_aab = json.loads(os.environ.get("AAB_OPTIONS_JSON") or "{}")
except Exception:
    fail("aab_options_json bukan JSON yang valid.")
if not isinstance(raw_aab, dict) or set(raw_aab) - set(AAB_DEFAULTS):
    fail("aab_options_json berisi pengaturan yang tidak dikenal.")
aab = {**AAB_DEFAULTS, **raw_aab}
output_format = os.environ.get("FORMAT", "apk").strip().lower()
if output_format not in ["apk", "aab"]:
    fail("format hanya apk atau aab.")
if not isinstance(aab["version_code"], int) or not (0 <= aab["version_code"] <= 2100000000):
    fail("version code AAB tidak valid.")
if aab["min_sdk"] not in [24, 26, 28, 29, 31]:
    fail("min SDK AAB hanya 24, 26, 28, 29, atau 31.")
# Syarat Play Store sejak 31 Agustus 2026: aplikasi baru/update target API 36.
# Payload lama 34/35 dinaikkan otomatis agar build tidak ditolak upload.
aab["target_sdk"] = 36
if aab["orientation"] not in ["auto", "portrait", "landscape"]:
    fail("orientasi AAB tidak dikenal.")
AAB_CATEGORIES = ["Bisnis", "Pendidikan", "Hiburan", "Keuangan", "Kesehatan & Kebugaran",
                  "Gaya Hidup", "Berita & Majalah", "Produktivitas", "Belanja",
                  "Media Sosial", "Alat", "Perjalanan & Lokal", "Lainnya"]
if aab["category"] not in AAB_CATEGORIES:
    fail("kategori Play Store tidak dikenal.")
if aab["privacy_url"]:
    pp = urlparse(str(aab["privacy_url"]))
    if pp.scheme != "https" or not pp.netloc or "." not in (pp.hostname or ""):
        fail("URL kebijakan privasi harus https yang valid.")
if aab["support_email"] and not re.fullmatch(r"[^@\s]+@[^@\s]+\.[^@\s]+", str(aab["support_email"])):
    fail("email dukungan tidak valid.")
if aab["keystore_mode"] != "new":
    fail("keystore sendiri tidak diterima lewat build publik demi keamanan.")
if not isinstance(aab["signing_notes"], str) or len(aab["signing_notes"]) > 300 or re.search(r"[\x00-\x1f<>]", aab["signing_notes"]):
    fail("catatan signing tidak valid.")
if not isinstance(aab["play_store"], dict):
    fail("data Siap Play Store tidak valid.")

# ---- Sumber HTML offline (tempel kode / unggah HTML-ZIP) ----
# Bundle sudah divalidasi server, tetapi divalidasi ulang di sini sebelum
# diekstrak: batas ukuran/jumlah, ekstensi aman, tanpa zip-slip/symlink.
OFFLINE_EXTENSIONS = {
    "html", "htm", "css", "js", "mjs", "json", "map", "png", "jpg", "jpeg",
    "gif", "webp", "svg", "ico", "avif", "bmp", "cur", "woff", "woff2", "ttf",
    "otf", "eot", "mp3", "mp4", "webm", "wav", "ogg", "m4a", "aac", "opus",
    "flac", "mov", "txt", "md", "xml", "pdf", "wasm", "webmanifest", "csv",
    "geojson", "glb", "gltf", "bin", "data", "mem", "symbols", "unityweb",
}
# Folder hasil build framework: Vite/React/Vue/Astro (dist), CRA/SvelteKit
# (build), Next static export (out), Nuxt/Hugo (public), Jekyll (_site),
# Cordova/Capacitor (www), Angular (browser).
FRAMEWORK_ROOTS = ["dist", "build", "out", "public", "www", "_site", "browser"]


def bundle_entry_prefix(names):
    def has(n):
        return n in names
    if has("index.html") or has("200.html"):
        return ""
    for r in FRAMEWORK_ROOTS:
        if has(f"{r}/index.html") or has(f"{r}/200.html"):
            return r + "/"
    tops = {name.split("/")[0] for name in names}
    if len(tops) == 1:
        top = next(iter(tops))
        if has(f"{top}/index.html") or has(f"{top}/200.html"):
            return top + "/"
        for r in FRAMEWORK_ROOTS:
            if has(f"{top}/{r}/index.html") or has(f"{top}/{r}/200.html"):
                return f"{top}/{r}/"
        for name in names:
            if re.fullmatch(re.escape(top) + r"/[^/]+/browser/(index|200)\.html", name):
                return name.rsplit("/", 1)[0] + "/"
    for name in names:
        if re.fullmatch(r"[^/]+/[^/]+/browser/(index|200)\.html", name):
            return name.rsplit("/", 1)[0] + "/"
    return None
offline_assets = False
if source_mode not in ("link", "html"):
    fail("source_mode hanya link atau html.")
if source_mode == "html":
    if not asset_zip_path or not Path(asset_zip_path).is_file():
        fail("bundle HTML offline tidak ditemukan.")
    bundle = Path(asset_zip_path)
    if bundle.stat().st_size > 5 * 1024 * 1024:
        fail("bundle HTML melebihi 5 MB.")
    try:
        zf = zipfile.ZipFile(bundle)
    except Exception:
        fail("bundle HTML bukan ZIP yang valid.")
    entries = []
    total_uncompressed = 0
    for info in zf.infolist():
        raw_name = info.filename.replace("\\", "/")
        if raw_name.endswith("/"):
            continue
        if (raw_name.startswith("__MACOSX/") or raw_name.endswith("/.DS_Store")
                or raw_name == ".DS_Store" or raw_name.endswith("/Thumbs.db")):
            continue
        if "node_modules" in raw_name.split("/"):
            fail("ZIP berisi node_modules. Zip hanya folder hasil build-nya "
                 "saja (dist/build/out), bukan seluruh proyek.")
        parts = [x for x in raw_name.split("/") if x not in ("", ".")]
        if (not parts or raw_name.startswith("/") or ".." in parts
                or re.match(r"^[A-Za-z]:", raw_name)):
            fail(f"jalur berkas tidak aman di bundle: {info.filename}")
        mode = (info.external_attr >> 16) & 0xFFFF
        if stat.S_ISLNK(mode):
            fail(f"symlink tidak diterima di bundle: {info.filename}")
        if info.flag_bits & 0x1:
            fail("bundle ZIP terenkripsi tidak diterima.")
        ext = parts[-1].rsplit(".", 1)[-1].lower() if "." in parts[-1] else ""
        if ext not in OFFLINE_EXTENSIONS:
            fail(f"jenis berkas tidak diterima di bundle: {info.filename}")
        if info.file_size > 5 * 1024 * 1024:
            fail(f"berkas terlalu besar di bundle: {info.filename}")
        total_uncompressed += info.file_size
        entries.append((info, "/".join(parts)))
    if not entries or len(entries) > 200:
        fail("bundle HTML harus berisi 1-200 berkas.")
    if total_uncompressed > 10 * 1024 * 1024:
        fail("isi bundle HTML melebihi 10 MB sesudah dibuka.")
    names = [entry_name for _, entry_name in entries]
    prefix = bundle_entry_prefix(names)
    if prefix is None:
        fail("ZIP harus berisi index.html (atau folder hasil build "
             "dist/build/out/public berisi index.html).")
    www = TPL / "src/main/assets/www"
    if www.exists():
        shutil.rmtree(www)
    www.mkdir(parents=True)
    for info, entry_name in entries:
        if prefix and not entry_name.startswith(prefix):
            continue
        rel = entry_name[len(prefix):] if prefix else entry_name
        if not rel:
            continue
        dest = (www / rel).resolve()
        if www.resolve() not in dest.parents and dest != www.resolve():
            fail(f"jalur berkas tidak aman di bundle: {info.filename}")
        dest.parent.mkdir(parents=True, exist_ok=True)
        with zf.open(info) as src, open(dest, "wb") as out:
            shutil.copyfileobj(src, out, 1024 * 64)
    # SPA fallback Nuxt/hosting statis: 200.html menjadi pintu masuk.
    if not (www / "index.html").is_file() and (www / "200.html").is_file():
        shutil.copyfile(www / "200.html", www / "index.html")
    if not (www / "index.html").is_file():
        fail("index.html tidak ditemukan sesudah bundle dibuka.")
    # Hasil build framework sering memakai jalur absolut (/assets/...).
    # Di dalam aplikasi offline jalur itu harus relatif terhadap index.html,
    # jadi src/href/content absolut ditulis ulang (bukan //protokol-relatif).
    for html_file in www.rglob("*.html"):
        try:
            text = html_file.read_text(encoding="utf-8", errors="strict")
        except Exception:
            continue
        depth = len(html_file.relative_to(www).parts) - 1
        rel = "../" * depth
        fixed = re.sub(r"((?:src|href|content)\s*=\s*[\"'])/(?!/)",
                       lambda m: m.group(1) + rel, text)
        fixed = re.sub(r"url\(\s*([\"']?)/(?!/)",
                       lambda m: "url(" + m.group(1) + rel, fixed)
        if fixed != text:
            html_file.write_text(fixed, encoding="utf-8")
    offline_assets = True
    url = "file:///android_asset/www/index.html"
    print(f"HTML offline dipasang: {len(entries)} berkas, "
          f"{total_uncompressed} byte, sumber {source_name or '-'}.")

p = urlparse(url)
if not offline_assets and (p.scheme not in ("http", "https") or not p.netloc or "." not in (p.hostname or "")):
    fail("website_url harus link http/https yang valid.")
if len(name) > 60:
    fail("app_name terlalu panjang (maks 60 karakter).")
if not re.fullmatch(r"[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+", package):
    fail("package_name tidak valid, contoh: id.djadimulyo.stok")
if not re.fullmatch(r"[0-9A-Za-z.\-+]{1,30}", version):
    fail("version_name tidak valid.")
if not re.fullmatch(r"#[0-9a-fA-F]{6}", theme):
    fail("theme_color harus format #RRGGBB.")
if icon_url:
    ip = urlparse(icon_url)
    if ip.scheme not in ("http", "https") or not ip.netloc:
        fail("icon_url harus link http/https.")

def props_escape(s):
    return s.replace("\\", "\\\\").replace("\n", " ").replace("\r", " ")

def b64(s):
    return base64.b64encode(str(s).encode("utf-8")).decode("ascii")

version_code = aab["version_code"] if output_format == "aab" and aab["version_code"] > 0 else (int(run_number) if run_number.isdigit() else 1)
min_sdk = aab["min_sdk"] if output_format == "aab" else 24
target_sdk = 36
# ---- Push FCM (Pro): google-services.json pengguna via aset bertoken ----
push_raw = features.get("push") or {}
if not isinstance(push_raw, dict) or set(push_raw) - {"enabled"} \
        or not isinstance(push_raw.get("enabled", False), bool):
    fail("features.push hanya berisi enabled true/false.")
push_enabled = bool(push_raw.get("enabled"))
gs_path = TPL / "google-services.json"
if push_enabled:
    tmp_gs = Path("/tmp/vexnesia-google-services.json")
    if not tmp_gs.is_file():
        fail("Push aktif tetapi google-services.json tidak terkirim.")
    try:
        gs_cfg = json.loads(tmp_gs.read_text(encoding="utf-8"))
    except Exception:
        fail("google-services.json belum terbaca sebagai JSON.")
    gs_text = json.dumps(gs_cfg)
    if re.search(r"private_key|service_account|BEGIN [A-Z ]*PRIVATE KEY", gs_text):
        fail("Kunci rahasia service account ditolak. Unggah google-services.json saja.")
    clients = gs_cfg.get("client") if isinstance(gs_cfg, dict) else None
    packages = []
    for c in clients or []:
        try:
            packages.append(c["client_info"]["android_client_info"]["package_name"])
        except Exception:
            pass
    if package not in packages:
        fail("Package name google-services.json tidak sama dengan package build.")
    shutil.copyfile(tmp_gs, gs_path)
    print("Push FCM aktif: google-services.json pengguna dipasang.")
elif gs_path.exists():
    gs_path.unlink()
splash_color = features["splash_color"] or theme
(TPL / "app-config.properties").write_text(
    f"website_url={props_escape(url)}\n"
    f"offline_assets={str(offline_assets).lower()}\n"
    f"app_name={props_escape(name)}\n"
    f"package_name={package}\n"
    f"version_name={version}\n"
    f"version_code={version_code}\n"
    f"min_sdk={min_sdk}\n"
    f"target_sdk={target_sdk}\n"
    f"theme_color={theme}\n"
    f"permissions={','.join(effective_permissions)}\n"
    f"feature_splash={str(features['splash']).lower()}\n"
    f"feature_splash_color={splash_color}\n"
    f"feature_splash_duration={features['splash_duration']}\n"
    f"feature_pull_refresh={str(features['pull_refresh']).lower()}\n"
    f"feature_zoom={str(features['zoom']).lower()}\n"
    f"feature_share={str(features['share']).lower()}\n"
    f"feature_keep_awake={str(features['keep_awake']).lower()}\n"
    f"feature_external_browser={str(features['external_browser']).lower()}\n"
    f"feature_exit_confirmation={str(features['exit_confirmation']).lower()}\n"
    f"feature_force_dark={str(features['force_dark']).lower()}\n"
    f"feature_clear_cache={str(features['clear_cache']).lower()}\n"
    f"feature_immersive={str(features['immersive']).lower()}\n"
    f"feature_text_size={features['text_size']}\n"
    f"feature_loading_style={features['loading_style']}\n"
    f"feature_user_agent_b64={b64(features['user_agent'])}\n"
    f"feature_offline_title_b64={b64(features['offline_title'])}\n"
    f"feature_offline_message_b64={b64(features['offline_message'])}\n"
    f"feature_rate_prompt_after={features['rate_prompt_after']}\n"
    f"pro_groups={','.join(pro_groups)}\n"    f"push_enabled={str(push_enabled).lower()}\n"
    f"admob_app_id={admob['app_id']}\n"
    f"admob_banner_id={admob['banner_id']}\n"
    f"admob_interstitial_id={admob['interstitial_id']}\n"
    f"admob_rewarded_id={admob['rewarded_id']}\n"
    f"admob_tfcd={str(admob['tfcd']).lower()}\n"
    f"admob_tfua={str(admob['tfua']).lower()}\n"
    f"admob_max_content_rating={admob['max_content_rating']}\n"
    f"admob_ump_test={str(admob['ump_test']).lower()}\n"
    f"admob_test_ads={str(admob['test_ads']).lower()}\n"
    f"admob_test_device_ids={','.join(admob['test_device_ids'])}\n"
    f"admob_banner_enabled={str(admob['banner_enabled']).lower()}\n"
    f"admob_interstitial_enabled={str(admob['interstitial_enabled']).lower()}\n"
    f"admob_rewarded_enabled={str(admob['rewarded_enabled']).lower()}\n"
    f"appearance_orientation={appearance['orientation']}\n"
    f"appearance_status_bar={str(appearance['status_bar']).lower()}\n"
    f"appearance_action_bar={str(appearance['action_bar']).lower()}\n"
    f"appearance_camera_cutout={appearance['camera_cutout']}\n"
    f"appearance_desktop_mode={str(appearance['desktop_mode']).lower()}\n"
    f"appearance_remove_watermark={str(appearance['remove_watermark']).lower()}\n",
    encoding="utf-8")

# Manifest: izin Android hanya yang dipilih pengguna (izin lama, kelompok
# Fitur Pro, izin tambahan katalog 52, AdMob). File memakai pemilih sistem,
# jadi tidak perlu izin penyimpanan luas. Blok ini idempoten: semua yang
# pernah ditambahkan dibersihkan dulu, lalu ditulis ulang sesuai pilihan.
manifest_path = TPL / "src/main/AndroidManifest.xml"
manifest = manifest_path.read_text(encoding="utf-8")
manifest = re.sub(r'\s*<uses-permission android:name="(?!android\.permission\.INTERNET")[^"]+"[^>]*/>', "", manifest)
manifest = re.sub(r'\s*<uses-feature [^>]*/>', "", manifest)
manifest = re.sub(r'\s*<meta-data android:name="com\.google\.android\.gms\.ads\.APPLICATION_ID"[^>]*/>', "", manifest)
manifest = re.sub(r'\s*<receiver android:name="\.(?:ScheduledNotificationReceiver|BootReceiver)"[^>]*(?:/>|>.*?</receiver>)', "", manifest, flags=re.S)
manifest = re.sub(r'\s*<service android:name="\.ScreenCaptureService"[^>]*(?:/>|>.*?</service>)', "", manifest, flags=re.S)
manifest = re.sub(r'\s*<service android:name="\.PushService"[^>]*(?:/>|>.*?</service>)', "", manifest, flags=re.S)
manifest = re.sub(r'\s*<intent-filter android:label="vexnesia-deep-link">.*?</intent-filter>', "", manifest, flags=re.S)

# name -> (max_sdk, flags); penggabungan memilih yang paling tidak membatasi.
manifest_permissions = {}
def add_permission(name, max_sdk=None, flags=None):
    current = manifest_permissions.get(name)
    if current is None:
        manifest_permissions[name] = (max_sdk, flags)
        return
    cur_max, cur_flags = current
    merged_max = None if cur_max is None or max_sdk is None else max(cur_max, max_sdk)
    manifest_permissions[name] = (merged_max, cur_flags or flags)

location_selected = "location" in effective_permissions
never_for_location = None if location_selected else "neverForLocation"

if "camera" in permissions:
    add_permission("android.permission.CAMERA")
if "location" in permissions:
    add_permission("android.permission.ACCESS_FINE_LOCATION")
    add_permission("android.permission.ACCESS_COARSE_LOCATION")
if "microphone" in permissions:
    add_permission("android.permission.RECORD_AUDIO")
    add_permission("android.permission.MODIFY_AUDIO_SETTINGS")

# Izin per kelompok Fitur Pro: hanya kelompok terpilih.
GROUP_PERMISSIONS = {
    "notifications": [("POST_NOTIFICATIONS", None, None), ("VIBRATE", None, None),
                      ("SCHEDULE_EXACT_ALARM", None, None),
                      ("RECEIVE_BOOT_COMPLETED", None, None),
                      ("WAKE_LOCK", None, None)],
    "permissions": [],
    "device": [("ACCESS_NETWORK_STATE", None, None),
               ("ACCESS_WIFI_STATE", None, None),
               ("READ_PHONE_STATE", None, None),
               ("SET_WALLPAPER", None, None),
               ("FOREGROUND_SERVICE", None, None),
               ("FOREGROUND_SERVICE_MEDIA_PROJECTION", None, None),
               ("POST_NOTIFICATIONS", None, None)],
    "sharing": [("CALL_PHONE", None, None), ("SEND_SMS", None, None)],
    "location": [("ACCESS_FINE_LOCATION", None, None),
                 ("ACCESS_COARSE_LOCATION", None, None)],
    "camera_audio": [("CAMERA", None, None), ("RECORD_AUDIO", None, None),
                     ("MODIFY_AUDIO_SETTINGS", None, None),
                     ("FLASHLIGHT", None, None)],
    "files": [("READ_MEDIA_IMAGES", None, None), ("READ_MEDIA_VIDEO", None, None),
              ("READ_MEDIA_AUDIO", None, None),
              ("READ_EXTERNAL_STORAGE", 32, None),
              ("WRITE_EXTERNAL_STORAGE", 28, None)],
    "sensors": [("BODY_SENSORS", None, None), ("ACTIVITY_RECOGNITION", None, None),
                ("HIGH_SAMPLING_RATE_SENSORS", None, None),
                ("TRANSMIT_IR", None, None)],
    "bluetooth": [("BLUETOOTH", 30, None), ("BLUETOOTH_ADMIN", 30, None),
                  ("BLUETOOTH_CONNECT", None, None),
                  ("BLUETOOTH_SCAN", None, never_for_location),
                  ("ACCESS_FINE_LOCATION", 30, None)],
    "nfc_biometric": [("NFC", None, None), ("USE_BIOMETRIC", None, None),
                      ("USE_FINGERPRINT", 28, None)],
    "contacts_calendar": [("READ_CONTACTS", None, None),
                          ("WRITE_CONTACTS", None, None),
                          ("READ_CALENDAR", None, None),
                          ("WRITE_CALENDAR", None, None)],
    "network": [("ACCESS_NETWORK_STATE", None, None),
                ("ACCESS_WIFI_STATE", None, None),
                ("CHANGE_WIFI_MULTICAST_STATE", None, None),
                ("NEARBY_WIFI_DEVICES", None, never_for_location)],
    "admob": [("ACCESS_NETWORK_STATE", None, None)],
}
for group in pro_groups:
    for perm_name, max_sdk, flags in GROUP_PERMISSIONS[group]:
        add_permission(f"android.permission.{perm_name}", max_sdk, flags)
if "sharing" in pro_groups:
    add_permission("com.android.alarm.permission.SET_ALARM")
if "admob" in pro_groups:
    add_permission("com.google.android.gms.permission.AD_ID")
if push_enabled:
    add_permission("android.permission.POST_NOTIFICATIONS")

# Izin tambahan katalog 52: hanya yang dipilih; penyimpanan lama dibatasi
# maxSdk agar tidak meminta izin yang sudah tidak berlaku di Android baru.
EXTRA_PERMISSION_MAX_SDK = {"READ_EXTERNAL_STORAGE": 32,
                            "WRITE_EXTERNAL_STORAGE": 28}
for perm_name in extra_permissions:
    flags = never_for_location if perm_name in (
        "BLUETOOTH_SCAN", "NEARBY_WIFI_DEVICES") else None
    add_permission(f"android.permission.{perm_name}",
                   EXTRA_PERMISSION_MAX_SDK.get(perm_name), flags)

manifest_features = []
def add_feature(name):
    if name not in manifest_features:
        manifest_features.append(name)
if "camera" in effective_permissions:
    add_feature("android.hardware.camera")
if "location" in effective_permissions:
    add_feature("android.hardware.location.gps")
if "microphone" in effective_permissions:
    add_feature("android.hardware.microphone")
if "camera_audio" in pro_groups:
    add_feature("android.hardware.camera.flash")
if "bluetooth" in pro_groups:
    add_feature("android.hardware.bluetooth")
    add_feature("android.hardware.bluetooth_le")
if "nfc_biometric" in pro_groups:
    add_feature("android.hardware.nfc")
    add_feature("android.hardware.fingerprint")
if "sensors" in pro_groups:
    add_feature("android.hardware.consumerir")
    add_feature("android.hardware.sensor.accelerometer")
if "device" in pro_groups:
    add_feature("android.hardware.telephony")

permission_lines = []
for perm_name, (max_sdk, flags) in manifest_permissions.items():
    line = f'    <uses-permission android:name="{perm_name}"'
    if max_sdk is not None:
        line += f' android:maxSdkVersion="{max_sdk}"'
    if flags:
        line += f' android:usesPermissionFlags="{flags}"'
    permission_lines.append(line + "/>")
for feature_name in manifest_features:
    permission_lines.append(
        f'    <uses-feature android:name="{feature_name}" android:required="false"/>')
if permission_lines:
    manifest = manifest.replace(
        '    <uses-permission android:name="android.permission.INTERNET"/>',
        '    <uses-permission android:name="android.permission.INTERNET"/>\n'
        + "\n".join(permission_lines), 1)

# Komponen: receiver notifikasi terjadwal + boot, service tangkap layar,
# meta-data AdMob (ID sesuai mode uji/nyata). Hanya kelompok terpilih.
component_lines = []
if "notifications" in pro_groups:
    component_lines += [
        '        <receiver android:name=".ScheduledNotificationReceiver" android:exported="false"/>',
        '        <receiver android:name=".BootReceiver" android:exported="true">',
        '            <intent-filter><action android:name="android.intent.action.BOOT_COMPLETED"/></intent-filter>',
        '        </receiver>',
    ]
if "device" in pro_groups:
    component_lines.append(
        '        <service android:name=".ScreenCaptureService" android:exported="false" '
        'android:foregroundServiceType="mediaProjection"/>')
if push_enabled:
    component_lines += [
        '        <service android:name=".PushService" android:exported="false">',
        '            <intent-filter><action android:name="com.google.firebase.MESSAGING_EVENT"/></intent-filter>',
        '        </service>',
    ]
if "admob" in pro_groups:
    component_lines.append(
        '        <meta-data android:name="com.google.android.gms.ads.APPLICATION_ID" '
        f'android:value="{admob["app_id"]}"/>')
if component_lines:
    manifest = manifest.replace(
        "    </application>",
        "\n".join(component_lines) + "\n    </application>", 1)

# Deep link aplikasi: skema = package name, dibaca getLaunchDeepLink/event.
deep_link_filter = (
    '<intent-filter android:label="vexnesia-deep-link">'
    '<action android:name="android.intent.action.VIEW"/>'
    '<category android:name="android.intent.category.DEFAULT"/>'
    '<category android:name="android.intent.category.BROWSABLE"/>'
    f'<data android:scheme="{package}"/></intent-filter>')
launcher_end = manifest.find("</intent-filter>")
if launcher_end >= 0:
    insert_at = launcher_end + len("</intent-filter>")
    manifest = (manifest[:insert_at] + "\n            " + deep_link_filter
                + manifest[insert_at:])

# Orientasi: appearance mengalahkan pengaturan AAB bila bukan auto.
manifest = re.sub(r'\s*android:screenOrientation="[^"]+"', "", manifest)
desired_orientation = appearance["orientation"]
if desired_orientation == "auto" and output_format == "aab":
    desired_orientation = aab["orientation"]
if desired_orientation in ["portrait", "landscape"]:
    manifest = manifest.replace(
        'android:name=".MainActivity"',
        f'android:name=".MainActivity" android:screenOrientation="{desired_orientation}"', 1)
manifest_path.write_text(manifest, encoding="utf-8")

strings = TPL / "src/main/res/values/strings.xml"
strings.write_text(
    '<?xml version="1.0" encoding="utf-8"?>\n<resources>'
    f'<string name="app_name">{xml.sax.saxutils.escape(name)}</string></resources>\n', encoding="utf-8")
colors = TPL / "src/main/res/values/colors.xml"
colors.write_text(
    '<?xml version="1.0" encoding="utf-8"?>\n<resources>'
    f'<color name="theme_color">{theme}</color></resources>\n', encoding="utf-8")

# Ikon: berkas unggahan didahulukan, lalu URL; gagal = ikon bawaan.
if icon_path or icon_url:
    try:
        from PIL import Image
        import io
        if icon_path:
            data = Path(icon_path).read_bytes()[:5 * 1024 * 1024]
        else:
            req = urllib.request.Request(icon_url, headers={"User-Agent": "WebToApk/1.0"})
            with urllib.request.urlopen(req, timeout=20) as r:
                data = r.read(5 * 1024 * 1024)
        img = Image.open(io.BytesIO(data)).convert("RGBA")
        # tengah persegi
        side = min(img.size)
        img = img.crop(((img.width-side)//2, (img.height-side)//2, (img.width+side)//2, (img.height+side)//2))
        sizes = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
        for dpi, px in sizes.items():
            d = TPL / f"src/main/res/mipmap-{dpi}"
            d.mkdir(parents=True, exist_ok=True)
            img.resize((px, px), Image.LANCZOS).save(d / "ic_launcher.png")
            img.resize((px, px), Image.LANCZOS).save(d / "ic_launcher_round.png")
        # Hapus adaptive icon agar PNG dipakai di semua versi.
        adaptive = TPL / "src/main/res/mipmap-anydpi-v26/ic_launcher.xml"
        if adaptive.exists():
            adaptive.unlink()
        print("Ikon kustom dipasang.")
    except Exception as e:
        print(f"::warning::Ikon tidak bisa diambil ({e}), memakai ikon bawaan.")

safe_features = {k: v for k, v in features.items()
                 if k not in ("admob", "pro_groups", "appearance",
                              "extra_permissions", "_vexnesia_source", "push")}
admob_summary = ("tidak dipilih" if "admob" not in pro_groups else
                 ("mode uji" if admob["test_ads"] else "mode nyata")
                 + f" banner={admob['banner_enabled']}"
                 + f" interstitial={admob['interstitial_enabled']}"
                 + f" rewarded={admob['rewarded_enabled']}"
                 + f" tfcd={admob['tfcd']} tfua={admob['tfua']}"
                 + f" rating={admob['max_content_rating'] or '-'}"
                 + f" ump_test={admob['ump_test']}"
                 + f" perangkat_uji={len(admob['test_device_ids'])}")
if _consume_url and _consume_token:
    try:
        req = urllib.request.Request(_consume_url, data=b"{}", method="POST", headers={
            "User-Agent": "VexnesiaBuild/1.0", "x-asset-token": _consume_token,
            "content-type": "application/json"})
        urllib.request.urlopen(req, timeout=30).read()
        print("Berkas sumber di server sudah dihapus sesudah diambil.")
    except Exception:
        print("::warning::Berkas sumber di server belum terhapus; kedaluwarsa otomatis.")
print(f"Konfigurasi: {name} · {package} · v{version} ({version_code}) · {url} · "
      f"izin: {','.join(permissions) or 'tidak ada'} · "
      f"fitur: {json.dumps(safe_features, ensure_ascii=False)} · "
      f"pro: {','.join(pro_groups) or 'tidak ada'} · "
      f"izin tambahan: {len(extra_permissions)} · "
      f"tampilan: {json.dumps(appearance)} · admob: {admob_summary} · "
      f"AAB: {json.dumps(aab, ensure_ascii=False) if output_format == 'aab' else '-'}")
