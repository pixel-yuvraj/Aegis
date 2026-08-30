# Aegis — Handover for a fresh agent (Phase 1)

> **Read this first.** It is a self-contained orientation for an agent picking up the project with no
> conversation history — written so it can be dropped into a fresh session (Gemini in Android Studio,
> or a new Claude session) and know what is done, what is left, and how to build and verify without
> guessing.
>
> Deep detail lives in `docs/PROGRESS.md` (state), `docs/PLAN.md` (full plan), `CLAUDE.md` (brief).
> This file is the crisp layer on top; when a question is a "why", go read PROGRESS.md.

## The project in one paragraph

Aegis is a privacy-first, end-to-end-encrypted messaging app for **Android + iOS only**, built as
Kotlin Multiplatform with Compose. Backend is a self-hosted Ktor relay. Messaging E2E via
**libsignal**; local storage via **SQLDelight** (sensitive columns AEAD-encrypted BLOBs on both
platforms, plus whole-file **SQLCipher** on Android); key hierarchy is
`Keystore(KEK(DBK))` (D5/D9); manual constructor DI (D6); a separate `:wire` KMP module holds the
DTOs shared with the future server (D7). Tor default-on is Phase 3.

## Phase status

| Phase | State |
|---|---|
| 0 — Foundation | ✅ Complete |
| 1 — Identity and core messaging | 🟡 In progress — **storage, crypto, object graph, `:wire`, and the `protocol/` client are built and host-verified. Device-run verification + registration are left.** |
| 2–6 | ⬜ Not started |

## What is DONE (verified on the host, committed)

- **Key hierarchy** — `crypto/`: `KeyVault` (Keystore), `Argon2id`, `Aead` (AES-256-GCM),
  `SecureRandom` expects/actuals; pure-Kotlin `Sha256`/`HmacSha256`/`Hkdf`; `SlotVault` over a fixed
  360-byte `slots.bin` with two slots, nested `Keystore(KEK(DBK))` wrapping (D5, D9). `minSdk` = 28.
- **Duress slot resolution** — `duress/SlotResolver`: always tries every slot in fixed order, never
  short-circuits (anti timing-oracle).
- **Storage** — `storage/`: five-table SQLDelight schema + **eight protocol tables**; encrypted
  `ColumnAdapter`s (`EncryptedTextColumn`, `EncryptedBlobColumn`, `BlindIndex`); `SqlCipherDriverFactory`
  (Android whole-file SQLCipher), `NativeDriverFactory` (iOS, column-AEAD only per D3), `AegisStore`.
- **Protocol client** — `protocol/`: host-tested `ProtocolStore` (persistence half), a plain
  `interface SignalProtocolEngine` (ByteArray-only, no `org.signal.*` types), and
  `AndroidSignalProtocolEngine` + `AegisSignalProtocolStore` over `libsignal-android` — **the latter is
  compile-only and NOT yet runtime-verified** (its crypto lives in the JNI `.so`; no device was attached).
- **Object graph** — `di/`: `PlatformBindings` (plain interface), `AppGraph`, `AndroidPlatformBindings`
  (the only file that decides the two `noBackupFilesDir` paths), `AegisApplication`.
- **Wire contract** — `:wire` module: strict `WireJson`, base64 binary fields, deliberately
  message-less `WireError` (no username oracle), registration/login/recovery/sender-certificate/ID
  DTOs + prekey-bundle and envelope DTOs.
- **Tests passing** — `:shared:testAndroidHostTest` **136 / 0 fail**, `:wire:jvmTest` **22 / 0 fail**,
  both iOS klibs compile. Commits `5223aab` and `1a43cbd` are the protocol build+verify.

## What is LEFT in Phase 1 (in order)

1. **Run the four device suites on a physical phone.** `Argon2idDeviceTest`, `KeyVaultDeviceTest`,
   `SlotVaultDeviceTest`, `SqlCipherStoreDeviceTest` compile but have **never been executed**. This
   verifies the real Keystore / Argon2id / SQLCipher / on-disk paths. Requires a physical device
   (an emulator reports `SOFTWARE` key protection, which verifies logic but not the hardware claims).
2. **Compile + run the two-engine libsignal round-trip device test** — `AndroidSignalProtocolEngine`
   encrypt→decrypt. The test file exists (`AndroidSignalProtocolEngineDeviceTest.kt`, untracked when
   this handover was written) but has **never been compiled or run**. Verify it compiles
   (`devcomp` / `compileAndroidDeviceTest`), then run it on a physical device. This is what turns "the
   Double Ratchet works" from "compiles" into "verified".
3. **libsignal APK footprint + packaging/ABI excludes** — the AAR pulls a transitive desktop
   `libsignal-client` jar that must not ship. Measure and exclude.
4. **Registration and login** — first real consumer of `AppGraph` over the `:wire` DTOs. Also: a real
   **OTP phone-number challenge** (registration currently asserts a number, doesn't prove it);
   `AndroidPlatformBindings` finally gets coverage; `isProvisioned()` gates a screen.
5. **Sealed-sender *sending* + sender-certificate issuance** — `SealedSessionCipher` wrapping + the
   certificate endpoint. **Blocked on the Phase-2 relay (`:server` does not exist).** Cannot finish
   until Phase 2 starts.

## How to build and verify (read this before running anything)

- **Build through `tools/aegis-build.sh`** (or `tools/aegis-build.ps1`), **never `./gradlew` directly.**
  Full output goes to `build/last-build.log`; only errors reach the terminal. Run it with no args to
  see the shorthands: `host`, `wire`, `meta`, `ios`, `apk`, `devcomp`, `device`.
- **Never run `build`, `check`, `allTests`, or the iOS `linkTest*`/`ios*Test` tasks** — they link iOS
  test binaries, which needs a macOS host and is a guaranteed long-burning failure on Windows.
- The **`device`** shorthand additionally requires `AEGIS_DEVICE=1` env var, since it needs a physical
  phone attached on request.
- **iOS is build-only forever — never write or run iOS tests.** The iOS check is
  `compileKotlinIosArm64` / `compileKotlinIosSimulatorArm64`, which is a real check (catches shared
  code reaching for a platform API).

## Caveats a fresh agent MUST respect (codebase wins over stale docs)

- **Source of truth for versions is `gradle/libs.versions.toml`.** `libsignal` is **0.86.5** there;
  `CLAUDE.md` and `PLAN.md` still say 0.76.1 — those two are stale, the catalog is correct.
- **`SignalProtocolEngine` is a plain `interface`, not the `expect interface` PLAN.md describes**, and
  there is deliberately no `iosMain` protocol stub. PLAN.md diverges; the code is correct.
- **D10 — the client is AGPLv3** (because `libsignal-android` is). Full `LICENSE` (AGPL-3.0) at repo
  root. Plan is to open-source the client.
- **`docs/PROGRESS.md`'s final section** ("Note for the next session", ~line 695) is **STALE**: it says
  the protocol chunk was never built. That is superseded by commits `5223aab`/`1a43cbd`. Do not act on
  that tail; the "Next: the rest of Phase 1" section (~line 650) is current.
- **Test/alias hygiene:** device tests use test-only Keystore aliases (`aegis.test.vault.a/b`) and a
  test-only DB file (`aegis.test.sqlcipher.db`) so no run can touch a real slot's database or alias.
  Only `SlotVaultDeviceTest` touches production aliases (safe: instrumentation runs in its own uid
  namespace). Keep this rule for any new device test.
- **`AndroidSqliteDriver` opens lazily** — force a query before asserting on a file. The device suite's
  `openAndTouch()` helper exists for this.
- **Never add a free-text `message` field to `WireError`** (username-oracle / leak). A test pins it to
  exactly `code` + `retryAfterSeconds`.
- **A new `:wire` DTO with a `ByteArray` field must carry**
  `@file:UseSerializers(Base64ByteArraySerializer::class)` — forgetting is silent until a cross-peer
  mismatch. `WireFormatTest` asserts base64 for a field in every DTO file; add a case when adding a DTO.
- **`slots.bin` and the database live in `noBackupFilesDir`**, decided in `AndroidPlatformBindings` and
  nowhere else. The record layout is frozen once a build ships (Argon2 params and KEK size are in the
  AAD); changing them needs a format-version bump.

## Open decisions (do not silently decide; these need the developer)

1. Invite/onboarding flow — before Phase 2 ships.
2. Sideload gating vs Play Integrity — Phase 2 (D10 sharpens the tension: AGPL means forks can strip
   any client-side check; real enforcement is server-side).
3. Exposed vs SQLDelight Postgres dialect for the relay — minor, Phase 2.
4. The `passwordAuthenticator` invariant — proposed, not confirmed (see PROGRESS.md "Open decisions").
5. Whether the relay should ever see a plaintext ID document — today it does (inside Tor); client-side
   encryption to a compliance key is the better answer, Phase 2 decision.

## Commit discipline

Single developer, **single branch (`master`), commit straight to it — no feature branches, no PRs.**
Update `docs/PROGRESS.md` (and this file, if it changes) in the **same commit** as the code at every
phase boundary. Never overclaim in comments/commits: say "verified by X" only when X actually ran;
mark anything unrun as unverified.
