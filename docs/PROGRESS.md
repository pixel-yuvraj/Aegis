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

**Phase 0 (Foundation) — complete.** Phase 1 not started.

| Phase | State |
|---|---|
| 0 — Foundation | ✅ Complete |
| 1 — Identity and core messaging | ⬜ Not started — **next** |
| 2 — Encrypted relay and onion service | ⬜ Not started |
| 3 — Shield Mode on Android | ⬜ Not started |
| 4 — iOS parity | ⬜ Not started |
| 5 — Duress and kill switch | ⬜ Not started |
| 6 — Security and compliance docs | ⬜ Not started |

There is **no product logic in the repo yet** — no crypto, no storage, no networking, no
`expect`/`actual` boundaries. Phase 0 was scaffolding, theme, navigation, and a build-compatibility
spike. Do not go looking for `crypto/`, `protocol/`, `net/` or `duress/`; they are planned in
`CLAUDE.md`'s module layout but not written.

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

**`minSdk` 24 → 26** for the `KeyGenParameterSpec` surface Phase 1 needs. StrongBox (API 28) will
be used opportunistically with fallback, not required. Whether to raise this to 28 is still open.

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

## Verified vs unverified

Verified by actually running it:

- `./gradlew :androidApp:assembleDebug` → **BUILD SUCCESSFUL**, 12.4 MB debug APK.
- Configuration cache **reused** on a second invocation, not merely stored.
- `./gradlew :shared:compileCommonMainKotlinMetadata` → **BUILD SUCCESSFUL**, so the shared UI is
  genuinely platform-independent ahead of Phase 4, not Android code that happens to sit in
  `commonMain`.
- `:shared:generateCommonMainAegisDatabaseInterface` runs, so SQLDelight codegen works under AGP 9.
- Merged manifest confirmed to carry `allowBackup="false"`, the extraction rules, and `Theme.Aegis`.
- **The app runs on-device** — reported by the developer on 2026-08-24. Not observed in-session (the
  dev host had no AVD at the time), and no screen-by-screen navigation report was recorded, so treat
  "every placeholder screen renders correctly" as developer-confirmed rather than test-covered.

With that, all Phase 0 verification criteria in [PLAN.md](PLAN.md) are met.

Unverified: nothing iOS has been built. Kotlin/Native iOS targets cannot compile on the
Windows dev host — `kotlin.native.ignoreDisabledTargets=true` is set in `gradle.properties` to stop
them warning on every invocation. First real iOS build is Phase 4, on macOS. There is no `iosApp/`
Xcode project yet.

There are also **no tests of our own yet** — the scaffold's placeholder tests were deleted and
nothing replaced them, because Phase 0 added no logic worth testing. The first real tests arrive
with the Phase 1 key hierarchy, where they are listed as priority security tests in `CLAUDE.md`.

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

## Next: Phase 1

Start with the **key hierarchy** (`docs/PLAN.md` → Phase 1). It comes first because both local
storage and the entire duress scheme build directly on it, and it is the piece that is expensive to
get wrong. In order:

1. `crypto/` — `expect` `KeyVault`, `Argon2id`, `Aead`, `SecureRandom`; Android actuals over
   `argon2kt` and the Android Keystore, with two aliases (`aegis.ks.real`, `aegis.ks.decoy`).
2. Slot resolution that always attempts both slots in a fixed order, with `androidHostTest`
   coverage proving it does not short-circuit.
3. `storage/` — the real SQLDelight schema with `ColumnAdapter` AEAD, and the SQLCipher-backed
   Android driver.
4. `:wire` module (D7), then `protocol/` and libsignal, then registration/login.

## Open decisions needing the user

Carried from `CLAUDE.md` → "Still open". None of these block Phase 1:

1. **Invite/onboarding flow** — needed before Phase 2 ships publicly.
2. **Sideload gating vs Play Integrity** — genuine tension; decide at Phase 2.
3. **Exposed vs SQLDelight Postgres dialect** for the relay — minor, Phase 2.
4. **`minSdk` 26 vs 28** — 28 makes StrongBox a hard guarantee, at the cost of older devices.
