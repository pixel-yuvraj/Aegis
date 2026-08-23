# Aegis — Project Brief for Claude Code

## What this is

Aegis is a privacy-first, end-to-end encrypted messaging app for Android and iOS, built as a
production application (not a research prototype). It targets a small, verified user base of
high-risk users, journalists, activists, and others who need real protection against device
seizure and network surveillance, while remaining a legally compliant, identity-verified
platform rather than an anonymous one.

You have full latitude on implementation details, file structure, naming, and library choices
within the constraints below. Ask before making a decision that would be expensive to reverse
later (e.g. a core storage format or protocol choice); otherwise use your judgment and proceed.

## Core architecture

- **Kotlin Multiplatform (KMP) + Compose Multiplatform**, one shared codebase for Android and
  iOS. Anything platform-specific (crypto bindings, Tor, keystore access) goes through a shared
  `expect`/`actual` interface so the app layer never touches platform code directly.
- **Backend**: a self-hosted Ktor server acting as the message relay.
- **Development environment**: Android Studio as the primary IDE.

## Identity and onboarding

- Registration requires a **phone number** and a **valid government-issued identification
  document**, collected for legal compliance. This data is stored securely on the server and is
  **not disclosed to any party except in response to a valid FIR (or equivalent legal process)**.
  It is never used for anything else (no marketing, no analytics, no cross-linking to messaging
  activity by default).
- Login itself is **username/password**, not phone-number-based, with a **one-time recovery
  code** issued at signup for account recovery.
- Password hashing via **Argon2id**.
- Open decision, not yet settled: how an invite/onboarding flow works for this small target
  audience. Don't invent specifics here, flag it back to me if it becomes a blocker.

## Messaging and encryption

- End-to-end encryption via **libsignal** (Signal Protocol, Double Ratchet), wired in through
  the shared `expect`/`actual` interface: official `org.signal:libsignal-client` bindings on
  Android, the official `LibSignalClient.xcframework` via Kotlin/Native cinterop on iOS.
- **Sealed sender** implemented, so the relay never learns who is messaging whom, independent of
  the storage/compliance behavior below.

## Storage and legal compliance

- The Ktor relay **stores encrypted messages at rest** (this is a deliberate compliance
  decision, not zero-persistence) but **never holds the ability to decrypt message content**.
  What gets handed over under valid legal process is ciphertext, unreadable without the
  recipient's device-held keys.
- Local on-device storage via **SQLDelight**, but the raw SQLite file must not sit unencrypted
  on disk. Use **SQLCipher** underneath SQLDelight (a custom driver, not the default one) so the
  database file itself is AES-256 encrypted at rest, matching what Signal does for its own local
  storage. The SQLCipher key is derived from the user's password via Argon2id and should be
  routed through the platform Keystore/Secure Enclave rather than held raw in memory longer than
  necessary.

## Network anonymity (Shield Mode)

- **Tor v3 onion routing**, default-on for all traffic (not an opt-in toggle), including
  registration itself, so metadata protection doesn't depend on the user remembering to enable
  anything. A per-conversation Standard/Shield distinction may still exist in the UI, but Shield
  is the default state.
- **Arti** (Tor Project's Rust client) embedded on-device via its official mobile bindings
  (UniFFI-generated), with a **C Tor daemon** on the server side exposing the relay as an onion
  service. If Arti's build complexity threatens timeline, Guardian Project's `tor-android` and
  `Tor.framework` (classic C Tor, SOCKS proxy, more mature tooling) are an acceptable fallback,
  flag it if you end up needing that path.
- Push notifications carry **zero content** and are **disabled entirely for Shield-mode
  conversations** in favor of polling over the existing Tor circuit, since push is a metadata
  side-channel Tor doesn't cover.
- Contact discovery is **account ID / QR code only**, no server-side searchable usernames, to
  avoid leaking the social graph through search queries.

## Duress protection and kill switch

- A **duress password**: entering it instead of the real password opens a **seeded decoy
  account** with plausible, low-stakes fake conversations (not an empty account, which would be
  an obvious tell).
- Entering the duress password **also automatically triggers the kill switch**.
- **Kill switch**: a 10-second countdown, then wipes local device data. This must fire
  **locally, with zero network dependency**, since an attacker forcing this scenario has likely
  already cut connectivity. Server-side account deletion is attempted as a secondary, best-effort
  layer, not the primary mechanism.

## Additional privacy feature

- **"Sever"**: a feature for cryptographic contact unlinking, letting a user cryptographically
  cut ties with a contact such that the relationship can't be reconstructed after the fact.
  Design this consistent with the Signal Protocol's session model.

## Monetization

- Payments via **Razorpay**, verified **server-side**, and deliberately **decoupled from the
  messaging identity** so a billing record can never be used to de-anonymize or identify a
  messaging account. Payment gating should also make sideloaded/unofficial APKs
  non-functional.

## Community and branding layer

- Decorative, non-functional-to-security features: rank badges (Sponsor / Warden / Founder's
  Circle tiers), a unique decorative "Seal" fingerprint code per account, and a "Genesis"
  designation for the first 500 accounts.
- Visual identity: a burgundy/oxblood and warm bone/parchment palette, with a sealed-envelope
  logo featuring a glossy wax-seal dot. Apply this consistently across the Compose Multiplatform
  UI theme.
- **Groups**: UI placeholder only for now, a visible "not yet available" state, not a functional
  feature in this build phase.

## Technology stack summary

Kotlin Multiplatform, Compose Multiplatform, libsignal, Ktor, SQLDelight with SQLCipher,
Argon2id, Tor v3 (Arti client, C Tor daemon server-side), Razorpay (decoupled from identity),
Android Studio.

## Build order

Work through these phases in order, each should be independently demoable:

1. **Identity and core messaging** — registration with phone/ID verification, libsignal E2E
   messaging, sealed sender, SQLCipher-backed local storage.
2. **Encrypted relay and onion service** — Ktor relay with encrypted message storage, exposed
   via Tor v3 onion service.
3. **Arti on Android** — Shield Mode routing, default-on, including registration traffic.
4. **Arti on iOS** — same, bringing both platforms to parity.
5. **Duress password and kill switch** — decoy account, local-first wipe, secondary server-side
   deletion.
6. **Security and compliance documentation** — an honest threat model (name real limitations:
   single-relay jurisdiction risk, network correlation risk), plus documentation supporting a
   future third-party security audit and production launch.

## Working with me on this

- I'm running this through a Claude Max 5x subscription, so default to Sonnet rather than Opus
  unless a task genuinely needs the extra capability.
- Keep this file lean over time and use `.claudeignore` for anything that doesn't need to be in
  context. Use `/clear` between unrelated work streams rather than letting context accumulate.
- If a decision here conflicts with something you find in the existing codebase, the codebase
  wins, tell me about the conflict rather than silently picking one.
