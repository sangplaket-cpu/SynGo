# Product Requirements Document (PRD) — SynGO

## 1. Ringkasan Produk
**SynGO** adalah aplikasi Android native (`.apk`) yang ringan, cepat, dan aman untuk mengelola kode TOTP (Time-based One-Time Password) dari Google Authenticator dan mengisikan (auto-input) PIN/OTP secara otomatis langsung ke aplikasi tujuan tanpa perlu berpindah-pindah aplikasi atau menyalin kode secara manual.

### Masalah yang Diselesaikan
- Pengguna harus membuka Google Authenticator, menghafal atau menyalin 6 digit PIN, lalu kembali ke aplikasi tujuan sebelum jendela waktu 30 detik habis.
- Proses manual tersebut lambat, rawan salah ketik, dan sering gagal jika aplikasi tujuan me-reset halaman saat berpindah aplikasi.

### Solusi
SynGO mengimpor akun TOTP secara aman (termasuk melalui fitur *Export Accounts* QR `otpauth-migration://` dari Google Authenticator), menyimpannya secara terenkripsi di perangkat, dan menggunakan **Android Autofill Framework** serta **Accessibility Service** (opsional/fallback) untuk mendeteksi kolom OTP di aplikasi tujuan dan mengisikan PIN secara instan.

---

## 2. Target Pengguna
- Pengguna Android yang sering login ke aplikasi perbankan, dompet digital, bursa kripto, atau aplikasi kerja yang mewajibkan 2FA TOTP.
- Pengguna yang menginginkan utilitas cepat, ringan, bebas iklan, dan bekerja 100% offline.

---

## 3. Kebutuhan Fungsional (Functional Requirements)

| ID | Fitur | Deskripsi | Prioritas |
|---|---|---|---|
| **FR-01** | **Import Google Authenticator** | Mendukung scan QR `otpauth-migration://` (batch export dari Google Authenticator), QR `otpauth://totp/...` standar, import gambar QR dari galeri, dan input secret key manual (Base32). | P0 (Wajib) |
| **FR-02** | **TOTP Engine Offline** | Menghasilkan kode 6 atau 8 digit sesuai RFC 6238 (SHA-1, SHA-256, SHA-512) dengan periode 30s/60s secara akurat dan real-time. | P0 (Wajib) |
| **FR-03** | **Target App Binding** | Pengguna dapat menghubungkan setiap akun TOTP ke satu atau lebih aplikasi Android terpasang (berdasarkan `packageName`). | P0 (Wajib) |
| **FR-04** | **Auto-Input via AutofillService** | Mengintegrasikan `AutofillService` (Android 8.0+) untuk menampilkan saran PIN TOTP tepat di atas keyboard/kolom input saat aplikasi tujuan meminta OTP. | P0 (Wajib) |
| **FR-05** | **Auto-Input via AccessibilityService** | Mode *Direct Auto-Input*: mendeteksi jendela aplikasi tujuan yang terikat, mencari kolom input OTP (baik single-box maupun multi-box 6 kotak), dan langsung mengisi PIN secara otomatis (dengan opsi *auto-submit* per aplikasi). | P0 (Wajib) |
| **FR-06** | **Keamanan & Kunci Biometrik** | Proteksi akses aplikasi menggunakan `BiometricPrompt` (sidik jari/wajah) atau PIN lokal, serta enkripsi database dengan Android Keystore. | P0 (Wajib) |
| **FR-07** | **Quick Floating Pill (Fallback)** | Jika kolom OTP tidak terdeteksi otomatis di aplikasi dengan UI custom/WebView, tampilkan *floating pill* ringkas untuk satu ketukan isi/salin. | P1 (Penting) |
| **FR-08** | **Backup & Restore Terenkripsi** | Ekspor dan impor vault lokal dalam format file terenkripsi berbasis kata sandi (`.syngo`). | P2 (Opsional) |

---

## 4. Kebutuhan Non-Fungsional (Non-Functional Requirements)
- **Performa & Kelancaran:** Cold start < 400 ms; UI berjalan di 60/120 fps tanpa *frame drop* menggunakan Jetpack Compose.
- **Ukuran & Konsumsi Resource:** Ukuran APK rilis < 10 MB; penggunaan RAM saat *idle* < 30 MB; konsumsi baterai mendekati 0% saat tidak ada aplikasi tujuan yang aktif (berbasis event, bukan *polling*).
- **Privasi & Offline-First:** Tidak menggunakan izin `INTERNET` sama sekali (`android.permission.INTERNET` dilarang di manifest) sehingga mustahil mengirim secret key keluar perangkat.
- **Kompatibilitas:** Minimum Android 8.0 (API 26), Target Android 15 (API 35).

---

## 5. Batasan & Ruang Lingkup (Out of Scope)
- **Tidak memerlukan Root:** Seluruh fitur berjalan pada perangkat Android standar.
- **Tidak melakukan screen-scraping terhadap Google Authenticator:** Karena Google Authenticator menerapkan `FLAG_SECURE` dan proteksi jendela sistem, SynGO tidak mencoba membaca layar Google Authenticator secara paksa. Pengguna cukup melakukan *Export/Transfer Accounts* satu kali dari Google Authenticator ke SynGO.
- **Tidak mendukung sinkronisasi cloud:** Untuk menjaga keamanan mutlak (zero-network).

---

## 6. Metrik Keberhasilan
- Waktu dari kolom OTP muncul di aplikasi tujuan hingga PIN terisi < 1.5 detik.
- Tingkat keberhasilan deteksi kolom OTP pada aplikasi populer (single-field dan 6-digit split-field) >= 95%.
- Zero network traffic (terverifikasi dari ketiadaan izin `INTERNET` pada APK final).
