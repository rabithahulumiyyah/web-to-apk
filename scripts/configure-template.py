#!/usr/bin/env python3
"""Validasi input workflow dan tulis konfigurasi template-app.
Input dibaca dari environment agar tidak ada shell injection."""
import os, re, sys, urllib.request, xml.sax.saxutils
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

(TPL / "app-config.properties").write_text(
    f"website_url={props_escape(url)}\n"
    f"app_name={props_escape(name)}\n"
    f"package_name={package}\n"
    f"version_name={version}\n"
    f"version_code={int(run_number) if run_number.isdigit() else 1}\n"
    f"theme_color={theme}\n"
    f"permissions={','.join(permissions)}\n", encoding="utf-8")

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

print(f"Konfigurasi: {name} · {package} · v{version} · {url} · izin: {','.join(permissions) or 'tidak ada'}")
