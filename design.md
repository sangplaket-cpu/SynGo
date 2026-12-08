# UI/UX Design Specification — SynGO

## 1. Arah Desain (Design Direction)
**Konsep:** *Utilitarian Precision* — antarmuka yang bersih, cepat dibaca dalam kondisi terburu-buru, bebas dekorasi berlebihan, dan memancarkan rasa aman.
- **Karakter:** Simple, modern, fokus pada keterbacaan angka OTP dan status layanan auto-input.
- **Tema:** Mendukung penuh **Light Mode** dan **Dark Mode** (mengikuti sistem atau pilihan pengguna di pengaturan).

---

## 2. Sistem Warna (Color Tokens — Material 3)
Seluruh pasangan warna teks dan latar belakang wajib memenuhi rasio kontras minimal **WCAG AA (4.5:1)** untuk teks normal dan **3:1** untuk teks besar/angka OTP.

| Token | Light Mode | Dark Mode | Kegunaan |
|---|---|---|---|
| `Background` | `#F8FAFC` | `#0B0F14` | Latar belakang utama layar |
| `Surface` | `#FFFFFF` | `#131A22` | Kartu akun TOTP, modal, bottom sheet |
| `SurfaceVariant` | `#EEF2F6` | `#1C2530` | Input pencarian, chip aplikasi terikat |
| `OnSurface` | `#0F172A` | `#F1F5F9` | Teks utama & angka OTP |
| `OnSurfaceMuted` | `#475569` | `#94A3B8` | Nama akun, package name, label sekunder |
| `Primary` | `#0F766E` (Deep Teal) | `#2DD4BF` | Tombol aksi utama, indikator progress aktif |
| `OnPrimary` | `#FFFFFF` | `#042F2E` | Teks/ikon di atas `Primary` |
| `Warning` | `#B45309` | `#FBBF24` | Sisa waktu TOTP < 5 detik |
| `Error` | `#B91C1C` | `#F87171` | Layanan nonaktif, gagal dekripsi, error scan |

---

## 3. Tipografi & Hierarki Angka
- **UI Font:** System Sans-Serif (`Roboto` / `sans-serif`) untuk performa render tercepat tanpa membebani ukuran APK.
- **OTP Code Font:** Monospace dengan `fontFeatureSettings = "tnum"` (Tabular Figures), ukuran `28sp`, `FontWeight.SemiBold`, letter-spacing `0.12em` (format `123 456` dengan spasi pemisah di tengah agar mudah dipindai mata).
- **Tujuan `tnum`:** Mencegah angka bergeser secara horizontal saat kode OTP berubah setiap 30 detik.

---

## 4. Shape, Elevation, & Motion
- **Radius:**
  - Kartu akun TOTP: `16.dp`
  - Tombol utama & input field: `12.dp`
  - Chip aplikasi terikat: `8.dp`
- **Elevation:** Menggunakan perbedaan tonal (`Surface` di atas `Background`) dan border tipis `1.dp` (`OutlineVariant`) alih-alih bayangan (*drop shadow*) berat.
- **Motion:**
  - Indikator hitung mundur 30 detik berupa *circular progress ring* halus yang berubah warna ke `Warning` pada 5 detik terakhir.
  - Transisi antar kode OTP menggunakan `AnimatedContent` (fade + vertical slide ringan 150 ms).
  - Menghormati pengaturan sistem `ANIMATOR_DURATION_SCALE` (nonaktifkan animasi jika reduced motion aktif).

---

## 5. Struktur Navigasi & Layar Utama

Aplikasi menggunakan **Single Activity** dengan 3 destinasi utama di Navigation Bar bawah (hanya muncul di layar level atas):

### Layar 1: Vault (Beranda)
- **Top Bar:** Judul "SynGO", tombol pencarian cepat, dan tombol status layanan (ikon perisai/indikator hijau jika Autofill/Accessibility aktif, kuning/merah jika belum).
- **Daftar Akun TOTP:**
  - Setiap kartu menampilkan: Nama Issuer (misal: *BCA Mobile / Binance*), Label Akun, Chip Aplikasi Tujuan (ikon kecil + nama aplikasi jika sudah di-bind), Kode OTP `123 456`, dan *Circular Countdown*.
  - Ketuk kartu untuk menyalin kode ke clipboard (dengan feedback *haptic* ringan + snackbar singkat).
  - Ketuk tombol/ikon pengaturan pada kartu untuk mengatur *Target App Binding*.
- **FAB (Floating Action Button):** `+ Tambah Akun` (membuka pilihan: Scan QR Google Authenticator, Pilih Gambar QR, Input Manual).

### Layar 2: Scanner & Import Batch (`otpauth-migration://`)
- Viewfinder kamera bersih dengan kotak panduan scan di tengah.
- **Batch Preview Sheet:** Saat QR *Export Accounts* dari Google Authenticator terbaca, tampilkan daftar akun yang ditemukan dengan *checkbox* sehingga pengguna bisa memilih mana yang ingin diimpor sekaligus.

### Layar 3: Target App Binding
- Daftar aplikasi terpasang di perangkat (dilengkapi pencarian nama aplikasi & `packageName`).
- Pengaturan per ikatan aplikasi:
  - Metode Auto-Input: `Otomatis Penuh (Accessibility)` atau `Saran Keyboard (Autofill)`.
  - Toggle `Auto-Submit` (opsional, default: **OFF** demi keamanan).

### Layar 4: Pengaturan & Status Layanan
- **Kartu Status Izin (Actionable):**
  - *Android Autofill Service*: Status Aktif / Nonaktif + tombol langsung ke pengaturan sistem.
  - *Accessibility Service*: Status Aktif / Nonaktif + dialog penjelasan transparan sebelum membuka Pengaturan Aksesibilitas.
- **Keamanan:** Toggle Kunci Biometrik, Auto-clear clipboard (15/30/60 detik), Ekspor/Impor Vault Terenkripsi.
- **Tampilan:** Pilihan Tema (Sistem, Terang, Gelap).

---

## 6. Kelengkapan State UI (Wajib di Setiap Layar)
1. **Empty State:** Saat Vault kosong, tampilkan panduan ringkas cara ekspor QR dari Google Authenticator beserta tombol langsung `Scan QR Sekarang`.
2. **Loading State:** Skeleton/shimmer ringan saat memuat daftar aplikasi terpasang atau mendekripsi vault.
3. **Error State:** Pesan jelas dan solutif jika kamera ditolak, QR tidak valid, atau verifikasi biometrik gagal (dengan tombol `Coba Lagi`).
