# Arsitektur Aplikasi — SynGO

## 1. Gambaran Umum & Pendekatan Teknis
Untuk mencapai performa yang sangat cepat, ringan, dan mulus di Android tanpa root, **SynGO** menggunakan pendekatan **Local TOTP Vault + Dual Auto-Input Engine**:
1. **Satu kali migrasi dari Google Authenticator:** Pengguna memindai QR *Export Accounts* (`otpauth-migration://offline?data=...`) dari Google Authenticator. SynGO mendekode payload Protobuf tersebut secara lokal dan menyimpan secret key terenkripsi.
2. **Eksekusi Auto-Input Instan:** Saat pengguna membuka aplikasi tujuan, SynGO menghitung kode TOTP saat itu juga (< 1 ms) dan mengisikannya ke kolom input melalui:
   - **Jalur Utama (`AutofillService`):** Standar resmi Android 8.0+ yang hemat baterai dan aman.
   - **Jalur Otomatis Penuh (`AccessibilityService`):** Mengisi langsung (*zero-tap*) ke kolom `EditText` tunggal maupun 6 kotak terpisah (*split OTP boxes*) khusus untuk `packageName` yang sudah didaftarkan pengguna.

> **Catatan Teknis Penting:** Membaca layar Google Authenticator secara langsung tidak digunakan karena Google Authenticator mengaktifkan `FLAG_SECURE` dan memblokir pembacaan node aksesibilitas oleh aplikasi lain di Android versi modern.

---

## 2. Tech Stack
- **Bahasa:** Kotlin 2.x
- **UI Framework:** Jetpack Compose + Material 3 (single-activity architecture)
- **Asinkron & Reaktif:** Kotlin Coroutines & `StateFlow` / `Flow`
- **Dependency Injection:** Hilt (Dagger)
- **Database Lokal Terenkripsi:** Room + SQLCipher (`net.zetetic:sqlcipher-android`)
- **Kriptografi & Key Management:** Android Keystore (`AES/GCM/NoPadding`), `BiometricPrompt`
- **QR Scanner (Offline):** CameraX + ZXing (atau ML Kit Barcode Bundled) untuk menjaga ukuran APK tetap kecil (< 10 MB)
- **Protobuf Parser:** `com.google.protobuf:protobuf-javalite` untuk mendekode `otpauth-migration://`

---

## 3. Struktur Modul (Clean Architecture)

```text
SynGO/
├── app/                          # Entry point, UI Compose, Navigation, Android Services
│   ├── ui/                       # Screens (Vault, Scanner, Binding, Settings) & Theme
│   ├── service/
│   │   ├── SynGoAutofillService.kt
│   │   └── SynGoAccessibilityService.kt
│   └── di/                       # Hilt Modules
├── core/
│   ├── crypto/                   # TOTP Generator (RFC 6238), Keystore AES-GCM, Protobuf Migration Parser
│   └── database/                 # Room Database, DAO, Entities, SQLCipher Passphrase Provider
├── domain/                       # Pure Kotlin UseCases, Models, Repository Interfaces
└── data/                         # Repository Implementations, InstalledAppsResolver
```

---

## 4. Alur Data & Eksekusi (Sequence Diagram)

### A. Alur Import dari Google Authenticator
```mermaid
sequenceDiagram
    participant U as User
    participant UI as ScannerScreen (CameraX)
    participant P as MigrationParser (Protobuf)
    participant K as AndroidKeystore
    participant DB as Room + SQLCipher

    U->>UI: Scan QR Export Google Authenticator
    UI->>P: Kirim URI otpauth-migration://offline?data=...
    P->>P: Base64 Decode & Parse Protobuf MigrationPayload
    P-->>UI: Daftar akun (Issuer, Name, Secret, Algorithm, Digits)
    U->>UI: Pilih akun & konfirmasi simpan
    UI->>K: Enkripsi setiap Secret dengan Master Key (AES-GCM)
    K-->>UI: Ciphertext + IV
    UI->>DB: Simpan TotpAccountEntity terenkripsi
```

### B. Alur Auto-Input ke Aplikasi Tujuan
```mermaid
sequenceDiagram
    participant App as Aplikasi Tujuan
    participant Acc as SynGoAccessibilityService
    participant DB as Room (AppBinding)
    participant TOTP as TotpEngine (RFC 6238)

    App->>Acc: Event TYPE_WINDOW_STATE_CHANGED / WINDOW_CONTENT_CHANGED
    Acc->>Acc: Cek packageName di cache in-memory
    alt packageName terdaftar & aktif
        Acc->>DB: Ambil Account & Binding Config
        Acc->>TOTP: Dekripsi secret & hitung PIN 6-digit
        TOTP-->>Acc: Kode PIN (misal "482910")
        Acc->>Acc: Cari node input OTP (single EditText atau 6 node berurutan)
        Acc->>App: performAction(ACTION_SET_TEXT) per node
        opt auto_submit == true
            Acc->>App: Klik tombol Verifikasi / Lanjut
        end
    else packageName tidak terdaftar
        Acc-->>Acc: Abaikan seketika (O(1) return)
    end
```

---

## 5. Strategi Performa, Ringan, & Hemat Baterai
1. **Event Filtering Ketat:** `SynGoAccessibilityService` menyimpan `Set<String>` berisi `packageName` aplikasi tujuan di memori. Jika event berasal dari aplikasi lain, service langsung `return` dalam hitungan mikrodetik tanpa melakukan traversal UI tree (`rootInActiveWindow`).
2. **Debounce Traversal:** Saat aplikasi tujuan terbuka, traversal node dibatasi dengan debounce (misal 150 ms) dan cooldown (misal 5 detik setelah sukses mengisi) agar tidak terjadi pengisian berulang pada jendela yang sama.
3. **Zero Network & Zero Background Polling:** Timer hitung mundur 30 detik hanya berjalan di `VaultScreen` saat UI terlihat (`Lifecycle.State.STARTED`).
4. **R8 & Resource Shrinking:** Build release wajib mengaktifkan `isMinifyEnabled = true` dan `isShrinkResources = true`.
