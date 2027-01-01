# Contributing to SunnySSH

Thanks for helping improve SunnySSH. Please keep changes focused, tested, and security-conscious.

## Ground rules

- **Never commit secrets or real user data.** No `.env` files, API keys, SSH private keys, tokens, passwords, `keystore.properties`, keystores, or exported backups.
- Use **throwaway keys** generated in tests or temporary directories only.
- Keep SunnySSH **vendor-neutral**: no trading logic, exchange integrations, or AI-provider specifics in core. HardenTrader, Home Assistant, GitHub, etc. are connectors/hosts only.
- Do not weaken safety rails: Tailscale-only binding, read-only defaults, per-item discovery consent, host-key pinning, vault isolation, audit logging, or the kill switch.
- By contributing, you agree your contributions are licensed under the Apache License 2.0 (see `LICENSE`).

## Development setup

Requirements: JDK 17, Android SDK platform 36, build-tools 36.0.0, Gradle wrapper 8.14.3.

```bash
cp local.properties.example local.properties   # set sdk.dir to your Android SDK
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

Install the debug APK on a test device/emulator. For SSH/connector testing use throwaway local servers (a temporary `sshd` and a local HTTP echo server) and never point tests at real accounts.

## Release signing (maintainers only)

Create an upload keystore outside the repository, then create a git-ignored `keystore.properties` in the repository root:

```properties
storeFile=/absolute/path/to/upload-keystore.jks
storePassword=...
keyAlias=sunnyssh-upload
keyPassword=...
```

```bash
./gradlew :app:bundleRelease :app:assembleRelease
```

Never commit the keystore or `keystore.properties`. Back them up securely.

## Pull request checklist

- [ ] `./gradlew :app:testDebugUnitTest` passes.
- [ ] `./gradlew :app:assembleDebug` passes (and release build if changing ProGuard/dependencies).
- [ ] New behavior has unit tests where practical (token auth, scopes, vault/crypto, discovery consent, SSH policy, connector policy, audit).
- [ ] No secrets, real keys, tokens, local paths, or build artifacts added.
- [ ] README/API docs updated for endpoint, scope, permission, or security-model changes.
- [ ] Security-sensitive changes described in the PR (threat model impact, failure modes).
- [ ] UI changes respect accessibility (content descriptions, touch targets, readable contrast) and the dark Material 3 style.

## Code style

- Kotlin official style; keep files small and cohesive.
- Pure logic (policy, parsing, validation, routing, crypto envelopes) must stay free of Android dependencies where possible so it remains JVM-testable.
- User-facing errors must be readable and must never contain secrets.
- Do not add analytics, trackers, ads, or crash-reporting SDKs.

## Security issues

Do not open public issues for vulnerabilities. Follow `SECURITY.md`.
