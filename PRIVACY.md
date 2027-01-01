# SunnySSH Privacy Policy

**Effective date:** January 1, 2027
**Publisher:** Roman AI Labs
**App:** SunnySSH (`com.sunnyssh.app`)

> Before publishing on Google Play, replace the contact placeholder below with a monitored support email and host this document at a public HTTPS URL (for example GitHub Pages). The Play Console listing must use that URL.

## Summary

SunnySSH is a local, on-device gateway that gives **you** control over how an AI assistant (for example Muse or a Grok bot) reaches machines and services **you own**. SunnySSH has **no analytics, no advertising, no trackers, and no crash-reporting SDKs**. Roman AI Labs does not collect, receive, sell, or share your data.

## Data stored on your device

SunnySSH stores the following only in app-private storage on your Android device:

- **Vault metadata** — names, types, public fingerprints, optional SSH public keys, timestamps, and import source labels.
- **Vault secrets** — SSH private keys (and optional passphrases), API keys, bearer tokens, and passwords, encrypted with AES-256-GCM using a non-exportable Android Keystore key.
- **Configuration** — SSH host entries (hostnames, usernames, pinned host-key fingerprints, scope toggles), connector entries (base URLs, auth type, scope toggles), server port, scope settings, start-on-boot preference, and folder-grant references for discovery.
- **Token metadata** — a one-way SHA-256 hash of the assistant's gateway bearer token and non-secret display metadata (prefix, last four characters, creation time). The plaintext token is shown once and is never stored.
- **Audit log** — timestamp, endpoint, method, path, scope, source label/IP, result, duration and a short redacted detail for API requests and in-app actions. Request bodies, headers, tokens, passwords, private keys and secret values are not written to the audit log.
- **Discovery session** — candidate metadata and in-memory secret material for discovered items, held only until you approve an item, clear results, rescan, or leave the app.

## Data that leaves your device

SunnySSH transmits data only in these user-configured cases:

1. **SSH commands and results** to SSH hosts you configure, using keys from your vault and pinned host-key fingerprints.
2. **HTTP connector requests and responses** to base URLs you configure, with the credential you assigned to that connector injected by the app.
3. **Incoming API requests** from devices on your Tailscale network that present your gateway bearer token. Responses may include status metadata, configured host/connector metadata, command output, or connector responses.

Some user-configured connectors may use plain HTTP (for example a local Home Assistant or OctoPrint instance). In that case traffic between your phone and that endpoint is not encrypted by SunnySSH. Prefer HTTPS where the endpoint supports it. SunnySSH's own API binds only to the device's Tailscale `100.64.0.0/10` interface, which is encrypted by Tailscale; it is never bound to `0.0.0.0`, Wi-Fi/LAN, or the public internet.

Roman AI Labs does not operate any backend service for SunnySSH and receives none of this data.

## Permissions and why they are used

- **Internet / network state** — Tailscale-only API server, SSH connections, HTTP connector calls.
- **Foreground service (special use)** — keeps the user-enabled local API gateway running while the app is backgrounded, with an ongoing notification and Stop / Kill switch actions.
- **Notifications** — displays the foreground-service notification on Android 13+.
- **Receive boot completed** — optional, user-enabled "Start on boot" for the local API server.

SunnySSH does **not** request storage, contacts, location, camera, microphone, phone, SMS, accessibility, or `QUERY_ALL_PACKAGES` permissions. File and folder access uses Android's system document picker (Storage Access Framework); you choose each file or folder, and you can revoke folder grants in the app at any time.

## Retention and deletion

Data remains on your device until you delete it or uninstall the app. In the app you can delete vault items, hosts, connectors, audit entries by clearing app data, forget granted discovery folders, revoke/regenerate the bearer token, and engage the Kill switch (revokes the token and stops the server). Uninstalling the app or clearing app data destroys the Keystore-encrypted vault and all local settings.

Encrypted vault backups are optional and created only when you export one. They are encrypted with a passphrase you choose (PBKDF2-HMAC-SHA256 + AES-256-GCM) and saved wherever you choose via the system document picker. If you lose the passphrase, the backup cannot be recovered.

## Security

- Secrets are encrypted at rest with Android Keystore (AES-256-GCM, per-field AAD).
- Bearer tokens are stored only as SHA-256 hashes and are compared in constant time.
- API access is scoped globally and per host/connector, rate-limited, audited, and revocable.
- SSH host keys are verified against pinned SHA-256 fingerprints.
- Android cloud backup is disabled for the app (`allowBackup=false`).

No method of electronic storage is completely secure. You are responsible for protecting your device lock screen, Tailscale account, backup passphrase, and exported backups.

## Children

SunnySSH is a developer/power-user tool intended for adults and is not directed to children under 13. Roman AI Labs does not knowingly collect personal information from children.

## Changes

If this policy changes, the updated version will be published at the same URL with a new effective date and reflected in the app's repository changelog.

## Contact

Roman AI Labs — **[INSERT SUPPORT EMAIL BEFORE PUBLISHING]**
