# SunnySSH API Reference

SunnySSH speaks plain HTTP + JSON. Any assistant or automation tool that can reach the phone's Tailscale address can use it — Muse, a Grok bot, a script, or your own app. The assistant never receives your stored keys or passwords.

## Base URL and authentication

- **Base URL:** `http://<phone-tailscale-ip>:8787` (the port is configurable in Settings).
- **Binding:** the server listens **only** on the phone's Tailscale IPv4 address in `100.64.0.0/10`. It never binds `0.0.0.0`, Wi-Fi/LAN, loopback, or the public internet.
- **Transport:** plain HTTP inside the Tailscale WireGuard tunnel. Do not port-forward or expose the port on another interface.
- **Auth:** send `Authorization: Bearer <token>` on every request. Generate the token once in the app; it is shown once and stored only as a SHA-256 hash in the Keystore-encrypted vault. Regenerate/revoke in Settings; the old token stops working immediately.
- Missing or invalid token → `401` with `WWW-Authenticate: Bearer`.

```bash
export SUNNYSSH_URL="http://100.x.y.z:8787"
export SUNNYSSH_TOKEN="sssh_..."   # generated once in the app

curl -sS -H "Authorization: Bearer $SUNNYSSH_TOKEN" "$SUNNYSSH_URL/status"
```

## Scopes: two locks must open

A request must pass the **global endpoint scope** and then the **per-host or per-connector scope**.

### Global scopes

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
| Vault | all items encrypted; no API endpoint returns secret values |

To let your assistant run an allowlisted SSH command, enable both the global `ssh.exec` scope and the host's read scope. To let it call a connector, enable both the global `api.call` scope and the connector's read (or write) scope.

## Limits

| Limit | Value |
|---|---|
| General rate limit | 60 requests / 60 s per remote IP |
| `POST /ssh/{host}/exec` | 20 / 60 s per IP |
| `POST /api/{connector}/call` | 30 / 60 s per IP |
| Request body | 64 KiB max (`413` above) |
| Request headers | 8 KiB / 64 headers max (`431` above) |
| Connector request body | 32 KiB max |
| SSH command | 4000 chars max (full shell), allowlist commands ≤ 200 chars |
| SSH output | stdout 64 KiB, stderr 16 KiB |
| Connector response | 1 MiB |
| Inbound socket read timeout | 5 s |

Rate-limited responses return `429`, a `Retry-After: <seconds>` header, and the error JSON shape.

## Error shape

```json
{"ok": false, "error": "scope_disabled", "message": "Endpoint disabled in SunnySSH settings (scope: ssh.exec)"}
```

Common codes: `unauthorized`, `scope_disabled`, `rate_limited`, `not_found`, `method_not_allowed`, `invalid_json`, `invalid_request`, `invalid_method`, `invalid_query`, `host_not_found`, `host_disabled`, `command_not_allowed`, `ssh_key_missing`, `host_key_mismatch`, `ssh_error`, `connector_not_found`, `connector_disabled`, `connector_scope_disabled`, `connector_credential_missing`, `connector_error`.

## Endpoints

### `GET /status` — scope `status`

Returns device, server, Tailscale, vault/host/connector counts, global scopes, and audit count. No secrets.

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

Lists connectors: name, label, template, base URL, auth type, header name/username when relevant, vault credential **name only**, and scopes. Never credential id or value.

```json
{
  "ok": true,
  "count": 1,
  "connectors": [{
    "name": "home",
    "label": "Home Assistant",
    "template": "home_assistant",
    "base_url": "http://homeassistant.local:8123/api",
    "auth_type": "bearer",
    "credential_name": "Home Assistant token",
    "scopes": {"enabled": true, "read": true, "write": false},
    "read_methods": ["GET", "HEAD"],
    "write_methods": ["POST", "PUT", "PATCH", "DELETE"],
    "call_endpoint": "/api/home/call"
  }]
}
```

### `GET /hosts` — scope `hosts`

Lists approved hosts: name, hostname, port, username, vault key **name + public fingerprint**, enabled, scopes (`read`, `allowlist`, `full_shell`), pinned host-key fingerprint (`host_key_pinned`), last successful connection (`last_success_at`), allowlist commands, and exec endpoint. No private keys or credential values.

The response also returns discovered-but-not-approved hosts separately:

```json
{
  "ok": true,
  "count": 1,
  "hosts": [ ... approved hosts ... ],
  "discovered_count": 2,
  "discovered_hosts": [
    {
      "alias": "gpu",
      "hostname": "192.0.2.10",
      "port": 2222,
      "username": "alice",
      "identity_file": "~/.ssh/id_ed25519",
      "key_name": "id_ed25519",
      "key_fingerprint": "SHA256:…",
      "key_encrypted": false,
      "source": "Termux ~/.ssh",
      "from_known_hosts": false,
      "note": null,
      "approved": false
    }
  ]
}
```

Discovered hosts are metadata only (from SSH config / known_hosts) and never include private key material. They disappear from `discovered_hosts` after explicit approval in the app. `GET /hosts` does not import anything.

### `GET /scopes` — scope `scopes`

Returns `{ok, global:{<scope>:{enabled,default,read_only,endpoint,description}}, hosts:[{name,enabled,read,allowlist,full_shell}], connectors:[{name,enabled,read,write}]}`.

### `GET /logs?limit=N` — scope `logs`

Returns audit entries newest first. `limit` defaults to 50 and is clamped to 1–200; a non-integer returns `400 invalid_query`. The current `/logs` request is audited after the response, so it does not appear in its own entries.

Entry fields: `id, timestamp, time, endpoint, method, path, scope, source, remote_ip, status, result, ok, detail, duration_ms`. Authenticated API requests are currently labeled `source: "sunny@<ip>"` by the app.

### `POST /ssh/{host}/exec` — scope `ssh.exec` + host policy

Body: `{"command": "uptime"}` (only `command`; unknown fields are rejected). `{host}` is the configured host slug.

```bash
curl -sS -X POST "$SUNNYSSH_URL/ssh/thinkcentre/exec" \
  -H "Authorization: Bearer $SUNNYSSH_TOKEN" -H "Content-Type: application/json" \
  -d '{"command":"uptime"}'
```

```json
{
  "ok": true,
  "host": "thinkcentre",
  "mode": "read",
  "exit_code": 0,
  "stdout": " 08:00:00 up 12 days,  3:21,  1 user,  load average: 0.12, 0.08, 0.05\n",
  "stderr": "",
  "stdout_truncated": false,
  "stderr_truncated": false,
  "duration_ms": 184
}
```

- Non-zero remote exit codes are still `200` with `exit_code` set; SSH transport/auth/host-key errors are `502`.
- Audit detail records host, mode, exit code and duration — **not the command**.
- `403 command_not_allowed` when host policy denies; `403 host_disabled`; `404 host_not_found`; `409 ssh_key_missing`; `409 host_key_unpinned` (open Scopes → Test to confirm and pin the first host key); `502 host_key_mismatch` / `ssh_error`.
- A changed host key is never auto-accepted. The API returns `502 host_key_mismatch`; the user must confirm the explicit "Server was rebuilt, re-pin" flow in the app.

### `POST /api/{connector}/call` — scope `api.call` + connector scopes

Body fields: `method` (GET/HEAD/POST/PUT/PATCH/DELETE), `path` (relative to base URL, starts with `/`), optional `body` (JSON value or string), optional `content_type`. Unknown fields are rejected.

```bash
curl -sS -X POST "$SUNNYSSH_URL/api/home/call" \
  -H "Authorization: Bearer $SUNNYSSH_TOKEN" -H "Content-Type: application/json" \
  -d '{"method":"GET","path":"/states?limit=2"}'
```

```json
{
  "ok": true,
  "connector": "home",
  "method": "GET",
  "status": 200,
  "headers": {"Content-Type": "application/json"},
  "body": "[{\"entity_id\":\"light.kitchen\",\"state\":\"off\"}]",
  "truncated": false,
  "duration_ms": 142
}
```

- `ok: true` means the broker executed the call; `status` is the **upstream** HTTP status (4xx/5xx responses are returned with their body, headers, and `ok: true`). Broker/validation failures use the error shape and a non-2xx status.
- Write example:

```bash
curl -sS -X POST "$SUNNYSSH_URL/api/home/call" \
  -H "Authorization: Bearer $SUNNYSSH_TOKEN" -H "Content-Type: application/json" \
  -d '{"method":"POST","path":"/services/light/turn_on","body":{"entity_id":"light.kitchen"}}'
```

- Audit detail records connector, method, upstream status, and duration — not path, body, or credential.

## SSH host key verification and command policy

- Every SSH connection uses `StrictHostKeyChecking=yes` with a custom `HostKeyRepository` that accepts **only** the pinned `SHA256` fingerprint. A mismatch aborts before authentication and returns `502 host_key_mismatch` with pinned vs presented fingerprints. There is no TOFU bypass on exec.
- Authentication is publickey-only using the vault key (optional passphrase decrypted in memory only for the handshake). Exec is non-interactive (no PTY), 10 s connect timeout, 20 s command timeout, stdout capped at 64 KiB, stderr at 16 KiB.
- Exact safe-read allowlist (whitespace-normalized; only `[A-Za-z0-9 ._-]`; no shell metacharacters, paths, quotes, `$`, `;`, `|`, redirects, extra args):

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

| `enabled` | `readScope` | `allowlistEnabled` | `fullShellScope` | Result |
|---|---|---|---|---|
| false | any | any | any | denied `host_disabled` |
| true | true | true | false | allowlist commands allowed (`mode=read`); everything else denied `command_not_allowed` |
| true | false | true | false | all commands denied |
| true | any | true | true | allowlist commands allowed; non-allowlisted still denied because allowlist is ON |
| true | any | false | false | invalid host config; all denied |
| true | any | false | true | **full shell**: any non-empty non-interactive command ≤ 4000 chars (`mode=full`) |

**Full shell is a separate opt-in scope per host:** turn **Full shell opt-in ON** and then turn **Command allowlist OFF** (the UI requires full shell before unlocking the allowlist switch). Both switches show explicit red warnings. Turning full shell off automatically restores the allowlist.

## Connector auth injection and safety

The assistant sends only `method`, `path`, optional `body`, and optional `content_type`. SunnySSH injects the credential from the vault and never forwards headers from the assistant:

- `NONE` — no auth header.
- `BEARER` — `Authorization: Bearer <vault value>`.
- `HEADER` — `<headerName>: <vault value>` (reserved headers such as Host, Content-Length, Authorization, Cookie, Proxy-* are rejected).
- `BASIC` — `Authorization: Basic base64(username + ":" + <vault value>)`.

Safety rules:

- **Scopes:** `enabled` master; `readEnabled` (default ON) allows `GET`, `HEAD`; `writeEnabled` (default OFF) allows `POST`, `PUT`, `PATCH`, `DELETE`. Write calls fail with `403 connector_scope_disabled` before any network access unless explicitly enabled.
- **Path safety:** `path` must start with `/`, stay on the connector's configured scheme/host/port, preserve the base URL path prefix, and contain no scheme/host override (`http://…`, `//host`), `.`/`..` segments, encoded dots/slashes (`%2e`, `%2f`, `%5c`), backslashes, whitespace/control chars, or `#` fragments. Query strings are allowed.
- **Headers:** only app-controlled `Accept`, `User-Agent`, injected auth, and a validated `Content-Type`; the assistant cannot add or override headers.
- **Limits:** request body ≤ 32 KiB (JSON object/array bodies are serialized; string bodies pass through), response body ≤ 1 MiB (truncated flag), connect 10 s, read 25 s, total 30 s. Redirects are **not followed** so auth headers never leak to another host. Sensitive response headers (`Set-Cookie`, `Proxy-Authenticate`, etc.) are stripped before returning.
- **Credential errors:** missing/undecryptable credential → `409 connector_credential_missing`; errors never contain the credential.

## Audit log

- Every API request is recorded, including `401`, `403`, `404`, `405`, `429`, `5xx`, disabled scopes, and malformed HTTP parse errors: timestamp, endpoint, method, path, scope, source, remote IP, status, result, detail, duration.
- Every in-app action is recorded with method `APP`, source `app-ui`, and a scope such as `vault`, `discovery`, `config`, `token`, `server`, `kill_switch`, `onboarding`, or `audit`.
- Stored as append-only JSONL in app-private storage; max 3000 entries in memory/UI, compacted when the file exceeds 3 MiB.
- Details are sanitized: `Bearer …`, `Basic …`, `api_key=…`, `token=…`, `secret=…`, `password=…`, `passphrase=…`, and private-key blocks are redacted; details are truncated to 300 chars. Request bodies, headers, tokens, and secret values are never stored.
- View in **Home → Recent audit → View all** or **Settings → Open audit log**. Export from the Audit screen to JSON via the system document picker.
