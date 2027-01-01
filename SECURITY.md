# Security Policy

SunnySSH stores SSH private keys, API keys, tokens and passwords, so security reports are taken seriously.

## Supported versions

| Version | Supported |
|---|---|
| 2.0.x | Yes |
| 1.x (legacy trading-focused build) | No |

## Reporting a vulnerability

**Do not open a public GitHub issue for security vulnerabilities.** Instead, contact Roman AI Labs privately (replace this line with a monitored security email or enable GitHub private vulnerability reporting in the repository settings).

Please include:

- Affected version (`2.0.0`, versionCode 2) and Android version/device.
- A clear description of the issue and its impact.
- Reproduction steps or a proof of concept using **throwaway** keys/hosts only.
- Whether the issue is in the Android app, discovery/import, vault/backup crypto, API router, SSH broker, or connector broker.

Never send real private keys, API keys, passwords, bearer tokens, or `.env` contents. Redact them from logs and screenshots.

We aim to acknowledge reports within 5 business days and provide a remediation plan within 15 business days. Please allow a reasonable disclosure window before publishing details.

## Security model (summary)

- **API binding:** only the device's Tailscale IPv4 address in `100.64.0.0/10`; no wildcard, LAN, loopback or public fallback.
- **Authentication:** one revocable bearer token (`sssh_` + 256 random bits), stored only as a SHA-256 hash in the Keystore-encrypted vault; constant-time comparison; immediate invalidation on regenerate/revoke/kill switch.
- **Authorization:** global endpoint scopes plus per-host and per-connector scopes. Actions default OFF. Full shell requires both full-shell opt-in and command allowlist OFF per host.
- **Vault:** AES-256-GCM with a non-exportable Android Keystore key; per-field AAD; secrets never returned by API endpoints, never logged, never included in plaintext backups; `allowBackup=false`.
- **Backups:** PBKDF2-HMAC-SHA256 (210,000 iterations) + AES-256-GCM under a user passphrase.
- **SSH:** publickey-only, pinned SHA-256 host keys, strict `StrictHostKeyChecking=yes`, non-interactive exec, bounded output/time, allowlisted safe reads by default.
- **Connectors:** vault-injected auth only; Sunny cannot set headers; path/origin validation; redirects disabled; response body cap; sensitive response headers stripped; writes opt-in and never auto-retried.
- **Discovery:** metadata-only listing; explicit per-item approval; no import-all; bounded scans; placeholder values skipped.
- **Audit:** every API request and in-app action logged with redaction; export user-initiated.
- **Dependencies:** JSch (SSH), BouncyCastle (Ed25519/EdDSA), OkHttp (connectors). Run dependency vulnerability scans before each release.

## Out of scope / known limitations

- A compromised, rooted or unlocked device can potentially instrument the app or read Keystore-protected data after decryption. Keystore protects data at rest and app-private storage isolates other apps.
- Tailscale account compromise or a leaked bearer token allows access to enabled scopes until the token is revoked.
- Full-shell hosts intentionally allow arbitrary commands with the configured SSH user's privileges; use least-privilege accounts.
- User-configured HTTP connectors send credentials unencrypted to that endpoint.
- Host-key probing trusts the network on first probe; verify fingerprints out-of-band where possible.
