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

**Phase 0 (Foundation) — complete. Phase 1 — the key hierarchy is built; the rest of Phase 1 is
not.**

| Phase | State |
|---|---|
| 0 — Foundation | ✅ Complete |
| 1 — Identity and core messaging | 🟡 In progress — key hierarchy done, storage next |
| 2 — Encrypted relay and onion service | ⬜ Not started |
| 3 — Shield Mode on Android | ⬜ Not started |
| 4 — iOS parity | ⬜ Not started |
| 5 — Duress and kill switch | ⬜ Not started |
| 6 — Security and compliance docs | ⬜ Not started |

`crypto/` and `duress/` now exist. `storage/`, `net/`, `protocol/`, `di/` and `:wire` do not — they
are planned in `CLAUDE.md`'s module layout but not written.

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

## Verified vs unverified

Verified by actually running it, this phase:

- `./gradlew :shared:testAndroidHostTest` → **BUILD SUCCESSFUL**, **50 tests, 0 failures**
  (`PrimitiveVectorTest` 14, `SlotVaultTest` 24, `SlotResolverTest` 12).
- `./gradlew :shared:compileCommonMainKotlinMetadata` → **BUILD SUCCESSFUL**.
- `./gradlew :androidApp:assembleDebug` → **BUILD SUCCESSFUL**, with `libargon2jni.so` and
  `libargon2native.so` packaged into the APK. That validates the D5 dependency choice at the
  packaging level only, not the correctness level.
- `./gradlew :shared:compileKotlinIosSimulatorArm64` and `:shared:compileKotlinIosArm64` →
  **BUILD SUCCESSFUL**, both producing real klib IR including `package_com.aegis.app.crypto`.
- `./gradlew :shared:compileAndroidDeviceTest` → **BUILD SUCCESSFUL**. Compiled only. See below.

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

- **The three device suites have never been run.** `Argon2idDeviceTest`, `KeyVaultDeviceTest` and
  `SlotVaultDeviceTest` compile, but `adb devices` was empty for the whole of this phase, so **the
  real Android Keystore, the real Argon2id and the real on-disk file path are untested**. Everything
  claimed above about hardware-backed keys, StrongBox, non-exportability, alias independence, and
  destruction being terminal rests on reading the platform documentation, not on observing the
  platform. Run these before trusting any of it:

  ```
  ./gradlew :shared:connectedAndroidDeviceTest
  ```

  On an emulator they will pass with `KeyProtectionLevel.SOFTWARE`, which is a legitimate emulator
  result and is reported rather than asserted — but a software-backed key means the whole hierarchy
  is unprotected against a device image, so **the hardware claims need a physical device**.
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
  hierarchy does not work and will not until Phase 4.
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
  Anything sensitive belongs in the Phase 1 tables as an encrypted BLOB via a `ColumnAdapter`, so
  that the iOS build (which has no SQLCipher, per D3) is still protected.
- SQLDelight's `generateSchemaFile` / `verifyMigrations` are **deliberately not enabled yet**
  (there is a TODO in `shared/build.gradle.kts`). Turn them on in Phase 1 once the real schema
  exists and there is a baseline `.db` to verify numbered `.sqm` migrations against.
- `App.kt` is now a four-line composable: `AegisTheme { AegisApp() }`. Screens live under
  `ui/screens/`, not in `App.kt`.
- **`slots.bin` must be written to `Context.noBackupFilesDir`, not `filesDir`.** The storage
  interface takes the directory from the caller, and nothing wires it up yet — that happens with
  `di/AppGraph`. `allowBackup="false"` already makes the two equivalent today; `noBackupFilesDir`
  means a later manifest change cannot quietly start shipping the wrapped key to a cloud backup.
  Reasoning is in `SlotVaultStorage.android.kt`'s KDoc.
- **The record layout is frozen once a build ships.** `Argon2Params` and `KEK_SIZE` are inside the
  associated data and Argon2 mixes the requested tag length into the derivation, so changing either
  invalidates every existing record. Changing the layout needs a format-version bump and a migration
  path, not an edit.
- `KeyVaultDeviceTest` uses its own aliases (`aegis.test.vault.a/b`), deliberately. A test that
  generated and destroyed `aegis.ks.real` would be indistinguishable from a kill switch. Only
  `SlotVaultDeviceTest` touches the production aliases, and only because a `:shared` instrumentation
  test runs under its own uid and therefore its own Keystore namespace.

## Next: the rest of Phase 1

The key hierarchy is done. Remaining, in order:

1. **Run the device suites** on a physical device — the highest-value outstanding item, since it is
   the only thing that turns the hardware claims above from documentation into verification.
2. `storage/` — the real SQLDelight schema, sensitive columns as AEAD BLOBs through `ColumnAdapter`s
   keyed by `DatabaseKey.columnKey(...)`, and the SQLCipher-backed Android driver keyed by
   `sqlCipherKey()` with `PRAGMA secure_delete = ON`.
3. Enable SQLDelight's `generateSchemaFile` / `verifyMigrations` — there is a TODO in
   `shared/build.gradle.kts` marking the spot.
4. `di/AppGraph` (D6), which is where `slots.bin` finally gets its `noBackupFilesDir` path.
5. `:wire` module (D7), then `protocol/` and libsignal, then registration/login and
   sender-certificate issuance.

## Open decisions needing the user

Carried from `CLAUDE.md` → "Still open". None of these block the rest of Phase 1:

1. **Invite/onboarding flow** — needed before Phase 2 ships publicly.
2. **Sideload gating vs Play Integrity** — genuine tension; decide at Phase 2.
3. **Exposed vs SQLDelight Postgres dialect** for the relay — minor, Phase 2.

Settled since the last revision: **`minSdk` is 28** (developer decision, start of Phase 1).
