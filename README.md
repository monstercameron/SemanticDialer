# Android Smart Dialer

A personal Android phone app that works without the internet. It aims to look and behave like
Google's Phone app and to add call features (screening, recording, transcripts, summaries) that run
on the phone. It is written from scratch in Kotlin and Jetpack Compose, for one person's own use.

The app asks for no internet permission, and the build fails if one appears.

## Warnings

- **Do not make this your default dialer on a real phone yet.** Nothing has run on real hardware. A
  dialer that fails can cost you calls, including ones you need.
- **Never test emergency numbers**, on a phone or a virtual phone. Use made-up `555-01xx` numbers.
  The emergency call rules are tested with fakes only.
- **Recording calls is regulated by law.** The region table and rules in this app are information,
  not legal advice.
- Release builds are signed with the computer's debug key. They are **not for distribution**.

## Status

As of the code on 2026-12-01. "Virtual phone" means the Android emulator.

### Seen working on the virtual phone

- Real calls: incoming banner and lock-screen call, answer, decline, mute, keypad tones, two calls,
  dialing out (the modem did not report the far end answering), missed call notifications. This
  manual run
  ([manual-calls.md](docs/testing/manual-calls.md)) used an **earlier build**, made before the
  current call screens and real data were connected. It found that a call suppressed by Do Not
  Disturb still lights up a locked phone, and the code still opens the screen that way. The virtual
  modem often dropped calls on hold, answer-second-call and merge.
- Device tests of the library modules passed at an earlier commit
  ([device-tests.md](docs/testing/device-tests.md)). The `app` module was not part of that run.
- The speech, voice and summary engines loaded and gave usable output with the real models
  ([engines.md](docs/testing/engines.md)). Emulator speed and accuracy say little about a phone.

### Connected in the app, but not shown to work end to end

These are switched on in
[FeatureSpecs.kt](android/app/src/main/kotlin/dev/smartdialer/features/FeatureSpecs.kt). They have
tests on the computer, some have module tests on the virtual phone, and no run of the current app
with real calls is recorded:

- Contacts and call history, blocking rules, imported spam and caller-name lists
- Portraits, ringtones, vibration melodies, places, gestures
- Encrypted export and import
- The current call screens

### Off until a phone proves it

These are connected but stay paused until the phone passes checks. Recording and the call assistant
are the newest parts, and no run of either during a call is recorded.

| Feature | What it needs |
|---|---|
| Call audio | The separate Shizuku app, running, and a test during a real call that hears both sides |
| Recording | Call audio. Where a notice is required, also a test proving that speech reaches the other person |
| Transcripts, summaries | Recording, and imported models |
| Take a Message, screening | Transcripts, proof of hearing and speaking, a voice model, a live transcription model, permissions |
| Type to speak | Call audio, proof of speaking, a voice model |

Test results count only for the audio output (earpiece, speaker, headset) and system build they
were made on. Once proven, some of these act without being asked: see
[recording consent](docs/guide/recording-consent.md).

### Never run on real hardware

All of it. In particular, call audio has never been captured from or spoken into a real call, and
nothing is known about the target phones (OnePlus 15, Galaxy Z Fold 8, RedMagic 12 Pro),
Bluetooth, dual SIM, Wi-Fi calling, carrier behavior, ringing by ear or battery use.

### Not available

- No dedicated Wear OS companion app or Android Auto projected UI (phone-side Telecom controls are
  wired in `FeatureSpecs.kt`, but untested on a watch or car).
- Visual voicemail is wired in `FeatureSpecs.kt` and appears when Android's voicemail store has
  entries, but is untested against a real carrier provider.
- Live EN/ES translation is wired in `FeatureSpecs.kt` (requires live transcription and summary
  models), but untested on a real call.
- On real calls, Reply and Note use the wired flows where enabled; some secondary extras remain
  unbuilt (see [docs/STATUS.md](docs/STATUS.md)).
- The recording notice and the assistant's voice are English only.

Open problems are tracked in [BACKLOG.md](docs/planning/BACKLOG.md). The status columns in
[BUILD-LIST.md](BUILD-LIST.md) and [REQUIREMENTS.md](docs/planning/REQUIREMENTS.md) are older
snapshots; trust the code where they differ.

## Requirements

To run: Android 13 or later (`minSdk` 33), 64-bit ARM (`arm64-v8a`) only.

To build, with the scripts in [tools](tools/README.md), which were written for Windows on ARM64:

- PowerShell 7.
- A Java kit (JDK 17 or later) in `%LOCALAPPDATA%\Programs\android-dev\jdk\`. No script installs it,
  and Gradle is told not to download one.
- The Android SDK in `%LOCALAPPDATA%\Android\Sdk`. `tools\setup-android.ps1` installs it after you
  accept Google's licenses. The build files compile against API 37.1, while the script installs
  platform 37.0. If a build reports a missing platform, install 37.1.
- The speech library, which is in no package repository:
  `models\runtimes\sherpa-onnx-2.0.3\sherpa-onnx-static-link-onnxruntime-2.0.3.aar`. The `models`
  folder is not part of the repository. By default the build looks for it above the `android`
  folder; set `-Psmartdialer.modelsDir=...` to point elsewhere. Its checksum is verified.
- A network connection the first time, so Gradle can download its libraries.

Optional: Node.js for the [design mockup](mockup/README.md) and
`tools/generate-android-data.mjs`; Python for `tools/build_inventory.py`.

## Build and test

Run these from the project folder.

```powershell
.\tools\setup-android.ps1                # once; asks you to accept licenses
.\tools\create-virtual-phones.ps1        # once

.\tools\gradle.ps1 assembleDebug testDebugUnitTest
.\tools\test-all.ps1 -Online             # all computer checks; may download
.\tools\test-all.ps1                     # the same, offline
.\tools\start-phone.ps1 OnePlus_15
.\tools\test-all.ps1 -Device             # also the app's tests on the virtual phone
```

See [testing](docs/guide/testing.md) for what each layer covers.

## Install on the virtual phone

```powershell
. .\tools\android-env.ps1
adb -s emulator-5584 install -r android\app\build\outputs\apk\debug\app-debug.apk

# Virtual phone only: make it the default phone app, then ring it.
adb -s emulator-5584 shell cmd role add-role-holder android.app.role.DIALER dev.smartdialer
.\tools\fake-call.ps1                    # add -End to hang up

# Switch back.
adb -s emulator-5584 shell cmd role add-role-holder android.app.role.DIALER com.android.dialer
```

Do not run Gradle's `connected...` tasks, uninstall `dev.smartdialer` or clear its data: that
deletes the app's saved data. [tools/README.md](tools/README.md) explains why.

## Documentation

| Read | For |
|---|---|
| [Guide](docs/guide/README.md) | How the code works and how to change it |
| [ARCHITECTURE.md](docs/planning/ARCHITECTURE.md) | The structure in more detail |
| [DECISIONS.md](DECISIONS.md) | Why the app behaves as it does |
| [PLAN.md](PLAN.md), [BUILD-LIST.md](BUILD-LIST.md) | Goals and build order |
| [Export file format](docs/export-format.md) | The encrypted backup |
| [Translation and accessibility](docs/i18n-and-a11y.md) | Rules for screens |

## License

The project is under the [MIT license](LICENSE).

Third-party material keeps its own license. This list is a summary, not a legal review.

| What | License | Notes |
|---|---|---|
| `mockup/vendor/material-color-utilities/` | Apache-2.0 ([text](licenses/Apache-2.0.txt)) | Copied unchanged; see [REFERENCES.md](REFERENCES.md) |
| Gradle wrapper | Apache-2.0 | Build tool only |
| libphonenumber numbering data, in `data/numbering.json` and the table made from it | Apache-2.0 ([text](licenses/Apache-2.0.txt)) | A selection, taken from an Android system image |
| A few area codes in `data/numbering-nanpa.json` | Reuse terms not checked | Facts picked from the North American Numbering Plan Administrator's report |
| AndroidX, Jetpack Compose, Kotlin libraries | Apache-2.0 | |
| Shizuku API | MIT | Its notice is [in the app](android/app/src/main/res/raw/third_party_notices.txt). The Shizuku app is installed separately |
| sherpa-onnx, with ONNX Runtime linked in | Apache-2.0, MIT | |
| Moonshine Voice library and model | MIT | |
| LiteRT-LM | Apache-2.0 | |
| Parakeet model | CC BY 4.0 | Credit NVIDIA. Its voice detector, Silero VAD, is MIT |
| Kokoro and Gemma models | Apache-2.0 | Do not add Kokoro's `espeak-ng-data` folder: it is GPL-3.0 |

Models are not part of the repository or the app; you import them on the phone. The app does not yet
show notices for anything but Shizuku, which must be fixed before anyone else gets a build. Details
are in [inference.md](docs/planning/inference.md), section 5. No code is copied from the dialer
projects listed in [REFERENCES.md](REFERENCES.md).

## Where the project stands

See [docs/STATUS.md](docs/STATUS.md): what is done, what was tested, what the critic still finds, what needs a real phone, and how to continue.
