# Aegis — Implementation Plan

> This is the approved build plan, mirrored into the repo on purpose. The original lives in
> `~/.claude/plans/`, which is outside version control and invisible to a new session or to
> anyone else on the project. Treat this file as the source of truth; if the plan changes,
> change it here.
>
> For *where we currently are*, see [PROGRESS.md](PROGRESS.md). For the product brief and the
> decisions register, see [../CLAUDE.md](../CLAUDE.md).

## Context

Aegis is a privacy-first, E2E-encrypted messenger for Android and iOS aimed at high-risk users
(journalists, activists), defending against **device seizure** and **network surveillance** while
remaining an identity-verified, legally compliant platform.

Dependency research surfaced four points where the brief could not be implemented as written.
Those are resolved in the decisions register (D1–D7, now in `CLAUDE.md`); the rest of the brief
stands unchanged.

## Verified dependency state (Aug 2026)

| Dependency | Status |
|---|---|
| `org.signal:libsignal-android` | **0.76.1** — healthy. (Brief named `libsignal-client`; that is the JVM jar, not the Android AAR.) |
| libsignal iOS | Public API is **Swift-only, CocoaPods-canonical**. No published `.xcframework`; SPM explicitly unsupported. A cbindgen C FFI exists at `swift/Sources/SignalFfi`. |
| `net.zetetic:sqlcipher-android` | **4.9.0** — healthy. Android only. |
| SQLCipher on Kotlin/Native | No first-party option. SQLiter (`co.touchlab:sqliter-driver` 1.3.3) links **system SQLite**, not SQLCipher. |
| Arti mobile bindings | **Nothing on Maven Central.** `org.briarproject:tor-android` **0.4.8.14** (Briar's maintained C Tor fork) and `info.guardianproject:tor-android` 0.4.7.14 exist. |
| Argon2 for Kotlin/Native | No klib. Android: `com.lambdapioneer.argon2kt:argon2kt` 1.6.0 or `org.signal:argon2` 13.1. `multiplatform-crypto-libsodium-bindings` 0.9.2 is ~2 years stale vs Kotlin 2.4.10. |
| Ktor / SQLDelight / Razorpay | 3.2.0 / 2.1.0 / `com.razorpay:checkout` 1.6.41 + `razorpay-java` 1.4.8 — all fine. |

## Phase 0 — Foundation

1. Git history — a security product headed for audit cannot proceed without it.
2. Strip the scaffold: `:webApp`, `:desktopApp`, the `jvm`/`js`/`wasmJs` targets, `Greeting.kt`,
   `GreetingUtil.kt`, `Platform.kt`, the `App.kt` demo body.
3. **Compatibility spike, before any product code.** Verify SQLDelight 2.1.0's Gradle plugin
   applies to AGP 9.0.1 + Kotlin 2.4.10 with `org.gradle.configuration-cache=true`. If it does
   not, that is a phase-0 blocker to report, not a phase-1 surprise.
4. `minSdk` 24 → 26 for the `KeyGenParameterSpec` surface. StrongBox (API 28) opportunistic.
5. Theme and branding: burgundy/oxblood on bone/parchment, full light+dark Material3 scheme,
   typography, and the sealed-envelope logo with its wax-seal dot.
6. Skeleton navigation across the real screen set, each a titled placeholder: Onboarding,
   Register, Login, Conversation List, Chat, Contact QR / Add, Settings, Groups (permanent
   "not yet available" state per the brief).

## Phase 1 — Identity and core messaging

### Key hierarchy (build this first)

```
password ──Argon2id(salt_slot, m=64MiB, t=3, p=4)──▶ KEK_slot
DBK_slot (32B CSPRNG, created at registration)
    ──AES-256-GCM(KEK_slot)──▶ inner
    inner ──AES-256-GCM(Keystore key, hardware-backed, non-exportable)──▶ outer → on disk
```

> **The two layers are nested, not parallel.** The earlier revision of this diagram listed both
> wraps against `DBK_slot`, which reads as two independent wraps of the same plaintext. That
> reading would put a password-only-openable blob on disk, so destroying the Keystore alias would
> leave the real database recoverable by anyone who later learned the password — falsifying the
> kill switch's central claim. Only `outer` is written. Opening a slot needs the password **and**
> this device's non-exportable hardware key, which is what makes alias destruction terminal.

- Two **slots**: `REAL` and `DECOY`, both created at registration.
- **Two distinct Keystore aliases**, `aegis.ks.real` and `aegis.ks.decoy`. Required, not
  cosmetic: the kill switch destroys the real alias, and a shared alias would take the decoy
  down with it and expose the whole scheme.
- `slots.bin` holds fixed-size records per slot, so record count and sizes reveal nothing.
  Realised as an 8-byte header + 2 × 176-byte records = **always exactly 360 bytes**.
- Both encryption layers' **associated data authenticates** the format version, the layer, the
  slot id, the KDF id, the Argon2id parameters and the salt. That removes the need for a separate
  file MAC and defeats cost-downgrade and cross-slot-substitution tampering. Caveat recorded for
  phase 6: bytes the format never reads (the record's reserved 11..15 and the zero padding after
  the wrapped key) are outside the AAD, so `slots.bin` is a container of two independently
  authenticated records rather than an integrity-protected file.
- **Login always attempts both slots**, in the same order, regardless of outcome — the matching
  GCM tag selects the mode. Never short-circuit on first success; that is a timing oracle for
  whether a duress slot exists. Both failing → one generic "incorrect password".
  The Argon2id derivation must also run **before** the hardware unwrap, or a login after the kill
  switch costs one derivation instead of two and the duration announces that the device was wiped.
- `DBK_REAL` feeds (a) the SQLCipher key on Android and (b) per-column subkeys for the
  `ColumnAdapter` AEAD on both platforms. Both are **HKDF-derived**, including the SQLCipher one:
  handing the raw DBK to SQLCipher would couple the two cryptosystems for no gain, and the
  separation costs one HKDF call.
- Argon2id: `argon2kt` 1.6.0 on Android; iOS deferred with D1. Server uses Bouncy Castle
  `Argon2BytesGenerator`.

### Storage

- SQLDelight schema in `storage/`; sensitive columns (message body, contact name, attachment
  metadata) typed as encrypted BLOBs through `ColumnAdapter`s, so the schema is identical on
  both platforms per D3.
- ~~`expect fun createDriver(key: DbKey): SqlDriver`~~ → **built as a plain
  `interface DriverFactory { fun open(sqlCipherKey: ByteArray): SqlDriver }`** in `commonMain`, with
  `SqlCipherDriverFactory` (androidMain) and `NativeDriverFactory` (iosMain) implementing it. Not an
  `expect fun`: D6 is constructor DI, so the factory is passed to `AegisStore.open` and a test can
  substitute one — which is what makes the schema and the adapters host-testable at all. Android sets
  `PRAGMA secure_delete = ON` and `PRAGMA foreign_keys = ON` in a `SQLiteDatabaseHook.postKey`.
- Hold `DBK` in memory no longer than needed; zero the byte arrays after use.
- **Not built:** attachments. There is no attachment table yet, so "attachment metadata" above is
  still a plan, not a thing with a `ColumnAdapter` on it.

### Object graph (D6)

Not in the original plan text, which left D6 to the decisions register; recorded here because it is
Phase 1 work and it fixes the boundary the rest of the phase plugs into.

- `di/AppGraph` in `commonMain`, built once at startup, holding the process-lifetime singletons as
  `lazy` values plus the current `Session`. No Koin, no Hilt, no reflection.
- `di/PlatformBindings` is a plain **interface**, not an `expect class`, so `AppGraph` stays common
  code and login/session logic is host-testable. `AndroidPlatformBindings` implements it; there is
  deliberately no iOS implementation until Phase 4, rather than a `TODO()` stub that would look like
  a working startup path.
- `AndroidPlatformBindings` is the only place that resolves the `slots.bin` and database paths, both
  to `noBackupFilesDir`.
- `signIn` takes ownership of the `DatabaseKey` handed back by `SlotResolver` and closes it, including
  on failure, and closes any previous session first.
- **Deferred to Phase 5:** `signIn` does *not* fire the kill switch on a decoy unlock. See phase 5.

### Protocol

- `expect interface SignalProtocolEngine` in `protocol/`, plus `IdentityKeyStore`, `PreKeyStore`,
  `SignedPreKeyStore`, `SessionStore` backed by SQLDelight.
- Android actual over `org.signal:libsignal-android:0.76.1`.
- **Sealed sender** requires server-side identity: a server keypair, a `ServerCertificate`, and
  short-lived per-user `SenderCertificate`s (~24h). Build the issuance endpoint here, not in
  phase 2.

### Registration and login

- Username + password (Argon2id server-side), phone OTP, government-ID document upload.
- ID documents go to a **separate compliance vault** — own table, own encryption key, never
  touched by any messaging code path.
- One-time recovery code issued at signup: shown once, stored server-side only as an Argon2id
  hash.
- Contact discovery is account-ID/QR only; account ID is an opaque random identifier. The
  decorative **"Seal"** is derived from the identity public key.

**Demoable:** two emulators register against a local plaintext relay and exchange E2E messages.
Verify by pulling the DB file and confirming `sqlite3` cannot open it without the key, and that
relay logs contain no sender identity.

## Phase 2 — Encrypted relay and onion service

- `:server` — Ktor 3.2.0 + Postgres. Stores ciphertext envelopes at rest, holds no decryption
  capability.
- Endpoints: register, login, prekey bundle publish/fetch, sender-certificate issuance,
  sealed-sender submit, fetch/ack, account delete.
- Razorpay verification **server-side only** (`razorpay-java` 1.4.8), against an entitlement
  token with no foreign key to any messaging account.
- Expose via a **Tor v3 onion service** using a C Tor daemon alongside the relay; pin the
  `.onion` address in the client.
- Move the phase-1 client from localhost HTTP onto the onion address.

## Phase 3 — Shield Mode on Android

- `expect interface TorProvider` (bootstrap, status flow, SOCKS endpoint, circuit teardown).
- **Time-boxed Arti spike** per D4. If it overruns, fall back to `org.briarproject:tor-android`
  0.4.8.14 and report the switch — the interface makes it a one-`actual` change.
- Default-on for **all** traffic including registration. No opt-in toggle; the UI
  Standard/Shield distinction is presentation over an always-Tor transport.
- Push carries zero content and is **disabled entirely** for Shield conversations, with polling
  over the existing circuit instead.

## Phase 4 — iOS parity

- Choose the iOS libsignal route with real information in hand. Current recommendation: a
  **Swift adapter implementing the Kotlin-declared interface**, using the official
  `LibSignalClient` pod and injected into Kotlin at startup — Signal's own maintained wrapper
  rather than a hand-written Kotlin/Native layer over raw C FFI handles.
- iOS Argon2id (libsodium via CocoaPods, or pure-Kotlin validated against RFC 9106 vectors).
- iOS `ColumnAdapter` encryption per D3, keys in the Secure Enclave / Keychain.
- Tor on iOS (`Tor.framework`, or Arti if the phase-3 spike succeeded).

## Phase 5 — Duress and kill switch

- **Decoy account:** seeded at registration with plausible low-stakes conversations and a
  realistic timestamp spread — never empty, which would be an obvious tell. Synthetic activity on
  a schedule so file size and mtime don't mark it as a static artifact.
- **Duress password:** opens the decoy UI immediately *and* silently fires the kill switch.
  Uncancellable on this path (a cancel affordance is itself a tell); the explicit user-initiated
  kill switch keeps its visible 10-second countdown.
- **Kill switch:** local, zero network dependency. Destroys the `aegis.ks.real` Keystore alias
  first — **key destruction is the actual guarantee**; file deletion is best-effort cleanup that
  can lose to flash wear-levelling. Decoy slot survives intact.
- Server-side account deletion is fire-and-forget over Tor and never gates or delays the local
  wipe.
- **"Sever":** delete the `SessionRecord` (destroying the ratchet chain), drop the contact's
  `IdentityKey` from the identity store, securely delete the contact and message rows, and
  best-effort drop the relay's per-pair state. Honest scope: this makes *our* side unable to
  reconstruct the relationship; it cannot un-send what the contact already holds.

## Phase 6 — Security and compliance documentation

An honest threat model naming real limitations, not a marketing document:

- **Sealed sender hides the sender, not the recipient.** The relay must know who to deliver to.
  Even over Tor it observes "someone delivered to recipient X."
- Single-relay jurisdiction risk and network correlation risk.
- **iOS local storage is weaker than Android's** per D3 — app-layer AEAD leaves schema, row
  counts, and timing observable where SQLCipher would not.
- Phone number + government ID inherently bind a legal identity to an account server-side. The
  guarantee is "the operator knows who you are and cannot read what you write."
- Compliance: what a valid FIR yields (ciphertext plus the compliance vault), and what it cannot.
- Plus audit-supporting docs, key-hierarchy diagrams, and a dependency inventory.

## Verification table

| Phase | End-to-end check |
|---|---|
| 0 | `:androidApp:assembleDebug` passes; themed app navigates all placeholder screens; no `:webApp`/`:desktopApp`; git history exists; SQLDelight applies under AGP 9.0.1. |
| 1 | Two emulators register and exchange messages. `adb pull` the DB → `sqlite3` refuses it without the key. Relay logs show no sender identity. |
| 2 | Client reaches the relay over `.onion`. `psql` shows ciphertext only. Razorpay verification passes with no link to a messaging account. |
| 3 | Traffic capture shows nothing outside Tor, registration included. Shield conversations generate zero push traffic. |
| 4 | Same suite as phases 1–3, on an iOS device. |
| 5 | Duress password → decoy opens, real DB unrecoverable afterwards. Kill switch works with the network fully disabled. |
| 6 | Docs review; threat model states every limitation above. |
