# Aegis — Project Brief for Claude Code

> **Starting a fresh session? Read [docs/PROGRESS.md](docs/PROGRESS.md) first.** It records what
> exists, what has actually been verified as opposed to merely compiling, what is deliberately
> deferred, and what to pick up next. The full phase-by-phase plan is [docs/PLAN.md](docs/PLAN.md).
> This file is the *brief* — what we are building and why. Those two are *state* — how far we got.

## What this is

Aegis is a privacy-first, end-to-end encrypted messaging app for Android and iOS, built as a
production application (not a research prototype). It targets a small, verified user base of
high-risk users, journalists, activists, and others who need real protection against device
seizure and network surveillance, while remaining a legally compliant, identity-verified
platform rather than an anonymous one.

You have full latitude on implementation details, file structure, naming, and library choices
within the constraints below. Ask before making a decision that would be expensive to reverse
later (e.g. a core storage format or protocol choice); otherwise use your judgment and proceed.

## Decisions taken since this brief was written

Dependency research found four points where the original brief could not be built as written.
These decisions override the corresponding text below and are already reflected in it.

- **D1 — Android-first.** libsignal's iOS public API is Swift-only and CocoaPods-canonical; there
  is no published `.xcframework`, and Kotlin/Native cinterop cannot bind Swift. Every `expect`
  boundary is defined now and Android `actual`s land through phases 1–3; the iOS libsignal route
  is chosen at phase 4. `iosMain` actuals are `TODO()` stubs until then, so iOS will not build a
  working app before phase 4. Accepted.
- **D2 — Android + iOS targets only.** `:webApp`, `:desktopApp` and the `js`/`wasmJs`/`jvm`
  targets are gone. This costs the fast JVM test path (see Testing) and means `:server` cannot
  depend on `:shared`, hence the DTO-only `:wire` module (D7).
- **D3 — iOS uses app-layer encryption, not SQLCipher.** There is no first-party SQLCipher for
  Kotlin/Native. Sensitive columns are encrypted BLOBs on *both* platforms via SQLDelight
  `ColumnAdapter`s, so there is one schema and one query set; Android gets SQLCipher additionally,
  as defence in depth. iOS local storage is therefore measurably weaker — a named limitation in
  the phase 6 threat model, not a thing to gloss over.
- **D4 — `TorProvider` interface now, Arti spike at phase 3.** No Arti mobile bindings exist on
  Maven Central. `org.briarproject:tor-android` is the fallback, which the brief pre-authorised.
- **D5 — the password never keys the database directly.** Password → Argon2id → KEK → unwraps a
  random 32-byte DB key, which is separately wrapped by a hardware-backed Keystore key. Password
  change rewraps 32 bytes instead of forcing `PRAGMA rekey` over the whole database.
- **D6 — manual constructor DI** via an `AppGraph` object. No Koin/Hilt: no reflection and no
  runtime graph, which matters for the phase 6 audit.
- **D7 — a `:wire` KMP module** holding only DTOs and kotlinx.serialization, targeting
  android/ios/**jvm**, shared with `:server`. No crypto, storage or platform code, so it needs no
  stub actuals.
- **D8 — `minSdk` 28.** Decided at the start of phase 1, when it stopped being free. It buys
  `setUnlockedDeviceRequired(true)` (the key-wrapping key is unusable while the screen is locked,
  which is the whole point against device seizure) and `setIsStrongBoxBacked(true)` without an
  `SDK_INT` guard. Cost: Android 8.0/8.1 devices. It does **not** guarantee StrongBox — that is a
  per-device hardware feature, the `StrongBoxUnavailableException` fallback is still required, and
  the threat model must say "StrongBox where the hardware provides it".
- **D9 — the two wrapping layers are nested, not parallel.** On disk is
  `Keystore(KEK(DBK))`, one blob. PLAN.md's original diagram listed both wraps against `DBK`, which
  reads as two independent wraps and would leave a password-only-openable blob on disk — destroying
  the Keystore alias would then not make the real database unrecoverable, falsifying the kill
  switch. Also: the SQLCipher key is HKDF-**derived** from the DB key rather than being it, so the
  two cryptosystems are not coupled.

## Core architecture

- **Kotlin Multiplatform (KMP) + Compose Multiplatform**, one shared codebase for Android and
  iOS — and *only* those two (D2). Anything platform-specific (crypto bindings, Tor, keystore
  access) goes through a shared `expect`/`actual` interface so the app layer never touches
  platform code directly.
- **Backend**: a self-hosted Ktor server acting as the message relay.
- **Development environment**: Android Studio as the primary IDE, on Windows. iOS work requires a
  macOS host and is deferred to phase 4.

## Identity and onboarding

- Registration requires a **phone number** and a **valid government-issued identification
  document**, collected for legal compliance. This data is stored securely on the server and is
  **not disclosed to any party except in response to a valid FIR (or equivalent legal process)**.
  It is never used for anything else (no marketing, no analytics, no cross-linking to messaging
  activity by default). ID documents live in a separate compliance vault with its own encryption
  key, never touched by any messaging code path.
- Login itself is **username/password**, not phone-number-based, with a **one-time recovery
  code** issued at signup for account recovery.
- Password hashing via **Argon2id**.
- Open decision, not yet settled: how an invite/onboarding flow works for this small target
  audience. Don't invent specifics here, flag it back to me if it becomes a blocker.

## Messaging and encryption

- End-to-end encryption via **libsignal** (Signal Protocol, Double Ratchet), wired in through the
  shared `expect`/`actual` interface. Android uses `org.signal:libsignal-android` (the AAR — the
  brief originally named `libsignal-client`, which is the JVM jar and has no Android native
  libraries). The iOS route is chosen at phase 4 per D1; the current recommendation is a Swift
  adapter implementing the Kotlin-declared interface over Signal's own `LibSignalClient` pod,
  injected at startup, rather than a hand-written Kotlin/Native layer over the raw C FFI.
- **Sealed sender** implemented. Note the honest scope: it hides the *sender* from the relay, not
  the recipient — the relay must know who to deliver to. Do not describe this as "the relay never
  learns who is messaging whom"; that is true on the sender side only.
- Sealed sender needs server-side identity: a server keypair, a `ServerCertificate`, and
  short-lived per-user `SenderCertificate`s. Build the issuance endpoint in phase 1, not phase 2.

## Storage and legal compliance

- The Ktor relay **stores encrypted messages at rest** (this is a deliberate compliance
  decision, not zero-persistence) but **never holds the ability to decrypt message content**.
  What gets handed over under valid legal process is ciphertext, unreadable without the
  recipient's device-held keys.
- Local on-device storage via **SQLDelight**, and the raw SQLite file must not sit unencrypted on
  disk. Two layers, per D3:
  - Sensitive columns (message body, contact name, attachment metadata) are AEAD-encrypted BLOBs
    via `ColumnAdapter`s on **both** platforms.
  - Android *additionally* runs the whole file through **SQLCipher** under a custom SQLDelight
    driver, with `PRAGMA secure_delete = ON`.
- Keys follow D5: password → Argon2id → KEK → unwraps a random DB key, wrapped again by a
  non-exportable hardware Keystore / Secure Enclave key. Never hold the DB key in memory longer
  than needed; zero the byte arrays after use.

## Network anonymity (Shield Mode)

- **Tor v3 onion routing**, default-on for all traffic (not an opt-in toggle), including
  registration itself, so metadata protection doesn't depend on the user remembering to enable
  anything. A per-conversation Standard/Shield distinction may still exist in the UI, but it is
  presentation over an always-Tor transport.
- Server side: a **C Tor daemon** exposing the relay as a v3 onion service, with the `.onion`
  address pinned in the client.
- Client side: an `expect interface TorProvider` (D4). **Arti** (Tor Project's Rust client, UniFFI
  bindings) is the preferred implementation, evaluated in a time-boxed spike at phase 3; nothing
  is published on Maven Central today, so `org.briarproject:tor-android` (classic C Tor, SOCKS
  proxy, maintained) is the fallback the brief pre-authorised. Swapping later touches one
  `actual`.
- Push notifications carry **zero content** and are **disabled entirely for Shield-mode
  conversations** in favor of polling over the existing Tor circuit, since push is a metadata
  side-channel Tor doesn't cover.
- Contact discovery is **account ID / QR code only**, no server-side searchable usernames, to
  avoid leaking the social graph through search queries.

## Duress protection and kill switch

- A **duress password**: entering it instead of the real password opens a **seeded decoy
  account** with plausible, low-stakes fake conversations (not an empty account, which would be
  an obvious tell).
- Entering the duress password **also automatically triggers the kill switch**, silently and
  uncancellably — a cancel affordance on that path is itself a tell. The explicitly
  user-initiated kill switch keeps its visible 10-second countdown.
- Real and decoy slots use **two distinct Keystore aliases**. This is required, not cosmetic: the
  kill switch destroys the real alias, and a shared alias would take the decoy down with it and
  expose the whole scheme at the worst possible moment.
- Login **always attempts both slots, in the same order, regardless of outcome**. Never
  short-circuit on first success — that is a timing oracle for whether a duress slot exists. Both
  failing yields one generic "incorrect password".
- **Kill switch**: a 10-second countdown, then wipes local device data. This must fire
  **locally, with zero network dependency**, since an attacker forcing this scenario has likely
  already cut connectivity. Destroying the Keystore alias is the actual guarantee; file deletion
  is best-effort cleanup that can lose to flash wear-levelling. Server-side account deletion is
  attempted as a secondary, best-effort layer, not the primary mechanism, and never gates or
  delays the local wipe.

## Additional privacy feature

- **"Sever"**: a feature for cryptographic contact unlinking, letting a user cryptographically
  cut ties with a contact such that the relationship can't be reconstructed after the fact.
  Design this consistent with the Signal Protocol's session model: delete the `SessionRecord`,
  drop the contact's `IdentityKey`, securely delete their rows, and best-effort drop the relay's
  per-pair state. Honest scope: this makes *our* side unable to reconstruct the relationship; it
  cannot un-send what the contact already holds.

## Monetization

- Payments via **Razorpay**, verified **server-side**, and deliberately **decoupled from the
  messaging identity** so a billing record can never be used to de-anonymize or identify a
  messaging account. Entitlement is a token with no foreign key to any messaging account.
- The brief also asks that payment gating make sideloaded/unofficial APKs non-functional. This
  cannot be achieved client-side — on-device checks are bypassable. Real enforcement means
  server-side attestation (Play Integrity), which requires Google Play services and so cuts
  against a Tor-default, possibly-de-Googled audience while being itself a metadata channel to
  Google. Genuine tension; needs a decision at phase 2.

## Community and branding layer

- Decorative, non-functional-to-security features: rank badges (Sponsor / Warden / Founder's
  Circle tiers), a unique decorative "Seal" fingerprint code per account (derived from the
  identity public key), and a "Genesis" designation for the first 500 accounts.
- Visual identity: a burgundy/oxblood and warm bone/parchment palette, with a sealed-envelope
  logo featuring a glossy wax-seal dot. Implemented in `shared/ui/theme/` — extend that rather
  than introducing new colours ad hoc. `AegisTheme.colors.danger` is a separate role from
  Material's `error` and a deliberately different hue from the brand burgundy: `error` is for
  recoverable problems, `danger` for irreversible destructive action.
- **Groups**: UI placeholder only for now, a visible "not yet available" state, not a functional
  feature in this build phase.

## Technology stack summary

Kotlin Multiplatform, Compose Multiplatform, libsignal (`libsignal-android`; iOS route open per
D1), Ktor, SQLDelight with `ColumnAdapter` AEAD on both platforms plus SQLCipher on Android,
Argon2id, Tor v3 (client per D4, C Tor daemon server-side), Postgres, Razorpay (decoupled from
identity), Android Studio.

## Module layout

```
:shared          KMP — commonMain / androidMain / iosMain
  core/          ids, result types, clock, redaction-aware logging
  crypto/        expect KeyVault, Argon2id, Aead, SecureRandom
  protocol/      expect SignalProtocolEngine + libsignal store impls
  storage/       SQLDelight schema, ColumnAdapters, expect DriverFactory
  net/           expect TorProvider, Ktor client, relay client
  duress/        slot resolution, kill switch, decoy seeder
  ui/            Compose screens, theme, navigation
  di/            AppGraph
:wire            KMP (android/ios/jvm) — DTOs only, shared with the server
:server          Ktor JVM + Postgres — the relay
:androidApp      Android entry point
iosApp/          Xcode project (dormant until phase 4)
```

## Build order

Work through these phases in order, each should be independently demoable.

0. **Foundation** — *done*. Scaffold stripped, Android+iOS targets only, theme and branding,
   navigation skeleton across all destinations, SQLDelight verified under AGP 9.
1. **Identity and core messaging** — *in progress*. The key hierarchy (D5, D9), local storage (D3),
   the object graph (D6) and the wire contract (D7) are **built**: `crypto/` primitives, the two-slot
   `SlotVault` over a fixed-size `slots.bin`, `duress/SlotResolver`, `storage/` — the five-table
   SQLDelight schema, `EncryptedTextColumn` + `BlindIndex` adapters keyed by `DatabaseKey.columnKey`,
   the SQLCipher Android driver and the plain native iOS one — `di/` — `AppGraph` over a
   `PlatformBindings` interface, `AndroidPlatformBindings` as the only place that resolves the
   `noBackupFilesDir` paths, and `AegisApplication` owning one graph per process — and `:wire`:
   strict `WireJson`, base64 binary fields, a deliberately message-less `WireError`, and the
   registration / login / recovery / sender-certificate / ID-document DTOs. 97 passing
   `androidHostTest`s and 12 passing `:wire:jvmTest`s. The four `androidDeviceTest` suites compile but
   have **never been run** — no device was available — so the real Keystore, the real Argon2id and the
   real SQLCipher are unverified, and `AndroidPlatformBindings` is covered by nothing. No UI consumes
   the graph yet, and nothing consumes `:wire` yet. Next: libsignal E2E messaging (which brings the
   prekey and sealed-sender-envelope DTOs `:wire` deliberately left out), then registration with
   phone/ID verification and sender-certificate issuance.
2. **Encrypted relay and onion service** — Ktor relay with encrypted message storage, exposed
   via Tor v3 onion service. Razorpay verification lands here.
3. **Shield Mode on Android** — default-on routing, including registration traffic. Arti spike
   per D4.
4. **iOS parity** — the deferred D1 and D3 decisions land here: iOS libsignal, iOS Argon2id, iOS
   `ColumnAdapter` keys in the Secure Enclave, Tor on iOS.
5. **Duress password and kill switch** — decoy account, local-first wipe, secondary server-side
   deletion, and Sever.
6. **Security and compliance documentation** — an honest threat model naming real limitations
   (single-relay jurisdiction risk, network correlation risk, sealed sender's recipient-side
   visibility, iOS storage weaker than Android's per D3), plus documentation supporting a future
   third-party security audit and production launch.

## Testing

D2 removed the fast `jvm()` test path, so:

- **`androidHostTest`** (local JVM) covers everything that needs no native libraries: key
  hierarchy logic, slot resolution, login and session ownership (`AppGraph`, which is why
  `PlatformBindings` is an interface and not an `expect class`), wire serialisation, `ColumnAdapter`
  round-trips, Sever state transitions. It also carries schema validation, because SQLDelight's own
  `verifyMigrations` task cannot run on the Windows dev host — root cause in
  `shared/build.gradle.kts`, and migrations are consequently unchecked.
- **`androidDeviceTest`** covers libsignal and SQLCipher, which need Android `.so`s. Run these on a
  **physical device** — the developer attaches a phone on request. An emulator runs them but reports
  `KeyProtectionLevel.SOFTWARE`, which verifies the logic and none of the hardware claims.
- `:wire` and `:server` test as plain JVM modules.
- **iOS is build-only, permanently. Do not write or run iOS tests.** Developer instruction, and it
  matches the host: Kotlin/Native compiles iOS klibs on Windows, but linking a test binary and running
  a simulator need macOS. The iOS check is `compileKotlinIosArm64` /
  `compileKotlinIosSimulatorArm64` — which is a real check, since it is what catches shared code
  reaching for a platform API. Prefer those explicit tasks over aggregates like `build` or `check`,
  which pull in iOS test linking.
- Priority security tests: wrong password opens nothing; the duress password opens *only* the
  decoy; the kill switch leaves the real DB cryptographically unrecoverable; both login slots are
  always attempted; no plaintext reaches disk.

## Working with me on this

- I'm running this through a Claude Max 5x subscription, so default to Sonnet rather than Opus
  unless a task genuinely needs the extra capability.
- Keep this file lean over time and use `.claudeignore` for anything that doesn't need to be in
  context. Use `/clear` between unrelated work streams rather than letting context accumulate.
- **At the end of every phase — or any self-contained chunk of work — update
  [docs/PROGRESS.md](docs/PROGRESS.md) and this file's build order in the same commit as the code,
  without being asked.** I work across separate chats and `/clear` between them, so a new session
  starts with no conversation history: anything not written into the repo is lost. Plan-mode plans
  live outside version control, which is why [docs/PLAN.md](docs/PLAN.md) is mirrored in-repo.
- **Commit straight to `master`. Don't create branches.** Solo developer, linear phase plan — a
  branch per phase just adds merges with no review benefit. `master` is the only branch and should
  stay that way.
- If a decision here conflicts with something you find in the existing codebase, the codebase
  wins, tell me about the conflict rather than silently picking one.
- Don't overclaim in code comments, docs, or commit messages. This is a security product headed
  for third-party audit; a comment that promises more than the code delivers is a defect. Say
  "verified by X" only when X was actually run, and mark anything unrun as unverified.

## Still open

1. **Invite/onboarding flow** — not a phase 0/1 blocker; registration is built without invites and
   gated later. Needs an answer before phase 2 ships publicly.
2. **Sideload gating vs Play Integrity** — see Monetization. Decision needed at phase 2.
3. **Server persistence** — Postgres is settled; Exposed vs SQLDelight's Postgres dialect is a
   minor phase-2 call.
4. **A published Argon2id test vector** — `Argon2idDeviceTest` verifies determinism, input
   sensitivity and that the production cost is really paid, but checks no published vector, because
   RFC 9106 §5.3's needs secret and associated-data inputs the interface does not expose. Owed
   before the phase 6 audit. Not a decision so much as an outstanding debt.
5. **`cipher_memory_security`** — SQLCipher's pragma for locking and zeroing its own page memory is
   off and unmeasured. It matters against a seized *running* device and costs throughput. Owed a
   decision, with a measurement, before phase 6. Same category as item 4.
6. **The `passwordAuthenticator` invariant** — `:wire` sends the relay an opaque derived value, never
   the password, on the rule that the server must hold nothing the local D5 KEK can be recomputed
   from (else compromised relay + seized device = full plaintext). Built the secure way as the safe
   default since reversing it costs nothing on the wire; the derivation is unspecified until `crypto/`
   pins it. Confirm the direction, or say if you want server-side Argon2id over the raw password
   instead. Detail in `docs/PROGRESS.md` → "Open decisions".
7. **Plaintext ID document at the relay** — `IdDocumentSubmission` as modelled reaches the messaging
   server as plaintext (inside Tor) before the compliance vault encrypts it, so there is a moment the
   relay process holds a decrypted document. Client-side encryption to a compliance-vault key is the
   stronger shape and needs that vault's key management designed first — a phase-2 decision, flagged
   so it is decided rather than defaulted.
