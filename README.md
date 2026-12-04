# Kalender Falak (Android APK + Widget Transparan Kalem)

Proyek Android siap build otomatis melalui **GitHub Actions** (tanpa perlu install Android Studio).

## Fitur Utama
- **Nama Aplikasi:** Kalender Falak (default lokasi: **Sarang, Rembang**).
- **GPS Otomatis Nama Desa:** Menggunakan Android `Geocoder` + cadangan web *reverse geocoding* untuk menampilkan nama Desa/Kelurahan & Kecamatan.
- **Widget Layar Utama (Opsi 4 — Transparan Kalem):** Jam besar (WIB/WITA/WIT real-time & WIS), waktu sholat selanjutnya, sisa waktu sholat menonjol, nama desa & tanggal Hijriyah/Masehi/Pasaran, serta agenda terdekat.
- **Hisab Lengkap Offline:** Kalender Hijriyah–Masehi, Ijtima' (*Hisab Qath'i Al Anwar* & *Ephemeris Jean Meeus* berkoreksi ΔT), Waktu Sholat (*Tafshilul Hisab*), Kompas & Arah Qiblat, Roshdul Qiblat, Selisih WIB/WIS, Selisih Antar Daerah, Deklinasi Matahari, dan Kalkulator Hisab.

## Cara Build APK di GitHub
1. Ekstrak seluruh isi file ZIP ini dan unggah ke repositori GitHub (pastikan folder `.github/workflows/build-apk.yml` ikut terunggah).
2. Buka tab **Actions** pada repositori GitHub Anda.
3. Pilih workflow **Build Kalender Falak APK** lalu tunggu selesai (hijau).
4. Unduh file **`Kalender-Falak-APK`** (`Kalender-Falak-v14.apk`) pada bagian **Artifacts**.
