# Tayanch — Secure, Gamified Career Accelerator (Android)

**Tayanch** ("a support / pillar" in Uzbek) is a career-training Android app for young
CS graduates: it turns a university major into a market-aligned learning roadmap, tests
knowledge in a cheat-resistant quiz engine, lets peers compete 1-to-1, and tracks
career velocity — all built to showcase a **defense-in-depth security architecture**
for a Cyber Security Management diploma.

This is the Android client. By default it runs **standalone against mock data**: the Ktor
HTTP client is wired to a `MockEngine` that answers in the backend's own JSON format. One
build flag switches it to the FastAPI server (see *Going live* below). The server and the
"Tayanch Evaluator" web portal live in `Tayanch/backend` and `Tayanch/admin-panel`.

> [!WARNING]
> **This build ships with placeholder/dev secrets and runs on mock data by default.**
> The certificate pins, the NDK HMAC/XOR keys, the backend host and the release signing key
> are all **fake/demo values**. Do **not** publish or run against real
> users until you replace every item in the
> **"⚠️ Placeholder secrets — replace before production"** section near the end of this file.

---

## Tech stack

| Layer | Choice |
|------|--------|
| UI | Jetpack Compose (Material 3), single-activity, Navigation-Compose |
| Architecture | MVI: one `State`, `Intent`s in, one-shot `Effect`s out (`ui/mvi/MviViewModel`) |
| DI | Koin (`di/AppModule.kt`) |
| Networking | **Ktor client** (`MockEngine` for the demo, `OkHttp` for the server, WebSocket for the Arena) + `kotlinx.serialization` |
| Images | Coil 3 (company logos, through the same pinned client) |
| Video | Agora RTC (`lite-sdk`); App ID and token come from the server |
| Async | Kotlin Coroutines |
| Security | Keystore AES-GCM + StrongBox, biometric-bound keys, RSA-OAEP transit, NDK secrets, cert pinning, HMAC app-signature, FLAG_SECURE, RootBeer, R8 |
| Build | AGP 9.2.1 (built-in Kotlin), Kotlin 2.2.20, Gradle wrapper 9.4.1, JDK 17, compileSdk/targetSdk 37 (Android 17), minSdk 26 |

No Room or Retrofit: saved answers are encrypted files (`data/OfflineCache.kt`), and all
requests go through one `TayanchRepository`.

## Build & run

```bash
./gradlew assembleDebug          # build the APK
./gradlew installDebug           # install on a connected device/emulator
# or open the folder in Android Studio and press Run
```

The APK lands at `app/build/outputs/apk/debug/app-debug.apk`.
Release builds (`assembleRelease`) exercise R8 shrinking + obfuscation.

**First run:** you land on the auth gateway. Register (the password strength meter must
reach *Good*; any code except `000000` is accepted) or log in with any `+998` phone
(≥12 digits) and any password — the mock backend accepts it and returns tokens.

## App flow

```
Launch ─▶ [JWT?] ─no─▶ F1 Auth ─▶ F2 Onboarding ─▶ Main Hub
            └─yes, onboarded──────────────────────▶ Main Hub

Main Hub (bottom bar): Home · Jobs · Career · Profile   + Global-Quiz FAB
   Home    ─▶ Article/Video (Focus Trainer) · Flashcards · Quiz   (immersive, no bar)
   Jobs    ─▶ Vacancy details ─▶ Apply with the uploaded resume
   Career  ─▶ 1v1 Arena · Mock interview (video)
   Profile ─▶ Resume · Sign-in history
```

- **Home** – the learning roadmap: levels → topics → a row of 5 nodes
  (Article · Web · Video · Flashcards · Quiz), each level ending in a "boss" capstone
  PDF you share to your PC.
- **Jobs** – vacancies with server-side search and categories; applying attaches a copy of
  the encrypted PDF resume.
- **Career** – XP-gated 1v1 Arena, mock-interview requests, and capstone submission
  with status tracking.
- **Profile** – weekly XP and the projected date of the next level, reading focus of the
  last 30 days, badges, and the ranking of real candidates (top 10 + own place). All of it
  is calculated by the server; the app only displays it.

## Learning content — interests

With the real server, Claude builds the roadmap and the topic material for the candidate's
major and interest. The demo build has **four built-in learning interests**, each with its
own 2-level roadmap and fully-authored Level-1 content (article + weblink + video +
flashcards + quiz, in Uzbek):

| Interest | Level-1 topics |
|----------|----------------|
| 🛡️ Kiberxavfsizlik | Authentication · Injection (SQLi/XSS) · Access control & IDOR |
| 🐍 Python dasturlash | Syntax & types · Control flow & functions · Data structures |
| 🎨 Grafik dizayn | Composition & hierarchy · Color theory · Typography |
| 🤖 Android dasturlash | Kotlin basics · App components · Compose & state |

The selected interest ids are stored (`SecureSessionStore`) and **drive the shared
screens**: Home shows one roadmap at a time (switcher chips when several are picked), and
the global quiz + Arena deck are assembled from the chosen interests' question pools.
Content lives per interest in `data/mock/{Cyber,Python,Design,Android}Content.kt`; paths
follow [roadmap.sh/android](https://roadmap.sh/android), the
[Scaler Python roadmap](https://www.scaler.com/blog/python-developer-roadmap-2026-6-month-step-by-step-guide/),
and the [Coursera graphic-design roadmap](https://www.coursera.org/resources/graphic-design-learning-roadmap).

## Project structure

```
di/            AppModule — the Koin graph
data/
  Interests.kt    the 4 built-in learning interests (id · name · emoji)
  Outbox.kt       delivers quiz answers and broken-off tests, also after a restart
  SignOutSender.kt ends the session on the server, also after an offline sign-out
  OfflineCache.kt last good server answers, AES-256-GCM encrypted, deleted on sign-out
  arena/          Arena interface · LiveArena (WebSocket) · DemoArena
  interview/      VideoCall (Agora)
  dto/            kotlinx.serialization DTOs (the API contract)
  mock/           MockData · {Cyber,Python,Design,Android}Content · AnswerSpec
  network/        ApiRoutes (XOR-obfuscated) · NetworkModule (real client + MockEngine)
  repository/     TayanchRepository — the one gateway to the network
  security/       KeystoreCrypto · BiometricKey · SecureSessionStore · SessionManager
                  CryptoTransit (RSA) · AppSignature (HMAC) · NativeSecrets (NDK) · DeviceInfo · DeviceKey
                  BreachCheck (HIBP) · InputSanitizer · SecureClock · RootDetector · CopyDetector
cpp/           secrets.cpp + CMakeLists.txt — NDK secret store (libtayanch_secrets.so)
ui/
  mvi/         MviViewModel · Countdown
  auth · onboarding · home · jobs · career · battle · interview · content · flashcard
  quiz · profile · resume
  exam/        rules page, pinning and the watch over quizzes, decks and Arena
  components/  UiState/StateContent · MarkdownText · OfflineBanner · SecurityNote
  navigation/  Routes · MainScaffold · TayanchNavGraph
  security/    SecureScreenEffect · SignInsScreen · DeviceAlertViewModel · BlockedScreen
```

## Applied security pillars (app + server)

Every security measure of the Tayanch system in one place. **#** is the number used in the
code comments of both repositories, so `grep -rn "Pillar 17"` leads straight to the
implementation. Related measures share a number, `·` marks a measure without one, and
all numbers from 1 to 30 are in use. App paths are relative to `app/src/main/java/uz/tayanch/app/`, server
paths to `Tayanch/backend/app/`. `—` means that side has no part in it.

### Storage and keys

| # | Measure | App | Server |
|---|---------|-----|--------|
| 8 | Hardware-backed AES-256-GCM keys (StrongBox, else TEE) | `data/security/KeystoreCrypto` | — |
| 8 | Tokens stored only as ciphertext | `data/security/SecureSessionStore` | — |
| 8 | Biometric unlock proven by a Keystore operation (Class 3) | `data/security/BiometricKey`, `ui/auth/BiometricAuthenticator` | — |
| 8 | Static secrets in native code, masked | `cpp/secrets.cpp`, `data/security/NativeSecrets` | — |
| 3 | Working copy of the password wiped from memory after sealing | `ui/auth/AuthViewModel`, `data/security/CryptoTransit` | — |
| · | Encrypted offline copies, deleted on sign-out; never used after a TLS failure | `data/OfflineCache`, `data/repository/TayanchRepository` | — |
| 22 | Phone and salary encrypted twice (AES-256-GCM, then pgcrypto); lookup by HMAC blind index | — | `security/field_crypto.py`, `db/pg.py` |
| 22 | PDF resume encrypted at rest, opened only for its owner, the assigned interviewer and the employer applied to | `ui/resume` | `routers/resume.py`, `security/field_crypto.py` |

### Transport and network

| # | Measure | App | Server |
|---|---------|-----|--------|
| 11 | HTTPS only; HSTS, CSP and other hardening headers | `res/xml/network_security_config.xml` | `main.py`, `deploy/Caddyfile` |
| 18 | Certificate pinning (placeholder pins, see below) | `data/network/NetworkModule`, `<pin-set>` | — |
| 7 | Password sealed with RSA-OAEP on top of TLS | `data/security/CryptoTransit` | `security/crypto_transit.py` |
| 13 | HMAC signature on every request; the server's check is off by default | `data/security/AppSignature` | `security/app_signature.py` |
| 12 | Obfuscated endpoint paths | `data/network/ApiRoutes` | — |
| 18 | Token-bucket rate limit per account or IP address | — | `security/rate_limit.py` |

### Accounts and sessions

| # | Measure | App | Server |
|---|---------|-----|--------|
| 14 | Argon2id password hashing | — | `security/passwords.py` |
| 21 | Password strength gate and leaked-password check (HIBP, k-anonymity) | `ui/auth/PasswordStrength`, `data/security/BreachCheck` (preview) | `security/passwords.py`, `security/breach.py` (decides) |
| 24 | One-time codes through Telegram Gateway for registration and password reset: stored as HMAC, 5 minutes, 5 guesses, 3 sends | `ui/auth/AuthViewModel`, `ui/auth/PasswordResetViewModel` | `security/otp.py`, `routers/auth.py` |
| 16 | 15-minute access token + rotating refresh token; reuse ends the session | `data/network/NetworkModule` | `security/jwt_handler.py`, `routers/auth.py` |
| 26 | Tokens tied to a Keystore key: every request is signed with it; a copied token opens nothing and blocks the account until its owner resets the password. A new IP address alone never blocks | `data/security/DeviceKey`, `data/network/NetworkModule` | `security/device_proof.py`, `security/fraud.py` |
| 27 | Only the original app signs in (Android Key Attestation): the secure hardware names the package, the certificate the APK was signed with and the state of the bootloader; a patched and re-signed copy, an emulator or an unlocked phone is refused. Off until `TAYANCH_APP_CERT_SHA256` is set | `data/security/DeviceKey` | `security/attestation.py` |
| 15 | One live session per account. Signing out, signing in elsewhere or closing the account kills both tokens at once; a sign-out made offline is delivered by WorkManager when the network returns, even with the app closed | `data/security/SessionManager`, `data/SignOutSender` | `security/deps.py`, `routers/auth.py` |
| 28 | Closing the account, confirmed by the password (in the app: Profile) or by a one-time code (web portal, `/delete-account`): hidden and signed out at once, personal data erased after 30 days, an empty row stays | `ui/profile/CloseAccountScreen`, `ui/profile/CloseAccountViewModel` | `routers/account.py`, `services/erasure.py` |
| 10 | Identity taken from the token, never from the request (IDOR) | `/users/me` routes | `security/deps.py` |
| · | Role checks: candidate, interviewer, administrator; only the assigned interviewer may score | — | `security/deps.py`, `routers/interviewer.py` |
| 23 | Sign-in log (IP, device, time) and lockout after 5 failures | `ui/security/SignInsScreen` | `security/audit.py` |

### Integrity, anti-cheat and fraud

| # | Measure | App | Server |
|---|---------|-----|--------|
| 3 | Zero-Trust grading: the app sends only the choice, the key never leaves the server | `ui/quiz/QuizViewModel` | `services/grading.py` |
| 4 | Time measured by the server; the question is revealed when its clock starts | `data/security/SecureClock`, `ui/mvi/Countdown` (display) | `services/grading.py` |
| 9 | XP, level, weekly XP, badges and ranking calculated by the server | — | `routers/profile.py`, `services/badges.py` |
| 9 | Quizzes, card decks and Arena run only with the app pinned: no notification panel, banners, Home, other apps or picture-in-picture | `ui/exam/ExamWatch`, `ui/exam/ExamScreens` | — |
| 9 | Unpinning, taking a call, leaving the app, turning the screen off, a split screen or a foreign window ends the test at once: it gives 0 XP, earlier XP stays; offline does not avoid it; folding or turning the phone is allowed | `ui/exam/ExamWatch`, `data/Outbox` | `routers/quiz.py` (`/quiz/end`) |
| 17 | Arena WebSocket: token checked before accepting, origin, signed frames, replay protection; the server runs the battle | `data/arena/LiveArena`, `data/security/AppSignature` | `routers/arena.py`, `services/battle.py`, `security/ws_security.py` |
| 22 | Proof of presence: focused reading time, distractions, too fast flashcards | `ui/content/ContentViewModel`, `ui/flashcard/FlashcardViewModel` | `routers/roadmap.py` (statistics only, no XP) |
| 30 | Fraud rules: new device, shared device or IP, password spraying, too fast answers, repeatedly broken tests, forked, renamed or copied GitHub project; a person decides, except for a stolen token (26) | `data/security/DeviceInfo`, `ui/security/DeviceAlertViewModel` | `security/fraud.py`, `services/github.py`, `routers/admin_fraud.py` |
| · | Change log: who changed a score, an application or an account, old → new, IP, time | — | `security/audit.py` |
| 5 | A quiz answer is kept encrypted and resent until the server takes it, even after the app was closed; the server judges the time, and a repeat gets the first verdict | `data/Outbox` | `services/grading.py` |

### App and content hardening

| # | Measure | App | Server |
|---|---------|-----|--------|
| 2 | Screenshots and recording blocked (sign-in, quiz, Arena, interview) | `ui/security/SecureScreen` | — |
| 20 | Touches through overlays ignored (quiz, Arena) | `ui/security/SecureScreen` | — |
| 19 | WebView: host allowlist, no file access, Safe Browsing | `ui/content/HardenedWebView` | — |
| 6 | Markdown drawn natively, so stored HTML or scripts never run | `ui/components/MarkdownText` | — |
| 6 | Uploads checked by content: images redrawn, PDFs with active content refused | — | `security/images.py`, `routers/resume.py` |
| 1 | Free text sanitized; the server's check decides | `data/security/InputSanitizer` | `security/sanitizer.py` |
| 12 | Submitted links shown defanged | `ui/career/CareerScreen` | — |
| 5 | Files shared through a temporary read-only grant (`FileProvider`) | `ui/home/AssignmentShare` | — |
| 29 | Rooted device blocked (release builds only) | `data/security/RootDetector`, `ui/security/BlockedScreen` | — |
| 25 | A second copy of the app blocked: Secure Folder, Dual Messenger, work profile, private space, app cloners, renamed APK | `data/security/CopyDetector`, `ui/security/BlockedScreen` | — |
| · | R8 shrinking and obfuscation | `app/build.gradle.kts`, `proguard-rules.pro` | — |

### Known limits

- **Quiz answers without a connection (5):** one that arrives after the question's time
  earns nothing, and signing out drops those not sent yet.
- **Certificate pins (18)** are placeholders, and the **HMAC gate (13)** must be switched
  on with `TAYANCH_REQUIRE_APP_SIGNATURE=true`.
- **Root detection (29)** is local and can be defeated (Magisk Hide, Zygisk). A hard gate
  needs server-verified Play Integrity.
- **Copies (25)** are found by the app itself, so a copy whose code was changed to skip the
  check is not stopped; that also needs Play Integrity. Another Android user on the same
  phone is a separate person to the app and is allowed.
- **One-time codes (24)** reach only numbers that have Telegram. If a code cannot be
  delivered, the user is not told: the server only logs it.
- **A changed APK** (smali patching) still opens, but cannot sign in once the check of the
  signature is on. Phones without hardware attestation cannot sign in then either, and
  a leaked attestation key works until Google revokes it. Tried on a Samsung Galaxy A34
  (Android 17): the original app signed in, the same app signed with another key did not.
- **Signing out offline** ends the server session only when the phone is online again. If
  the app is removed or force-stopped before that, the session lasts until its refresh
  token expires (7 days); the token itself was erased and is tied to the phone (26).
- **Google Play** needs two public addresses, both pages of the portal: `/privacy` (also
  linked from the sign-in, registration and Profile screens) and `/delete-account`. Before
  shipping, put the real portal address into `WEB_BASE_URL` in `app/build.gradle.kts`, and
  the developer name and email into the portal's `.env`. Change the policy with the code.
- **Rules of a test (9)** are noticed by the app, so a modified app could keep silent, and a
  second phone is invisible to any app. The server's clock and speed rule still apply. A
  phone that cannot pin apps is only watched, and picture-in-picture is not noticed there.
- **Copied projects (30):** a thoroughly rewritten copy is not recognised.
- **Tests:** the server has automated tests; the app has none yet.

## Going live (swap the mock for the real backend)

The real OkHttp engine is already built (`NetworkModule.realClient`) with pinning,
the HMAC app-signature, RSA-sealed credentials, and refresh rotation. To use it:

1. Run the FastAPI backend (`python run.py` in `Tayanch/backend`).
2. Flip `USE_REAL_BACKEND` to `true` in `app/build.gradle.kts` (debug points at
   `http://10.0.2.2:8000`; release at the pinned `https://api.tayanch.uz`).
3. For release, replace the placeholder `CERT_PIN_*` / `<pin-set>` digests with the
   real server SPKI pins, and set the backend `TAYANCH_REQUIRE_APP_SIGNATURE=true`.

No DTO, repository, view-model, or UI code changes — only the build flag.

> Mock-data tuning: focus/quiz/battle timers are scaled down for demoing
> (`DEMO_MS_PER_MINUTE` in `ContentScreen`, `duration_sec` in `MockData`).

## ⚠️ Placeholder secrets — replace before production

Every value below is a **fake/dev placeholder** committed for the demo. Shipping any of
them is a security hole (or will simply break the app). Replace them all before a real
release. Items are ordered by severity.

| # | What | Where (current fake value) | Replace with |
|---|------|----------------------------|--------------|
| 1 | **TLS certificate pins** | `app/build.gradle.kts` → `CERT_PIN_PRIMARY` / `CERT_PIN_BACKUP` (`sha256/AAAA…`, `sha256/BBBB…`) **and** `res/xml/network_security_config.xml` `<pin-set>` (same `AAAA…`/`BBBB…`) | The real **SPKI SHA-256** of your server's leaf cert + one backup (intermediate or next-rotation key). Keep both files in sync. Wrong pins block **all** HTTPS. Get them with `openssl s_client -connect host:443 \| openssl x509 -pubkey -noout \| openssl pkey -pubin -outform der \| openssl dgst -sha256 -binary \| base64` |
| 2 | **HMAC app-signature secret** (Pillar 8/13) | `app/src/main/cpp/secrets.cpp` → `SIG[]` table currently masks `shared-secret-baked-into-the-apk-ndk` — the **same dev value as the backend default** | A random ≥32-byte secret. Regenerate the masked `SIG[]` table (see *Regenerating the native tables*) **and** set the backend's `TAYANCH_APP_HMAC_SECRET` to the exact same string. |
| 3 | **Release signing key** | `app/build.gradle.kts` has **no `signingConfig`** → release is signed with the **debug key** | A real upload/release keystore + `signingConfig`. Store the `.jks` and passwords outside VCS (e.g. `keystore.properties`, gitignored). |
| 4 | **Backend host / base URL** | `app/build.gradle.kts` → `PIN_HOST` & release `API_BASE_URL` = `api.tayanch.uz`; debug `API_BASE_URL` = `http://10.0.2.2:8000`; `network_security_config.xml` domain `api.tayanch.uz` | Your real API host. `PIN_HOST` **must** equal the host whose cert you pinned in #1. |
| 5 | **Endpoint XOR key** (Pillar 12) | `app/src/main/cpp/secrets.cpp` → `XOR[]` table masks `Tayanch`; fallback literal `"Tayanch"` in `ApiRoutes.kt` | A random key. Regenerate the `XOR[]` table **and** re-encode every route byte array in `ApiRoutes.kt` with the new key (see below). Replace/remove the `"Tayanch"` JVM fallback. |
| 6 | **Agora video (mock-interview room)** | The app contains the Agora SDK but no keys; backend `TAYANCH_AGORA_APP_ID` / `TAYANCH_AGORA_APP_CERTIFICATE` are blank → **dev fallback tokens**, no real call | Set the two backend env vars. The app gets the App ID and the token from the server. |
| 7 | **`USE_REAL_BACKEND` flag** | `app/build.gradle.kts` = `false` → the app runs on the **MockEngine** (mock tokens `mock.access.*`, public key `"MOCK-NO-RSA"`, all of `MockData.kt`) | Set `true` for production builds. The mock artifacts are then bypassed entirely. |
| 8 | **Demo / seed credentials** | Mock auth accepts **any** `+998` number; backend seeds `+998901234567 / Tayanch2026!` and `+998900000000 / Interview2026!` | Remove the seed accounts and rely on real registration; never ship demo passwords. |

**Backend secrets the app depends on** (in `Tayanch/backend/.env`): `TAYANCH_JWT_SECRET`
(a dev value by default) and `TAYANCH_APP_HMAC_SECRET` (must equal the NDK secret in #2).
The RSA transit keypair (Pillar 7) is auto-generated to `backend/rsa_private_key.pem`
(gitignored) — fine to leave, but back it up so the `key_id` stays stable.

### Regenerating the native tables (`secrets.cpp`)

The secrets aren't plain strings — each is XOR-masked with `mask = (0x5A + index) & 0xFF`.
To change a value, regenerate its byte table:

```python
def mask(s):  # prints the C array body for secrets.cpp
    b = s.encode()
    print(", ".join(f"0x{(b[i] ^ ((0x5A+i) & 0xFF)):02x}" for i in range(len(b))))
mask("<your-new-hmac-secret>")   # → paste into SIG[]
mask("<your-new-xor-key>")        # → paste into XOR[]
```

If you change the **XOR key** (#5) you must also re-encode every endpoint in
`ApiRoutes.kt`, because each route's `byteArrayOf(...)` is `path ^ key`:

```python
key = b"<your-new-xor-key>"
def enc(p):  # prints the byte array for one route
    b = p.encode(); print([b[i] ^ key[i % len(key)] for i in range(len(b))])
enc("api/v1/auth/login")  # repeat for every route (BASE, LOGIN, REGISTER, …)
```
