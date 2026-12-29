#!/usr/bin/env python3
"""Validasi input workflow dan tulis konfigurasi template-app.
Input dibaca dari environment agar tidak ada shell injection."""
import base64, json, os, re, sys, urllib.request, xml.sax.saxutils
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
theme = os.environ.get("THEME_COLOR", "").strip() or "#0B3D36"
run_number = os.environ.get("GITHUB_RUN_NUMBER", "1").strip() or "1"
ALLOWED_PERMISSIONS = ["camera", "location", "microphone", "files"]
raw_permissions = [x.strip().lower() for x in os.environ.get("PERMISSIONS", "").split(",") if x.strip()]
if any(x not in ALLOWED_PERMISSIONS for x in raw_permissions):
    fail("permissions hanya boleh camera, location, microphone, files.")
permissions = [x for x in ALLOWED_PERMISSIONS if x in raw_permissions]

# Fitur aplikasi: hanya katalog aman yang benar-benar diterapkan template.
FEATURE_DEFAULTS = {
    "splash": True, "splash_color": "", "splash_duration": 2,
    "pull_refresh": True, "zoom": True, "share": False,
    "keep_awake": False, "external_browser": False,
    "exit_confirmation": False, "force_dark": False,
    "clear_cache": False, "immersive": False, "text_size": 100,
    "loading_style": "linear", "user_agent": "",
    "offline_title": "", "offline_message": "", "rate_prompt_after": 0,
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

# Pengaturan khusus AAB. Metadata Play Store disimpan/diringkas; yang
# memengaruhi build (version code, SDK, orientasi) diterapkan di bawah.
AAB_DEFAULTS = {
    "version_code": 0, "min_sdk": 24, "target_sdk": 35,
    "orientation": "auto", "category": "Bisnis", "privacy_url": "",
    "support_email": "", "keystore_mode": "new", "signing_notes": "",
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
if aab["target_sdk"] not in [34, 35] or aab["target_sdk"] < aab["min_sdk"]:
    fail("target SDK AAB hanya 34 atau 35 dan tidak boleh di bawah min SDK.")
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

p = urlparse(url)
if p.scheme not in ("http", "https") or not p.netloc or "." not in (p.hostname or ""):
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
target_sdk = aab["target_sdk"] if output_format == "aab" else 35
splash_color = features["splash_color"] or theme
(TPL / "app-config.properties").write_text(
    f"website_url={props_escape(url)}\n"
    f"app_name={props_escape(name)}\n"
    f"package_name={package}\n"
    f"version_name={version}\n"
    f"version_code={version_code}\n"
    f"min_sdk={min_sdk}\n"
    f"target_sdk={target_sdk}\n"
    f"theme_color={theme}\n"
    f"permissions={','.join(permissions)}\n"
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
    f"feature_rate_prompt_after={features['rate_prompt_after']}\n", encoding="utf-8")

# Manifest: izin Android hanya yang dipilih pengguna. File memakai pemilih
# sistem, jadi tidak perlu izin penyimpanan luas.
manifest_path = TPL / "src/main/AndroidManifest.xml"
manifest = manifest_path.read_text(encoding="utf-8")
manifest = re.sub(r'\s*<uses-permission android:name="android\.permission\.(?!INTERNET)[^"]+"/>', "", manifest)
manifest = re.sub(r'\s*<uses-feature android:name="android\.hardware\.(?:camera|location|microphone)[^"]*"[^>]*/>', "", manifest)
permission_lines = []
if "camera" in permissions:
    permission_lines += [
        '    <uses-permission android:name="android.permission.CAMERA"/>',
        '    <uses-feature android:name="android.hardware.camera" android:required="false"/>',
    ]
if "location" in permissions:
    permission_lines += [
        '    <uses-permission android:name="android.permission.ACCESS_FINE_LOCATION"/>',
        '    <uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION"/>',
        '    <uses-feature android:name="android.hardware.location.gps" android:required="false"/>',
    ]
if "microphone" in permissions:
    permission_lines += [
        '    <uses-permission android:name="android.permission.RECORD_AUDIO"/>',
        '    <uses-permission android:name="android.permission.MODIFY_AUDIO_SETTINGS"/>',
        '    <uses-feature android:name="android.hardware.microphone" android:required="false"/>',
    ]
if permission_lines:
    manifest = manifest.replace(
        '    <uses-permission android:name="android.permission.INTERNET"/>',
        '    <uses-permission android:name="android.permission.INTERNET"/>\n' + "\n".join(permission_lines), 1)
manifest = re.sub(r'\s*android:screenOrientation="[^"]+"', "", manifest)
if output_format == "aab" and aab["orientation"] in ["portrait", "landscape"]:
    manifest = manifest.replace(
        'android:name=".MainActivity"',
        f'android:name=".MainActivity" android:screenOrientation="{aab["orientation"]}"', 1)
manifest_path.write_text(manifest, encoding="utf-8")

strings = TPL / "src/main/res/values/strings.xml"
strings.write_text(
    '<?xml version="1.0" encoding="utf-8"?>\n<resources>'
    f'<string name="app_name">{xml.sax.saxutils.escape(name)}</string></resources>\n', encoding="utf-8")
colors = TPL / "src/main/res/values/colors.xml"
colors.write_text(
    '<?xml version="1.0" encoding="utf-8"?>\n<resources>'
    f'<color name="theme_color">{theme}</color></resources>\n', encoding="utf-8")

# Ikon: unduh bila ada, buat mipmap PNG; gagal = ikon bawaan.
if icon_url:
    try:
        from PIL import Image
        import io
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

print(f"Konfigurasi: {name} · {package} · v{version} ({version_code}) · {url} · izin: {','.join(permissions) or 'tidak ada'} · fitur: {json.dumps(features, ensure_ascii=False)} · AAB: {json.dumps(aab, ensure_ascii=False) if output_format == 'aab' else '-'}")
