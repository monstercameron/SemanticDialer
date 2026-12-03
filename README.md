<div align="center">

# SemanticDialer

**A 100% offline-only Android smart dialer with on-device speech recognition, live AI call screening, semantic triage, and Android 16 AppFunctions.**

[![Live Interactive Mockup](https://img.shields.io/badge/Live_Demo-GitHub_Pages-0b57d0?style=for-the-badge&logo=github)](https://monstercameron.github.io/SemanticDialer/)
[![Offline Only](https://img.shields.io/badge/Network-Zero_INTERNET_Permission-146c2e?style=for-the-badge&logo=shield)](android/app/src/main/AndroidManifest.xml)
[![Platform](https://img.shields.io/badge/Android-Kotlin_%2B_Jetpack_Compose-7f52ff?style=for-the-badge&logo=android)](android/)
[![License](https://img.shields.io/badge/License-MIT-444444?style=for-the-badge)](LICENSE)

[Try the Interactive Web Mockup](https://monstercameron.github.io/SemanticDialer/) · [Screenshots](#screenshots) · [On-Device AI Pipeline](#on-device-ai-pipeline) · [Build & Run](#build--run)

</div>

---

## Why SemanticDialer?

Modern phone dialers force an uncomfortable tradeoff: either give up AI call screening, transcripts, and searchable call notes, or send every voice call and voicemail to cloud servers.

**SemanticDialer** refuses that tradeoff. The APK declares **zero `INTERNET` permission** and **zero Google Play dependencies** — it is structurally incapable of phoning home. Everything runs locally on your device:

- **Parakeet TDT v3 (STT)** transcribes live screened calls, voicemails, and dual-channel call recordings on-device.
- **Jev-Style-2B (System 1)** delivers instant triage labels (`Urgent`, `Follow-up`, `Appointment`, `Finance`, `Health`, `Delivery`, `Personal`, `Spam`, `FYI`, plus up to 6 custom user labels) and ranks live screening reply pills in real time.
- **Gemma 4 E2B (System 2)** runs in the background after calls end to generate structured summaries, extract next steps, and refine System 1 triage labels.

---

## Live Interactive Mockup

Explore all screens, responsive phone/foldable/landscape layouts, Material 3 dynamic themes, live call screening pills, unified Voicemail & Calls filters, and custom label management right in your browser:

👉 **[https://monstercameron.github.io/SemanticDialer/](https://monstercameron.github.io/SemanticDialer/)**

---

## Screenshots

*Captured directly from the Android app running on Android 17.*

| Home & Favorites | Keypad & Quick Calls | Voicemail & Calls | Incoming Call |
| :---: | :---: | :---: | :---: |
| ![Home screen](docs/screenshots/home.png) | ![Keypad with Quick calls](docs/screenshots/keypad.png) | ![Voicemail & Calls](docs/screenshots/voicemail-and-calls.png) | ![Incoming call controls](docs/screenshots/incoming-call.png) |

### Mounted Landscape Dual-Pane Mode

Built for car mounts, tablets, and foldables: wide landscape automatically switches to an `84 dp` side rail with a `45% / 55%` dual-pane split so recent calls, call history, and transcripts stay visible side by side.

![Landscape dual-pane layout](docs/screenshots/landscape-dual-pane.png)

---

## Key Features

### Live Call Screening, On-Device Voicemail & Audio Stitching
- **Streamlined 4-action incoming call UI**: **Screen**, **Take message**, **Decline**, and **Answer** — unanswered calls fall back cleanly to your carrier / Google Fi network voicemail.
- **Real-time offline Android TTS**: Announces the screening disclaimer and speaks follow-up questions into the call, complete with an in-settings **Test Voice** dialog.
- **Jev-ranked live reply pills + custom follow-ups**: As the caller speaks, Parakeet transcribes live and Jev-Style-2B ranks the best follow-up pills to tap — or type a custom question on the fly.
- **Continuous audio stitching**: Pre-answer screening audio is recorded and automatically stitched (mono-to-stereo) with post-answer call recording via `AudioStitcher` into one continuous recording so no context is lost.

### System 1 → System 2 On-Device AI Pipeline
- **Fast System 1 triage (`Jev-Style-2B`)**: Classifies voicemails and call transcripts immediately so notifications and inbox filters update within seconds.
- **Deep System 2 refinement (`Gemma 4 E2B`)**: Summarizes calls, extracts action items, and refines System 1 labels in the background (holding back high-priority notifications until confirmed).
- **Custom labels (up to 6)**: Add your own categories (e.g., `Work`, `VIP`, `Client`) from **Voicemail & Calls → `+ Labels`**, automatically injected into both Jev and Gemma prompts while respecting model classification capacity.

### Unified Voicemail & Calls + Export
- **One searchable inbox**: Combines carrier voicemails, on-device taken messages, screened calls, and recorded calls with full-text search across transcripts, summaries, notes, and places.
- **Save to Downloads**: Export any voicemail or call recording to `Downloads/SmartDialer/` via `MediaStore.Downloads` with magic-header format detection (`.m4a`, `.wav`, `.amr`, `.ogg`, `.mp3`).

### Daily Dialer Polish
- **Keypad Quick Calls**: When the dialer is empty, shows your last outgoing call and up to 2 recent incoming/missed calls for instant one-tap redial.
- **Quick Favorites Manager**: Tap **Edit / Add** on Home to star or unstar contacts in one tap, or long-press a favorite avatar to remove it.
- **Live GPS Call Tagging**: Attaches your GPS coordinates and saved place tags (Home, Office, etc.) to calls automatically, paired with jurisdiction-aware recording consent rules.
- **Android 16 AppFunctions**: Exposes local call history, transcripts, summaries, and triage labels to on-device AI assistants without any cloud sync.

---

## On-Device AI Pipeline

```mermaid
flowchart LR
    A["Call / Voicemail Audio<br/>(Shizuku / Telephony)"] --> B["Parakeet TDT v3<br/>(On-Device STT)"]
    B --> C["Jev-Style-2B<br/>(System 1)"]
    C --> D["Live Screening Reply Pills<br/>+ Instant Triage Labels"]
    B --> E["Gemma 4 E2B<br/>(System 2 Background Queue)"]
    C --> E
    E --> F["Call Summary, Next Steps<br/>& Refined Labels"]
    F --> G["Local Room DB +<br/>Android 16 AppFunctions"]
```

---

## Build & Run

### 1. Android App

**Requirements**: JDK 21, Android SDK (API 36+), and optionally [Shizuku](https://shizuku.rikka.app/) on-device for in-call audio injection/capture.

```bash
cd android
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On Windows PowerShell, helper scripts are included in [`tools/`](tools/):

```powershell
.\tools\gradle.ps1 :app:assembleDebug
```

> **On-device models**: Model weights (`Parakeet`, `Jev-Style-2B`, `Gemma 4 E2B`) are intentionally excluded from git due to size. Import your locally downloaded model files inside the app via **Settings → Offline data**.

### 2. Interactive React Mockup

```bash
cd mockup
npm install
npm run dev
```

To build the static GitHub Pages bundle:

```bash
cd mockup
npm run build
```

---

## Repository Layout

| Path | Description |
| :--- | :--- |
| [`android/`](android/) | Native Kotlin + Jetpack Compose Android application (`dev.smartdialer`) |
| [`mockup/`](mockup/) | Interactive React + Vite web mockup deployed to GitHub Pages |
| [`docs/screenshots/`](docs/screenshots/) | Real screenshots captured from Android 17 emulator |
| [`.github/workflows/pages.yml`](.github/workflows/pages.yml) | GitHub Actions workflow deploying `mockup/dist` to GitHub Pages |
| [`DECISIONS.md`](DECISIONS.md) | Architectural and privacy design decisions |
| [`FEATURES.md`](FEATURES.md) | Detailed feature specifications and UX notes |
| [`tools/`](tools/) | Local Gradle, emulator, and call-simulation helper scripts |

---

## License

MIT — see [LICENSE](LICENSE) for details.
