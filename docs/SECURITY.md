# Security & Privacy Architecture — Recall

> **Core Philosophy:** Offline. Intelligent. Private.  
> **ADRs:** [DECISIONS.md](DECISIONS.md) (`ADR-009`) | **Compliance:** [PLAY_STORE.md](PLAY_STORE.md)

---

## 1. Privacy Guarantees & Threat Model

### 1.1 Assets Protected
1. Extracted OCR text (receipts, chats, OTPs, Wi-Fi passwords, documents).
2. Structured PII entities (phone numbers, emails, UPI IDs, PNRs, amounts, financial IDs).
3. Cached thumbnails and app-private imported screenshot copies.
4. Search history, reminders, and activity clusters.

### 1.2 Threat Model (STRIDE Summary)
| Threat | Attack Vector | Mitigation in Recall |
| :--- | :--- | :--- |
| **Unauthorized Network Exfiltration** | Malicious SDK, accidental telemetry, webview leak | **No `INTERNET` or `ACCESS_NETWORK_STATE` permission** in v1.0 `AndroidManifest.xml`; no `coil-network-*`; verified in CI manifest audit. |
| **Physical Device Access / Shoulder Surfing** | Unlocked phone handed to friend; Android Recents thumbnail preview | Optional `BiometricPrompt` app lock (`BIOMETRIC_STRONG \| DEVICE_CREDENTIAL`), configurable lock timeout, `FLAG_SECURE` when locked or viewing `Sensitive` collection. |
| **Sensitive Leak in Search / Suggestions** | Sensitive ID card/OTP appearing in Search, Ask Recall, or Home rail | `is_sensitive` flag enforces DAO-level exclusion (`WHERE is_sensitive = 0`) unless explicitly unlocked; thumbnails blurred in previews. |
| **Logcat / Crash Dump PII Leakage** | OCR text, UPI IDs, or file URIs printed to `Log.d` / `Log.e` | Custom `RecallLogger` strips PII in debug via regex redaction and **disables verbose/content logging completely** in release builds. |
| **Backup Extraction** | ADB backup / unencrypted Google Drive auto-backup copying sensitive index | `android:allowBackup="false"` and explicit `data_extraction_rules.xml` / `backup_rules.xml` excluding database, `filesDir/media`, `filesDir/thumbs`, and DataStore. |
| **Deprecated Crypto Keyset Corruption** | Using `androidx.security:security-crypto` (`EncryptedSharedPreferences`) | **Banned** (`ADR-009`). Use Jetpack DataStore + direct **Android Keystore (`AES/GCM/NoPadding`)** for sensitive key/vault state. |
| **Intent Hijacking / Path Traversal** | Malicious Share Intent crafting `file://` or `../` display names | Read exclusively via `ContentResolver.openInputStream(uri)` with MIME sniffing & magic-byte header validation; write to UUID/SHA-256 filenames only. |

---

## 2. Biometric Lock & Sensitive Content Policy

- **Biometric Gate:** Implemented with `androidx.biometric:biometric` allowing `BIOMETRIC_STRONG or DEVICE_CREDENTIAL` so users without fingerprint hardware can still use device PIN/pattern.
- **Process Lifecycle Locking:** Observes `ProcessLifecycleOwner`; locks immediately or after user-configured grace period (`0s`, `60s`, `300s`). While locked, `MainActivity` sets `WindowManager.LayoutParams.FLAG_SECURE` and overlays an opaque lock surface before Compose renders sensitive content.
- **Honest Vault Disclosure (Mandatory):**
  - Recall's Biometric Lock and `is_sensitive` masking protect **Recall's SQLite index, extracted entities, search results, and app-private copies**.
  - Original screenshots residing in the device's system Gallery / `DCIM/Screenshots` folder remain accessible through the system Gallery app unless the user explicitly deletes them via Recall Clean (system `MediaStore.createDeleteRequest` consent) or their Gallery app. Recall UI explicitly states this boundary and never falsely claims to lock system Gallery files.

---

## 3. Data Retention & User Sovereignty

- **No Mandatory Accounts:** Zero sign-in, zero identifiers, zero analytics SDKs.
- **Per-Item Removal:** Deleting a screenshot removes its `screenshots` row (`CASCADE` deletes OCR, FTS4, entities, embeddings, reminders, cluster memberships), its thumbnail, and any app-private media copy. System gallery deletion is always an explicit separate user choice.
- **Full Index Wipe:** Settings -> Privacy & Security -> *"Delete All Recall Data"* clears all Room tables, clears `InMemoryVectorIndex`, clears DataStore preferences, and deletes `filesDir/media` and `filesDir/thumbs`.

---

## 4. Cryptographic Implementation Notes

- Keys generated in `AndroidKeyStore` with `KeyProperties.KEY_ALGORITHM_AES`, `BLOCK_MODE_GCM`, `ENCRYPTION_PADDING_NONE`, 256-bit key size, unique 12-byte random IV per encryption operation.
- Optional SQLCipher evaluation is deferred unless threat model expands to rooted-device filesystem extraction; if added later, passphrase must be wrapped via Android Keystore and 16 KB `.so` alignment verified.
