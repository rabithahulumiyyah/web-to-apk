# Web to APK

Tempel link website, jadi aplikasi Android. Aplikasi builder di HP menyuruh
GitHub Actions membangun APK dari link apa pun, lalu hasilnya bisa diunduh
dan diinstal dari aplikasi yang sama.

## Cara pakai

1. Instal APK **Web to APK** (builder) di HP.
2. Buka **Pengaturan**, hubungkan GitHub milikmu (lihat Login GitHub di bawah).
3. Isi username GitHub dan nama repo `web-to-apk` milikmu, tekan **Uji Koneksi**.
4. Buka tab **Buat**, tempel link website, isi nama aplikasi.
5. Tekan **Buat APK**, tunggu proses di GitHub selesai.
6. Tekan **Instal APK**.

Tanpa aplikasi builder pun bisa: buka repo ini di GitHub → **Actions** →
**Build APK** → **Run workflow** → tempel link → **Run**. APK ada di
bagian **Artifacts** pada halaman run.

## Login GitHub

Ada dua cara menghubungkan aplikasi builder ke GitHub. Token hanya disimpan
terenkripsi (Android Keystore) di HP masing-masing. Token tidak pernah masuk
repo, log, atau dikirim ke siapa pun.

### Cara 1: Login GitHub (OAuth Device Flow)

Tombol **Login GitHub** di Pengaturan menampilkan kode. Buka
github.com/login/device, masukkan kode, setujui. Aplikasi menerima token
otomatis dan menampilkan akun yang terhubung.

Login ini butuh **Client ID** OAuth App publik, dibuat sekali oleh pemilik
aplikasi:

1. GitHub → Settings → Developer settings → OAuth Apps → New OAuth App.
2. Nama: Web to APK. Homepage: alamat repo ini.
3. Centang **Enable Device Flow**, lalu Register.
4. Salin **Client ID** (bukan Client Secret — secret tidak pernah dipakai).
5. Tempel Client ID di aplikasi: Pengaturan → Pengaturan Lanjutan OAuth.

Scope yang diminta: `public_repo` dan `workflow`, supaya aplikasi bisa
menjalankan build dan mengambil hasil di repo publik milikmu. Scope klasik
ini lebih luas dari token fine-grained. Untuk repo privat, gunakan Cara 2.

### Cara 2: Token fine-grained (izin paling sempit)

1. GitHub → Settings → Developer settings → Personal access tokens →
   Fine-grained tokens → Generate new token.
2. Repository access: **Only select repositories** → pilih repo
   `web-to-apk` milikmu saja.
3. Permissions: **Actions: Read and write**, **Contents: Read-only**,
   **Metadata: Read-only**.
4. Generate, salin token, tempel hanya di aplikasi builder pada HP-mu.

## Membagikan APK builder ke teman

APK builder aman dibagikan: di dalamnya tidak ada token, secret, atau akses
ke akun siapa pun. Setiap teman memakai GitHub dan repo miliknya sendiri:

1. Teman membuka repo template ini, menekan **Fork** ke akun GitHub-nya.
2. Di fork-nya, buka tab **Actions** dan aktifkan workflow bila diminta.
3. Teman menginstal APK builder, membuka **Pengaturan**.
4. Teman menekan **Login GitHub** (atau membuat token fine-grained untuk
   repo fork miliknya) dan mengisi username + nama repo fork-nya.
5. Teman menekan **Uji Koneksi**, lalu membuat APK dari link apa pun.

Riwayat dan token setiap orang hanya ada di HP-nya sendiri. Tidak ada server
bersama dan tidak ada token bersama.

## GitHub API yang dipakai

Aplikasi builder memakai GitHub REST API resmi:

- `GET /user` — memeriksa akun yang terhubung.
- `GET /repos/{owner}/{repo}` — memeriksa repo tujuan.
- `GET /repos/{owner}/{repo}/actions/workflows/build-apk.yml` — memastikan
  workflow ada.
- `POST .../actions/workflows/build-apk.yml/dispatches` — memulai build.
- `GET .../actions/workflows/build-apk.yml/runs` dan
  `GET .../actions/runs/{id}` — memantau status build.
- `POST .../actions/runs/{id}/cancel` — membatalkan build.
- `GET .../actions/runs/{id}/artifacts` dan
  `GET .../actions/artifacts/{id}/zip` — mengambil APK hasil.

Error diterjemahkan ke Bahasa Indonesia: token salah/kedaluwarsa, izin
kurang, repo tidak ditemukan, workflow belum ada, rate limit, internet putus.

## Struktur repo

- `builder-app/` — aplikasi Android Web to APK (yang diinstal di HP).
- `template-app/` — template WebView yang menjadi APK hasil dari link.
- `.github/workflows/build-apk.yml` — workflow membuat APK dari link.
- `.github/workflows/build-builder.yml` — workflow membuat APK builder.
- `scripts/configure-template.py` — validasi input dan konfigurasi template.
  Input dibaca dari environment untuk mencegah shell injection. Link hanya
  dimasukkan sebagai alamat WebView; workflow tidak menjalankan kode website.

## Batas yang perlu diketahui

- APK hasil dan APK builder ditandatangani kunci debug GitHub Actions,
  untuk instal pribadi (sideload), **bukan untuk Google Play Store**.
- Karena tanda tangan debug bisa berubah antar-build, update APK dengan
  package yang sama kadang meminta uninstall versi lama dulu. Untuk update
  mulus dan Play Store, tahap lanjutan adalah keystore rilis pribadi yang
  disimpan sebagai GitHub secret.
- Website yang melarang WebView, login Google tertentu, DRM, kamera,
  notifikasi, atau pembayaran khusus bisa tidak sempurna di dalam APK.
- Link harus bisa dibuka publik, utamakan https.
- Build butuh internet dan waktu beberapa menit. Artifact GitHub punya masa
  simpan terbatas (APK hasil 14 hari, builder 30 hari); build ulang bila
  sudah kedaluwarsa.
