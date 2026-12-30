# Vexnesia CLI

Ubah website atau HTML menjadi APK siap pasang dan AAB siap upload Play
Store, langsung dari terminal atau agent AI (Cursor, Claude Code, Muse).

MCP/CLI adalah fitur **Pro berbayar** memakai kredit Vexnesia. Buat API key
di dashboard https://web-to-apk.tabanidev.workers.dev/dashboard menu
Pengaturan > API Key.

## Pasang

```sh
npx vexnesia login
# atau pasang global:
npm install -g vexnesia
vexnesia login
```

Tanpa npm, berkas resmi yang sama isinya bisa diunduh langsung:

```sh
curl -O https://web-to-apk.tabanidev.workers.dev/cli/vexnesia.mjs
node vexnesia.mjs login
```

Butuh Node 18+. Tanpa dependensi lain.

## Pemakaian

```sh
vexnesia login
vexnesia whoami
vexnesia credits
vexnesia build https://tokoku.com --name "Toko Ku"
vexnesia build --html index.html --name "Toko Ku"
vexnesia build --zip aplikasi.zip --aab --name "Toko Ku" --wait --out ./hasil
vexnesia status <job-id>
vexnesia download <job-id> --out ./hasil
vexnesia projects
vexnesia cancel <job-id>
```

Tambahkan `--json` untuk keluaran terstruktur (agent/CI). Di CI, pakai
variabel lingkungan `VEXNESIA_API_KEY` sebagai secret, jangan tulis key di
file proyek.

## MCP

```sh
```

Dokumentasi lengkap: https://web-to-apk.tabanidev.workers.dev/docs
