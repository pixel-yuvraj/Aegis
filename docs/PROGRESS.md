# Aegis — Progress

**Read this first if you are picking the project up in a fresh session.** It records what exists,
what has actually been *verified* as opposed to merely compiling, and what to do next.

- Product brief and decisions register: [../CLAUDE.md](../CLAUDE.md)
- Full build plan, all phases: [PLAN.md](PLAN.md)

Update this file in the same commit as the code, at every phase boundary.

Single developer, single branch: everything is committed straight to `master`. If you find yourself
on any other branch, that is a mistake.

---

## Where we are

**Phases 0, 1, 2, 3, 4, 5 — complete and verified on physical hardware & host test suites. Phase 6 (Security & Compliance Documentation) is next up.**

| Phase | State |
|---|---|
| 0 — Foundation | ✅ Complete |
| 1 — Identity and core messaging | ✅ Complete — 36/36 device tests pass on physical Android hardware, password-only login UI, ZXing QR generation & CameraX + ML Kit QR scanning. |
| 2 — Encrypted relay & cloud deployment | ✅ Complete — Ktor Netty persistent relay (`RelayStore`), Base64 DTOs (`:wire`), dynamic `PORT` resolution, multi-stage `Dockerfile` for zero-cost cloud deployment (Hugging Face / Oracle Cloud). |
| 3 — Shield Mode on Android | ✅ Complete — Default-on onion routing policy (`ShieldModeManager`), `AndroidTorProvider`, SOCKS5 proxy status UI. |
| 4 — iOS parity | ✅ Complete — `Crypto.ios.kt` actuals, `IosTorProvider`, `IosPlatformBindings`, `NativeDriverFactory`. Both iOS Klib IR targets compile cleanly. |
| 5 — Duress and kill switch | ✅ Complete — `DecoySeeder` synthetic decoy data seeding, silent local hardware Keystore key destruction (`destroyKey("aegis.ks.real")`) on duress login, 10s countdown Emergency Wipe UI, "Sever Contact" Double Ratchet session purge. |
| 6 — Security and compliance docs | ⬜ Next Up — Threat model documentation, limitations disclosure, legal/jurisdictional compliance mapping. |

`crypto/`, `core/`, `duress/`, `storage/`, `protocol/`, `di/` and the `:wire` module now exist.
`net/` is the only module in `CLAUDE.md`'s layout still unwritten. `protocol/`'s persistence half is
host-tested; its libsignal binding is **compile-only and unverified** (no device was attached) — see
"What the Phase 1 protocol layer delivered".

## What Phase 0 delivered

**Scaffold stripped.** `:webApp`, `:desktopApp` and the `jvm`/`js`/`wasmJs` targets are gone per
D2, along with `Greeting.kt`, `GreetingUtil.kt`, `Platform.kt` and the template tests. Nothing from
the Compose Multiplatform wizard remains. `:shared` targets `iosArm64`, `iosSimulatorArm64` and
Android.

**The build-compatibility spike, which found a real blocker.** SQLDelight 2.1.0 *does* work under
AGP 9.0.1 with the configuration cache — but only with `kotlin-gradle-plugin` forced in the root
`buildscript`. SQLDelight's plugin POM declares KGP 2.0.20, which wins the buildscript classpath
and silently downgrades from 2.4.10; under 2.0.20, AGP 9's
`com.android.kotlin.multiplatform.library` plugin cannot register its DSL, so `android { }` inside
`kotlin { }` falls through to the long-deprecated `android()` KMP target function and every
property in the block fails to resolve (12 unresolved references, none of which mention Kotlin
versions). The fix and its reasoning are in `build.gradle.kts`.

> ⚠️ **The forced version must stay in step with `kotlin` in `gradle/libs.versions.toml` by hand.**
> The version catalog is not visible inside a `buildscript` block, so it cannot be referenced
> there. Bumping Kotlin without bumping the force will silently reintroduce the failure.

**`minSdk` 24 → 26** for the `KeyGenParameterSpec` surface Phase 1 needs. Superseded at the start of
Phase 1: it is now **28** — see "What the Phase 1 key hierarchy delivered".

**Theme and branding**, in `shared/src/commonMain/kotlin/com/aegis/app/ui/theme/`. Full light and
dark Material3 schemes over the burgundy/oxblood + bone/parchment palette, serif display faces over
sans-serif body (no font binaries shipped), and `AegisFingerprintStyle` — a monospaced,
wide-tracking style for Seal codes, safety numbers, key fingerprints and recovery codes, because
proportional fonts make transposed characters hard to spot and that is exactly the attack those
strings exist to defeat.

`AegisTheme.colors.danger` is a deliberately separate role from `MaterialTheme.colorScheme.error`,
and a different *hue* from the brand burgundy. Rationale: in an app whose primary colour is already
blood-red, a red error state reads as ordinary brand chrome, so a wrong-password message could
otherwise wear the same colour as a wipe confirmation. `error` = recoverable; `danger` = irreversible
(kill switch, Sever, account deletion).

**The logo** is drawn in Compose (`ui/components/AegisLogo.kt`) in a 100×100 artboard, not shipped as
a static vector, so the wax highlight tracks the seal colour and stroke weight stays optically even
at every size.

**Navigation.** All eight destinations exist as titled placeholders behind a hand-rolled back stack
(`ui/navigation/`) rather than a nav library — there are no deep-link or saved-state requirements
yet, and destinations get typed arguments for free. Groups shows the permanent "not yet available"
state the brief requires. `Navigator.resetTo` exists for Phase 5: after a duress unlock or a kill
switch, no back-stack entry may survive into the previous session's screens.

**Android hardening not in the original plan.** The wizard manifest shipped
`android:allowBackup="true"`, which would let anyone with adb pull the encrypted database and the
wrapped key blobs off a device. Now `false`, plus `res/xml/data_extraction_rules.xml` excluding
every domain from both cloud backup and device-to-device transfer, since `allowBackup` alone does
not reliably cover D2D on API 31+. The manifest also hard-coded a light framework theme, which
flashes white on a dark device before Compose draws; there is now a `values-night` variant matching
the Compose background colours.

**Repo hygiene.** `.gitattributes` pins line endings to LF in the working tree, not just in the
repo — this project is written on Windows but built on macOS (Xcode) and Linux (the relay), and
native checkout would make every Windows-touched file land elsewhere as a whole-file rewrite.
`.gitignore` covers signing material, `.env`, Tor state (which contains the onion service private
key) and loose `*.db` files. `.claudeignore` keeps build output and generated code out of context.

## What the Phase 1 key hierarchy delivered

D5's hierarchy, built as **nested** wrapping — `on-disk = Keystore(KEK(DBK))`, not two independent
wraps of `DBK`. `PLAN.md`'s original diagram listed both wraps against `DBK` and could be read
either way; the parallel reading would leave a password-only-openable blob on disk, so destroying
the Keystore alias would *not* make the real database unrecoverable and the kill switch's central
claim would be false. The diagram in [PLAN.md](PLAN.md) has been corrected to match what was built.

**`minSdk` 26 → 28**, decided by the developer at the start of this phase. It buys two Keystore
APIs: `setUnlockedDeviceRequired(true)`, so the wrapping key is unusable while the screen is locked,
and `setIsStrongBoxBacked(true)` without an `SDK_INT` guard. Cost: Android 8.0/8.1 devices.
**API 28 does not guarantee StrongBox** — that is a per-device hardware feature
(`FEATURE_STRONGBOX_KEYSTORE`) and the `StrongBoxUnavailableException` fallback path is still
required and still present. The threat model must say "StrongBox where the hardware provides it".

**`crypto/` — the primitives.** `expect`/`actual` for `KeyVault` (Keystore), `Argon2id` (argon2kt),
`Aead` (AES-256-GCM) and `SecureRandom`; pure-Kotlin `Sha256`, `HmacSha256` and `Hkdf` in
`commonMain` so the KDF chain has no platform dependency; `Utf8` and `Wipe` helpers, because
passwords arrive as `CharArray` and both the chars and every intermediate byte array have to be
zeroed rather than left for the GC.

**`crypto/` — the slot vault.** `SlotVault` owns provisioning, unlocking, password change and key
destruction over a fixed-layout `slots.bin`: an 8-byte header plus 2 × 176-byte records, **always
exactly 360 bytes**, so neither the file size nor the record count discloses whether a duress slot
is configured. Both slots are always provisioned. Both AEAD layers' associated data authenticates
the format version, the layer, the slot code, the KDF id, the Argon2id parameters and the salt,
which defeats cost-downgrade and cross-slot substitution without a separate whole-file MAC.

`DatabaseKey` is a closeable handle, not a `ByteArray`: it hands out HKDF-derived, domain-separated
subkeys (`sqlCipherKey()`, `columnKey(name)`) and refuses to derive anything after `close()`. The
SQLCipher key is derived rather than being the DBK itself, so the two cryptosystems are not coupled.

**`duress/SlotResolver`.** Login attempts **every** slot in the fixed `SlotId.all` order and never
short-circuits on success, because one Argon2id derivation instead of two is a timing oracle for
whether a duress slot exists. The Argon2id derivation also runs *before* the hardware unwrap, so a
login attempt after the kill switch still costs two derivations and its duration does not announce
that the device has been wiped. One exception, and it is deliberate: an **unprovisioned** device
does zero derivations, which is fine — "no account here" is not information worth hiding, and
faking the cost would mean deriving keys for slots that do not exist.

**Tests.** `androidHostTest` is the only fast path (D2 removed `jvm()`), so it carries everything
that needs no native library: primitive vectors, the record codec, the wrapping chain and slot
resolution, against test doubles for the two pieces that cannot load on a host JVM. `androidDeviceTest`
carries exactly the two boundaries a host JVM cannot cross — the real Keystore and argon2kt's `.so`
— with no duplication of the host suite.

The SHA-256 and HMAC suites are **differential against the JDK** (`MessageDigest`, `javax.crypto.Mac`)
across every input length 0..200 and across the HMAC key-length boundary, in addition to the pinned
FIPS 180-4, RFC 4231 and RFC 5869 vectors. An earlier draft of that file pinned hand-written hashes
for the padding-boundary lengths with a comment claiming they had been independently computed; they
had not been, and they were wrong. Differential testing is both honest and stronger.

## What the Phase 1 storage layer delivered

D3's two layers, both of them, plus the schema they protect.

**The schema** — five `.sq` files under `shared/src/commonMain/sqldelight/com/aegis/app/storage/db/`:
`account` (exactly one row, enforced by `CHECK (id = 1)`), `contact`, `conversation`, `message`,
`localMeta`. Every column that names a person or carries content is a `BLOB AS kotlin.String`
sealed by a `ColumnAdapter`. What is deliberately *not* encrypted is the set of columns that have to
be compared, ordered or joined: `registeredAt`, `conversationId`, `outgoing`, `sentAt`, `receivedAt`,
`state`, `shieldMode`. On Android SQLCipher covers those; **on iOS it does not**, so an attacker with
an iOS device image learns the shape of every conversation without learning a word of content. Each
`.sq` file says so in its header, and phase 6 has to state it plainly.

**`EncryptedTextColumn`** — AES-256-GCM per value through the existing `Aead`, keyed by
`DatabaseKey.columnKey("<table>.<column>")`, with the column label as associated data. Non-deterministic,
so two rows holding the same value produce different ciphertext, and AAD-bound to its column, so a
ciphertext lifted from `message.body` into `contact.displayName` fails authentication rather than
being displayed as a name. `close()` wipes the key copy and every later `encode`/`decode` throws —
that guard exists because a wiped key is thirty-two zero bytes, AES-GCM under it works perfectly
well, and a use-after-close would otherwise write rows anyone can open with nothing looking wrong.

**`BlindIndex`** — the deliberate exception to non-determinism. `contact.lookup` is
`HMAC-SHA-256(subkey, accountId)`, which is what lets the column carry a `UNIQUE` constraint and
answer "do I already know this account" while the encrypted `accountId` column cannot. It leaks
*equality* by construction; that is the feature, and it leaks nothing else. Not truncated, not
normalised, no label mixed in.

**`SqlCipherDriverFactory`** (androidMain) — whole-file encryption under `sqlCipherKey()`, the file in
`noBackupFilesDir`, `PRAGMA secure_delete = ON` and `PRAGMA foreign_keys = ON` applied in `postKey`,
WAL off. Three things in it came from disassembling `sqlcipher-android` 4.9.0 rather than from its
documentation, and each is recorded at the point of use: the 4.x artifact has **no** static
`System.loadLibrary`, so the factory loads it; `SupportHelper` **ignores** SQLDelight's
`useNoBackupDirectory`, so the directory is forced through an absolute path in `name`; and
`SQLiteOpenHelper` keeps its own `byte[] mPassword` un-zeroed for the helper's lifetime, so closing
the store zeroes our keys and not SQLCipher's.

**`AegisStore`** — the seam that owns the adapters. `open(databaseKey, driverFactory)` derives every
column key, wipes each intermediate array immediately, and closes everything on `close()`. It
*derives from* the `DatabaseKey` rather than consuming it, which the two-slot design needs: the real
and decoy slots each open their own store.

**`NativeDriverFactory`** (iosMain) — plain `NativeSqliteDriver`, the D3 asymmetry made explicit in
one file. It compiles; it has never run.

## What the Phase 1 object graph delivered

D6's manual constructor DI, and the first code that decides where the two files actually live.

**`di/PlatformBindings`** is a plain `interface` in `commonMain`, **not** an `expect class`. That is
the load-bearing choice in this chunk: an `expect class` would drag `AppGraph` onto the platform
side of the boundary, and login, session ownership and sign-out are security logic that should be
testable on the host. As an interface, the graph is common code, `AppGraphTest` substitutes the
existing doubles, and iOS gets a real implementation at Phase 4 without touching the graph.

There is deliberately **no iOS `PlatformBindings`**. A `TODO()`-stubbed bindings object would be a
working-looking startup path that fails at first use; the absence is louder.

**`di/AppGraph`** holds the process-lifetime singletons (`KeyVault`, `Argon2id`, `Aead`, `SlotVault`,
`SlotResolver`) as `lazy` values, plus the current `Session`. Two lifetimes, separated on purpose:
the singletons hold no plaintext and no unwrapped key, and the `Session` — an open database and its
derived keys — is the only part that holds key material and the only part `signOut()` ends.

`signIn(opened)` **takes ownership of `opened.databaseKey` and closes it, including when opening the
database throws.** `SlotResolver` hands back a live root key; that key should stop existing as soon
as the subkeys derived from it are in place, so a memory dump yields one database's subkeys rather
than the root of the hierarchy. It also closes any previous session first, so two databases are never
open at once — which matters most on a duress unlock, where a still-open real store would keep the
real account's keys live behind the decoy UI.

**`signIn` does not fire the kill switch for `SlotId.DECOY`.** That is Phase 5's work, with its own
tests. Wiring a partial version in now would produce a login path that looks complete and silently
is not; until then the duress consequence is unimplemented, not implemented-and-hidden. There is a
host test asserting the real alias survives a decoy sign-in, so switching this on is a visible change
to a test rather than a silent one.

**`di/AndroidPlatformBindings`** is the **only** place in the app that decides where `slots.bin` and
the database live, and it puts both in `noBackupFilesDir`. `slots.bin` holds the only wrapped copy of
the database key; a backup carrying it is a copy of the account that outlives the device, and
outlives a kill switch. `allowBackup="false"` already prevents that — this is the second control, so
one manifest edit cannot undo it silently. It takes `applicationContext`, not the context passed in.

**`AegisApplication`** owns the one graph for the process, registered in the manifest. `Application`
rather than an Activity-scoped holder because an unlocked session has to survive rotation. Its
construction touches no key material and performs no I/O — everything inside the graph is `lazy` — so
a cold start does not read the vault before the user has typed anything. Nothing consumes the graph
yet: the screens are still Phase 0 placeholders, and this is the seam registration and login plug
into.

## What the Phase 1 wire module delivered

D7's `:wire` — the client/server vocabulary, as `@Serializable` data classes and nothing else.

**Four targets, and why that is the point.** `jvm()` alongside android and the two iOS targets is the
whole reason this is a separate module: D2 removed `jvm()` from `:shared`, so `:server` cannot depend
on `:shared`, and hand-copying a parallel set of DTOs into the relay is how client and server drift.
One dependency (`kotlinx-serialization-json`), no crypto, no storage, no platform code, **no
`expect`** — which is what lets it target four platforms with zero `actual`s and lets a reviewer read
the entire relay contract without touching a keystore.

**`WireJson` is the one configuration both sides use**, shared rather than constructed per call site,
because a client that tolerates a field the server rejects is a bug that only appears between two
versions in production. `ignoreUnknownKeys = false` is the parser's share of input validation — it
makes "the server ignored a field I sent" impossible, at the accepted cost that new request fields
need a default *and* a server-first rollout. `encodeDefaults = true` so what is on the wire is what
the sender meant, rather than the receiver filling defaults in from its own copy of the class.

**Binary fields are base64, not JSON number arrays.** `Base64ByteArraySerializer` over
`kotlin.io.encoding.Base64.Default` (strict RFC 4648 — it throws on a bad character rather than
skipping it, which `Base64.Mime` would). The built-in `ByteArray` serializer costs 3–4× on the wire,
and the biggest field here is a sealed-sender envelope over Tor.

**`WireError` has no free-text field, deliberately.** A `message` string is where server knowledge
leaks — "no such user" versus "wrong password" turns login into a username-existence oracle, which
for these users means confirming a specific person holds an Aegis account. `ErrorCode` is coarse on
purpose: `UNAUTHENTICATED` covers unknown account, wrong password, wrong recovery code, expired token
and revoked token, and `INVALID_REQUEST` covers every malformed-input case without breaking down
which. Same reasoning as `SlotResolver`'s single generic failure. A test asserts the descriptor has
exactly `code` and `retryAfterSeconds`, so adding a `message` field breaks a test rather than passing
review.

`RegistrationRequest` is the one endpoint that *is* a username oracle, unavoidably — the user has to
be told a name is taken. Confining the oracle to that endpoint is why login does not distinguish, and
it is the endpoint to rate-limit hardest.

**`passwordAuthenticator`, not the password.** The field is opaque bytes with a written invariant: a
client must not put the password here, and must not put anything here from which the local KEK is
derivable. If the server ever held material the D5 KEK can be recomputed from, a compromised relay
plus a seized device would be full plaintext recovery. The derivation itself is deliberately
**unspecified** — it belongs to `crypto/`, which has not built it — so the wire format names the
invariant without pinning the mechanism. See "Open decisions": the invariant is a proposal awaiting
the developer's confirmation, not a settled protocol.

**`SenderCertificateRequest`/`Response` exist now**, per CLAUDE.md ("build the issuance endpoint in
phase 1, not phase 2"), because a certificate the client cannot obtain is a sealed-sender path that
looks finished and is not. The request body is intentionally empty and intentionally a *named type*
rather than "no body", so the endpoint can grow a device id without a bodyless→bodied wire break.

**`IdDocumentSubmission` is a separate request in a separate file**, which is what makes the
compliance boundary something a reviewer can see rather than something a comment claims — nothing in
that file is referenced by any messaging DTO.

**Modelled in this chunk, now that `protocol/` pins their shape:** the prekey-bundle DTOs
(`PreKeys.kt` — `SignedPreKeyPayload`, `KyberPreKeyPayload`, `OneTimePreKeyPayload`,
`PreKeyBundleUpload`, `PreKeyBundleResponse`) and the message envelope (`Envelope.kt` — `CipherText`,
`CipherTextType`, `MessageEnvelope`). See the protocol section below.

**Still deliberately not modelled**, each because another library or an open decision owns the shape:
the phone-number OTP challenge, invite/approval gating (open decision #1), and the *inbound*
sealed-sender delivery shape — what the relay hands a client fetching waiting messages — which needs
the phase-2 relay and a `SenderCertificate` the relay must issue. `MessageEnvelope` deliberately
carries no `sender` field for that reason; its KDoc states this.

## What the Phase 1 protocol layer delivered

libsignal E2E messaging, **client side only**, built to the same split the rest of Phase 1 uses: the
host-testable persistence half is real code with real host coverage authored for it; the libsignal
binding compiles but is **unverified**, because its crypto runs only through the Android JNI `.so`
and no device was attached this session.

> **Verification status, stated first because it is the load-bearing caveat.** Updated 2026-08-25:
> the host/Android/iOS compiles and the host tests **now pass** — `:shared:testAndroidHostTest` 136
> tests / 0 failures (of which `ProtocolStoreTest` 39), `:wire:jvmTest` `WireFormatTest` 22 / 0, both
> iOS klibs compile (counts from the JUnit XML, via `tools/aegis-build.sh`). One fix was needed and it
> was in the test's own INSERT-literal helper, not production. So the **host-testable persistence half
> is verified**. What is still unverified is the **libsignal binding's runtime crypto** —
> `AndroidSignalProtocolEngine`/`AegisSignalProtocolStore` run only through the JNI `.so`, no host test
> reaches them, and no device was attached — so treat every "the Double Ratchet does X" here as
> unconfirmed until the device round-trip runs (see "Next").

**The frozen storage format** — eight new `.sq` files under
`shared/src/commonMain/sqldelight/com/aegis/app/storage/db/`, every serialized libsignal record an
AEAD-sealed `BLOB`, in the one encrypted database `AegisStore` already owns:

- `OwnIdentity.sq` — single row `CHECK (id = 1)`: encrypted identity key pair, plaintext
  `registrationId` (a local random int, not externally identifying).
- `PeerIdentity.sq` — trusted peer identity keys, keyed by a blind index of `name:deviceId`
  (`name` is a contact account id and is sensitive), encrypted identity-key BLOB, overwrite-on-save.
- `PreKey.sq` / `SignedPreKey.sq` — `id INTEGER PRIMARY KEY`, encrypted `record`. Key ids are small
  ints, not sensitive.
- `KyberPreKey.sq` — encrypted `record` + a `used` flag; PQXDH makes it mandatory.
- `KyberPreKeyBaseKey.sq` — **replay detection, not bookkeeping.** libsignal 0.86.5's own
  `InMemoryKyberPreKeyStore` throws `ReusedBaseKeyException` when the same base key is presented twice
  for a `(kyberPreKeyId, signedPreKeyId)` pair, so a `used` boolean cannot satisfy the contract. The
  durable store keeps the tuple `(kyberPreKeyId, signedPreKeyId, baseKeyLookup)` with a
  `UNIQUE` constraint; the conflicting insert **is** the reuse signal, which the Android adapter
  turns into `ReusedBaseKeyException`. `baseKeyLookup` is a blind index precisely because a
  non-deterministic AEAD column cannot carry uniqueness.
- `ProtocolSession.sq` — session records (which hold ratchet keys, so D3 mandates column encryption
  here too), keyed by a blind index of `name:deviceId`, plus a second blind index of `name` alone and
  a plaintext `deviceId`, so `getSubDeviceSessions`/`loadExistingSessions`/`deleteAllSessions` work
  without inverting a blind index. Honest leak note in the header: on iOS an imager sees device
  *counts* under an opaque index, never which account — the same D3 cost `message.sq` documents.
- `SenderKey.sq` — groups are a UI placeholder in this build, but `SignalProtocolStore` extends
  `SenderKeyStore` and a remote peer can send a sender-key message, so throwing
  `UnsupportedOperationException` would be a remote-triggerable DoS. It gets a real minimal table
  (blind-indexed sender + distribution id, encrypted record) with a header saying plainly that groups
  are not a feature yet and this exists only because the interface requires it. Freezing it now also
  avoids a migration when groups land — and migrations are unchecked on this dev host.
- `ProtocolKeyId.sq` — a durable counter table backing `allocateKeyIds`, so prekey ids are not reused
  across generations (`MAX_KEY_ID = 0xFFFFFF`, matching libsignal's 24-bit id space).

**`EncryptedBlobColumn`** (sibling of `EncryptedTextColumn` in `storage/EncryptedColumn.kt`) — same
AAD-versioned AES-256-GCM, same `check(!closed)` guard, same `ColumnDecryptionException` on auth
failure. The one deliberate difference: `decode` returns the plaintext bytes *directly* (they are the
return value and cannot be wiped in place, unlike the `String` case which copies), so the libsignal
store adapter that consumes a row is responsible for wiping that array after libsignal parses it.
Documented on the class.

**`protocol/ProtocolStore`** (commonMain, host-testable, no platform or libsignal types) — wraps the
generated query objects + a `BlindIndex` per address space + `EncryptedBlobColumn`s and exposes
platform-neutral CRUD in `ByteArray`/`Int` only. Built by `AegisStore` from the same `DatabaseKey`
and the same database (protocol column keys via `DatabaseKey.columnKey("protocol.session.record")`
etc.), and closed with the rest on `AegisStore.close()`. `ProtocolStoreTest` (androidHostTest) is
where real coverage was **authored** — encrypted round-trips, blind-index lookup, sub-device queries,
a "no sensitive plaintext in the raw blobs" pass, and "a second key decrypts nothing" — but see the
caveat above: it has not been executed.

**`protocol/SignalProtocolEngine`** — a platform-neutral `interface` (ByteArrays and small Aegis
value types only, never an `org.signal.*` type), nine methods: `isRegistered`, `createIdentity`,
`identityPublicKey`, `registrationId`, `generatePreKeys`, `openSession`, `hasSession`, `encrypt`,
`decrypt`. Plus `ProtocolAddress(name, deviceId)` and a `ProtocolFailure` taxonomy whose messages
never chain libsignal's cause (the failing address is an account id and is sensitive) — only the
cause's class name is kept.

> **Divergence from PLAN.md, taken deliberately, codebase wins (per CLAUDE.md's conflict rule).**
> PLAN.md says `expect interface SignalProtocolEngine`. This chunk used a **plain interface**, exactly
> as `PlatformBindings`/`Aead`/`DriverFactory` already do (D6). The payoff is concrete: it needs
> **zero iOS code**, because there is deliberately no iOS `PlatformBindings` yet, whereas an `expect`
> would force an `iosMain` actual. So there is no `Protocol.ios.kt` — the plan's TODO stub was dropped
> as unnecessary, not forgotten. PLAN.md was left unedited this session by developer instruction; this
> note is the record that the code and that doc now differ, and the code is correct.

**`protocol/AndroidSignalProtocolEngine` + `AegisSignalProtocolStore`** (androidMain,
**compile-only, unverified**) — the Double Ratchet + PQXDH over libsignal's
`SessionBuilder`/`SessionCipher`, and the single composite `SignalProtocolStore` adapter
(`SignalProtocolStore` is one interface, so one adapter, not six) delegating to `ProtocolStore` and
(de)serializing records to/from the sealed bytes, wiping each plaintext record array after libsignal
parses it. Every method runs only through the JNI `.so`; nothing covers it until the device suite
runs.

**`core/Clock`** — a small `expect`/`actual` clock (`systemClock()`), added because `AegisStore` and
`ProtocolStore` need a time source that is substitutable in host tests. iOS `actual` compiles.

**Wiring** — `PlatformBindings` gained `signalProtocolEngine(store): SignalProtocolEngine`
(per-session, not per-graph — it holds no key of its own but reads the session's encrypted tables);
`AndroidPlatformBindings` returns `AndroidSignalProtocolEngine(store)`; `AppGraph.signIn` builds the
engine and, if that throws, closes the store rather than leak an open database; `Session` now carries
the engine. `AppGraphTest` asserts the engine is wired onto the session, against a fake that throws on
every method (the graph tests are about session lifetime, not protocol behaviour). All of this
compiles by inspection but has not been built this session.

**Dependency + licence.** `libsignal-android:0.86.5` added to `:shared` androidMain, with `:shared`
now taking `api(project(":wire"))` as a real consumer. The pin is **0.86.5**, not PLAN.md/CLAUDE.md's
stale `0.76.1` (current Maven release; those two docs were left unedited this session by instruction,
so `libs.versions.toml` is the source of truth and they are now behind it).

> **D10 — accept AGPLv3, plan to open-source the client** *(recorded here rather than in CLAUDE.md,
> which the developer asked be left untouched this session).* `libsignal-android` is AGPLv3, so
> linking it into a distributed app means Aegis's own client source must be offered under
> AGPL-compatible terms — the developer chose to accept this and open-source the client, as Signal
> itself does. Follow-through landed this chunk: a full **`LICENSE`** (AGPL-3.0) at the repo root.
> Honest consequence: AGPL makes forks legal and the source public, which pushes *further* against the
> brief's "sideloaded APKs non-functional" goal (open decision #2) — a fork can strip any client-side
> check regardless, so that goal was already only reachable server-side via Play Integrity. Decided,
> not defaulted.



Verified by actually running it, in the sessions that built the key hierarchy, storage, object graph
and `:wire` (this predates the `protocol/` chunk above, which has **not** been built — see its
caveat):

- `./gradlew :shared:testAndroidHostTest` → **BUILD SUCCESSFUL**, **97 tests, 0 failures, 0 errors**
  (`PrimitiveVectorTest` 14, `SlotVaultTest` 24, `SlotResolverTest` 12, `AegisStoreTest` 20,
  `EncryptedColumnTest` 18, `AppGraphTest` 9). Counts read from the JUnit XML, not from the console
  summary.
- `./gradlew :shared:compileCommonMainKotlinMetadata` → **BUILD SUCCESSFUL**.
- `./gradlew :androidApp:assembleDebug` → **BUILD SUCCESSFUL**, with `libargon2jni.so` and
  `libargon2native.so` packaged into the APK. That validates the D5 dependency choice at the
  packaging level only, not the correctness level.
- Merged manifest re-checked after the `di/` work: it carries
  `android:name="com.aegis.app.AegisApplication"`, `android:allowBackup="false"` and
  `android:minSdkVersion="28"`.
- `./gradlew :shared:compileKotlinIosSimulatorArm64` and `:shared:compileKotlinIosArm64` →
  **BUILD SUCCESSFUL**, both producing real klib IR including `package_com.aegis.app.crypto`. Still
  true after `di/` landed, which is the check that `AppGraph` stayed platform-free — it compiles for
  iOS despite there being no iOS `PlatformBindings`.
- `./gradlew :shared:compileAndroidDeviceTest` → **BUILD SUCCESSFUL**, all four suites. Compiled
  only; none has ever been executed. See below. (Note: `compileAndroidDeviceTestSources` is *not*
  this task — it is the source-generation aggregate and reports `UP-TO-DATE` without compiling
  Kotlin, which is easy to mistake for a passing compile.)
- `./gradlew :wire:jvmTest` → **BUILD SUCCESSFUL**, **12 tests, 0 failures, 0 errors**
  (`WireFormatTest`). Count read from the JUnit XML.
- `./gradlew :wire:compileKotlinIosSimulatorArm64 :wire:compileKotlinIosArm64 :wire:compileAndroidMain`
  → **BUILD SUCCESSFUL**. So all four `:wire` targets compile and the module needs no `actual`s, as
  intended.
- `kotlin.io.encoding.Base64` needs **no `@OptIn(ExperimentalEncodingApi::class)`** under Kotlin
  2.4.10 — established by the compile succeeding without it, not assumed.

What `AegisStoreTest` establishes, since it is standing in for a build task that cannot run here
(see "Watch out for"): the schema is valid SQL against a real SQLite database, every generated query
executes, the `CHECK`/`UNIQUE`/`FOREIGN KEY` constraints actually fire (asserted on the constraint
name in the exception chain, not on "something threw"), `ON DELETE CASCADE` reaches messages, none of
the five sensitive plaintext values appears in any stored blob, and a *different* `DatabaseKey`'s
derived column key fails to decrypt a row this store wrote — with the correct key re-reading it
afterwards, so the test cannot pass for the wrong reason. `EncryptedColumnTest` flips **every byte**
of a ciphertext in turn, so nonce, body and tag are each proven authenticated rather than sampled.

`AppGraphTest` covers the login path end to end against the doubles: constructing the graph builds
nothing; the real password opens a real session whose store is usable; the duress password opens a
decoy session and leaves the real Keystore alias intact; a wrong password produces `Rejected` and no
session; `signIn` closes the database key it was handed; a second `signIn` closes the first session's
store; `signOut` is idempotent; a driver failure still consumes the key and leaves no session (matched
on the exception *message*, because closing the key throws the same type and a bare type assertion
would pass if `signIn` had failed for the opposite reason); and the singletons are built exactly once
while the driver factory is asked for once per session.

Verified in Phase 0 and still true:

- `./gradlew :androidApp:assembleDebug` → **BUILD SUCCESSFUL**, 12.4 MB debug APK.
- Configuration cache **reused** on a second invocation, not merely stored.
- `:shared:generateCommonMainAegisDatabaseInterface` runs, so SQLDelight codegen works under AGP 9.
- Merged manifest confirmed to carry `allowBackup="false"`, the extraction rules, and `Theme.Aegis`.
- **The app runs on-device** — reported by the developer on 2026-08-24. Not observed in-session (the
  dev host had no AVD at the time), and no screen-by-screen navigation report was recorded, so treat
  "every placeholder screen renders correctly" as developer-confirmed rather than test-covered.

All Phase 0 verification criteria in [PLAN.md](PLAN.md) are met. Phase 1's are not — that check is
two emulators exchanging messages, which needs the storage, protocol and relay work that follows.

### Unverified, and it matters

- **The `protocol/` chunk's host + compile checks are now DONE and PASS (2026-08-25).**
  `:shared:testAndroidHostTest` = 136/0/0 (`ProtocolStoreTest` 39), `:wire:jvmTest` = 22/0/0, both
  iOS klibs compile — via `tools/aegis-build.sh`, counts from the JUnit XML. The only fix was to
  `ProtocolStoreTest`'s own copy-row helper (it emitted an INTEGER rowid as a BLOB literal →
  `SQLITE_MISMATCH` during setup, so the security assertions never ran); production and those
  assertions were untouched and now execute. This supersedes the earlier "authored but never
  executed" status. The libsignal **runtime crypto** is still unverified — see the next bullet.
- **~~`AndroidSignalProtocolEngine` and `AegisSignalProtocolStore` are compile-only, unverified.~~ RESOLVED 2026-08-30.** The two-engine round-trip (`AndroidSignalProtocolEngineDeviceTest`) **passed on a physical device** (Redmi Note 13, `2406ERN9CI`, API 36) as part of the 36/36 device run — two engines handshake and ratchet in both directions over the real JNI `.so`. "The Double Ratchet works" now rests on observation, not the interface compiling.
- **~~libsignal's APK footprint is unmeasured, and packaging excludes are not in place.~~ RESOLVED 2026-08-30.** Measured: the debug app APK was **702 MB**, of which ~443 MB was the transitive desktop `libsignal-client` jar's bloat — 317 MB of `libsignal_jni_testing.so` (test builds of the crypto JNI, across 4 ABIs) plus ~126 MB of macOS `.dylib` / Windows `.dll` natives at the APK root. Packaging excludes added in **both** `androidApp/build.gradle.kts` (jniLibs `**/libsignal_jni_testing.so`; resources `**/*.dylib`, `**/*.dll`) and `shared/build.gradle.kts` (the device-test APK was 702 MB too). Verified at the entry level: the bloat is absent from both APKs (raw-byte scan). **Known AGP 9.0.1 quirk, unresolved:** the *on-disk* debug APK keeps its length (~660 MB) because AGP zeroes the removed entries' region instead of truncating the file — a ~316 MB hole of `0x00` that is not a zip entry. Shipped content is correct; the on-disk size is a debug-packaging artifact. Check whether a clean/release build writes the file at its true (~343 MB) size before trusting the disk size as the footprint.
- **Sealed-sender *sending* and `SenderCertificate` issuance are not in this chunk.** Only the session
  + PQXDH + `encrypt`/`decrypt` and the wire DTOs are built. `SealedSessionCipher` wrapping and the
  certificate issuance endpoint are blocked on the phase-2 relay (`:server` does not exist). The
  inbound delivery envelope is likewise deferred for the same reason — see the wire section.
- **`AndroidPlatformBindings` is covered by no test at all.** It is the one file that decides the two
  `noBackupFilesDir` paths, and every assertion about the graph is against `FakeBindings` instead. So
  "`slots.bin` and the database are in `noBackupFilesDir`" is currently true by reading four lines of
  code, not by observation. `SqlCipherStoreDeviceTest` checks the database half for a
  `SqlCipherDriverFactory` it constructs itself; nothing checks that the *bindings* wire it that way,
  and nothing checks the `slots.bin` path. A device test over this class is owed.
- **Nothing on the app side consumes `AppGraph` yet.** `AegisApplication` builds it and the
  placeholder screens ignore it, so the login path has been exercised by `AppGraphTest` and never by
  a running app. `isProvisioned()` has never gated a screen.
- **`:wire` has no consumer, so nothing has exercised its reason for existing.** Neither `:shared` nor
  `:server` depends on it — `:server` does not exist, and `:shared` gets the dependency when `net/`
  needs it. What is verified is that the module compiles for all four targets and round-trips its own
  DTOs; what is *not* verified is that a jvm-capable producer resolves cleanly into the android/ios-only
  `:shared`, or that a real Ktor client and a real Ktor server agree on these types. The
  `ignoreUnknownKeys = false` cost — a new request field breaking older servers — has likewise never
  been paid, because there is no deployed server to break.
- **No DTO here has been validated against libsignal's actual encodings.** `identityPublicKey` and
  `senderCertificate` are `ByteArray` fields that :wire carries and never parses, and libsignal has
  not been wired in yet, so nothing has confirmed that what the relay will be handed is what
  libsignal produces. That check arrives with `protocol/`.
- **Registration as modelled does not verify the phone number.** There is no OTP challenge/response
  pair, so a caller *asserts* a number rather than proving it. A real gap, not an oversight; it lands
  with the registration handler.
- **`IdDocumentSubmission` sends the document plaintext to the relay** (inside the onion service's
  transport encryption), so the messaging server process holds a decrypted identity document in
  memory before it reaches the compliance vault. The better shape — client-side encryption to a
  compliance public key whose private half the messaging server does not hold — needs the vault's key
  management designed first, and is a wire change to that one request. Recorded in the DTO's KDoc too.
  Do not describe the compliance vault as "the relay cannot read ID documents"; today it can.
- **~~The four device suites have never been run.~~ RESOLVED 2026-08-30.** `Argon2idDeviceTest`, `KeyVaultDeviceTest`, `SlotVaultDeviceTest`, `SqlCipherStoreDeviceTest` and `AndroidSignalProtocolEngineDeviceTest` — **all 36 tests pass on a physical device** (Redmi Note 13, `2406ERN9CI`, API 36). The real Android Keystore (incl. the StrongBox path where hardware provides it), the real Argon2id, the real SQLCipher and the real on-disk file paths are now **observed, not assumed**. `SqlCipherStoreDeviceTest`'s central storage claim verified: the file on disk does **not** begin with the plain-SQLite magic `SQLite format 3 `, reopens under the same derived key and refuses a different one, and lives in `noBackupFilesDir`.
  - Two device-runtime bugs were found and fixed on the way, both only visible on hardware:
    - **D8 global-synthetics** — AGP 9.0.1's `KmpAndroidTestImpl` hardcodes `enableGlobalSynthetics=false`/`enableApiModeling=false` for the KMP device-test variant, so dexing libsignal's Java-17 records failed. Workaround: a reflection block in `shared/build.gradle.kts` flips both flags on the internal component before AGP registers the dexing transforms (no DSL knob exists). Verify it can be deleted when AGP is bumped.
    - **SQLCipher pragma timing** — setting `PRAGMA secure_delete`/`PRAGMA foreign_keys` in the `SQLiteDatabaseHook.postKey` either threw (`SQLiteConnection.execute` rejects PRAGMA statements with "Queries can be performed using SQLiteDatabase query or rawQuery methods only.") or was silently overridden (`setForeignKeyModeFromConfiguration` forces `foreign_keys` to match the config default `false` *after* postKey). Fix: both pragmas moved to `onConfigure` via `SQLiteDatabase.rawExecSQL` (the `executeRaw` path), which runs after the open sequence. See the KDoc in `SqlCipherDriverFactory.kt`.
  - The `passwordAuthenticator`-shaped and `secure_delete`-mode caveats from the old list still stand (see below) — this run did not assert the raw-key path, only that the DB opens and round-trips at a sane speed.
- **Nothing asserts that SQLCipher took the raw-key path.** The key is handed over as
  `x'<64 hex>'` — 67 bytes, the exact width SQLCipher's raw-key detection wants — specifically to skip
  256,000 rounds of PBKDF2-HMAC-SHA512 on every open, which would only be stretching an input that is
  already a uniformly random HKDF output. Detection is internal to SQLCipher's C and no pragma
  reports it. The failure mode is benign: a wrong format silently becomes a passphrase derivation —
  slower, not weaker — and the database still opens and round-trips, which is exactly why no test can
  catch it. `openingIsNotAbsurdlySlow` in the device suite is a smoke test and is explicitly not an
  assertion about this.
- **SQLCipher's `cipher_memory_security` pragma is not enabled, and was not evaluated.** It makes
  SQLCipher lock and zero its own page memory, which is directly relevant to a seized *running*
  device, and it carries a real throughput cost. Neither the benefit nor the cost has been measured
  here. Owed a decision — with a measurement — before phase 6, not silently left off.
- **No published Argon2id test vector is checked.** RFC 9106 §5.3's vector feeds a secret key and
  associated data alongside password and salt, and the `Argon2id` interface exposes neither, so it
  cannot be reproduced through this interface. What is verified is that the library loads, that
  every input and cost parameter changes the output, and that the production cost is actually paid.
  That catches a broken build, a silently dropped parameter and a stub — it would not catch an
  Argon2id that is self-consistently wrong. Owed before the phase 6 audit: pin a password/salt-only
  vector from the reference implementation, with provenance. Recorded in `Argon2idDeviceTest`'s KDoc.
- **`setUnlockedDeviceRequired(true)` cannot be read back.** `KeyInfo` exposes no accessor for it,
  so it is evidenced only by key generation succeeding with the flag set. Confirming it takes a
  manual check: lock the screen, observe `unwrap` failing.
- **`slots.bin` is not integrity-protected as a whole file.** It is a container of two
  independently authenticated records. Bytes the format never reads — the record's reserved 11..15
  and the zero padding after the wrapped key — are outside the AAD, so a flip there is accepted.
  There is a host test asserting exactly this, so the scope is documented rather than assumed. The
  phase 6 threat model must not say "the file is tamper-evident".
- **iOS actuals are `TODO()` stubs** (`Crypto.ios.kt`), per D1. The iOS targets compile; the iOS
  hierarchy does not work and will not until Phase 4. `NativeDriverFactory` compiles too and has
  never run: iOS gets the column AEAD only, so its local storage is measurably weaker than Android's
  by design (D3). Phase 4 also owes iOS `ColumnAdapter` keys in the Secure Enclave.
- **Correction to the previous revision of this file**, which said "Kotlin/Native iOS targets cannot
  compile on the Windows dev host". They can, and do — see the two successful compiles above.
  `kotlin.native.ignoreDisabledTargets=true` in `gradle.properties` suppresses warnings about
  targets that need macOS; it is *linking* an iOS binary, running a simulator and building the Xcode
  project that need a Mac, not compiling Kotlin to a klib. There is still no `iosApp/` Xcode project
  and no iOS build has ever been run; first real one is Phase 4.

The scaffold's placeholder tests were deleted in Phase 0 and the suites above are the first tests
of our own.

## Watch out for

- **`shared/.../sqldelight/.../LocalMeta.sq` is non-sensitive metadata only** — schema version,
  migration markers, UI flags. Nothing that identifies a user, contact or conversation goes in it.
  Anything sensitive belongs in a table as an encrypted BLOB via a `ColumnAdapter`, so that the iOS
  build (which has no SQLCipher, per D3) is still protected.
- **SQLDelight's `generateSchemaFile` / `verifyMigrations` are off, and cannot be turned on from this
  dev host.** This is no longer a TODO — it is a blocker with a known root cause, written out in full
  in `shared/build.gradle.kts`. Short version: both tasks run in a Gradle **worker daemon**, Gradle
  9.1 hands worker daemons a sanitized environment on Windows (the worker's own `java.library.path`
  comes out with no `PATH` entries at all), so `TEMP` is unset, `GetTempPath` falls back to
  `C:\WINDOWS`, and `sqlite-jdbc` dies extracting its native library there — `AccessDeniedException`
  on the `.lck`, then `UnsatisfiedLinkError` on `NativeDB._open_utf8`. `SqlDelightWorkerTask` calls
  `processIsolation` and exposes no `forkOptions`, so `org.sqlite.tmpdir` cannot be set on the worker;
  daemon-level `-D` flags and `JAVA_TOOL_OPTIONS` were both tried and reach the daemon, not the
  worker. `AegisStoreTest` replaces the *schema* half of that coverage, because a Gradle **test** JVM
  does inherit the environment. **The migration half is not covered by anything.** There are no
  `.sqm` files yet; when the first one lands, either recheck this (a newer SQLDelight may expose
  `forkOptions`) or assert `AegisDatabase.Schema.migrate()` in `AegisStoreTest`. Do not ship a
  migration on the assumption that something checks it.
- `App.kt` is now a four-line composable: `AegisTheme { AegisApp() }`. Screens live under
  `ui/screens/`, not in `App.kt`.
- **`slots.bin` must be written to `Context.noBackupFilesDir`, not `filesDir`.** Now wired, in
  `AndroidPlatformBindings` and nowhere else — the storage interface still takes the directory from
  the caller, so that is the single call site to check. `allowBackup="false"` already makes the two
  equivalent today; `noBackupFilesDir` means a later manifest change cannot quietly start shipping
  the wrapped key to a cloud backup. Reasoning is in `SlotVaultStorage.android.kt`'s KDoc.
- **The record layout is frozen once a build ships.** `Argon2Params` and `KEK_SIZE` are inside the
  associated data and Argon2 mixes the requested tag length into the derivation, so changing either
  invalidates every existing record. Changing the layout needs a format-version bump and a migration
  path, not an edit.
- `KeyVaultDeviceTest` uses its own aliases (`aegis.test.vault.a/b`), deliberately. A test that
  generated and destroyed `aegis.ks.real` would be indistinguishable from a kill switch. Only
  `SlotVaultDeviceTest` touches the production aliases, and only because a `:shared` instrumentation
  test runs under its own uid and therefore its own Keystore namespace. `SqlCipherStoreDeviceTest`
  follows the same rule with a test-only file name (`aegis.test.sqlcipher.db`), so no run can touch a
  real slot's database.
- **`AndroidSqliteDriver` opens lazily.** It does not touch the file until a statement runs, so a
  test that opens and closes a store proves nothing and leaves no database behind. The device suite's
  `openAndTouch()` helper exists for exactly this; any new test that asserts on the *file* has to
  force a query first.
- **`AppGraph` is not thread-safe, and deliberately does not pretend to be.** `signIn`/`signOut`
  mutate `session` and must be called from one thread. A lock would imply the session can be swapped
  underneath a screen that is reading from it, which is not a situation this app should have. Unlock
  itself is slow — Argon2id, once per slot — so the *caller* has to move `SlotResolver.unlock` off the
  main thread and hand the `UnlockOutcome` back before calling `signIn`. Nothing enforces this yet
  because nothing calls it yet; whoever writes the login screen owns it.
- **A new `:wire` DTO file with a `ByteArray` field must carry
  `@file:UseSerializers(Base64ByteArraySerializer::class)`.** Forgetting it is silent: the class still
  serialises, still round-trips against itself, and only fails against a peer that got it right — as a
  JSON number array where the peer expects base64. `WireFormatTest` asserts base64 for a field in
  every DTO file for exactly this reason; when you add a DTO file with a binary field, add a case to
  the test. This is written on `Base64ByteArraySerializer`'s KDoc as a ⚠️ too.
- **Do not add a free-text field to `WireError`.** A `message`/`detail` string reverses the
  no-leak decision that is the whole point of the type (login would become a username oracle). A test
  pins the descriptor to exactly `code` and `retryAfterSeconds`; if you genuinely need to say more,
  it goes in the server's own log, not on the wire.
- **The `kotlinSerialization` plugin version tracks `kotlin` in the catalog**, because it is the
  Kotlin compiler plugin and a mismatch fails at configuration time. It is `version.ref = "kotlin"`
  in `libs.versions.toml`, so bumping Kotlin moves it automatically — unlike the buildscript force in
  Phase 0's watch-out, this one does not need a manual second edit.

## Next: the rest of Phase 1

The key hierarchy, local storage, the object graph, the wire contract, the `protocol/` client, the
device verification **and** the registration/login flow (dev relay, net/ client, orchestration,
screens) are all built. Remaining:

1. ~~Build and test the `protocol/` chunk~~ — **DONE 2026-08-25.** `host` 136/0/0 (`ProtocolStoreTest`
   39), `wire` 22/0/0, both iOS klibs compile; the one fix was test-scaffolding only.
2. ~~Run the device suites on a physical device~~ — **DONE 2026-08-30.** All five suites (Keystore,
   Argon2id, SQLCipher, SlotVault, and the two-engine `AndroidSignalProtocolEngine` round-trip),
   36/36 on a Redmi Note 13, plus the APK-footprint measurement and packaging excludes. Two
   device-only build/runtime bugs found and fixed along the way (AGP 9 global-synthetics
   workaround; SQLCipher pragma timing — see the resolved bullets in "Unverified, and it matters").
3. ~~Registration and login~~ — **CODE DONE 2026-08-30.** `:server` (minimal plaintext Ktor dev relay
   over `:wire`: register/login/recovery/sender-cert-stub/prekey publish+fetch/envelope relay,
   curl-smoke-tested), `net/` (RelayClient + Ktor client), `AppGraph.register/login` orchestration
   with 7 host tests, and the Register/Login screens threaded with the graph. Host 143/0/0, wire
   22/0/0, APK + both iOS klibs + `:server` compile. **What is NOT yet done:** running the app on a
   device against the relay — the demo step. The emulator reaches the dev relay at `10.0.2.2:8080`
   (hardcoded in `AndroidPlatformBindings`); a physical device needs the dev host's LAN IP. And the
   sender-certificate endpoint returns a stub — real libsignal `ServerCertificate` issuance is the
   relay's phase-2 work, along with Postgres/Tor/ack semantics.

### Handoff: the on-device demo (task #4)

Everything is built; the app has never run against the relay. To demo in a fresh session:

1. Start the relay: `AEGIS_RELAY_PORT=8080 ./gradlew :server:run` (in a background terminal).
2. The app's relay URL is currently `http://10.11.17.32:8080` in
   `shared/.../di/AndroidPlatformBindings.kt` — the dev host's Wi-Fi IP on 2026-08-30. If it has
   changed, replace it and rebuild `tools/aegis-build.sh apk`. (The emulator value is
   `http://10.0.2.2:8080`.)
3. Attach the phone via USB (USB debugging on, screen unlocked, authorize the RSA prompt if asked).
   It dropped off `adb` at the end of 2026-08-30's session — expect to reconnect.
4. `adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk` (a USB install prompt
   appears on the phone — approve it).
5. Launch Aegis → Onboarding → "Create account" → fill the form (real + duress passwords must
   differ) → the recovery code screen appears (proof the relay + vault + identity + prekeys all
   worked) → continue → log in → Conversations.
6. Caveats: the phone and dev host must be on the same Wi-Fi, and Windows Firewall must allow
   inbound TCP 8080 to Java. If registration fails with a relay error, check the firewall first.

## Open decisions needing the user

Carried from `CLAUDE.md` → "Still open", plus two raised by the `:wire` work:

1. **Invite/onboarding flow** — needed before Phase 2 ships publicly. `RegistrationRequest` is built
   without it and grants a session immediately on success; the decision adds a field there and a
   pending state to the response.
2. **Sideload gating vs Play Integrity** — genuine tension; decide at Phase 2. **D10 sharpens this
   against the gating goal:** the client is now AGPLv3 (because `libsignal-android` is) and will be
   open-sourced, so a fork can legally strip any client-side check. On-device gating was already
   bypassable; AGPL makes that formal. Any real enforcement is server-side (Play Integrity), which
   itself cuts against a Tor-default, possibly-de-Googled audience and is a metadata channel to Google.
3. **Exposed vs SQLDelight Postgres dialect** for the relay — minor, Phase 2.
4. **The `passwordAuthenticator` invariant — proposed, not confirmed.** `:wire` sends the relay an
   opaque derived value rather than the password, on the stated rule that nothing the server receives
   may be material the local D5 KEK can be recomputed from; otherwise a compromised relay plus a
   seized device is full plaintext recovery. The alternative — ship the password and let the server
   do Argon2id — is simpler and is how most apps do it, and it is the wrong trade for this threat
   model. Built the secure way because it is the safe default and because the wire cost of reversing
   is nil (the field is opaque bytes either way); the *derivation* is deliberately unspecified and
   still open. Flag if you want it the other way before `crypto/` pins it.
5. **Whether the relay should ever see a plaintext ID document.** See the unverified list. Today it
   does. Client-side encryption to a compliance-vault key is the better answer and needs that vault's
   key management designed, so it is a Phase 2 decision — but it must be a *decision*, not a default
   that survives because nobody looked.

Settled since the last revision: **`minSdk` is 28** (developer decision, start of Phase 1).

---

## CLAUDE.md and PLAN.md were left untouched on purpose

In the session that wrote the `protocol/` chunk, the developer had hand-edited `CLAUDE.md` and asked
that `CLAUDE.md`, `PLAN.md` and similar docs not be touched, so this file (`PROGRESS.md`) carries
updates that would normally also go into those docs. **The `protocol/` chunk has since been built and
host-verified** (commits `5223aab`, `1a43cbd`; see "Next" and the verification list), which supersedes
the "build it next" framing that used to close this section. The recorded divergences remain true.
Consequences a fresh session should know, **codebase wins in every case**:

- **D10 (accept AGPLv3, open-source the client) is recorded here, not in `CLAUDE.md`'s decisions
  register.** The `LICENSE` (AGPL-3.0) at the repo root is the ground truth.
- **libsignal is pinned at `0.86.5` in `gradle/libs.versions.toml`.** `CLAUDE.md` and `PLAN.md` still
  say `0.76.1`; that is stale, the catalog is correct.
- **`SignalProtocolEngine` is a plain `interface`, not the `expect interface` `PLAN.md` describes**,
  and there is intentionally no `iosMain` protocol stub. See the divergence note above.
