# AGENTS.md — SemanticDialer

Instructions and engineering rules for AI coding agents working in this repository.

---

## 1. Mandatory Commit & Versioning Rule (SemVer)

**Every commit in this repository MUST follow Semantic Versioning (`vMAJOR.MINOR.PATCH`).**

- **Commit message format**:
  ```text
  vMAJOR.MINOR.PATCH: <concise imperative summary>
  ```
  Examples:
  - `v0.1.0: Add AGENTS.md with SemVer commit rule`
  - `v0.1.1: Fix screening audio stitching timestamp offset`
  - `v0.2.0: Add per-contact custom greeting templates`
- **How to bump**:
  - **PATCH** (`0.1.x`): Bug fixes, docs, tests, refactors, chore/CI updates.
  - **MINOR** (`0.x.0`): New user-facing features or backwards-compatible capabilities (reset PATCH to `0`).
  - **MAJOR** (`x.0.0`): Breaking storage/schema/AppFunctions changes or major milestones (reset MINOR and PATCH to `0`).
- **Keep versions & tags in sync on every commit**:
  1. Check the latest SemVer tag (`git tag --sort=-v:refname | head -n 1`).
  2. Update `versionName` in `android/app/build.gradle.kts` to `"MAJOR.MINOR.PATCH"` (and increment `versionCode` when shipping a new Android build).
  3. Commit using the `vMAJOR.MINOR.PATCH: ...` subject line.
  4. Tag the commit with `git tag -a vMAJOR.MINOR.PATCH -m "vMAJOR.MINOR.PATCH: <summary>"` and push both the branch and tag (`git push origin main --follow-tags`).

---

## 2. Non-Negotiable Privacy & Security Invariants

1. **Zero network access**: Never add `android.permission.INTERNET` or any network/telemetry/analytics SDK to `android/`.
2. **Zero Google Play dependencies**: All features must work completely offline without Play Services.
3. **No personal data in git**: Never commit real phone numbers, real contact names, or screenshots captured from personal physical devices. Use fictional `555-01xx` numbers and capture public screenshots only from test emulators.
4. **No model binaries or secrets**: Never commit `*.gguf`, `*.litertlm`, `*.onnx`, `*.tflite`, `*.apk`, `*.jks`, `*.keystore`, `keystore.properties`, or `local.properties`.

---

## 3. Repository Structure & Architecture

| Path | Purpose |
| :--- | :--- |
| `android/` | Native Kotlin + Jetpack Compose dialer (`dev.smartdialer`, `minSdk 33`, `targetSdk 37`, `arm64-v8a`). |
| `mockup/` | Interactive React + Vite web mockup deployed to GitHub Pages (`https://monstercameron.github.io/SemanticDialer/`). |
| `docs/screenshots/` | Emulator-captured PNG screenshots embedded in `README.md`. |
| `.github/workflows/pages.yml` | Builds `mockup/` and deploys `mockup/dist` to GitHub Pages on push to `main`. |
| `tools/` | PowerShell/Python helpers for Gradle, emulator lifecycle, and call simulation. |

### On-Device AI Pipeline (`android/`)
- **Parakeet TDT v3**: On-device speech-to-text for live call screening, voicemails, and call recordings.
- **Jev-Style-2B (System 1)**: Fast triage classifier (built-in labels + up to 6 user-defined custom labels in `CustomLabelStore`) and live call screening reply pill ranker (`JevScreeningRanker`).
- **Gemma 4 E2B (System 2)**: Background call summarizer, next-step extractor, and System 1 label refiner (`GemmaLabelRefiner`).
- **Audio & Screening**: Real-time offline Android TTS for live screening + `AudioStitcher` (mono-to-stereo merging of pre-answer screening audio with post-answer call recordings). Unanswered calls fall back to carrier voicemail.
- **UX**: Mounted wide-landscape dual-pane layout (`84 dp` side rail, `45% / 55%` split), Keypad Quick calls, 1-tap Favorites manager, live GPS call tagging, Save to Downloads (`MediaStore.Downloads`), and Android 16 AppFunctions.

---

## 4. Build, Verification & Testing

### Android (Windows PowerShell)
```powershell
$env:JAVA_HOME = "C:\Users\mreca\AppData\Local\Programs\android-dev\jdk\jdk-21.0.13.1+2"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
cd android
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```
Or use `.\tools\gradle.ps1`.

### Simulate Incoming Calls on Android 17 Emulator
`adb emu gsm call` is deprecated on Android 17 — use `netsim.exe`:
```powershell
& "$env:LOCALAPPDATA\Android\Sdk\emulators\latest\bin\netsim.exe" gsm call 5551234567
& "$env:LOCALAPPDATA\Android\Sdk\emulators\latest\bin\netsim.exe" gsm cancel 5551234567
```

### Interactive Mockup
Whenever UI features change in `android/`, keep `mockup/` in sync and verify it builds cleanly:
```bash
cd mockup
npm run build
```
