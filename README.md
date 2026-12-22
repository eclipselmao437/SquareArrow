# SquareArrow (M0)

Native Kotlin Android overlay (`com.squarearrow`) that draws PC-style chess arrows (including L-shaped knight arrows) over Chess.com, Lichess, or YouTube.

- **Zero `INTERNET` permission** — nothing leaves your phone.
- **Modules:** `:app` (overlay + service + UI), `:detector` (pure Kotlin/JVM board detector module, stubbed for M1), `:testboard` (standalone fake chess app for M1 E2E tests).
- **M0 Scope:** project setup, release signing & GitHub Releases, foreground service, automatic permission flow, both overlay windows (canvas + pill), built-in 8x8 practice board with 5-arrow gesture check, touch-to-clear, manual drag-box calibration, diagnostic log sharing, and CI gates **G1 Static**, **G2 Unit**, and **G8 Release**.

## Deploying to GitHub (First-Time Setup)

1. Create a **public** GitHub repository (public repos get unlimited free GitHub Actions minutes).
2. Generate your release keystore once in Termux and back it up in **two** safe places:
   ```bash
   pkg update && pkg install -y openjdk-17
   mkdir -p ~/squarearrow-keys && cd ~/squarearrow-keys
   keytool -genkeypair -v -keystore squarearrow-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias squarearrow
   ```
3. Copy your certificate SHA-256 fingerprint (uppercase, no colons) into `config/signing/expected-sha256.txt`:
   ```bash
   keytool -list -v -keystore ~/squarearrow-keys/squarearrow-release.jks -alias squarearrow | grep "SHA256:"
   ```
4. Add 4 repository secrets in GitHub (**Settings → Secrets and variables → Actions**):
   - `KEYSTORE_BASE64` — output of `base64 -w 0 ~/squarearrow-keys/squarearrow-release.jks`
   - `KEYSTORE_PASSWORD` — your keystore password
   - `KEY_ALIAS` — `squarearrow`
   - `KEY_PASSWORD` — your key password
5. Push to `main`. GitHub Actions runs **G1 → G2 → G8** and publishes the signed APK under **Releases**.

## Drawing techniques and Google Play

Android only lets an overlay receive touches that land on the overlay's **own window**. To read a bare tap or hold on top of Chess.com the overlay would need an Accessibility Service, and Google Play only allows that for tools built to help people with disabilities (automation tools and assistants are explicitly not eligible). SquareArrow therefore never uses one, and keeps touches passing through to Chess.com while you play.

| Technique | How it works over Chess.com |
|---|---|
| **1. Pill hold** | Hold the pill with one finger, draw with another. Works any time. |
| **2. Double-tap and drag** | Tap the pill once to turn **Draw Mode** on, then double-tap a square and drag. |
| **3. Tap and hold** | In Draw Mode, hold a square until the ring fills and you feel a buzz, then drag. |

- Turn both board techniques off to get a plain one-finger drag in Draw Mode.
- Draw Mode switches itself off after 12 seconds without a touch, so it can never block your moves.
- The pill tells you what to do while Draw Mode is on (`HOLD / 2-TAP`, `HOLD+DRAG`, `2-TAP+DRAG` or `DRAG`).
- CI runs the G1 and G2 gates on every push to `fix/**` branches; only `main` publishes a release.

