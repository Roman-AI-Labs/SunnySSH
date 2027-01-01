# SunnySSH 2.0

**SunnySSH** is a universal, scoped gateway by **Roman AI Labs** that gives your AI assistant **Sunny** revocable API and SSH access to every app and machine you own — **without ever exposing your keys or passwords to her**.

SunnySSH is the product. Trading is **not** core: there is no trading logic, no exchange integration, and no DeepSeek-specific code in this app. HardenTrader (or any other service) is simply one possible connector or SSH target you can add yourself.

```
Sunny (any device on your Tailscale network)
        │  HTTP + Authorization: Bearer <revocable token>
        │  Tailscale WireGuard tunnel only — no public exposure, no port forwarding
        ▼
http://<phone-tailscale-100.x>:8787        SunnySSH (Android, Kotlin + Compose)
        │
        ├── GET  /status, /connectors, /hosts, /scopes, /logs
        ├── POST /ssh/{host}/exec ───────► JSch SSH client ──► your hosts
        │                                   key from vault, host key pinned, allowlist
        └── POST /api/{connector}/call ──► OkHttp ──► your apps/services
                                            credential injected from vault
```

**Core promise:** credentials stay on-device in an Android Keystore-encrypted vault. Sunny sends requests over Tailscale with a revocable bearer token. SunnySSH executes them locally using stored credentials and returns only the result. Every action is scoped, audited and revocable.

---

## Download, build and install

- **Package:** `com.sunnyssh.app` · versionName `2.0.0` · versionCode `2`
- **SDK:** minSdk 26 (Android 8.0) · target/compileSdk 36 (Android 16)
- **License:** Apache License 2.0 (see `LICENSE`)
- **Play Store:** release signing, R8 minification, privacy policy, store assets and the full submission checklist are included — see [`docs/PLAY_STORE.md`](docs/PLAY_STORE.md).

### Build from source

Requirements: JDK 17, Android SDK platform 36, build-tools 36.0.0, Gradle wrapper 8.14.3 (included).

```bash
cp local.properties.example local.properties   # point sdk.dir at your Android SDK
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug                   # app/build/outputs/apk/debug/app-debug.apk
```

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

Never commit `keystore.properties`, keystores, `local.properties`, APKs/AABs, or exported vault backups.

### Install steps

1. Install the release APK or debug APK on the Android phone that runs Tailscale:
   ```bash
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```
2. Open **SunnySSH**. The four-step onboarding takes about two minutes (see below).
3. Make sure the Tailscale Android app is connected so the phone has a `100.x` address. SunnySSH binds **only** to `100.64.0.0/10` and never falls back to `0.0.0.0`, Wi-Fi/LAN or loopback.
4. Generate Sunny's token, copy it from the one-time dialog, and give it to Sunny over a trusted channel.
5. Add keys, SSH hosts and connectors. Start the server from the Dashboard or the final onboarding step.

> Upgrading from SunnySSH 1.x (the earlier HardenTrader-focused build): v2 uses fresh storage names (`sunnyssh2_settings`, `sunnyssh_vault_v2`, etc.), shows onboarding again and contains no trading/Kraken/DeepSeek code. No old data is read or migrated.

---

## Onboarding (first run, under 2 minutes)

Four short steps, progress bar visible, dark Material 3 UI:

1. **Welcome — how the model works.** Three plain-language cards: Sunny sends a request over Tailscale with her revocable token → SunnySSH unlocks the vault locally → Sunny receives only the result, never keys or passwords.
2. **Token + Tailscale.** Detects and shows the phone's Tailscale `100.x` address (with refresh). Generates Sunny's bearer token; the one-time, non-dismissible dialog shows it once with **Copy token**. Stored only as a SHA-256 hash. Continue is enabled once a token exists. If Tailscale is not connected yet, the step explains that the server will wait and never bind a public/LAN address.
3. **Key discovery with consent (optional).** Explains discovery, offers **Scan locations** and **Grant folder**. Results list name, type, source and fingerprint only; each item has its own **Approve & import** button (passphrase-protected SSH keys ask for the passphrase). There is no import-all. Can be skipped and done later in Vault.
4. **Safe defaults & finish.** Shows the default read-only scopes (GET endpoints ON, action endpoints OFF; hosts read/allowlist ON and full shell OFF; connectors read ON/write OFF). **Finish & start** starts the foreground API server if a token exists; **Finish without starting** is also available.

---

## Default scopes (read-only by default)

SunnySSH uses **defense in depth**: a call must pass the global endpoint scope, and then the per-host or per-connector scope.

### Global API scopes (`GET /scopes`)

| Scope | Endpoint | Default | Type |
|---|---|---|---|
| `status` | `GET /status` | **ON** | read-only |
| `connectors` | `GET /connectors` | **ON** | read-only |
| `hosts` | `GET /hosts` | **ON** | read-only |
| `logs` | `GET /logs` | **ON** | read-only |
| `scopes` | `GET /scopes` | **ON** | read-only |
| `ssh.exec` | `POST /ssh/{host}/exec` | **OFF** | action |
| `api.call` | `POST /api/{connector}/call` | **OFF** | action |

### Per-resource defaults

| Resource | Default |
|---|---|
| New SSH host | `enabled=true`, `readScope=true`, `allowlistEnabled=true`, `fullShellScope=false`, pinned host key **required** |
| New connector | `enabled=true`, `readEnabled=true`, `writeEnabled=false`; credential required unless auth is NONE |
| Vault | all items encrypted; no scope to read secrets via API (there is no secret endpoint) |

To let Sunny execute an allowlisted SSH command you must enable both the global `ssh.exec` scope **and** the host's read scope. To let Sunny call a connector you must enable both the global `api.call` scope **and** the connector's read (or write) scope.

---

## Key vault

- **What it stores:** SSH private keys (with optional passphrase), API keys, bearer tokens, passwords.
- **Encryption:** AES-256-GCM with a non-exportable key held in **Android Keystore** (`sunnyssh_vault_master_key_v2`). Each vault item is encrypted under its own field name bound as AAD; ciphertext lives in app-private SharedPreferences. Metadata (name, type, fingerprint, optional public key, timestamps, source) is stored in app-private JSON and contains **no secret values**.
- **Never exposed:** secret values are never shown again after entry (only metadata/fingerprint), never logged, never returned by any API endpoint, and never exported in plaintext.
- **Fingerprints:** SSH keys use OpenSSH `SHA256:…` of the public key blob. API keys/tokens/passwords use a short `sha256:` prefix (first 8 bytes hex) — enough to identify, not to recover.
- **Public keys:** SSH public keys are not secrets and can be viewed/copied again from the Vault (e.g. to install in `~/.ssh/authorized_keys`). Private keys are never displayed.

### Adding keys

- **Paste manually:** choose API key, token, password or SSH private key; enter name and secret (masked for non-SSH; multiline for SSH). SSH keys are validated with JSch; encrypted keys require their passphrase.
- **Generate new SSH keypair in-app:** RSA-3072 generated on-device with JSch. Private key goes straight into the vault; only the public key line + fingerprint are shown once with Copy.
- **Import from file:** Android document picker (no storage permission). File content is never displayed; a confirmation dialog shows detected type/fingerprint, name, optional type (for non-SSH) and passphrase (for encrypted SSH keys) before saving.
- **Discover with consent:** see below.

### Encrypted backup / restore (optional)

Vault → **Encrypted backup / restore**:

- **Export:** choose a passphrase (min 8 chars, confirmed). Backup payload (all vault metadata + secrets) is encrypted with **PBKDF2-HMAC-SHA256 (210,000 iterations) + AES-256-GCM** and saved through Android's document picker. Envelope format: `sunnyssh-backup-v1`; no plaintext secrets or names appear in the file.
- **Restore:** choose the encrypted backup file and enter its passphrase. Items are validated (including SSH key loading) before any write; name conflicts reject the whole import without partial changes. Wrong passphrase → `Incorrect passphrase or corrupted backup.`
- If you lose the passphrase, the backup cannot be recovered. Backups are optional; app data/Keystore keys are not backed up by Android (`allowBackup=false`).

---

## Key discovery with consent

**Locations scanned:**

1. **App drop folder** — `filesDir/discovery` inside the app sandbox (useful for adb/run-as/automation or testing with throwaway files).
2. **Termux known paths** — `/data/data/com.termux/files/home/.ssh` and `/data/data/com.termux/files/home/.config`.
   - On standard Android, a normal app cannot read another app's private data (Termux's home is private to Termux's UID). SunnySSH attempts read-only access; if unavailable it reports the source as `SKIP` with an honest explanation. Workarounds: use **Grant folder** with a folder Termux can write to shared storage (e.g. after `termux-setup-storage`), or **Import file** via the system picker. SunnySSH never asks for root, broad storage permissions, or Termux shell access.
3. **Folders you grant** — **Grant folder** uses Android's Storage Access Framework (`OpenDocumentTree`) and persists read-only access to that tree URI. You can forget all granted folders in one tap (**Forget granted folders & clear results**), which releases the persisted permissions.

**What is listed:** only candidate files are considered (SSH key names such as `id_*`, `*.pem`, `*.key`, `*.ppk`; config-like files such as `.env*`, `*.properties`, `*.json`, `*.yaml`, `*.yml`, `*.toml`, `*.ini`, `*.conf`, `*.cfg`; `.pub` files are used only as fingerprint fallback and never imported). Discovery derives metadata internally and exposes **name, type, source, file name and fingerprint ONLY**. Secret values are never rendered, logged, or included in candidate objects/serialization.

**Scan limits:** up to 400 candidate files per scan (200 per granted SAF folder), 200 directories, 4,000 directory entries, depth 4, 256 KiB per file, and a 25-second UI timeout. Heavy media/cache/VCS directories are skipped. For complete results, grant a dedicated keys/credentials folder rather than a large storage root.

**Consent rules:**

- Nothing is imported by scanning. `DiscoverySession` holds candidates and in-memory material; **`approve(candidateId, passphrase?)` imports exactly one explicitly selected item**.
- There is **no import-all** button or API.
- Encrypted SSH keys ask for a passphrase in a dialog; wrong passphrases are rejected and the candidate stays pending.
- Approved items leave the discovery list; unapproved items are discarded when you scan again, clear, or leave the session.
- Duplicate vault names and invalid keys are rejected.

---

## SSH broker

Configure hosts in **Scopes → SSH hosts → Add host**.

### Host fields

- `name` — lowercase slug used in the API path (`/ssh/{host}/exec`), 2–32 chars.
- `hostname` / `port` / `username` — target SSH endpoint.
- `keyId` — SSH key selected from the vault.
- `pinnedFingerprint` — **required** SHA-256 host-key fingerprint (`SHA256:` + 43 base64 chars). Use **Probe & pin host key** (connects, captures the presented host key before auth, fills the field) or paste a known fingerprint. Verify it out-of-band when possible.
- `enabled`, `readScope`, `allowlistEnabled`, `fullShellScope`.

### Host key verification

- Every SSH connection uses `StrictHostKeyChecking=yes` with a custom `HostKeyRepository` that accepts **only** the pinned `SHA256` fingerprint. A mismatch aborts before authentication and returns `502 host_key_mismatch` with pinned vs presented fingerprints. There is no TOFU bypass on exec.
- Authentication is publickey-only using the vault key (optional passphrase decrypted in memory only for the handshake). Exec is non-interactive (no PTY), 10 s connect timeout, 20 s command timeout, stdout capped at 64 KiB, stderr at 16 KiB.

### Command policy (default allowlist ON)

Exact safe-read allowlist (whitespace-normalized; only `[A-Za-z0-9 ._-]`; no shell metacharacters, paths, quotes, `$`, `;`, `|`, redirects, extra args):

```
uptime
date -u
whoami
id
hostname
uname -a
df -h
free -m
```

Policy matrix:

| `enabled` | `readScope` | `allowlistEnabled` | `fullShellScope` | Result |
|---|---|---|---|---|
| false | any | any | any | denied `host_disabled` |
| true | true | true | false | allowlist commands allowed (`mode=read`); everything else denied `command_not_allowed` |
| true | false | true | false | all commands denied |
| true | any | true | true | allowlist commands allowed; non-allowlisted still denied because allowlist is ON |
| true | any | false | false | invalid host config; all denied |
| true | any | false | true | **full shell**: any non-empty non-interactive command ≤ 4000 chars (`mode=full`) |

**Full shell is a separate opt-in scope per host:** you must turn **Full shell opt-in ON** and then turn **Command allowlist OFF** (the UI requires full shell before unlocking the allowlist switch). Both switches show explicit red warnings. Turning full shell off automatically restores the allowlist.

---

## Connectors (API broker)

**Connectors** tab → **Add**. Each connector has its own base URL, auth type, vault credential and read/write scopes.

### Built-in connector definitions (templates)

| Template | Default base URL | Auth |
|---|---|---|
| Generic HTTP API | *(you enter)* | Bearer |
| Home Assistant | `http://homeassistant.local:8123/api` | Bearer |
| GitHub | `https://api.github.com` | Bearer |
| OctoPrint | `http://octopi.local/api` | Custom header `X-Api-Key` |
| Radarr | `http://localhost:7878/api/v3` | Custom header `X-Api-Key` |
| Sonarr | `http://localhost:8989/api/v3` | Custom header `X-Api-Key` |
| ntfy | `https://ntfy.sh` | Bearer |

All fields are editable; templates are starting points, not hard-coded integrations.

### Auth injection

Sunny sends only `method`, `path`, optional `body` and optional `content_type`. SunnySSH injects the credential from the vault and never forwards headers from Sunny:

- `NONE` — no auth header.
- `BEARER` — `Authorization: Bearer <vault value>`.
- `HEADER` — `<headerName>: <vault value>` (reserved headers such as Host, Content-Length, Authorization, Cookie, Proxy-* are rejected).
- `BASIC` — `Authorization: Basic base64(username + ":" + <vault value>)`.

### Connector safety

- **Scopes:** `enabled` master; `readEnabled` (default ON) allows `GET`, `HEAD`; `writeEnabled` (default OFF) allows `POST`, `PUT`, `PATCH`, `DELETE`. Write calls fail with `403 connector_scope_disabled` before any network access unless explicitly enabled.
- **Path safety:** `path` must start with `/`, stay on the connector's configured scheme/host/port, preserve the base URL path prefix, and contain no scheme/host override (`http://…`, `//host`), `.`/`..` segments, encoded dots/slashes (`%2e`, `%2f`, `%5c`), backslashes, whitespace/control chars or `#` fragments. Query strings are allowed.
- **Headers:** only app-controlled `Accept`, `User-Agent`, injected auth, and a validated `Content-Type`; Sunny cannot add or override headers.
- **Limits:** request body ≤ 32 KiB (JSON object/array bodies are serialized; string bodies pass through), response body ≤ 1 MiB (truncated flag), connect 10 s, read 25 s, total 30 s. Redirects are **not followed** so auth headers never leak to another host. Sensitive response headers (`Set-Cookie`, `Proxy-Authenticate`, etc.) are stripped before returning.
- **Credential errors:** missing/undecryptable credential → `409 connector_credential_missing`; errors never contain the credential.

---

## Sunny API reference

### Binding and auth

- **Bind address:** ONLY the phone's Tailscale IPv4 address in `100.64.0.0/10`, port default **8787** (1024–65535 configurable). The server class refuses to bind any other address; the controller never falls back to loopback, Wi-Fi, LAN, cellular or `0.0.0.0`.
- **Transport:** plain HTTP inside the Tailscale WireGuard tunnel (no public-internet exposure, no port forwarding). Do not expose the port through any other interface.
- **Auth:** `Authorization: Bearer <token>` on every request. Token generated in-app (format `sssh_` + 32 random bytes base64url), shown once, stored only as SHA-256 hash inside the Keystore vault. Regenerate/revoke in Settings; the old token is invalid immediately.
- Missing/invalid token → `401` with `WWW-Authenticate: Bearer`.

```bash
export SUNNYSSH_URL="http://100.x.y.z:8787"
export SUNNYSSH_TOKEN="sssh_..."   # generated once in the app
curl -sS -H "Authorization: Bearer $SUNNYSSH_TOKEN" "$SUNNYSSH_URL/status"
```

### Limits

| Limit | Value |
|---|---|
| General rate limit | 60 requests / 60 s per remote IP |
| `POST /ssh/{host}/exec` | 20 / 60 s per IP |
| `POST /api/{connector}/call` | 30 / 60 s per IP |
| Request body | 64 KiB max (`413` above) |
| Request headers | 8 KiB / 64 headers max (`431` above) |
| Connector request body | 32 KiB max |
| SSH command | 4000 chars max (full shell), allowlist ≤ 200 chars |
| SSH output | stdout 64 KiB, stderr 16 KiB |
| Connector response | 1 MiB |
| Inbound socket read timeout | 5 s |

Rate-limited responses: `429` with `Retry-After: <seconds>` and `{"ok":false,"error":"rate_limited",...}`.

### Error shape

```json
{"ok": false, "error": "scope_disabled", "message": "Endpoint disabled in SunnySSH settings (scope: ssh.exec)"}
```

Common codes: `unauthorized`, `scope_disabled`, `rate_limited`, `not_found`, `method_not_allowed`, `invalid_json`, `invalid_request`, `invalid_method`, `invalid_query`, `host_not_found`, `host_disabled`, `command_not_allowed`, `ssh_key_missing`, `host_key_mismatch`, `ssh_error`, `connector_not_found`, `connector_disabled`, `connector_scope_disabled`, `connector_credential_missing`, `connector_error`.

### `GET /status` — scope `status`

Device, server, Tailscale, vault/host/connector counts, global scopes, audit count. No secrets.

```bash
curl -sS -H "Authorization: Bearer $SUNNYSSH_TOKEN" "$SUNNYSSH_URL/status"
```

```json
{
  "ok": true,
  "service": "sunnyssh",
  "product": "SunnySSH",
  "vendor": "Roman AI Labs",
  "version": "2.0.0",
  "timestamp": 1800000000.0,
  "time": "2027-01-15T08:00:00Z",
  "device": {"model": "Pixel …", "android_version": "15", "sdk_int": 35, "app_version": "2.0.0"},
  "server": {"listening": true, "url": "http://100.x.y.z:8787", "port": 8787, "bind_policy": "Tailscale 100.64.0.0/10 only (never 0.0.0.0, LAN or loopback)"},
  "tailscale": {"ip": "100.x.y.z", "listening": true},
  "vault": {"items": 3, "ssh_keys": 1, "api_keys": 1, "tokens": 1, "passwords": 0},
  "hosts": {"count": 1, "enabled": 1, "full_shell_enabled": 0},
  "connectors": {"count": 1, "enabled": 1, "write_enabled": 0},
  "scopes": {"global_active": 5, "global_total": 7, "status": true, "connectors": true, "hosts": true, "ssh.exec": false, "api.call": false, "logs": true, "scopes": true},
  "audit": {"entries": 42}
}
```

### `GET /connectors` — scope `connectors`

Lists connectors: name, label, template, base URL, auth type, header name/username when relevant, vault credential **name only**, and scopes. Never credential id/value.

```json
{
  "ok": true, "count": 1,
  "connectors": [{
    "name": "home", "label": "Home Assistant", "template": "home_assistant",
    "base_url": "http://homeassistant.local:8123/api", "auth_type": "bearer",
    "credential_name": "Home Assistant token",
    "scopes": {"enabled": true, "read": true, "write": false},
    "read_methods": ["GET", "HEAD"], "write_methods": ["POST", "PUT", "PATCH", "DELETE"],
    "call_endpoint": "/api/home/call"
  }]
}
```

### `GET /hosts` — scope `hosts`

Lists hosts: name, hostname, port, username, vault key **name + public fingerprint**, enabled, scopes (`read`, `allowlist`, `full_shell`), pinned host-key fingerprint, allowlist commands, exec endpoint. No private keys.

### `GET /scopes` — scope `scopes`

Returns `{ok, global:{<scope>:{enabled,default,read_only,endpoint,description}}, hosts:[{name,enabled,read,allowlist,full_shell}], connectors:[{name,enabled,read,write}]}`.

### `GET /logs?limit=N` — scope `logs`

Returns audit entries newest first. `limit` default 50, clamped 1–200; non-integer → `400 invalid_query`. The current `/logs` request is audited after the response, so it does not appear in its own entries.

Entry fields: `id, timestamp, time, endpoint, method, path, scope, source, remote_ip, status, result, ok, detail, duration_ms`.

### `POST /ssh/{host}/exec` — scope `ssh.exec` + host policy

Body: `{"command": "uptime"}` (only `command`; unknown fields rejected). `{host}` is the configured slug.

```bash
curl -sS -X POST "$SUNNYSSH_URL/ssh/thinkcentre/exec" \
  -H "Authorization: Bearer $SUNNYSSH_TOKEN" -H "Content-Type: application/json" \
  -d '{"command":"uptime"}'
```

```json
{
  "ok": true, "host": "thinkcentre", "mode": "read", "exit_code": 0,
  "stdout": " 08:00:00 up 12 days,  3:21,  1 user,  load average: 0.12, 0.08, 0.05\n",
  "stderr": "", "stdout_truncated": false, "stderr_truncated": false, "duration_ms": 184
}
```

- Non-zero remote exit codes are still `200` with `exit_code` set; SSH transport/auth/host-key errors are `502`.
- Audit detail records host, mode, exit code and duration — **not the command**.
- `403 command_not_allowed` when host policy denies; `403 host_disabled`; `404 host_not_found`; `409 ssh_key_missing`; `502 host_key_mismatch` / `ssh_error`.

### `POST /api/{connector}/call` — scope `api.call` + connector scopes

Body fields: `method` (GET/HEAD/POST/PUT/PATCH/DELETE), `path` (relative to base URL, starts with `/`), optional `body` (JSON value or string), optional `content_type`. Unknown fields rejected.

```bash
curl -sS -X POST "$SUNNYSSH_URL/api/home/call" \
  -H "Authorization: Bearer $SUNNYSSH_TOKEN" -H "Content-Type: application/json" \
  -d '{"method":"GET","path":"/states?limit=2"}'
```

```json
{
  "ok": true, "connector": "home", "method": "GET", "status": 200,
  "headers": {"Content-Type": "application/json"},
  "body": "[{\"entity_id\":\"light.kitchen\",\"state\":\"off\"}]",
  "truncated": false, "duration_ms": 142
}
```

- `ok: true` means the broker executed the call; `status` is the **upstream** HTTP status (even 4xx/5xx are returned with their body, headers and `ok: true`). Broker/validation failures use the error shape and non-2xx.
- Write request example:
  ```bash
  curl -sS -X POST "$SUNNYSSH_URL/api/home/call" \
    -H "Authorization: Bearer $SUNNYSSH_TOKEN" -H "Content-Type: application/json" \
    -d '{"method":"POST","path":"/services/light/turn_on","body":{"entity_id":"light.kitchen"}}'
  ```
- Audit detail records connector, method, upstream status and duration — not path, body or credential.

---

## Kill switch

- **Dashboard:** red **KILL SWITCH · REVOKE TOKEN & STOP SERVER** button. **One tap** revokes Sunny's token, stops the API server, stops the foreground service and writes an `APP /kill-switch` audit entry (`scope=kill_switch`). There is no confirmation dialog by design.
- **Notification:** the ongoing notification also has a **Kill switch** action (and a **Stop server** action that only stops the server without revoking the token).
- After a kill switch, Sunny cannot reconnect until you generate a new token in Settings and share it again. The vault, hosts and connectors remain intact.

---

## Audit log

- Every API request is recorded, including `401`, `403`, `404`, `405`, `429`, `5xx`, disabled scopes and malformed HTTP parse errors: timestamp, endpoint, method, path, scope, source (`sunny@<ip>`, `anonymous@<ip>`), remote IP, status, result, detail, duration.
- Every in-app action is recorded with method `APP`, source `app-ui`, and a scope such as `vault`, `discovery`, `config`, `token`, `server`, `kill_switch`, `onboarding`, `audit`.
- Stored as append-only JSONL in app-private storage, max 3000 entries in memory/UI, compacted when file exceeds 3 MiB.
- Details are sanitized: `Bearer …`, `Basic …`, `api_key=…`, `token=…`, `secret=…`, `password=…`, `passphrase=…`, private-key blocks are redacted; details are truncated to 300 chars. Request bodies, headers, tokens and secret values are never stored.
- **View:** Dashboard → Recent audit → **View all**, or Settings → **Open audit log**. Filter All/API/App/Errors.
- **Export:** Audit screen → **Export** → system document picker (default `sunnyssh-audit-YYYYMMDD-HHmmss.json`). Export contains `service`, `exported_at`, `count`, `entries`.

---

## UI overview

Five bottom-navigation tabs, Material 3 dark theme, accessible labels/content descriptions, large touch targets:

- **Home (Dashboard):** server card (URL, Tailscale IP, scopes on, start/stop), one-tap kill switch, vault/hosts/connectors/audit stat cards, SSH hosts list, connectors list, recent audit (6 entries) with View all.
- **Vault:** add key, generate SSH key, import file, discover keys (expandable consent panel), encrypted backup/restore; items listed by type/name/fingerprint/source/date with Public key and Delete actions. No secret values shown after entry.
- **Connectors:** connector cards with base URL/auth/credential name/scope pills; add/edit dialog with templates, auth type, credential picker from vault, read/write/enabled toggles; delete confirmation.
- **Scopes:** global API endpoint toggles, SSH hosts management (cards with key name, pinned host key, scope pills; add/edit dialog with key picker, Probe & pin host key, read/allowlist/full-shell switches), safe-read allowlist reference.
- **Settings:** server start/stop, port, start on boot, Tailscale IP refresh, token generate/regenerate/revoke (one-time reveal dialog), audit log & onboarding restart, privacy/data-handling summary, permissions & about.
- **Audit (overlay):** filterable log viewer with JSON export.

---

## Foreground service, notification, start on boot

- The API server runs in `SunnySshService` (`foregroundServiceType="specialUse"`), with an ongoing, silent, low-importance notification showing URL, active scopes, host/connector counts, plus **Stop server** and **Kill switch** actions.
- Reconciles every 2 s: starts when a token exists and Tailscale `100.x` is available; waits when Tailscale is down; stops/restarts on token revoke, port change, or Tailscale IP change. Never falls back to another interface.
- **Start on boot** (default OFF) starts the service after `BOOT_COMPLETED` or app update. Android/OEM battery restrictions can delay or block foreground-service starts from boot; open the app once or exempt SunnySSH from battery optimization if needed.

---

## Privacy policy summary

- **No analytics, trackers, ads, or crash-reporting SDKs.** No third-party SDK sends data anywhere.
- **Data collected/stored on device:** vault metadata and Keystore-encrypted secrets; SSH host and connector configuration; bearer token hash; audit log; app settings. All in app-private storage.
- **Data leaving the device:** only (a) requests to SSH hosts and connector base URLs **you configure**, carrying the vault credentials you assigned, and (b) Tailscale traffic to/from devices on your tailnet that hold Sunny's token. No data is sent to Roman AI Labs or any other party.
- **User controls:** revoke/regenerate token; one-tap kill switch; delete vault items/hosts/connectors; forget granted discovery folders; export audit log; export encrypted vault backup; clear app data/uninstall (destroys vault unless backed up).
- **Retention:** data remains on device until you delete it or uninstall the app. Audit log is capped at 3000 entries and compacted. Discovery material is in-memory only and discarded on clear/rescan/exit.
- **Permissions:** see next section; no contacts, location, camera, microphone, SMS, call logs, accessibility, or broad storage permissions.
- **Children/ads:** not directed at children; no advertising.
- **Contact:** Roman AI Labs (publisher of SunnySSH). The full policy is in [`PRIVACY.md`](PRIVACY.md); host it at a public HTTPS URL before publishing on Play.

---

## Permissions (Play-policy-safe, each justified)

| Permission | Why it is needed |
|---|---|
| `INTERNET` | Tailscale API server, SSH connections to configured hosts, HTTP calls to configured connectors. |
| `ACCESS_NETWORK_STATE` | Detect network/Tailscale availability for the gateway status. |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_SPECIAL_USE` | Keep the user-controlled, Tailscale-only local API gateway running while backgrounded, with an ongoing notification and stop/kill actions. |
| `POST_NOTIFICATIONS` | Android 13+ permission for the foreground service notification. |
| `RECEIVE_BOOT_COMPLETED` | Optional user-enabled **Start on boot** for the API server. |

**Not requested:** storage, contacts, location, camera, microphone, phone, SMS, accessibility, `QUERY_ALL_PACKAGES`, root, Termux permissions. File selection and folder grants use Android's Storage Access Framework only. `usesCleartextTraffic=true` is intentional because user-configured connectors (e.g. local Home Assistant/OctoPrint) and the Tailscale-only API use HTTP; prefer HTTPS for connectors where the remote supports it. The inbound API is never exposed outside Tailscale.

---

## Security model and limitations

- **Tailscale-only API:** enforced by `TailscaleHttpServer.start()` (`require(TailscaleAddress.isTailscale(bindAddress))`) and `ApiServerController` (rejects non-`100.64.0.0/10` addresses, no fallback). Anyone who can reach the phone's Tailscale IP and has the bearer token can call enabled scopes. Protect the token; revoke/regenerate if leaked; use Tailscale ACLs/tags for defense in depth.
- **Token:** 256 bits of randomness; hash stored only; constant-time comparison; immediate invalidation on revoke/regenerate/kill switch. Rate limiting per remote IP (60/min general, 20/min SSH, 30/min API).
- **Vault:** Android Keystore non-exportable AES-256-GCM key. Secrets are decrypted only in memory for the specific outbound request. A compromised/unlocked device with root access could potentially instrument the app; Keystore protects data at rest and app-private storage blocks other apps. App backups are disabled.
- **SSH:** publickey-only, pinned host keys, non-interactive exec, strict allowlist by default. Full shell is a dangerous opt-in per host; enabling it lets Sunny run arbitrary commands with your SSH user's privileges. Review commands, use least-privilege host accounts, and prefer the allowlist.
- **Connectors:** credential injection only; Sunny cannot set arbitrary headers; path constrained to the configured origin; redirects disabled; response cap; write scope opt-in. A malicious/compromised connector endpoint can, of course, see the credential you assigned to it — only configure endpoints you trust.
- **Discovery:** metadata-only listing; explicit per-item approval; no import-all; secret values never rendered. Reading candidate files internally is required to derive fingerprints/import; scanning is bounded to 400 files, depth 4, 256 KiB per file, and skips symlink escapes and common cache/VCS dirs.
- **Termux private storage:** not readable by normal Android apps; discovery reports this honestly and uses SAF folder grants or file import instead. No Termux shell/root bridge exists in v2.
- **No trading logic:** SunnySSH does not place trades or talk to exchanges/LLMs. HardenTrader or similar is just a host/connector if you configure it.
- **Known limitations:** host key probing trusts the network on first probe (verify fingerprints out-of-band when possible); `free -m`/`df -h` output depends on the remote OS; connector calls use OkHttp with one safe retry for idempotent GET/HEAD requests only (writes are never auto-retried) and redirects disabled; RSA-3072 key generation can take a few seconds on older phones; Android OEMs may restrict start-on-boot foreground services.

---

## Build, tests and project layout

Requirements: JDK 17, Android SDK platform 36, build-tools 36.0.0, Gradle wrapper 8.14.3 (included). Dependencies: Compose BOM 2024.10.01, Kotlin 1.9.25, AGP 8.7.3, JSch 2.28.10, BouncyCastle bcprov-jdk18on 1.86 (Ed25519/Ed448 support for JSch), OkHttp 4.12.0, kotlinx-serialization-json 1.6.3.

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
./gradlew :app:bundleRelease :app:assembleRelease   # needs keystore.properties
```

- Debug APK: `app/build/outputs/apk/debug/app-debug.apk`
- Release APK: `app/build/outputs/apk/release/app-release.apk`
- Play upload bundle: `app/build/outputs/bundle/release/app-release.aab`

Release builds use R8 minification and resource shrinking (`app/proguard-rules.pro`). See `docs/PLAY_STORE.md` for signing, Play Console declarations, Data Safety answers, store listing copy and the pre-submission checklist. Project policies: [`PRIVACY.md`](PRIVACY.md), [`SECURITY.md`](SECURITY.md), [`CONTRIBUTING.md`](CONTRIBUTING.md), [`CHANGELOG.md`](CHANGELOG.md).

### Unit tests — 50 passed, 0 failed

| Suite | Tests | Focus |
|---|---|---|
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

### Device verification (wireless debugging / ProotADB)

Tested on a physical SM-S901W (Android 16, API 36) via ProotADB wireless debugging using throwaway keys, a throwaway local sshd, and a throwaway local HTTP echo server — no real user keys or external accounts were used.

Verified on-device: onboarding (welcome → token/Tailscale → discovery → finish/start), token regenerate, server start/stop, Tailscale-only API `/status`, `/scopes`, `/hosts`, `/connectors`, `/logs`, token auth failures, scope-disabled `403`s, rate limiting, folder grant via system document picker, discovery scan and per-item approval (including passphrase-protected SSH key), manual add, RSA-3072 key generation, file import, encrypted backup export/restore, host add with Probe & pin, allowlisted SSH exec, full-shell opt-in exec, host-key mismatch rejection, Ed25519 and passphrase-protected RSA key authentication, connector add, auth-injected GET, opt-in POST body, path-traversal rejection, redirects not followed, audit viewer/export (no secrets in export), and the one-tap kill switch (token revoked, server stopped). Test artifacts were removed afterward.

Bugs found and fixed during this verification:

- **Folder grant crash on Android ICU:** discovery's placeholder regex used an unescaped closing brace inside a template-style placeholder, which Android's regex engine rejected (`PatternSyntaxException`), crashing the app on the first scan after granting a folder. Replaced with explicit placeholder logic; added regression test.
- **Folder grant persistence:** settings now use synchronous `commit()` so granted folders survive process death.
- **Large-folder scan:** granted-folder traversal is bounded (200 candidate files, 200 directories, 4,000 entries, depth 4), skips heavy media/cache/VCS dirs, and UI scans time out after 25 s with an audited error instead of spinning indefinitely.
- **Ed25519 on Android:** added BouncyCastle so JSch can authenticate with modern Ed25519 user keys and negotiate Ed25519 host keys. Host keys are pinned using the fingerprint from the same probe/exec configuration; re-probe if a host's key set changes.
- **Connector connection reuse:** removed the hard `retryOnConnectionFailure(false)` and added one safe retry for idempotent GET/HEAD calls on stale keep-alive connections; writes are never retried, and redirects remain disabled.

### Project layout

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
app/src/test/java/com/sunnyssh/app/   Unit tests listed above
docs/PLAY_STORE.md                    Play Store release checklist, declarations, listing copy
store-assets/                         Play icon 512×512 and feature graphic 1024×500
PRIVACY.md · SECURITY.md · CONTRIBUTING.md · CHANGELOG.md · LICENSE
```

---

## License

Copyright 2027 Roman AI Labs.

Licensed under the Apache License, Version 2.0. You may obtain a copy of the License at `LICENSE` or <http://www.apache.org/licenses/LICENSE-2.0>. Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.

---

## Development constraints honored

- **No existing user keys were read or copied during development.** Discovery/import code was built and tested only with throwaway keys and temporary files generated in tests.
- **Never auto-imports:** scanning never writes to the vault; only an explicit per-item approval imports one candidate.
- **Never exposes secrets:** no API endpoint returns secret values; logs, audit, errors, metadata files and backups contain no plaintext secrets; UI never displays a secret after entry (only fingerprints, and public keys for SSH).
- **No trading logic or vendor-specific integrations:** no Kraken/DeepSeek/HardenTrader code in core. The old v1 trading-focused source was replaced; HardenTrader can be added as an SSH host or connector if desired.
- **No public-internet exposure / port forwarding:** API server binds only to Tailscale `100.64.0.0/10` and refuses everything else.
