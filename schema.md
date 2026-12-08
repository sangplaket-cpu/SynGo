# Database & Data Schema — SynGO

## 1. Enkripsi Penyimpanan
- **Database Engine:** Room + SQLCipher (`AES-256`).
- **Passphrase SQLCipher:** Dihasilkan secara acak (256-bit) saat instalasi pertama, lalu dienkripsi menggunakan **Android Keystore Master Key** dan disimpan di `EncryptedSharedPreferences`.
- **Secret Field Encryption:** Kolom `encrypted_secret` pada tabel `totp_accounts` dienkripsi di level aplikasi menggunakan `AES/GCM/NoPadding` (Keystore) sebelum disimpan ke SQLCipher (*defense-in-depth*).

---

## 2. Skema Tabel Database (Room Entities)

### A. `totp_accounts`
Menyimpan akun TOTP hasil impor dari Google Authenticator atau input manual.

| Kolom | Tipe SQL | Nullable | Keterangan |
|---|---|---|---|
| `id` | `TEXT` (PK) | No | UUID v4 |
| `issuer` | `TEXT` | No | Nama layanan (misal: `Google`, `Binance`, `GitHub`) |
| `account_name` | `TEXT` | No | Email atau username akun |
| `encrypted_secret` | `BLOB` | No | Ciphertext Base32/raw secret (12-byte IV + ciphertext + GCM tag) |
| `algorithm` | `TEXT` | No | `SHA1`, `SHA256`, atau `SHA512` (default: `SHA1`) |
| `digits` | `INTEGER` | No | `6` atau `8` (default: `6`) |
| `period` | `INTEGER` | No | Durasi validitas dalam detik (default: `30`) |
| `sort_order` | `INTEGER` | No | Urutan tampil di Vault |
| `created_at` | `INTEGER` | No | Epoch millis |
| `updated_at` | `INTEGER` | No | Epoch millis |

### B. `app_bindings`
Menghubungkan satu akun TOTP ke satu atau lebih aplikasi Android tujuan (`packageName`).

| Kolom | Tipe SQL | Nullable | Keterangan |
|---|---|---|---|
| `id` | `TEXT` (PK) | No | UUID v4 |
| `account_id` | `TEXT` (FK) | No | Referensi ke `totp_accounts.id` (`ON DELETE CASCADE`) |
| `target_package_name` | `TEXT` | No | Package name aplikasi tujuan (misal: `com.bca.mobile`) |
| `target_app_label` | `TEXT` | No | Nama aplikasi yang terbaca manusia |
| `input_mode` | `TEXT` | No | `AUTOFILL`, `ACCESSIBILITY`, atau `BOTH` |
| `auto_submit` | `INTEGER` | No | Boolean (`0` = false, `1` = true). Default `0` |
| `field_hint_regex` | `TEXT` | Yes | Regex opsional untuk mencocokkan `hint`/`viewId` jika layar kompleks |
| `is_enabled` | `INTEGER` | No | Boolean (`1` = aktif, `0` = jeda sementara) |
| `last_used_at` | `INTEGER` | Yes | Epoch millis terakhir kali auto-input sukses |

*Index:* `CREATE INDEX idx_bindings_package ON app_bindings(target_package_name, is_enabled);`

---

## 3. Skema Preferensi Aplikasi (DataStore / EncryptedSharedPreferences)

```kotlin
data class AppPreferences(
    val biometricLockEnabled: Boolean = true,
    val autoLockTimeoutSeconds: Int = 30,
    val clipboardClearSeconds: Int = 30,
    val hapticFeedbackEnabled: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM, // SYSTEM, LIGHT, DARK
    val showFloatingPillFallback: Boolean = false
)
```

---

## 4. Skema Protobuf Google Authenticator (`otpauth-migration://`)
Untuk membaca QR *Transfer / Export Accounts* dari Google Authenticator (`otpauth-migration://offline?data=<base64>`), definisikan skema `.proto` berikut:

```protobuf
syntax = "proto3";

package com.syngo.core.crypto.proto;

message MigrationPayload {
  repeated OtpParameters otp_parameters = 1;
  int32 version = 2;
  int32 batch_size = 3;
  int32 batch_index = 4;
  int32 batch_id = 5;

  enum Algorithm {
    ALGORITHM_UNSPECIFIED = 0;
    ALGORITHM_SHA1 = 1;
    ALGORITHM_SHA256 = 2;
    ALGORITHM_SHA512 = 3;
    ALGORITHM_MD5 = 4;
  }

  enum DigitCount {
    DIGIT_COUNT_UNSPECIFIED = 0;
    DIGIT_COUNT_SIX = 1;
    DIGIT_COUNT_EIGHT = 2;
  }

  enum OtpType {
    OTP_TYPE_UNSPECIFIED = 0;
    OTP_TYPE_HOTP = 1;
    OTP_TYPE_TOTP = 2;
  }

  message OtpParameters {
    bytes secret = 1;
    string name = 2;
    string issuer = 3;
    Algorithm algorithm = 4;
    DigitCount digit_count = 5;
    OtpType type = 6;
    int64 counter = 7;
  }
}
```
