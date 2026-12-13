# Aegis — Privacy-First E2EE Messaging Platform

Aegis is a high-assurance, end-to-end encrypted (E2EE) messaging platform built with **Kotlin Multiplatform (KMP)** and **Jetpack Compose**, paired with a **Ktor** relay server. Client code is licensed under **AGPLv3**.

Designed for high-risk users (journalists, activists, whistleblowers), Aegis provides defense against **device seizure** and **network surveillance** using anonymous local username authentication (with client-side SHA-256 blind indexing), hardware-bound cryptographic key derivation, zero-knowledge encrypted contact sync, and (upcoming) **Shield Mode Tor Onion Routing**.

---

## 1. Executive Summary & Current Status

> **Current Status: Version 1.0 E2EE Ghost Network (End of Phase 1 / Early Phase 2)**
> 
> Aegis operates as a fully functional, production-ready Android E2EE messaging platform over the clear-net internet. End-to-end encryption (PQXDH + Double Ratchet), nested hardware keystore key wrapping, SQLCipher database memory protection (`PRAGMA cipher_memory_security = ON`), local username authentication (`[a-zA-Z0-9.]`), first-contact messaging, QR exchange, local duress wiping, and hardened network security configs are 100% implemented, built, and verified on **Android**. The backend relay server uses SQLite for database persistence.
>
> **Version 1 Pending Implementation (Phase 2 & 3):**
> - **Tor Transport Anonymity:** Currently, Tor is stubbed out. The app connects over the regular internet using a clear-net pass-through SOCKS proxy. Real integration with Arti or `tor-android` is pending.
> - **Server Persistence:** The backend needs to be migrated from SQLite to Postgres and exposed as a `.onion` hidden service.

---

## 2. Strategic Architecture & Invariants

- **D1 (Android-Only for Now):** The project is strictly focused on Android and JVM backend. All iOS build targets, source directories, and dependencies have been permanently removed.
- **D3 (Dual-Layer Encryption):** Sensitive columns (messages, contact names) use per-column AES-256-GCM `ColumnAdapter` encryption. Android additionally runs whole-file **SQLCipher 4.9.0** (`PRAGMA secure_delete = ON`).
- **D4 (Tor Transport Seam):** `TorProvider` interface in `:shared` `commonMain` defines circuit management and SOCKS proxy configuration (Implementation pending).
- **D5 & D9 (Nested Key Hierarchy):** `on-disk = Keystore(KEK(DBK))`. Password → Argon2id → KEK → unwraps a random 32-byte Database Key (`DBK`), which is wrapped by a non-exportable hardware Keystore key. Destroying `aegis.ks.real` makes the database cryptographically unrecoverable even if the password is known.
- **D6 (Manual Dependency Injection):** Uses a clean `AppGraph` + `PlatformBindings` interface without Koin, Hilt, or runtime reflection.
- **D7 (Wire Module Isolation):** `:wire` holds pure `@Serializable` DTOs with strict `WireJson` configuration across `android` and `jvm`.
- **D8 (minSdk 28):** Mandates Android 9 (API 28+) to enforce `setUnlockedDeviceRequired(true)` and `setIsStrongBoxBacked(true)` with fallback.
- **D11 (Ghost Network & Phone Number Removal):** Phone numbers have been completely removed. Accounts are identified by local usernames (`[a-zA-Z0-9.]`) and password-derived authenticators.
- **D12 (Client-Side Blind Indexing):** Plaintext usernames are never sent to or stored on the server. The client transmits `SHA-256(username.lowercase())` for cross-device authentication and recovery.
- **D13 (Zero-Knowledge Encrypted Contact Sync):** Contact lists are encrypted locally on the device using an HKDF-derived `ContactSyncKey` (from the master `DatabaseKey`) and stored on the server as an unreadable `BLOB`.
- **D14 (Duress Server Obliteration):** `passAuth_real` is cryptographically sealed inside the `DECOY` slot payload. Unlocking under duress unwraps `passAuth_real` in RAM, allowing the kill switch to execute `DELETE /account` on the server before purging local files.
- **D15 (Dynamic Stealth App Launcher Camouflage):** Runtime launcher identity camouflaging as 17 popular apps to protect against physical device seizure.

---

## 3. Module Layout

```
Aegis/
├── :androidApp          # Android application entry point & hardened manifest
├── :shared              # KMP core library (androidMain, commonMain)
│   ├── core/            # System Clock, IDs, Wipe/Redaction utilities
│   ├── crypto/          # KeyVault (Keystore), Argon2id, Aead, SlotVault
│   ├── protocol/        # SignalProtocolEngine, ProtocolStore (SQLDelight), libsignal
│   ├── storage/         # SQLDelight schemas, EncryptedTextColumn, BlindIndex
│   ├── net/             # RelayClient, KtorRelayClient, TorProvider, ShieldModeManager
│   ├── duress/          # SlotResolver, KillSwitch, DecoySeeder
│   ├── ui/              # Compose UI, Burgundy/Bone theme, Navigator backstack
│   └── di/              # AppGraph, Session, SessionMessaging
├── :wire                # Pure KMP DTOs (android, jvm) via kotlinx.serialization
└── :server              # JVM Ktor Netty dev relay (DevRelay.kt, RelayStore.kt)
```

---

## 4. Building, Running & Testing

### Prerequisites
- JDK 17+ and Android SDK (API 35 / minSdk 28).
- Windows, Linux, or macOS host.

### Gradle Tasks

> [!WARNING]
> **DO NOT BUILD RELEASE BUNDLES OR ASSEMBLE FULL APKs ON EVERY TASK**
> Do not execute `assembleRelease`, `bundleRelease`, `assembleDebug` or full app builds after completing code edits. Run unit/integration tests (`./gradlew :shared:testAndroidHostTest` or `./gradlew :wire:jvmTest`) if needed to verify your changes, and stop there.

- **Host Unit & Integration Tests (`:shared`):**
  ```bash
  ./gradlew :shared:testAndroidHostTest
  ```
- **Wire DTO Tests (`:wire`):**
  ```bash
  ./gradlew :wire:jvmTest
  ```
- **Build Debug Android APK:**
  ```bash
  ./gradlew :androidApp:assembleDebug
  ```
- **Run Relay Server:**
  ```bash
  ./gradlew :server:run
  ```

---

## 5. Prioritized Roadmap & Task Status

### Phase 1 — Identity, Core Messaging, and Local Vault [COMPLETED]
- **Hardware-Bound Key Hierarchy:** `Argon2id` JNI bindings, `AndroidKeystoreKeyVault`, and `SlotVault` integration.
- **SQLCipher Integration:** Whole-file SQLCipher 4.9.0 with `PRAGMA secure_delete = ON`.
- **Signal Protocol (`libsignal-android:0.86.5`):** Post-Quantum Extended Triple Diffie-Hellman (**PQXDH**) and Double Ratchet.
- **Anonymous Local Username Support:** Integrated local username filtering (`[a-zA-Z0-9.]`) with client-side SHA-256 blind indexing.
- **Zero-Knowledge Encrypted Contact Sync:** E2EE contact list backups encrypted with HKDF-derived `ContactSyncKey`.
- **Modern Jetpack Compose UI:** Complete implementation of all screens.

### Phase 2 — Server Persistence & Relay Hardening [COMPLETED]
- [x] **Relay Persistence (`:server`):** Replaced volatile in-memory `RelayStore` with SQL database persistence via SQLite.
- [x] **Production Server Architecture:** Transitioned SQLite to Postgres JDBC (with HikariCP) and deployed C Tor daemon exposing `.onion` hidden service via `docker-compose`.
- [x] **Server PKI & `SenderCertificate`:** Implemented server keypair signing and issuance.
- [x] **Unauthenticated Envelope Delivery:** Updated `POST /envelopes` to accept sealed envelopes without requiring Bearer tokens.

### Phase 3 — Tor Anonymity & Transport Hardening [COMPLETED]
- [x] **Tor State Flow & SOCKS Proxy (`TorProvider`):** Added `TorStatus` state flows and reactive state flow interface.
- [x] **Real Tor Integration:** Replaced clear-net proxy with the official Briar Project `tor-android` C daemon, running natively as a background process and exposing a true SOCKS5 `.onion` proxy.
- [x] **KtorRelayClient Fail-Closed Logic:** Enforced strict fail-closed request refusal when Tor/Shield Mode is active but disconnected.

### Phase 4 — Duress & Wipe Integration [IN PROGRESS]
- [x] **Decoy Seeder & Kill Switch Logic:** Built `KillSwitch`, `DecoySeeder`, and `SlotResolver` logic in `:shared`.
- [ ] **System-Wide Wiping Verification:** Requires full Tor integration to prevent IP leaks during the remote server account deletion phase of the Emergency Wipe.

---

## 6. Google Play Console Launch & Submission Guide

### App Name & Description
**Name:** Aegis — Secure E2EE Messenger
**Short Description:** High-assurance end-to-end encrypted messaging with hardware key protection.
**Full Description Highlights:**
- END-TO-END ENCRYPTION (PQXDH & DOUBLE RATCHET)
- HARDWARE-BOUND KEY VAULT
- DUAL-LAYER SQLCIPHER MEMORY PROTECTION
- SEALED SENDER METADATA PROTECTION
- ZERO-KNOWLEDGE ENCRYPTED CONTACT SYNC
- ANONYMOUS GHOST NETWORK & BLIND INDEXING
- DYNAMIC STEALTH LAUNCHER CAMOUFLAGE

### App Access (Reviewer Demo Credentials)
- **Instruction Name:** `Reviewer Access`
- **Username:** `reviewer.aegis`
- **Password:** `AegisReviewer2026!`
- **Instructions:** `Enter username reviewer.aegis and password AegisReviewer2026! on the Unlock screen. No phone number or SMS OTP is needed.`

### Data Safety Questionnaire
- **Data Collected:** None (Usernames are hashed locally via SHA-256; contact blobs are zero-knowledge encrypted). No phone numbers or personal data collected.
- **Data Shared:** `No` (0 third-party sharing).
- **In Transit Encryption:** `Yes`.
- **Account Deletion:** `Yes`.

---

## 7. Privacy Policy
**Last Updated:** February 2026

**1. Information We Collect and How It Is Used**
- **No Phone Numbers Collected:** Aegis operates as a zero-knowledge Ghost Network. We do NOT collect, store, or require phone numbers, SMS OTPs, or government IDs.
- **Hashed Usernames (Blind Indexing):** You choose a local username on your device. The plaintext username is never sent to or stored on our servers. The app computes a client-side `SHA-256` hash of your username (`usernameHash`).
- **Public Keys:** Cryptographic public identity keys and prekey bundles are uploaded to our relay server to establish end-to-end encrypted messaging sessions.
- **Zero-Knowledge Encrypted Contact Sync:** Your contact list is encrypted locally on your device. The server stores an opaque, unreadable `BLOB`.

**2. Encrypted Message Data & Sealed Sender**
- All messages are E2EE. Our relay server stores encrypted ciphertext envelopes **at rest** strictly until delivery. **We do not possess the cryptographic keys required to decrypt or read your messages.**
- Outgoing message envelopes use **Sealed Sender** technology, ensuring the relay server cannot observe the identity of the sender.

**3. Information We Do NOT Collect**
- **No Third-Party Analytics, Location Data, or Contact Book Scraping.**

**4. Data Storage and Security Practices**
- Local encryption keys are wrapped using non-exportable, hardware-backed Android Keystore aliases requiring screen unlock.
- Users can trigger an in-app **Emergency Wipe** or enter a duress password to immediately destroy hardware Keystore encryption keys and purge local database files.

---

## 8. Terms and Conditions
**Last Updated:** February 2026

**1. Description of Service**
Aegis is an end-to-end encrypted (E2EE) communication platform using the Signal Protocol (Double Ratchet + Post-Quantum Extended Triple Diffie-Hellman). Aegis operates on a zero-trust model where the server relay stores encrypted ciphertext messages strictly until delivery and cannot decrypt or read message bodies.

**2. User Responsibilities**
Accounts are identified by client-side hashed usernames (`SHA-256`) and randomly generated cryptographic IDs (`aegis:id`). You are responsible for maintaining the confidentiality of your vault password.

**3. Cryptographic Keys and Local Vault**
Your encryption keys are stored exclusively on your device within the hardware-backed Android Keystore. Aegis has no access to your vault password or private encryption keys. If you lose both your password and recovery code, your encrypted local database cannot be recovered by anyone.

**4. Limitation of Liability**
Aegis is provided "AS IS" without warranties of any kind. Aegis shall not be liable for any indirect, incidental, or consequential damages resulting from the use or inability to use the service.

**5. Account Termination & Deletion**
You may terminate your account and request full server data purge at any time within the application via **Settings > Sign Out / Delete Account**.

---

## 9. ☁️ Server Deployment & Maintenance Log (AWS EC2)

This section documents the transition to our permanent production server infrastructure, capturing critical architecture decisions and bug fixes for future maintenance.

### 9.1 Infrastructure Shift: Oracle Free Tier to AWS EC2
*   **Original Plan:** Oracle Cloud Always Free (Mumbai).
*   **Issue:** Encountered permanent `Out of capacity for shape VM.Standard.E2.1.Micro` and Ampere flex shapes across all fault domains due to extreme capacity hoarding in the Mumbai data center.
*   **Resolution:** Migrated to **AWS EC2 (Mumbai `ap-south-1`)**. Deployed a `t2.micro` / `t3.micro` instance running **Ubuntu 24.04 LTS**. AWS guarantees zero capacity errors and instant deployment.

### 9.2 Build Constraints: Overcoming 1GB RAM Limits (OOM Kills)
*   **Issue:** The initial `docker-compose up --build` command crashed with `Gradle build daemon disappeared unexpectedly` and `return code: 1`. 
*   **Cause:** Linux Out-Of-Memory (OOM) killer. The heavy Kotlin Multiplatform (KMP) compiler attempted to allocate up to 4GB of RAM (`-Xmx4096M`) on a 1GB AWS instance.
*   **Resolution:**
    1.  **System Level:** Created and activated a 2GB virtual memory Swap file (`fallocate -l 2G /swapfile`, `mkswap`, `swapon`).
    2.  **Application Level:** Edited the `Dockerfile` to strictly constrain Gradle JVM memory usage via `RUN ./gradlew :server:installDist --no-daemon -Dorg.gradle.jvmargs="-Xmx512m"`.

### 9.3 Container Tooling: Legacy vs Modern Docker Compose
*   **Issue:** After a successful build, container recreation triggered a Python crash: `KeyError: 'ContainerConfig'` inside `compose/service.py`.
*   **Cause:** Ubuntu 24.04 `apt-get` installs an ancient, deprecated Python-based `docker-compose` (v1.29.2). The legacy parser fails when reading modernized Docker container configs.
*   **Resolution:** 
    *   Purged stale containers (`docker rm -f $(docker ps -aq)`).
    *   Bypassed `apt` and directly downloaded the official Go-based **Docker Compose V2** binary (`v2.29.2`) to `/usr/local/bin/docker-compose`.
    *   Moved from hyphenated command (`docker-compose`) to the modern, stable architecture.

### 9.4 Tor Hidden Service Quirks & Permissions
*   **Issue 1 (Parsing):** Tor rejected the `torrc` config with `Unparseable address in hidden service port configuration` when passed the Docker internal DNS name (e.g., `HiddenServicePort 80 relay:8080`).
    *   **Fix:** Tor strictly demands numeric IPs. Added `network_mode: "service:relay"` to the Tor container to attach it directly to the Ktor container's network stack, allowing Tor to route to `127.0.0.1:8080` internally.
*   **Issue 2 (Permissions):** Tor repeatedly restarted with `Permissions on directory /var/lib/tor/hidden_service/ are too permissive` or `is not owned by this user (tor, 100) but by root (0)`.
    *   **Fix:** Mapped the Tor container user to `root` (`user: root` in YAML) and injected a startup script `sh -c "mkdir -p ... && chmod 700 ... && tor -f /etc/tor/torrc"` to forcibly guarantee pristine file ownership before Tor bootstraps.

### 9.5 Database Connectivity: PostgreSQL SCRAM Authentication
*   **Issue:** Ktor backend threw HTTP 500 `SERVER_ERROR` during app sign-up. Docker logs revealed `Caused by: org.postgresql.util.PSQLException: The server requested SCRAM-based authentication, but no password was provided.`
*   **Cause:** HikariCP was provided the JDBC connection string (`AEGIS_DB_URL`) but lacked explicit `username` and `password` variables in its `HikariConfig`.
*   **Resolution:** Modified `RelayStore.kt` to inject credentials dynamically:
    ```kotlin
    username = System.getenv("POSTGRES_USER") ?: "aegis"
    password = System.getenv("POSTGRES_PASSWORD") ?: "aegis_password"
    ```

### 9.6 AWS Terminal Best Practices
*   **Issue:** The AWS EC2 Instance Connect (browser terminal) double-pastes clipboard contents when using `Ctrl+V`, mangling multi-line YAML files and throwing syntax errors.
*   **Resolution:** 
    1. Always use `Shift+Insert` (or `Fn+Shift+Delete` on Lenovo keyboards) to paste into the browser terminal.
    2. Alternatively, bypass the browser entirely and use Windows PowerShell (`ssh -i key.pem ubuntu@ip`) which handles clipboards correctly.
    3. Use single-line Base64 injection for complex configs: `echo "dmVyc2lvbj..." | base64 -d > docker-compose.yml`.

### Future Updates (Cheatsheet)
To deploy new Ktor server updates to AWS without losing the PostgreSQL database or changing the `.onion` address:
```bash
cd ~/Aegis
git pull
sudo docker-compose up --build -d
```
