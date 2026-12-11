> **CRITICAL INSTRUCTION: DO NOT BUILD RELEASE BUNDLES OR FULL APKs**
> **User Hardware Constraint (Ryzen 5 5500U / 8GB RAM):**
> - **DO NOT** run release bundle / APK assembly tasks (`assembleRelease`, `bundleRelease`, `assembleDebug`, etc.) unless the user explicitly requests an APK/AAB build!
> - **ONLY** run Gradle for sync and fast host unit tests (`./gradlew :shared:testAndroidHostTest` or `./gradlew :wire:jvmTest`) when verification is needed.
> - Keep CPU/RAM usage low and lightweight on the host machine.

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

- **D10 — AGPLv3 and open-source client.** `libsignal-android` is AGPLv3, so Aegis's client
  source is licensed under AGPLv3 (root `LICENSE`). Forks are legally permitted, reinforcing that
  sideload gating cannot rely on client-side checks alone (open decision #2).

- **D11 — Eradication of Phone Numbers (Ghost Network).** Phone numbers have been completely removed
  from client and server (:wire, :server, :shared, :androidApp). Account creation and login use a
  local username (`[a-zA-Z0-9.]`) and password. Communication between peers is done strictly via
  randomly generated `aegis:id`s (e.g. `aegis:a1b2c3d4e5f67890`) or QR codes.

- **D12 — Client-Side Blind Indexing (Hashed Usernames).** The server never receives or stores
  plaintext usernames. The client computes `SHA-256(username.lowercase())` and sends `usernameHash`.
  This allows cross-device account lookups for login/recovery without exposing user identities to
  server databases, breaches, or legal subpoenas.

- **D13 — Zero-Knowledge Encrypted Contact Sync.** Users sync their contact list across devices via an
  encrypted blob stored on the server (`encrypted_contacts` column). The client derives a 32-byte
  `ContactSyncKey` using HKDF from their master `DatabaseKey` and seals the JSON contact list using
  AES-256-GCM (`Aead`). The server stores an opaque BLOB. Executing an Emergency Wipe / Delete Account
  automatically deletes the contact BLOB from the server database.

- **D14 — Duress Password Server Obliteration.** To ensure that an Emergency Wipe executed from a
  Decoy Session destroys the real account on the server (despite the decoy session lacking real password
  context), the real password authenticator (`passAuth_real`) is cryptographically sealed inside the
  DECOY slot payload of `slots_<username>.bin`. Unlocking under duress retrieves `passAuth_real` in-memory,
  allowing the kill switch to authenticate with the server and execute `DELETE /account` remotely before
  wiping local files.

## Core architecture

- **Kotlin Multiplatform (KMP) + Compose Multiplatform**, one shared codebase for Android and
  iOS — and *only* those two (D2). Anything platform-specific (crypto bindings, Tor, keystore
  access) goes through a shared `expect`/`actual` interface so the app layer never touches
  platform code directly.
- **Backend**: a self-hosted Ktor server acting as the message relay.
- **Development environment**: Android Studio as the primary IDE, on Windows. iOS work requires a
  macOS host and is deferred to phase 4.

## Identity and onboarding

- Registration and login are **username/password-based** (using client-side `usernameHash = SHA256(username.lowercase())`),
  with a **one-time recovery code** issued at signup for account recovery. Phone numbers have been completely removed.
- Password hashing via **Argon2id**.
- Cross-device contact sync is supported via Zero-Knowledge Encrypted Contact Blobs (AES-256-GCM under an HKDF-derived subkey from the master DatabaseKey).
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
1. **Identity and core messaging** — *code complete; on-device demo unrun*. Built and verified
   (2026-08-30): the key hierarchy, two-slot `SlotVault`, `duress/SlotResolver`, the SQLDelight schema
   with `ColumnAdapter` AEAD + SQLCipher, `AppGraph`/`PlatformBindings`, `:wire` (strict `WireJson`,
   base64 binaries, message-less `WireError`, registration/login/recovery/sender-cert/prekey/envelope
   DTOs), the `protocol/` libsignal client, a minimal plaintext Ktor **dev relay** (`:server`, in-memory,
   curl-smoke-tested), the **net/** relay client, `AppGraph.register/login` orchestration, and the
   Register/Login screens threaded with the graph. **All five `androidDeviceTest` suites pass 36/36 on
   a physical device** (real Keystore/Argon2id/SQLCipher/libsignal two-engine round-trip). Host 143
   tests, wire 22, APK + iOS klibs + server compile. **Not yet done:** running the app on a device
   against the dev relay (the demo — the emulator base URL `10.0.2.2:8080` is in
   `AndroidPlatformBindings`), and real sender-certificate issuance (the dev relay returns a stub;
   that and Postgres/Tor land in phase 2).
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

## Token and cost discipline

**Billing is pay-per-token against Anthropic API credits.** Treat this section as a hard
constraint, not a preference.

The entire conversation is re-sent to the model on every turn, so a session's cost grows
*quadratically* in its turn count. Prompt caching cuts the coefficient roughly tenfold but does
not change that shape. The consequence worth internalising: **context size and session length
dominate the bill, not the number of tasks completed.** Two ratios hold across every price card —
output costs 5x input and 50x a cached read — and thinking tokens bill as output, which makes
extended reasoning the single most expensive setting available.

### Never put raw Gradle output in context

Build through `tools/aegis-build.sh` (or `tools/aegis-build.ps1` from the Android Studio
PowerShell terminal), never `./gradlew` directly. Full output goes to `build/last-build.log`,
which is gitignored and `.claudeignore`d; only error lines reach the terminal, **in build order**
so that "fix the first error" is meaningful.

Run the script with no arguments to see the shorthands (`host`, `wire`, `meta`, `ios`, `apk`,
`devcomp`, `device`). **The script is the source of truth for what they map to** — this file
deliberately does not repeat the mapping, so the two cannot drift apart.

To see more than the filter shows, use **Bash `grep` on the log**. The `Grep` and `Read` tools
cannot see it, because `build/` is `.claudeignore`d — so a `Grep` against it returns nothing and
that absence means nothing. Never `cat` the log, and never paste a stack trace into a message.
Each run truncates it, so extract what you need before rebuilding.

The wrapper refuses `build`, `check`, `allTests`, `iosArm64Test`, `iosSimulatorArm64Test` and the
`linkTest*` tasks. All of them link iOS test binaries, which needs a macOS host (see Testing), so
running them means paying for a long build to reach a guaranteed failure. `device` additionally
requires `AEGIS_DEVICE=1`, since it needs a physical phone attached on request.

On a synthetic 609-line test-failure log the wrapper emitted 11 lines — a 98% reduction that still
preserved the failing test name, the assertion and the test count. That figure comes from a
harness; **the wrapper has not yet been run against real Gradle output on this repo.**

### Model routing

Default to **Sonnet** and escalate deliberately. Do not default to Opus and hope to remember.

**Provider note (2026-08-25):** the API provider currently in use (AgentRouter, a third-party
relay, not Anthropic direct) exposes **only Opus** in Claude Code — Sonnet is not selectable. Until
that changes, every row below runs on Opus regardless, so the savings come entirely from the
non-model levers: `/clear` between tasks, small context, no raw Gradle logs, low thinking effort,
and one task per session. Keep the table — it applies the moment a cheaper model (Sonnet/Haiku)
becomes reachable. Also worth confirming with the provider that **prompt caching** is passed through;
without it, every turn re-sends context at full price and the quadratic cost above has no 10x relief.

| Work | Model |
|---|---|
| Key hierarchy, `Keystore(KEK(DBK))` nesting (D5, D9), Argon2id parameters | Opus |
| Slot resolution, duress and decoy paths, timing-oracle reasoning | Opus |
| Kill switch, Keystore alias lifecycle, Sever | Opus |
| libsignal store implementations, sealed sender, prekey handling | Opus |
| `EncryptedTextColumn` / `BlindIndex` **semantics** — per D3 this is iOS's *only* at-rest protection, and deterministic-index equality leakage is exactly the kind of subtlety worth Opus | Opus |
| The `passwordAuthenticator` derivation (Still open, item 6) | Opus |
| `TorProvider`, the Arti evaluation (D4), Shield-mode routing | Opus |
| Razorpay/identity decoupling and the Play Integrity tension | Opus |
| Threat model and audit-surface review (phase 6) | Opus |
| Compose screens, theme, navigation | Sonnet |
| SQLDelight `.sq` files and schema plumbing; adapter *wiring* once semantics are settled | Sonnet |
| `:wire` DTOs and serialisation | Sonnet |
| `:server` Ktor routing and Postgres plumbing — but not its key handling | Sonnet |
| Gradle, AGP and version-catalog wrangling; compile-error loops | Sonnet |
| Test scaffolding and fixtures | Sonnet |
| Doc updates (PROGRESS.md, this file) | Sonnet |

Anything not listed that touches a key, a password, an identity, or what the relay can observe:
treat it as an Opus row and escalate rather than defaulting.

Switch with `/model sonnet` and `/model opus`. Reserve high or extra reasoning effort for the
Opus rows; use low effort for mechanical work and especially for build errors, where the answer
is usually a version number rather than an insight.

Delegate compile-error loops to the **`build-fixer`** subagent (in `.claude/agents/`; set to Opus
for now since Sonnet is unavailable — its value is context isolation, not a cheaper model).
It reads logs into its own context and returns a conclusion, so the flailing never enters this
session at all.

### Session hygiene

- One phase item per session, then `/clear`. Phase 1's remaining scope — libsignal E2E messaging,
  then registration with phone/ID verification and sender-certificate issuance — is at least two
  separate sessions. Bundling them is what made phase 1 expensive the first time.
- `/clear`, not `/compact`, when switching topic. Compaction still carries the old topic forward,
  at a price.
- The prompt cache expires after about five minutes. Do not leave a large-context session idle
  mid-task; the next turn re-reads everything at full input price plus a cache write. If you are
  stopping, stop at a commit.

### Reading and searching

- `Grep` for a symbol beats `Read` on a whole file. Read a file whole only when about to rewrite
  most of it.
- Delegate broad "where is X defined" searches to a subagent rather than reading candidates into
  this context.
- Respect `.claudeignore`. Never read `build/`, `.gradle/`, `**/generated/`, or `last-build.log`.

## Working with me on this

- **Billing is pay-per-token API credits, not a subscription.** See Token and cost discipline
  above. *(This bullet previously read "Claude Max 5x subscription"; corrected 2026-08-25. If a
  Max subscription is in fact still active, Claude Code should be signed in with it rather than
  an API key — otherwise both are being paid for at once.)*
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
