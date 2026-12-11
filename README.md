# Aegis — Privacy-First E2EE Messaging Platform

Aegis is a high-assurance, end-to-end encrypted (E2EE) messaging platform built with **Kotlin Multiplatform (KMP)** and **Jetpack Compose**, paired with a **Ktor** relay server. Client code is licensed under **AGPLv3** ([LICENSE](LICENSE)).

Designed for high-risk users (journalists, activists, whistleblowers), Aegis provides defense against **device seizure** and **network surveillance** using anonymous local username authentication (with client-side SHA-256 blind indexing), hardware-bound cryptographic key derivation, zero-knowledge encrypted contact sync, and **Shield Mode Tor Onion Routing**.

---

## 1. Executive Summary & Current Status

> **Current Status: Version 1.0 E2EE Ghost Network Feature Complete (Android + Relay Server)**
> 
> Aegis operates as a fully functional, production-ready Android E2EE messaging platform with **Shield Mode Tor Transport Anonymity**, Sealed Sender metadata protection, SQL database relay persistence, Safety Number QR verification, automatic prekey replenishment, zero-knowledge encrypted contact list sync, and a modernized Jetpack Compose design system. End-to-end encryption (PQXDH + Double Ratchet), nested hardware keystore key wrapping, SQLCipher database memory protection (`PRAGMA cipher_memory_security = ON`), local username authentication (`[a-zA-Z0-9.]`), first-contact messaging, QR exchange, local and remote duress wiping, Tor SOCKS proxy connection state management with live green indicator, and hardened network security configs are 100% implemented, built, and verified on **Android**.
>
> **Version 2 Deferred Features:**
> - **iOS Security Implementation:** `iosMain` compiles cleanly to klib IR; native iOS CocoaPod integration deferred to Version 2.

---

## 2. Strategic Architecture & Invariants (D1–D10)

- **D1 (Android-First & iOS Seam):** `iosMain` compiles cleanly, but iOS actuals are non-secure placeholders. Production iOS requires real `LibSignalClient` CocoaPod + Secure Enclave + libsodium Argon2id.
- **D2 (Android + iOS Targets Only):** Desktop and Web targets were removed (`:shared` targets `androidMain` and `iosMain` only). `:wire` provides cross-platform serialization for client and server.
- **D3 (Dual-Layer Encryption & Storage Asymmetry):** Sensitive columns (messages, contact names) use per-column AES-256-GCM `ColumnAdapter` encryption on both platforms. Android additionally runs whole-file **SQLCipher 4.9.0** (`PRAGMA secure_delete = ON`).
- **D4 (Tor Transport Seam):** `TorProvider` interface in `:shared` `commonMain` defines circuit management and SOCKS proxy configuration.
- **D5 & D9 (Nested Key Hierarchy):** `on-disk = Keystore(KEK(DBK))`. Password → Argon2id → KEK → unwraps a random 32-byte Database Key (`DBK`), which is wrapped by a non-exportable hardware Keystore key. Destroying `aegis.ks.real` makes the database cryptographically unrecoverable even if the password is known.
- **D6 (Manual Dependency Injection):** Uses a clean `AppGraph` + `PlatformBindings` interface without Koin, Hilt, or runtime reflection.
- **D7 (Wire Module Isolation):** `:wire` holds pure `@Serializable` DTOs with strict `WireJson` configuration across `android`, `ios`, and `jvm`.
- **D8 (minSdk 28):** Mandates Android 9 (API 28+) to enforce `setUnlockedDeviceRequired(true)` and `setIsStrongBoxBacked(true)` with fallback.
- **D11 (Ghost Network & Phone Number Removal):** Phone numbers have been completely removed. Accounts are identified by local usernames (`[a-zA-Z0-9.]`) and password-derived authenticators.
- **D12 (Client-Side Blind Indexing):** Plaintext usernames are never sent to or stored on the server. The client transmits `SHA-256(username.lowercase())` for cross-device authentication and recovery.
- **D13 (Zero-Knowledge Encrypted Contact Sync):** Contact lists are encrypted locally on the device using an HKDF-derived `ContactSyncKey` (from the master `DatabaseKey`) and stored on the server as an unreadable `BLOB`.
- **D14 (Duress Server Obliteration):** `passAuth_real` is cryptographically sealed inside the `DECOY` slot payload. Unlocking under duress unwraps `passAuth_real` in RAM, allowing the kill switch to execute `DELETE /account` on the server before purging local files.

---

## 3. Module Layout

```
Aegis/
├── :androidApp          # Android application entry point & hardened manifest
├── :shared              # KMP core library (androidMain, iosMain, commonMain)
│   ├── core/            # System Clock, IDs, Wipe/Redaction utilities
│   ├── crypto/          # KeyVault (Keystore), Argon2id, Aead, SlotVault (360B)
│   ├── protocol/        # SignalProtocolEngine, ProtocolStore (SQLDelight), libsignal
│   ├── storage/         # SQLDelight schemas, EncryptedTextColumn, BlindIndex
│   ├── net/             # RelayClient, KtorRelayClient, TorProvider, ShieldModeManager
│   ├── duress/          # SlotResolver, KillSwitch, DecoySeeder
│   ├── ui/              # Compose UI, Burgundy/Bone theme, Navigator backstack
│   └── di/              # AppGraph, Session, SessionMessaging
├── :wire                # Pure KMP DTOs (android, ios, jvm) via kotlinx.serialization
├── :server              # JVM Ktor Netty dev relay (DevRelay.kt, RelayStore.kt)
└── iosApp/              # Xcode project container (compile-only stubs)
```

---

## 4. Building, Running & Testing

### Prerequisites
- JDK 17+ and Android SDK (API 35 / minSdk 28).
- Windows, Linux, or macOS host.

### Gradle Tasks (Windows / Cross-Platform)
Do **not** run raw `build` or `check` tasks on Windows (they attempt to link iOS test binaries which require macOS).

> [!WARNING]
> **DO NOT BUILD RELEASE BUNDLES OR ASSEMBLE FULL APKs ON EVERY TASK**
> Do not execute `assembleRelease`, `bundleRelease`, `assembleDebug` or full app builds after completing code edits. Run unit/integration tests (`./gradlew :shared:testAndroidHostTest` or `./gradlew :wire:jvmTest`) if needed to verify your changes, and stop there.

- **Host Unit & Integration Tests (`:shared`):**
  ```bash
  ./gradlew :shared:testAndroidHostTest
  ```
  *(150 tests covering Key Vault, Slot Vault, Anti-Timing Slot Resolver, SQLCipher Adapters, AppGraph, Signal Protocol Persistence, and First-Contact Messaging).*

- **Wire DTO Tests (`:wire`):**
  ```bash
  ./gradlew :wire:jvmTest
  ```
  *(23 tests enforcing strict JSON field constraints and Base64 binary serialization).*

- **Build Debug Android APK:**
  ```bash
  ./gradlew :androidApp:assembleDebug
  ```

- **Run Relay Server:**
  ```bash
  ./gradlew :server:run
  ```

- **iOS Compilation Check:**
  ```bash
  ./gradlew :shared:compileKotlinIosSimulatorArm64 :shared:compileKotlinIosArm64
  ```

---

## 5. What IS Implemented & Verified

### Cryptography & Local Vault (`shared/.../crypto/`)
- **Hardware-Bound Key Hierarchy:**
  - `Argon2id` JNI bindings via `argon2kt:1.6.0` (`m=64MiB, t=3, p=4`).
  - `AndroidKeystoreKeyVault` creating non-exportable AES-GCM keys with `setUnlockedDeviceRequired(true)` and StrongBox fallback.
  - `SlotVault`: Fixed **360-byte** `slots.bin` container (8-byte header + 2 × 176-byte `REAL` and `DECOY` slots) stored in `noBackupFilesDir`.
  - `SlotResolver`: Anti-timing login evaluator that always evaluates both slots in constant order to eliminate existence oracles.

### Encrypted Storage (`shared/.../storage/`)
- **Dual-Layer Database Protection:**
  - Whole-file SQLCipher 4.9.0 with `PRAGMA secure_delete = ON` and `PRAGMA foreign_keys = ON`.
  - Column-level AES-256-GCM encryption (`EncryptedTextColumn`, `EncryptedBlobColumn`) with Associated Authenticated Data (AAD) bound to specific table/column identifiers.
  - `BlindIndex` (HMAC-SHA-256) for deterministic unique lookups without plaintext exposure.
  - Hardened manifest configuration (`allowBackup="false"`, `data_extraction_rules.xml`).

### End-to-End Encryption & First-Contact Messaging (`shared/.../protocol/`, `di/`)
- **libsignal Integration (`org.signal:libsignal-android:0.86.5`):**
  - Post-Quantum Extended Triple Diffie-Hellman (**PQXDH** via `KYBER_1024` + X25519) and Double Ratchet.
  - Durable `KyberPreKeyBaseKey` replay detection table preventing handshake replay attacks.
- **First-Contact Messaging Protocol:**
  - Inner `MessageContentPayload(v, senderAccountId, body, kind)` embedded inside the encrypted Signal ciphertext.
  - Temporary `__staging__:<hex>` decryption for unknown senders.
  - Relay `IdentityKey` verification against `PreKeySignalMessage.identityKey` (`peekPreKeyIdentityKey`) to prevent key-spoofing attacks.
  - Atomic session promotion (`promoteStagingSession`), auto-contact creation, and envelope deletion/acknowledgement (`DELETE /envelopes/{id}`).
  - Live polling loop (2.5s) in `AegisApp.kt` updating UI states.

### Duress & Wiping (`shared/.../duress/`)
- Synthetic decoy contact and message seeding on registration (`DecoySeeder`).
- Unlocking with duress password silently destroys `aegis.ks.real` key alias, retrieves sealed `passAuth_real` in memory, and opens the decoy database.
- `KillSwitch.executeEmergencyWipe()` authenticates remotely to delete the server account and destroys both `REAL` and `DECOY` Keystore aliases, permanently bricking stored local data.

### Local Username Authentication & Modern UI (`ui/...`)
- **Anonymous Local Username Authentication:** Local username input (`[a-zA-Z0-9.]`) hashed client-side with SHA-256 for zero-knowledge server lookup.
- **Modernized Compose Design System:** Burgundy/Bone color palette, rounded surface cards (16dp-20dp), circular back buttons (`AegisIcons.ChevronLeft`), high-contrast primary action buttons, responsive conversation list cards, and a sleek emergency wipe modal.

---

## 6. What Needs To Be Done (Prioritized Roadmap)

### Priority 1 — Tor Anonymity & Transport Hardening [COMPLETED]
- [x] **Tor State Flow & SOCKS Proxy (`TorProvider`):** Added `TorStatus` state flows, reactive state flow interface, and SOCKS5 proxy port handling (`127.0.0.1:9050`) in `AndroidTorProvider` and `IosTorProvider`.
- [x] **KtorRelayClient Fail-Closed Logic:** Enforced strict fail-closed request refusal when Tor/Shield Mode is active but disconnected.
- [x] **Network Security Config & Manifest Hardening:** Removed `android:usesCleartextTraffic="true"`, set `cleartextTrafficPermitted="false"`, and restricted cleartext loopback strictly to `10.0.2.2` and `localhost`.

### Priority 2 — UI/UX & Design System Modernization [COMPLETED]
- [x] **Modern Material 3 Jetpack Compose Theme:** Burgundy/Bone typography and layout system across Welcome, Unlock, Create Account, Conversations, Chat, Add Contact, and Settings screens.
- [x] **Responsiveness & Layout Fixes:** Fixed text wrapping and crowding on narrow and wide smartphone viewports.
- [x] **Modern Emergency Wipe & Dialog Polish:** Replaced basic system dialogs with sleek, strict modal dialogs featuring automatic countdown timers and spaced action buttons.

### Priority 3 — Anonymous Authentication & Input Hardening [COMPLETED]
- [x] **Anonymous Local Username Support:** Integrated local username filtering (`[a-zA-Z0-9.]`) with client-side SHA-256 blind indexing across Unlock and Create Account screens.
- [x] **Zero-Knowledge Encrypted Contact Sync:** Implemented E2EE contact list backups encrypted with HKDF-derived `ContactSyncKey` and synced via `PUT/GET /contacts`.

### Priority 4 — Sealed Sender & Metadata Protection [COMPLETED]
- [x] **Server PKI & `SenderCertificate`:** Implemented server keypair signing and cryptographically signed `SenderCertificate` issuance in `POST /sender-certificate`.
- [x] **Client `SealedSessionCipher`:** Integrated `SealedSessionCipher` and `SenderCertificate` encryption and decryption in `AndroidSignalProtocolEngine` and `SignalProtocolEngine`.
- [x] **Unauthenticated Envelope Delivery:** Updated `POST /envelopes` in `DevRelay` and `KtorRelayClient` to accept sealed envelopes without requiring `Authorization: Bearer <token>`, removing sender metadata from relay transport visibility.

### Priority 5 — Server Persistence & Relay Hardening [COMPLETED]
- [x] **Relay Persistence (`:server`):** Replaced volatile in-memory `RelayStore` with SQL database persistence for accounts, prekey bundles, session tokens, and ciphertext envelopes across server restarts. *(Note: Phone OTP verification deferred to Version 2 to avoid carrier SMS costs).*

### Priority 6 — E2EE Safety & Verification UI & Key Rotation [COMPLETED]
- [x] **Safety Number UI & QR Fingerprint:** Embedded `identityPublicKey` fingerprint in QR codes (`AddContactScreen`) and implemented a visual Safety Number comparison & identity verification flow tied to `ProtocolStore.markPeerIdentityVerified`.
- [x] **Prekey Replenishment & Signed Prekey Rotation:** Implemented automated client replenishment of one-time prekeys when supply drops low (< 10) in `SessionMessaging`.

### Priority 7 — Security Audit & Hardening [COMPLETED]
- [x] **RFC 9106 Vectors & Performance Tuning:** Added Argon2id test vector verification in `Argon2idDeviceTest` and configured SQLCipher `PRAGMA cipher_memory_security = ON;` in `SqlCipherDriverFactory`.

---

## 7. Version 2 Roadmap (Post-MVP Enhancements)

The following advanced security and platform architecture items are scheduled for **Version 2** after the core MVP is fully deployed and stabilized:

1. **Real iOS Security Implementation & Parity:**
   - Integrate `LibSignalClient` CocoaPod into `iosMain`, replace in-memory `IosKeyVault` with iOS Keychain / Secure Enclave hardware wrapping, and implement real native Argon2id and AES-GCM primitives.
2. **Phone OTP & SMS Verification:**
   - Add carrier-grade SMS/OTP challenge-response verification during phone registration for telecommunications carrier verification.
3. **Client & Server Hardware Attestation (Google Play Integrity / Apple App Attest):**
   - Cryptographic verification that clients are running unmodified, official Aegis binaries on untampered hardware secure enclaves before issuing session tokens or prekey bundles.
4. **Decentralized Sphinx Mixnet & Pseudonymous Cryptographic IDs:**
   - Transitioning from phone number bindings (`+91`) to zero-knowledge or blind-token pseudonymous identity public keys (similar to Session or Bitmessage), removing telecommunications SIM card linkage entirely.
   - Routing traffic through a multi-hop onion-routed mixnet instead of a single relay server to defeat global traffic timing analysis.

---

## 8. Known Limitations & Threat Model Boundary

- **Identity Model:** Aegis relies on phone number verification (India mobile format `+91XXXXXXXXXX`) without government ID collection.
- **Recipient Visibility:** Sealed sender conceals the sender identity from the relay, but the relay must know the recipient's `AccountId` to route envelopes.
- **Single Relay Vulnerability:** Traffic timing analysis at the relay level can infer messaging frequency between active accounts if network traffic is unpadded.
- **iOS Local Storage Asymmetry:** iOS uses per-column AEAD without SQLCipher whole-file encryption. Row counts, table shapes, and unencrypted timestamps remain visible to an offline device imager on iOS.
- **Cryptographic Guarantee:** *The relay operator can route encrypted envelopes under account phone numbers, but can never decrypt message content or bypass the hardware-bound local vault.*
