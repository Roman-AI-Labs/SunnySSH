# Changelog

All notable changes to SunnySSH are documented here. Format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/); versions use [Semantic Versioning](https://semver.org/).

## [2.0.0] — 2027-01-01

First public release of the universal scoped gateway (replaces the earlier 1.x prototype).

### Added

- Consent-based SSH host discovery from `~/.ssh/config`, `known_hosts`, the app drop folder, and user-granted folders; each host shows alias, address, user, key-file reference, and matched key fingerprint, with explicit per-host approval and same-tap encrypted key import linked by fingerprint.
- Host health cards with last successful connection, Test (`hostname; whoami`), read/full-shell toggles, first-use host-key confirmation/pinning, and loud changed-key warning with explicit "server was rebuilt, re-pin" flow.
- `GET /hosts` returns discovered-but-not-approved hosts separately (`discovered_hosts`) with metadata only; `POST /ssh/{host}/exec` rejects unpinned hosts with `409 host_key_unpinned`.
- Four-step onboarding: plain-language security model, Tailscale IP detection, one-time gateway token, optional consent-based host/key discovery, read-only defaults, finish-and-start.
- Android Keystore-encrypted vault for SSH private keys (with optional passphrases), API keys, tokens and passwords; metadata-only listing with fingerprints/public keys.
- Manual key add, in-app RSA-3072 SSH keypair generation, file import via Storage Access Framework, encrypted backup/restore (PBKDF2-HMAC-SHA256 + AES-256-GCM).
- Consent-based key discovery from an app drop folder, Termux `~/.ssh` / `~/.config` when readable, and user-granted SAF folders; per-item approval only, no import-all.
- SSH broker with JSch: per-host scopes, pinned SHA-256 host keys with probe-and-pin, safe-read allowlist, separate full-shell opt-in, Ed25519 and encrypted RSA key support.
- Connector registry with generic HTTP plus built-in templates (Home Assistant, GitHub, OctoPrint, Radarr, Sonarr, ntfy); vault-injected auth (Bearer, custom header, Basic); per-connector read/write scopes.
- Tailscale-only HTTP API server with bearer token auth, global endpoint scopes, rate limiting, request size limits and audit logging.
- Endpoints: `GET /status`, `GET /connectors`, `GET /hosts`, `GET /scopes`, `GET /logs`, `POST /ssh/{host}/exec`, `POST /api/{connector}/call`.
- One-tap Kill switch (revokes token + stops server) in UI and notification; token regenerate/revoke in Settings.
- Foreground service with ongoing notification, optional start on boot, audit viewer and JSON export.
- Material 3 dark Compose UI: Dashboard, Vault, Connectors, Scopes, Settings, Onboarding, Audit overlay.
- 50 JVM unit tests covering token auth, scopes, vault/backup crypto, discovery consent, SSH policy/keys, connector policy/HTTP, gateway secret isolation, router/rate limits, audit redaction, Tailscale binding.

### Fixed during pre-release device testing

- Android ICU regex crash when scanning after granting a discovery folder (placeholder detection rewritten).
- Granted-folder persistence now uses synchronous `commit()`.
- Large granted-folder scans bounded with 25 s UI timeout and audited failure/timeout entries.
- Ed25519 SSH authentication/host-key negotiation on Android via bundled BouncyCastle.
- Connector connection reuse: one safe retry for idempotent GET/HEAD requests; writes never retried; redirects still disabled.

### Documentation

- README rewritten as a plain-language guide with Muse and Grok bot wiring instructions, a copy-paste Python tool wrapper, safety rules, and troubleshooting.
- Added `docs/API_REFERENCE.md` for exact endpoints/scopes/limits and `docs/DEVELOPMENT.md` for build, tests, architecture, and security details.

### Security / Play readiness

- Target/compile SDK 36 (Android 16), release R8 + resource shrinking, release signing via git-ignored `keystore.properties`, Apache-2.0 license, privacy policy, security policy, contributing guide and Play Store checklist.
- Explicit Android 12+ data-extraction rules exclude cloud backup and device transfer; `allowBackup=false` retained for older versions.
- Monochrome adaptive launcher icon for Android 13+ themed icons; 16 KB page-size-compatible native dependency verified.
- Lint errors resolved; no analytics, trackers, ads or crash-reporting SDKs.

## [1.0.0] — 2026-12-31

Internal prototype; superseded and not part of this release.
