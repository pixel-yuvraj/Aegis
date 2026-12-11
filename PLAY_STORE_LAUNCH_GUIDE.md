# Google Play Console Launch & Submission Guide for Aegis

This guide contains exact copy-paste information for filling out the Google Play Console submission forms (**Main Store Listing**, **App Access**, **Data Safety**, **Privacy Policy**, and **Account Deletion**) meeting all 2026 Google Play Developer Program Policies.

---

## 1. Main Store Listing Copy (Professional & Serious Copy)

**Where in Play Console:** *Store presence > Main store listing*

### App Name (30 characters max)
```
Aegis — Secure E2EE Messenger
```

### Short Description (80 characters max)
```
High-assurance end-to-end encrypted messaging with hardware key protection.
```

### Full Description (Up to 4000 characters)
```
Aegis is a high-assurance, end-to-end encrypted (E2EE) messaging platform engineered for users who require uncompromising defense against device seizure and network surveillance. Built on modern cryptographic primitives and Jetpack Compose, Aegis combines zero-trust privacy with a sleek, responsive communication experience.

KEY SECURITY & PRIVACY FEATURES:

• END-TO-END ENCRYPTION (PQXDH & DOUBLE RATCHET)
All messages and media are encrypted end-to-end using libsignal (Post-Quantum Extended Triple Diffie-Hellman & Double Ratchet). Message contents are encrypted on your device and can only be decrypted by the intended recipient.

• HARDWARE-BOUND KEY VAULT
Local storage keys are derived via Argon2id KDF and wrapped inside the device’s hardware-backed Keystore (StrongBox / TEE). Keys are cryptographically bound to device unlock status, making database contents unrecoverable while the screen is locked or if the device is seized offline.

• DUAL-LAYER SQLCIPHER MEMORY PROTECTION
Local databases use whole-file SQLCipher encryption (PRAGMA cipher_memory_security = ON) paired with per-column AES-256-GCM authenticated encryption (AEAD), ensuring zero plaintext exposure in system memory or flash storage.

• SEALED SENDER METADATA PROTECTION
Aegis incorporates server-signed Sealed Sender certificates. Message delivery envelopes conceal the sender's identity from relay transport servers, preventing network metadata tracking.

• SHIELD MODE TOR TRANSPORT ANONYMITY
Optionally route network requests over Tor SOCKS onion routing circuits to mask IP addresses and defend against network traffic analysis and ISP-level monitoring.

• DURESS PROTECTION & EMERGENCY WIPE
Configurable duress password unlocks a decoy account under physical coercion while silently destroying real database key aliases. An integrated Emergency Wipe feature purges local keys and purges server accounts in seconds.

• SAFETY NUMBER FINGERPRINT VERIFICATION
Compare 30-digit cryptographic fingerprints and QR codes directly with contacts to verify identity and detect Man-in-the-Middle (MitM) key changes.

• ANONYMOUS GHOST NETWORK & BLIND INDEXING
No phone numbers, SMS OTPs, or SIM cards are required. Accounts are identified via local usernames. Plaintext usernames are never sent to the server—your client computes a SHA-256 blind index so your identity remains private to your device.

• ZERO-KNOWLEDGE ENCRYPTED CONTACT SYNC
Sync your contacts across devices without leaking your social graph. Contact lists are encrypted on your phone using AES-256-GCM under an HKDF-derived key before backing up to the server as an opaque, unreadable blob.
Aegis contains zero third-party telemetry, no ad trackers, no analytics SDKs, and zero cloud backups. Your encryption keys never leave your device.
```

---

## 2. App Icon & Feature Graphic Specifications

### App Icon Asset (512 x 512 px PNG)
- **Design Concept:** Aegis Sealed Envelope logo on deep burgundy background (`#380E17`) with glossy crimson wax seal (`#C62828`).
- **Adaptive Vector Source:** Installed in project at `androidApp/src/main/res/drawable/ic_launcher_foreground.xml` and `ic_launcher_background.xml`.
- **Shape Compatibility:** Formatted within the 66dp inner keyline zone to fit all Google Play icon shapes (Circle, Squircle, Rounded Square, Teardrop).

### Feature Graphic Specifications (1024 x 500 px PNG/JPEG)
- **Dimensions:** Exactly `1024 px` width x `500 px` height (Max size 15 MB).
- **Background Color:** Rich Aegis Burgundy gradient (`#2A0A11` on left to `#4A1521` on right).
- **Center Graphic Layout:**
  - **Left Side:** Metallic Aegis Sealed Envelope icon with crimson wax seal.
  - **Right Side Typography:** Bold Bone-Cream text `AEGIS` in display typography, with sub-heading `"High-Assurance E2EE Messaging"`.
  - **Bottom Accent:** Subtle gold/burgundy line with caption `"Hardware Key Vault • Sealed Sender • Tor Transport"`.

---

## 3. Live Privacy Policy & Terms URLs (Hosted on Relay Server)

- **Privacy Policy URL:** `https://aegis-relay-xiu7.onrender.com/privacy`
- **Terms & Conditions URL:** `https://aegis-relay-xiu7.onrender.com/terms`

---

## 4. In-App Prominent Disclosure & Consent

- **In-App Location:** [AuthScreens.kt](file:///C:/Users/Lenovo/AndroidStudioProjects/Aegis/shared/src/commonMain/kotlin/com/aegis/app/ui/screens/AuthScreens.kt) (`RegisterScreen`)
- **Displayed Notice:** `"By continuing, you agree to Aegis's Terms & Privacy Policy"` linking directly to live compliance pages.

---

## 5. App Access (Reviewer Demo Credentials)

**Where in Play Console:** *Policy > App Content > App Access*

- **Option Selected:** *All or some functionality is restricted*
- **Add Credentials:**
  - **Instruction Name:** `Reviewer Access`
  - **Username:** `reviewer.aegis`
  - **Password:** `AegisReviewer2026!`
  - **Instructions:** `Enter username reviewer.aegis and password AegisReviewer2026! on the Unlock screen. No phone number or SMS OTP is needed.`

---

## 6. Data Safety Questionnaire Answers

**Where in Play Console:** *Policy > App Content > Data Safety*

- **Data Collected:** None (Usernames are hashed locally via SHA-256 before transmission; contact blobs are zero-knowledge encrypted). No phone numbers or personal data collected.
- **Data Shared:** `No` (0 third-party sharing).
- **In Transit Encryption:** `Yes`.
- **Account Deletion:** `Yes`.

---

## 7. Account Deletion Disclosure

**Where in Play Console:** *Policy > App Content > Account Deletion*

- **Account Deletion In-App:** `Yes` (`Settings > Emergency Wipe / Delete Account`).
- **Account Deletion Request URL:** `https://aegis-relay-xiu7.onrender.com/privacy`

---

## 8. Building Release Bundle (`.aab`)

```bash
./gradlew :androidApp:bundleRelease
```
- **Output:** `androidApp/build/outputs/bundle/release/androidApp-release.aab`
