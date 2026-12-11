# Muse Multi

Aplikasi Android untuk menjalankan banyak akun `muse.ai` dalam satu HP tanpa saling mengganggu sesi login. Setiap profil berjalan di container WebView terpisah dengan cookie, penyimpanan lokal, dan identitas kartu sendiri.

---

## Ringkasan Fitur

- **Dompet Kartu Akun (Swipe-Up Deck)**: Profil akun disusun bertumpuk seperti kartu fisik dengan gradien warna, pita blur di bagian bawah, serta bunyi *card-flick* dan getaran ringan tiap kali digeser ke atas atau ke bawah.
- **Cek Token Sebelum Masuk**: Ketuk badan kartu untuk membuka ringkasan sisa kuota **Weekly** (persentase sisa dan jadwal reset) serta **Additional Tokens**. Tombol lingkaran `↗` di sudut kartu dipakai untuk langsung membuka sesi akun.
- **Grid Mini 3 Kolom**: Daftar ringkas semua akun di bawah tumpukan kartu supaya pindah profil tetap cepat meski akun bertambah banyak.
- **Avatar & Warna Kartu Bebas Diatur**: Ambil foto langsung dari galeri HP (disimpan secara lokal di perangkat), pilih ikon bawaan, atau ganti gradien kartu kapan saja.
- **Toolbar Navigasi di Atas WebView**: Tombol **Home**, menu pindah akun cepat, **Sync Kuota**, **Reload**, serta pintasan **Chats**, **Search**, dan **Settings** terpasang rapi di bagian atas tanpa menghalangi area chat.
- **Badge Pesan Baru Dalam Aplikasi**: Sesi akun yang masih aktif di RAM tetap memantau balasan baru saat kamu berada di Home atau akun lain, lalu menampilkan ikon pesan merah langsung di kartu, grid mini, bottom bar, dan dropdown toolbar. Begitu akun dibuka, badge otomatis hilang.
- **Monitor & Manajemen Sesi**: Pantau waktu respon `muse.ai`, memori perangkat, heap aplikasi, tren buka akun 7 hari, sisa kuota tiap akun, serta bersihkan tab RAM aktif tanpa menghapus login.

---

## Instalasi APK

1. Buka halaman [Releases](https://github.com/peraja/muse-multi/releases/latest) lalu unduh file `.apk` terbaru.
2. Jalankan file APK di perangkat Android (minimal Android 8.0 / API 26).
3. Buat profil pertama, pilih avatar atau tema gradien, lalu login ke `muse.ai`.

---

## Build dari Source

### Kebutuhan
- JDK 17 atau JDK 21
- Android SDK (`compileSdk 34`, `minSdk 26`, `build-tools 34.0.0`)

### Perintah Build
```bash
# Debug APK
./gradlew assembleDebug

# Release APK (siapkan keystore.properties terlebih dahulu)
./gradlew assembleRelease
```

---

## Catatan Teknis
- Dibangun dengan **Kotlin**, **Jetpack Compose (Material 3)**, dan **`androidx.webkit` (`ProfileStore`)**.
- Aplikasi ini tidak menggunakan server perantara; seluruh percakapan, agent, dan kuota terhubung langsung ke `https://muse.ai` melalui HTTPS (`usesCleartextTraffic="false"`).
