# Privacy Policy — Recall

**Effective Date:** December 11, 2026  
**Developer:** ChiSquareX  
**Application:** Recall (`com.recall.app`)  
**Hosting URL Status (`Q-004`):** Publish this document to a public HTTPS URL (e.g., `https://chisquarex.github.io/recall/privacy-policy` or `https://chisquarex.com/recall/privacy`) before Play Store submission.

---

## 1. Core Privacy Commitment
**Recall operates 100% offline on your device.**
- **Zero Internet Access:** `android.permission.INTERNET` and `android.permission.ACCESS_NETWORK_STATE` are explicitly stripped from the Android manifest (`tools:node="remove"`). Recall cannot upload your screenshots, extracted text, financial identifiers, reminders, or usage telemetry to any server.
- **No Accounts Required:** Recall does not ask you to sign in or create an account.
- **No Analytics or Advertising SDKs:** Recall includes no third-party analytics, crash telemetry, or ad networks.

## 2. Information You Choose to Process Locally
When you import screenshots via the **Android Photo Picker** or **Share Sheet**, or explore the built-in synthetic demo dataset, Recall processes those images strictly inside your device's app-private storage and local SQLite database:
- **OCR & Semantic Embeddings:** Text recognition (ML Kit v2 Latin & Devanagari) and text embeddings (`all-MiniLM-L6-v2` INT8 via LiteRT) run exclusively on your device's CPU/NPU.
- **Structured Entities & Reminders:** Extracted amounts, dates, UPI IDs, PNR numbers, URLs, and confirmation-gated reminders remain strictly on your device.
- **Cloud Backup Disabled:** `android:allowBackup="false"` prevents automatic cloud backup of Recall's local database and Keystore-protected metadata.

## 3. Permissions We Use (and What We Do Not Ask For)
- **Photos & Images (`READ_MEDIA_IMAGES` / `READ_MEDIA_VISUAL_USER_SELECTED` / `READ_EXTERNAL_STORAGE`):** Used optionally on-device so Recall can automatically discover and index your photos and screenshots (or only screenshots if selected in Settings) into your local offline search database. Photos never leave your device, and you can decline this permission and import manually via Android Photo Picker or Share Intent at any time.
- **Biometric / Device Credential Lock (`USE_BIOMETRIC`):** Optional app lock backed by Android `BiometricPrompt`, dynamic `FLAG_SECURE` screen-capture blocking on locked or sensitive screens, and Android Keystore AES-GCM encryption for local sensitive metadata.
- **Notifications (`POST_NOTIFICATIONS`):** Requested only when you confirm creating a reminder in Recall Remind. Sensitive screenshots never surface OCR text inside reminder notifications.

## 4. Important Security Boundary (System Gallery vs. Recall)
Recall's Biometric Lock protects access to the Recall application, Recall's search index, and Recall's app-private thumbnails/copies. **Original screenshot files saved outside Recall in your device's system Gallery are managed by Android and your Gallery app and are not encrypted or hidden by Recall's app lock.**

## 5. Your Control & Deletion Rights
- **Gallery Deletion Consent:** Recall never deletes screenshots automatically. Cleanup suggestions in Recall Clean invoke Android's `MediaStore.createDeleteRequest` system consent dialog before deleting any system photo.
- **Complete Index Wipe:** In **Settings -> Privacy & Security -> Delete All Recall Index Data**, you can permanently wipe all SQLite tables, full-text indexes, vector embeddings, cached private thumbnails, DataStore preferences, and the Recall Android Keystore key at any time.

## 6. Third-Party Components
Recall bundles on-device Google ML Kit Text Recognition v2 (Latin and Devanagari models subject to [Google ML Kit Terms of Service](https://developers.google.com/ml-kit/terms)) and open-source Apache 2.0 libraries listed in **Settings -> Help, About & Licenses** and `THIRD_PARTY_LICENSES.md`.

## 7. Contact
For privacy inquiries regarding Recall, contact ChiSquareX at `[REPLACE_WITH_SUPPORT_EMAIL]` before publishing to Google Play.
