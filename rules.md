# Engineering & Security Rules — SynGO

Dokumen ini berisi aturan ketat yang wajib dipatuhi selama pengembangan aplikasi **SynGO** agar APK tetap aman, cepat, ringan, dan mematuhi kebijakan sistem Android.

---

## 1. Aturan Keamanan & Privasi (Hard Rules)
- **R-SEC-01 (Zero Network):** Dilarang keras menambahkan `<uses-permission android:name="android.permission.INTERNET" />` atau `ACCESS_NETWORK_STATE` di `AndroidManifest.xml`. Aplikasi harus 100% offline.
- **R-SEC-02 (No Plaintext Secrets):** Secret key TOTP (Base32 atau raw bytes) tidak boleh pernah disimpan dalam bentuk plaintext di `SharedPreferences`, Room DB, atau file log. Seluruh secret wajib dienkripsi menggunakan **Android Keystore (`AES/GCM/NoPadding`)** sebelum masuk ke database **SQLCipher**.
- **R-SEC-03 (Screen Protection):** Aktifkan `WindowManager.LayoutParams.FLAG_SECURE` pada layar yang menampilkan secret key, QR ekspor, atau halaman verifikasi PIN/Vault sensitif untuk mencegah screenshot dan perekaman layar oleh aplikasi lain.
- **R-SEC-04 (No Secret Logging):** Dilarang mencetak secret key, URI `otpauth://`, URI `otpauth-migration://`, atau kode PIN OTP ke `Logcat` (`Log.d`, `Log.i`, `println`), bahkan pada build `debug` sekalipun.
- **R-SEC-05 (Clipboard Hygiene):** Jika pengguna menyalin OTP ke clipboard, jadwalkan pembersihan clipboard otomatis (atau gunakan `ClipDescription.EXTRA_IS_SENSITIVE` pada Android 13+) agar OTP tidak tampil di pratinjau riwayat clipboard sistem.

---

## 2. Aturan AccessibilityService & Kepatuhan Android
- **R-ACC-01 (Explicit Disclosure):** Sebelum mengarahkan pengguna ke *Android Accessibility Settings*, wajib tampilkan dialog penjelasan yang jelas mengenai data apa yang dibaca (hanya mendeteksi kolom input OTP pada aplikasi yang dipilih pengguna) dan tombol persetujuan eksplisit.
- **R-ACC-02 (Strict Package Filtering):** `SynGoAccessibilityService` hanya boleh memproses UI tree jika `event.packageName` cocok dengan daftar aplikasi yang secara eksplisit diikat oleh pengguna. Dilarang keras membaca atau mencatat teks dari aplikasi lain (seperti chat, email, atau password manager lain).
- **R-ACC-03 (Minimal Event Scope):** Hanya berlangganan event `typeWindowStateChanged` dan `typeWindowContentChanged` dengan `feedbackGeneric` dan `flagReportViewIds`. Jangan gunakan `flagRequestFilterKeyEvents` (keylogging dilarang).
- **R-ACC-04 (Anti-Loop Guard):** Setiap injeksi OTP ke sebuah jendela wajib memiliki *cooldown* (minimal 3–5 detik untuk `packageName` + kode OTP yang sama) agar tidak terjadi pengisian berulang tanpa henti.

---

## 3. Aturan Performa & Ukuran APK
- **R-PERF-01 (Main Thread Discipline):** Operasi kriptografi, query Room/SQLCipher, parsing Protobuf, dan pemindaian daftar aplikasi terpasang (`PackageManager`) wajib berjalan di `Dispatchers.IO` atau `Dispatchers.Default`.
- **R-PERF-02 (APK Size Budget):** Target ukuran APK release < 10 MB. Gunakan `abiFilters` atau Android App Bundle (`.aab`), aktifkan `isMinifyEnabled = true` (R8) dan `isShrinkResources = true`, serta hindari library pihak ketiga yang gemuk jika bisa digantikan API native Android.
- **R-PERF-03 (Compose Stability):** Semua data class UI state wajib ditandai `@Immutable` atau menggunakan koleksi immutable agar Jetpack Compose tidak melakukan *recomposition* yang tidak perlu saat timer 1 detik berdetak.

---

## 4. Aturan Kualitas Kode & Pengujian
- **R-CODE-01 (Separation of Concerns):** Logika bisnis dan kriptografi berada di modul `:core:crypto` dan `:domain` (tanpa dependensi Android UI) agar mudah diuji.
- **R-CODE-02 (Mandatory Unit Tests):**
  - `TotpEngine` wajib lulus vektor uji standar **RFC 6238** (SHA-1, SHA-256, SHA-512).
  - `MigrationParser` wajib memiliki unit test untuk payload `otpauth-migration://` valid, korup, dan multi-akun.
- **R-CODE-03 (String Resources):** Seluruh teks UI wajib berada di `res/values/strings.xml` (mendukung minimal Bahasa Indonesia dan Inggris), tidak ada string UI yang di-hardcode di Composable.
