# Google Play Store Release Guide — SunnySSH

This checklist covers everything needed to submit SunnySSH 2.0.0 (versionCode 2) to Google Play. Items marked **manual** must be completed in Play Console or with your own accounts.

## 1. Build and signing status

- **Package:** `com.sunnyssh.app`
- **Version:** `2.0.0` (versionCode `2`)
- **Target/compile SDK:** 36 (Android 16) — meets Google Play's target API requirement in effect since August 31, 2026.
- **Min SDK:** 26 (Android 8.0)
- **Release build:** R8 minification + resource shrinking enabled; ProGuard rules in `app/proguard-rules.pro`.
- **Signing:** release signing reads a local, git-ignored `keystore.properties`:

  ```properties
  storeFile=/absolute/path/to/upload-keystore.jks
  storePassword=...
  keyAlias=sunnyssh-upload
  keyPassword=...
  ```

- Build outputs:
  - App Bundle (upload to Play): `app/build/outputs/bundle/release/app-release.aab`
  - Release APK (sideload/testing): `app/build/outputs/apk/release/app-release.apk`
- **Upload key backup:** keep the keystore and passwords in a secure password manager/offline backup. Losing the upload key requires a Play Console upload-key reset (possible with Play App Signing); never commit them to git.
- **Play App Signing:** enroll when creating the app in Play Console. Google manages the app signing key; the local keystore is the upload key.

> Keep the upload keystore and `keystore.properties` **outside** the repository (or at least git-ignored) and back them up in a password manager/offline vault. Never commit them.

## 2. Play Console setup (manual)

1. Create the app in Play Console:
   - App name: **SunnySSH**
   - Default language: English (United States)
   - App or game: App
   - Free/Paid: Free
   - Category: **Tools** (alternative: Productivity)
   - Tags: developer tools, security, SSH, API, Tailscale
2. Enable **Play App Signing**.
3. Upload the signed `app-release.aab` to the **Internal testing** track first and run a Pre-launch report.
4. Complete **App content**:
   - **Privacy policy URL** — host `PRIVACY.md` at a public HTTPS URL (GitHub Pages, your site). Replace the contact placeholder in `PRIVACY.md` first.
   - **Data safety** — see section 4.
   - **Ads:** No ads.
   - **Content rating:** complete questionnaire; this is a developer/utility tool, not directed at children; expected rating: Everyone / PEGI 3 or equivalent (confirm in questionnaire).
   - **Target audience:** 18+ (developer/power-user tool; not designed for children).
   - **News app:** No. **COVID-19:** No. **Government app:** No.
   - **Financial features:** None (SunnySSH does not trade, hold funds, or process payments; hosts/connectors are generic).
   - **Health:** No.
   - **Data deletion:** Users delete data by deleting items in the app or clearing app data/uninstalling; no developer-held account exists.
5. **Foreground service permissions declaration** — see section 5.
6. **Store listing** — see section 3 and `store-assets/`.
7. Roll out to Internal testing → Closed testing → Production after pre-launch checks pass.

## 3. Store listing copy

**App name:** SunnySSH

**Short description (≤ 80 chars):**
> Your keys stay on-device. Give Sunny scoped SSH & API access over Tailscale.

**Full description:**
> SunnySSH is a universal, scoped gateway that gives your AI assistant Sunny revocable API and SSH access to the apps and machines you own — without ever exposing your keys or passwords to her.
>
> Your credentials stay on your phone in an Android Keystore-encrypted vault. Sunny sends requests over your private Tailscale network with a revocable bearer token; SunnySSH executes them locally using the stored credentials and returns only the result. Every action is scoped, audited, and revocable.
>
> KEY FEATURES
> • Encrypted vault for SSH keys, API keys, tokens and passwords (AES-256-GCM, Android Keystore)
> • Tailscale-only API server — never binds 0.0.0.0, Wi-Fi/LAN or the public internet
> • Consent-based key discovery: lists names, types and fingerprints only; every import needs your explicit tap
> • SSH broker with pinned host keys, safe read-only allowlist and separate full-shell opt-in per host
> • HTTP connectors with vault-injected credentials — generic HTTP plus templates for Home Assistant, GitHub, OctoPrint, Radarr, Sonarr and ntfy
> • Read-only by default; every endpoint, host and connector is individually scoped
> • One-tap Kill switch revokes Sunny's token and stops the server
> • Complete audit log with JSON export; no analytics, trackers or ads
> • Encrypted vault backup/restore with your own passphrase
>
> WHO IT IS FOR
> Developers, homelabbers and power users who run an AI assistant and want to give it narrowly scoped access to self-hosted services without handing over credentials.
>
> REQUIREMENTS
> • Tailscale connected on the phone (API binds only to the Tailscale 100.x address)
> • SSH hosts and HTTP services you configure yourself
>
> PRIVACY
> No data is sent to Roman AI Labs. Credentials never leave the vault and are never returned by the API. See the privacy policy for details.

**Store assets (`store-assets/`):**
- `icon-512.png` — 512×512 PNG app icon.
- `feature-graphic-1024x500.png` — 1024×500 PNG feature graphic.
- **Phone screenshots (manual, required):** capture at least 4 phone screenshots (16:9 or 9:16, min 1080px short side recommended) showing Dashboard, Vault, Connectors and Scopes. Suggested flow: generate a throwaway token, add a throwaway connector/host, capture screens, then delete test data. Do not include real keys, hostnames, tokens or account details in screenshots.

## 4. Data safety form answers (recommended)

SunnySSH has no developer-operated backend and no analytics/tracking SDKs. All data remains on-device except user-initiated requests to endpoints the user configures (SSH hosts and HTTP connectors) and Tailscale traffic to devices holding the user's token.

| Question | Answer |
|---|---|
| Does your app collect or share any of the required user data types? | **No** (the developer collects/shares nothing; data is stored locally and transmitted only to user-configured endpoints) |
| Is all of the user data collected by your app encrypted in transit? | Not applicable to developer collection. The app's own API is Tailscale-encrypted; users may configure plain-HTTP local connectors, which the app warns about. |
| Do you provide a way for users to request that their data is deleted? | Yes — in-app item deletion, clearing app data, or uninstall; no developer-held data. |
| Is your app designed for children? | No. |
| Ads / analytics / crash reporting? | None. |

If Play Console's reviewer interprets user-initiated transfers to user-configured third-party services as "data sharing", explain in the declaration notes that SunnySSH is a self-hosted client, no data is received by Roman AI Labs, and all endpoints are explicitly configured by the user.

## 5. Foreground service declaration (Play Console)

When prompted for `FOREGROUND_SERVICE_SPECIAL_USE`, use text along these lines:

> SunnySSH runs a user-enabled local API gateway bound only to the device's Tailscale IPv4 address (100.64.0.0/10). It allows the user's own AI assistant on their private tailnet to query status, run allowlisted or explicitly opted-in SSH commands on hosts the user configured, and call user-configured HTTP connectors using credentials stored in the app's Android Keystore-encrypted vault. The foreground service keeps this local server reachable while the app is backgrounded and shows an ongoing low-priority notification with "Stop server" and "Kill switch" actions. The server is never bound to 0.0.0.0, LAN, or the public internet. The user starts the server explicitly, can stop it or revoke the token at any time, and can disable start-on-boot. No ads, analytics, or tracking are involved.

**Suggested demo video:** show onboarding → generate token → start server → notification visible → Stop/Kill switch action. Keep it under 30 seconds.

## 6. Permissions declaration

| Permission | Play Console note |
|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE` | Required for Tailscale-only API server, SSH broker, and connector calls. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | Persistent local gateway with ongoing notification (see section 5). |
| `POST_NOTIFICATIONS` | Android 13+ notification for foreground service. |
| `RECEIVE_BOOT_COMPLETED` | Optional, user-enabled Start on boot. |

No sensitive/restricted permissions (no storage, location, contacts, camera, microphone, SMS, accessibility, QUERY_ALL_PACKAGES, or Termux permissions).

## 7. Review notes (paste into Play Console "App access" / reviewer notes)

- SunnySSH is a self-hosted developer/power-user gateway. It has no developer backend, no account system, no ads, no analytics, and no trading/financial functionality.
- The API server binds only to the phone's Tailscale IPv4 address (100.64.0.0/10). Reviewers without Tailscale can still complete onboarding and inspect the UI; the server will show "Waiting for Tailscale" rather than binding a public/LAN address.
- `usesCleartextTraffic=true` is required because (a) the API is plain HTTP inside the user's Tailscale WireGuard tunnel and (b) users may configure local HTTP connectors such as Home Assistant or OctoPrint. HTTPS is used for public provider endpoints; credentials are never sent to Roman AI Labs.
- All SSH/API credentials are entered or approved by the user and stored AES-256-GCM encrypted with Android Keystore. No credential is returned by any API endpoint.
- Full-shell SSH is OFF by default and requires two explicit per-host opt-ins (full-shell + disabling the command allowlist). Kill switch revokes the token and stops the server in one tap.

## 8. Pre-submission checklist

- [ ] Replace contact placeholder in `PRIVACY.md`; host privacy policy at a public HTTPS URL.
- [ ] Back up upload keystore/password outside the repo; confirm `git status` shows no `keystore.properties`, `*.jks`, `local.properties`, build outputs or test artifacts.
- [ ] Build signed `app-release.aab` with `./gradlew :app:bundleRelease`; verify with `jarsigner -verify` (or Play Console upload).
- [ ] Run unit tests (`50 passed`) and install/test the release APK on at least one Android 8–10 device, one Android 13–15 device, and Android 16 (target SDK 36 behavior).
- [ ] Run Play Pre-launch report; resolve crashes/accessibility findings.
- [ ] Capture 4+ clean phone screenshots and upload icon/feature graphic.
- [ ] Complete Data safety, content rating, target audience, ads declaration.
- [ ] Submit foreground service declaration (section 5).
- [ ] Internal testing → Closed testing → Production rollout.
