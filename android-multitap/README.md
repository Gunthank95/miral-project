# MultiTap — klik banyak titik sekaligus

Aplikasi Android (Kotlin) untuk mengetuk **1–30 titik** di layar secara otomatis:

- Semua titik diketuk pada setiap tick (dalam satu tick, titik dikirim dalam beberapa gesture berurutan karena Android membatasi 10 jari per `GestureDescription`).
- Jeda antar klik bisa diatur, default **100 ms = 0,1 detik**.
- Durasi klik bisa diatur (detik); setelah durasi habis, klik berhenti otomatis.
- **Geseran acak** tiap klik (default 4 px): tiap titik bergeser sedikit secara acak pada setiap ketukan, tetap dibatasi agar tidak keluar layar.

## Cara memasang

1. Build APK:
   - Android Studio: buka folder `android-multitap/`, lalu Run/Build APK.
   - Atau lewat GitHub Actions: workflow `.github/workflows/build-multitap-apk.yml` (jalankan manual dari tab Actions, unduh artifact `multitap-debug-apk`).
   - Atau lewat CLI: `cd android-multitap && ./gradlew assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk`.
2. Pasang APK di HP (aktifkan "instal dari sumber tidak dikenal" bila diminta).

## Cara memakai

1. Buka MultiTap, tekan **Aktifkan layanan aksesibilitas** → cari **MultiTap** di daftar → aktifkan.
2. Tekan **Izinkan tampil di atas aplikasi lain** → aktifkan izin overlay.
3. Tekan **Pilih titik klik di layar**, buka aplikasi tujuan (game/aplikasi apa pun), lalu ketuk posisi yang ingin diklik. Angka pada titik menunjukkan urutannya. Maksimal 30 titik.
4. Atur **interval** (ms), **durasi** (detik), dan **geseran** (piksel), lalu tekan **Mulai — tampilkan panel mengambang**.
5. Panel mengambang muncul di atas aplikasi lain dan bisa digeser. Tekan **Mulai** untuk mulai mengetuk, **Stop** untuk berhenti, **Tutup** untuk menutup panel.

## Struktur

- `MainActivity.kt` — layar pengaturan, izin, dan validasi.
- `PickerOverlay.kt` + `PickerView.kt` — overlay pemilihan titik (koordinat layar absolut).
- `ClickAccessibilityService.kt` — eksekusi ketukan lewat `dispatchGesture`, dibagi per 10 titik per gesture.
- `ClickService.kt` — service foreground: loop klik dengan koreksi drift (`nextTickAt`), geseran acak, panel mengambang, dan notifikasi Stop.
- `ClickConfig.kt` / `ClickStore.kt` — model dan penyimpanan titik + pengaturan.

## Catatan

- Tanpa root. Butuh izin aksesibilitas dan overlay.
- Interval sangat kecil (di bawah ~30 ms) dibatasi sistem; interval 100 ms berjalan stabil untuk 1–10 titik. Untuk 30 titik, tiap tick butuh 3 gesture sehingga jeda efektif bisa sedikit lebih panjang dari 100 ms.
- Beberapa pabrikan (Xiaomi, Oppo, Vivo) membatasi service latar belakang; izinkan "autostart" dan matikan optimasi baterai untuk MultiTap bila panel/klik berhenti sendiri.
