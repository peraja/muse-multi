# Muse Multi

**Muse Multi** (`com.museai.container`) adalah aplikasi Android native (Kotlin + Jetpack Compose) yang berfungsi sebagai *container multi-akun* untuk `https://muse.ai`, dengan isolasi sesi penuh per profil melalui `androidx.webkit` (`ProfileStore` & `WebViewCompat.setProfile`).

Berbasis dari proyek [gustitriprayoga/muse-multi](https://github.com/gustitriprayoga/muse-multi) dengan perombakan antarmuka penuh bergaya **Airy Card-Stack Wallet**.

---

## Fitur & Tampilan Utama

- **Isolasi Sesi Multi-Profil (`androidx.webkit`)**: Setiap akun memiliki *cookies*, `localStorage`, dan penyimpanan WebView terisolasi, lengkap dengan *Ubah Nama*, *Ganti Avatar*, *Reset Sesi*, dan *Hapus Akun*.
- **Tumpukan Kartu Akun Geser Vertikal (*Swipe-Up Card Deck*)**:
  - Kartu akun tampil bertumpuk dengan gradien warna per profil, pita *frosted blur* di bagian bawah, dan efek bunyi *card-flick* + haptic setiap kali kartu di-swipe ke atas/bawah.
  - **Ketuk badan kartu** untuk membuka popup detail sisa token **Weekly & Additional** beserta menu kelola cepat.
  - **Ketuk tombol lingkaran `↗`** untuk langsung masuk ke akun `muse.ai`.
  - Dilengkapi **grid kotak kecil 3 kolom** di bawah tumpukan kartu untuk berpindah cepat tanpa scroll jauh.
- **Kustomisasi Avatar & Warna Gradien**:
  - Mendukung pemilihan **foto dari galeri** (tersimpan permanen secara lokal), 7 ikon bawaan, dan 6 tema gradien kartu.
- **Toolbar Tetap di Atas WebView**:
  - Tombol **Home**, dropdown **Ganti Akun** cepat (lengkap dengan avatar, sisa kuota, dan indikator pesan masuk), **Sync Kuota**, **Reload**, serta pintasan **Chats / Search / Settings**.
- **Indikator Pesan Masuk Dalam Aplikasi**:
  - Tab akun yang masih aktif di RAM (*warm*) terus memantau balasan baru di latar belakang dan menampilkan **badge ikon pesan** di kartu akun, kotak kecil, bottom bar, dan dropdown toolbar, lalu otomatis hilang saat akun dibuka.
- **Halaman Monitor & Sesi**:
  - **Monitor**: Latensi probe `https://muse.ai`, pemakaian RAM perangkat & heap aplikasi, grafik aktivitas 7 hari, serta **Status & Kuota Akun** dengan tombol `Sync`/`Buka` langsung.
  - **Sesi & RAM**: Kelola tab WebView aktif di RAM (termasuk tombol **Bebaskan**) serta daftar profil yang menyimpan cookie login.

---

## Tech Stack

- **Bahasa**: Kotlin (JVM Target 17)
- **UI**: Jetpack Compose + Material 3 (`compose-bom:2024.10.01`)
- **Multi-Profile Engine**: `androidx.webkit:webkit:1.12.1`
- **Build System**: Gradle Kotlin DSL (`compileSdk = 34`, `minSdk = 26`, `targetSdk = 34`)

---

## Cara Build Lokal

### Prasyarat
- JDK 17 atau JDK 21
- Android SDK (`platforms;android-34`, `build-tools;34.0.0`)

### Debug Build
```bash
./gradlew assembleDebug
```
Output APK berada di `app/build/outputs/apk/debug/app-debug.apk`.

### Release Build (Signed + R8)
1. Siapkan Android keystore (`.jks`) dan tempatkan di `keystore/muse-release.jks`.
2. Salin `keystore.properties.example` menjadi `keystore.properties` lalu isi kredensial signing.
3. Jalankan:
   ```bash
   ./gradlew assembleRelease
   ```
