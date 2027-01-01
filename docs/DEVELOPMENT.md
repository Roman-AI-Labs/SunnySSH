# SunnySSH Development Guide

This document holds the build, test, architecture, and security details for contributors. The main [`README.md`](../README.md) is the plain-language guide and integration walkthrough.

## Build and run

Requirements: JDK 17, Android SDK platform 36, build-tools 36.0.0, Gradle wrapper 8.14.3 (included).

```bash
cp local.properties.example local.properties   # point sdk.dir at your Android SDK
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug                   # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:lintDebug                       # 0 errors
```

Dependencies: Compose BOM 2024.10.01, Kotlin 1.9.25, AGP 8.7.3, JSch 2.28.10, BouncyCastle `bcprov-jdk18on` 1.86 (Ed25519/Ed448 support for JSch), OkHttp 4.12.0, `kotlinx-serialization-json` 1.6.3.

### Release / Play Store build

Create an upload keystore outside the repository and a git-ignored `keystore.properties` in the repo root:

```properties
storeFile=/absolute/path/to/upload-keystore.jks
storePassword=...
keyAlias=sunnyssh-upload
keyPassword=...
```

```bash
./gradlew :app:bundleRelease :app:assembleRelease
# Upload: app/build/outputs/bundle/release/app-release.aab
# Sideload/test: app/build/outputs/apk/release/app-release.apk
```

Release builds use R8 minification and resource shrinking (`app/proguard-rules.pro`). Never commit `keystore.properties`, keystores, `local.properties`, APKs/AABs, or exported vault backups. See [`PLAY_STORE.md`](PLAY_STORE.md) for signing, Play Console declarations, Data Safety answers, store listing copy, and the pre-submission checklist.

## Project layout

```
app/src/main/java/com/sunnyssh/app/
  core/         Models, scopes, validation, SshCommandPolicy, ConnectorPolicy, TokenAuth, TailscaleAddress
  security/     AesGcmBox, AndroidKeystoreVault, TokenManager, BackupCrypto
  data/         VaultRepository, HostRepository, ConnectorRepository, SettingsStore, AuditLog,
                DiscoverySession, DiscoveryRepository, SafDiscoverySource
  integration/  SshKeyTools, SshClient (JSch), ConnectorTemplates, ConnectorHttpExecutor (OkHttp),
                KeyDiscovery, GatewayService
  api/          HttpServer (Tailscale-only), ApiRouter, ApiServerController, RateLimiter, Gateway
  service/      SunnySshService, BootReceiver
  ui/           MainViewModel, SunnySshRoot, Onboarding, Dashboard, Vault, Connectors, Scopes,
                Settings, Audit screens, theme/components
app/src/test/java/com/sunnyssh/app/   Unit tests listed below
docs/API_REFERENCE.md                 HTTP endpoints, scopes, limits, SSH/connector policy
docs/DEVELOPMENT.md                   This file
docs/PLAY_STORE.md                    Play Store release checklist, declarations, listing copy
store-assets/                         Play icon 512×512 and feature graphic 1024×500
PRIVACY.md · SECURITY.md · CONTRIBUTING.md · CHANGELOG.md · LICENSE
```

## Unit tests — 54 passed, 0 failed

| Suite | Tests | Focus |
|---|---|---|
| `HostDiscoveryTest` | 4 | SSH config/known_hosts host discovery (alias/address/user/port/IdentityFile), metadata-only privacy, per-host approval importing host + encrypted key linked by fingerprint, persistence across restart, host-key pin/mismatch/re-pin health flow, audit entries, `GET /hosts` separate discovered list with no secrets, unpinned/mismatch exec gating |
| `TokenAuthTest` | 3 | Token randomness, hash-only storage, exact Bearer verification, regenerate/revoke invalidation |
| `VaultCryptoTest` | 4 | AES-256-GCM encrypt/decrypt round-trip, AAD binding, tamper failure; backup PBKDF2+AES-GCM round-trip/wrong passphrase; vault metadata has no secrets; encrypted backup/restore; duplicate/invalid key rejection |
| `DiscoveryConsentTest` | 3 | Metadata-only listing (no secret values in candidates), no import without approval, single-item approval, unapproved material never stored, clear behavior, bounded directory scan, inaccessible source reporting, placeholder/env-reference/token-shaped values skipped |
| `SshCommandPolicyTest` | 7 | Exact safe-read allowlist, metacharacter/injection rejection, read/full-shell/allowlist matrix, disabled host, host validation |
| `SshKeyToolsTest` | 3 | Throwaway RSA keypair generation, public key parse/fingerprint consistency, invalid key handling, Ed25519 key generation/load with bundled crypto |
| `ConnectorPolicyTest` | 6 | Read/write scopes, auth injection (Bearer/Header/Basic/None), path traversal/SSRF/origin checks, body/content-type limits, credential redaction, config validation |
| `ConnectorHttpExecutorTest` | 3 | Real OkHttp + MockWebServer: credential injection, response header filtering, POST body, redirects not followed, upstream error passthrough, idempotent read retry after dropped connection |
| `GatewayServiceTest` | 3 | Metadata endpoints leak no secrets, SSH allowlist/scope/full-shell enforcement and key lookup, host key mismatch mapping, connector scope/auth injection/path validation/credential errors |
| `ApiRouterScopeTest` | 6 | Default read-only scopes, action endpoints blocked, per-endpoint toggle, auth failures audited, `/logs`, SSH/API rate limits, general rate limit, routing/validation errors never call gateway |
| `AuditLogTest` | 2 | Scope/endpoint/source/result fields, persistence, export, redaction of tokens/Basic auth/assignments/private-key blocks |
| `RateLimiterTest` | 2 | Sliding window, Retry-After, independent buckets |
| `HttpParserTest` | 5 | Request parsing, query/header normalization, body/header limits, chunked rejection, malformed requests |
| `TailscaleAddressTest` | 2 | `100.64.0.0/10` boundary checks; HTTP server refuses `0.0.0.0`, loopback, LAN, IPv6 and non-Tailscale addresses |
| `TailscaleHttpServerIntegrationTest` | 1 | Real socket round-trip bound to the machine's actual Tailscale 100.x address (auto-skipped where none exists), response headers and parse-error auditing |

All SSH keys and credentials used in tests are **throwaway test values** generated at test time; no existing user keys or configs were read.

## Device verification

Tested on a physical SM-S901W (Android 16, API 36) via ProotADB wireless debugging using throwaway keys, a throwaway local sshd, and a throwaway local HTTP echo server — no real user keys or external accounts were used.

Verified on-device: onboarding (welcome → token/Tailscale → discovery → finish/start), token regenerate, server start/stop, Tailscale-only API `/status`, `/scopes`, `/hosts`, `/connectors`, `/logs`, token auth failures, scope-disabled `403`s, rate limiting, folder grant via system document picker, discovery scan and per-item approval (including passphrase-protected SSH key), manual add, RSA-3072 key generation, file import, encrypted backup export/restore, host add with Probe & pin, allowlisted SSH exec, full-shell opt-in exec, host-key mismatch rejection, Ed25519 and passphrase-protected RSA key authentication, connector add, auth-injected GET, opt-in POST body, path-traversal rejection, redirects not followed, audit viewer/export (no secrets in export), and the one-tap kill switch (token revoked, server stopped). Test artifacts were removed afterward.

Bugs found and fixed during this verification:

- **Folder grant crash on Android ICU:** discovery's placeholder regex used an unescaped closing brace inside a template-style placeholder, which Android's regex engine rejected (`PatternSyntaxException`), crashing the app on the first scan after granting a folder. Replaced with explicit placeholder logic; added regression test.
- **Folder grant persistence:** settings now use synchronous `commit()` so granted folders survive process death.
- **Large-folder scan:** granted-folder traversal is bounded (200 candidate files, 200 directories, 4,000 entries, depth 4), skips heavy media/cache/VCS dirs, and UI scans time out after 25 s with an audited error instead of spinning indefinitely.
- **Ed25519 on Android:** added BouncyCastle so JSch can authenticate with modern Ed25519 user keys and negotiate Ed25519 host keys. Host keys are pinned using the fingerprint from the same probe/exec configuration; re-probe if a host's key set changes.
- **Connector connection reuse:** removed the hard `retryOnConnectionFailure(false)` and added one safe retry for idempotent GET/HEAD calls on stale keep-alive connections; writes are never retried, and redirects remain disabled.

## Security model and limitations

- **Tailscale-only API:** enforced by `TailscaleHttpServer.start()` (`require(TailscaleAddress.isTailscale(bindAddress))`) and `ApiServerController` (rejects non-`100.64.0.0/10` addresses, no fallback). Anyone who can reach the phone's Tailscale IP and has the bearer token can call enabled scopes. Protect the token; revoke/regenerate if leaked; use Tailscale ACLs/tags for defense in depth.
- **Token:** 256 bits of randomness; hash stored only; constant-time comparison; immediate invalidation on revoke/regenerate/kill switch. Rate limiting per remote IP (60/min general, 20/min SSH, 30/min API).
- **Vault:** Android Keystore non-exportable AES-256-GCM key. Secrets are decrypted only in memory for the specific outbound request. A compromised/unlocked device with root access could potentially instrument the app; Keystore protects data at rest and app-private storage blocks other apps. App backups are disabled, including explicit Android 12+ data-extraction rules.
- **SSH:** publickey-only, pinned host keys, non-interactive exec, strict allowlist by default. Full shell is a dangerous opt-in per host; enabling it lets the assistant run arbitrary commands with your SSH user's privileges. Review commands, use least-privilege host accounts, and prefer the allowlist.
- **Connectors:** credential injection only; the assistant cannot set arbitrary headers; path constrained to the configured origin; redirects disabled; response cap; write scope opt-in. A malicious/compromised connector endpoint can, of course, see the credential you assigned to it — only configure endpoints you trust.
- **Discovery:** metadata-only listing; explicit per-item approval; no import-all; secret values never rendered. Reading candidate files internally is required to derive fingerprints/import; scanning is bounded to 400 files, depth 4, 256 KiB per file, and skips symlink escapes and common cache/VCS dirs.
- **Termux private storage:** not readable by normal Android apps; discovery reports this honestly and uses SAF folder grants or file import instead. No Termux shell/root bridge exists in v2.
- **No trading or AI-provider logic:** SunnySSH does not place trades, talk to exchanges/LLMs, or include vendor-specific integrations. Any service is just a host or connector if you configure it.
- **Known limitations:** host key probing trusts the network on first probe (verify fingerprints out-of-band when possible); `free -m`/`df -h` output depends on the remote OS; connector calls use OkHttp with one safe retry for idempotent GET/HEAD requests only (writes are never auto-retried) and redirects disabled; RSA-3072 key generation can take a few seconds on older phones; Android OEMs may restrict start-on-boot foreground services.
