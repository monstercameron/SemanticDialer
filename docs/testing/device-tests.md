# On-device tests

Results on the virtual OnePlus 15 (`emulator-5584`, Android 17). No real phone has been used.

## Library modules

Run on 2026-12-01 at `1b9c73f` with the test and product fixes listed below. "200%" is the phone's
font size set to 2.0. "RTL" is the test app's language set to the right-to-left pseudo-locale
`ar-XB`, which mirrors the layout; the modules were not built with pseudo-translated text.

| Module | Normal | 200% | RTL |
|---|---|---|---|
| `data:android` (contacts and call log, reading only; location) | 6 passed | 6 passed* | 6 passed* |
| `core:storage` (real SQLite and Keystore) | 90 passed | 90 passed* | 90 passed* |
| `platform:telecom` | 4 passed | 4 passed | 4 passed |
| `platform:audio` | 5 passed | 5 passed* | 5 passed* |
| `feature:sound` | 7 passed | 7 passed* | 7 passed* |
| `feature:portraits` | 11 passed | 11 passed* | 11 passed* |
| `feature:records` | 13 passed | 13 passed* | 13 passed* |
| `feature:settings` | 21 passed | 21 passed | 21 passed |
| `feature:places` | 10 passed | 10 passed* | 10 passed* |
| `feature:calls` | 8 passed | 8 passed | 8 passed |
| `feature:everyday` | 11 passed | 11 passed* | 11 passed* |

186 tests, none failing or skipped. \* Run at `c2fbc1e`; the later commits did not change that
module or the shared modules it builds on.

Not run here: `app`, `engine:speech`, `engine:summary` and `benchmark`.

Fixed during this run:

- Places: the radius slider in the place editor was 44dp tall, not 48dp (product).
- Places and Everyday: two tests looked for words that the page behind a menu or dialog also
  shows; they now look inside the menu or dialog (tests).
- Calls: the tests forced normal text size whatever the phone's setting. They now follow it, and
  at large text scroll to End call, which is not pinned then (tests).

## All modules at 2c049b0

Run on 2026-12-01 from about 12:52, on `emulator-5584` (AVD `OnePlus_15`, Android 17, API 37),
debug and test APKs built from `main` at `2c049b0`. Normal text size, left to right. Each test APK
was installed with `adb install -r -t` and run with `am instrument -w -r`. No Gradle device task;
`dev.smartdialer` was not uninstalled or cleared.

| Module | Tests | As the code is at `2c049b0` | After the test fixes below |
|---|---|---|---|
| `app` | 7 | 6 passed, 1 failed (B) | not changed |
| `core:storage` | 121 | 121 passed | |
| `data:android` | 8 | 8 passed | |
| `platform:audio` | 7 | 7 passed | |
| `platform:widget` | 4 | 4 passed | |
| `platform:telecom` (with `-e telecomPath true`) | 16 | 13 passed, 1 crashed the run (T1), 2 not reached | 16 passed |
| `feature:sound` | 19 | 19 passed | |
| `feature:portraits` | 14 | 14 passed (R) | |
| `feature:records` | 21 | 20 passed, 1 failed (C) | not changed |
| `feature:settings` | 25 | 25 passed | |
| `feature:places` | 10 | 10 passed | |
| `feature:calls` | 48 | 45 passed, 3 failed (A, A, T2) | 46 passed, 2 failed (A) |
| `feature:everyday` | 11 | 11 passed | |
| `engine:speech` (local models) | 15 | 14 passed, 1 skipped (S) | |
| `engine:summary` (local model) | 7 | 7 passed | |

333 tests. As the code is at `2c049b0`: **324 passed, 6 failed, 2 not reached, 1 skipped**. With
the two test fixes: **328 passed, 4 failed, 1 skipped**. The 4 left are A (2), B and C.

`benchmark`, `core:designsystem`, `core:ui`, `data:sample` and `checks:engines` have no device
tests.

(R) The first pass ran with `--no-window-animation`, which makes `movingArtworkCanBePaused`
(`PortraitScreensTest.kt:233`) and `aRingingPortraitIsDrawnWithTheNameAndCanBeStopped`
(`PortraitCallScreensTest.kt:86`) fail, since there is then no motion to pause. Both passed on a
second run without it. Do not pass that flag to library modules.

### Failures

**A. App bug: `Modifier.offHinge()` does not keep content off a hinge (2 tests).**

- `HingeCallScreensTest.choosingASimKeepsToOneSide` (`HingeCallScreensTest.kt:219`)
- `HingeCallScreensTest.theTranscriptKeepsOffAHorizontalHinge` (`HingeCallScreensTest.kt:260`)

Cause, from the code: `core/ui/src/main/kotlin/dev/smartdialer/ui/fold/Fold.kt:93-107` acts only
when the element's width (or height) is fixed, then narrows it with `constraints.constrainWidth`
(or `constrainHeight`). On fixed constraints that returns the full size again, so the content is
never narrowed; it is only moved when the second side is the larger one (`:115`). Both tests go
through it (`SimChoiceScreen.kt:42`, `LiveTranscriptPreview.kt:121`). The bottom bar, the review
strip, the banner in `MainActivity.kt:181`, the side rail, the no-call page and the real-time text
page use it too. Tests of pages that arrange themselves around the hinge pass.

**B. App bug: the bottom bar's first item takes the whole bar (1 test).**
`HingeShellTest.theBottomBarKeepsItsDestinationsOffAVerticalHinge` (`HingeShellTest.kt:152`)
finds a tab 1016 px wide on a 1272 px window. The same fault is plain in the running app, where
only `Home` is left (check N1 in [manual-telephony.md](manual-telephony.md)). Likely cause:
`Modifier.fillMaxWidth()` on the bar at `app/src/main/kotlin/dev/smartdialer/AppShell.kt:227`.
The bar also relies on `offHinge()` (A).

**C. Likely app bug: controls under the pinned header stay open to accessibility (1 test).**
`CallScreensTest.discardingAsksFirstAndThenDeletesTheCallsRecords` (`records`,
`CallScreensTest.kt:202`) reports 5 findings, targets 4 to 32dp high and one with no label, on the
page scrolled behind the question. On the real page, `uiautomator dump` also lists rows that are
hidden under the pinned search field and tabs (`notes/CallNotesLayouts.kt:87`, `:171-173`). The
32dp item is in the top bar and is not explained. Checking only the dialog
(`onNode(isDialog())`) gave the same findings, so that test change was taken out again.

**Test bugs, fixed in test code only:**

| | Test | What was wrong | Change |
|---|---|---|---|
| T1 | `TelecomScreeningDeviceTest` (all 3) | `NullPointerException` at `TelecomScreeningDeviceTest.kt:77` in the test's own `ConnectionService`: Android 17 passes the number still nested under `EXTRA_INCOMING_CALL_EXTRAS`. The crash skipped the clean-up: the test APK kept the call screening role and its calling account (both removed by hand) | Read the nested bundle when it is there |
| T2 | `CallScreensTest.aKeyLetGoWithoutBeingPressedOnTheHandleDoesNotAnswer` (`calls`, `:106` before the change) | `keyUp` on a key the test never pressed throws `IllegalStateException` | Send the release as a key event with `performKeyPress` (`:107-110`); it passes |

No test failed because of an emulator limit. One was skipped for one (below).

(S) `RecordingNoticeVoiceTest.thePhonesOwnVoiceSaysTheNotice` (`RecordingNoticeVoiceTest.kt:82`)
skips itself: the emulator image has no text-to-speech engine
(`pm query-services -a android.intent.action.TTS_SERVICE` finds none). Emulator limit. The engine
tests ran with the local models from the main folder's `models`, copied in as in
[engines.md](engines.md); the copies were removed afterwards. Without them most of these tests
skip.

### Commands

```powershell
. .\tools\android-env.ps1
.\tools\gradle.ps1 --offline assembleDebug assembleDebugAndroidTest --continue
adb -s emulator-5584 install -r android\app\build\outputs\apk\debug\app-debug.apk
adb -s emulator-5584 install -r android\app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk
adb -s emulator-5584 shell am instrument -w -r dev.smartdialer.test/androidx.test.runner.AndroidJUnitRunner
# A library module, here calls (the others: <module>/build/outputs/apk/androidTest/debug):
adb -s emulator-5584 install -r -t android\feature\calls\build\outputs\apk\androidTest\debug\calls-debug-androidTest.apk
adb -s emulator-5584 shell am instrument -w -r dev.smartdialer.feature.calls.test/androidx.test.runner.AndroidJUnitRunner
# One failure:
adb -s emulator-5584 shell "am instrument -w -r -e class 'dev.smartdialer.feature.calls.HingeCallScreensTest#choosingASimKeepsToOneSide' dev.smartdialer.feature.calls.test/androidx.test.runner.AndroidJUnitRunner"
# Telecom, with the three tests that take the call screening role for a moment:
adb -s emulator-5584 shell am instrument -w -r -e telecomPath true dev.smartdialer.platform.telecom.test/androidx.test.runner.AndroidJUnitRunner
# Engines, after copying the models in (engines.md). From Git Bash set MSYS_NO_PATHCONV=1.
adb -s emulator-5584 shell am instrument -w -r -e kokoroDir /data/user/0/dev.smartdialer.engine.speech.test/files/kokoro dev.smartdialer.engine.speech.test/androidx.test.runner.AndroidJUnitRunner
adb -s emulator-5584 shell am instrument -w -r dev.smartdialer.engine.summary.test/androidx.test.runner.AndroidJUnitRunner
```

### Phone state afterwards

`dev.smartdialer` still installed with its data, still the default phone app, no call screening
role. Font size 1.0, animations on, Do Not Disturb off, ringer normal, volumes as before. The three
test apps that were there before (`dev.smartdialer.test`, `.storage.test`, `.androiddata.test`)
stay, updated to these builds. The twelve test apps this run added were uninstalled, and with them
the copied models; free space is as at the start. Test side effects that stay: call history rows
from the Telecom tests (`+1 202-555-0151` to `-0153`). See
[manual-telephony.md](manual-telephony.md) for the rest of the phone's state.

## Earlier runs

| Date | Commit | Suite | Result |
|---|---|---|---|
| 2026-12-01 | `0aab471` | `core:storage` (real SQLite and Keystore) | 46 passed |
| 2026-12-01 | `0aab471` | `data:android` (contacts and call log, reading only) | 4 passed |

Real calls tested by hand are in [manual-calls.md](manual-calls.md).

## How to run

To run a library module's device tests, build with `:<module>:assembleDebugAndroidTest`, install
the test APK with `adb install -r -t`, and run it with `adb shell am instrument -w`. Never use
Gradle's `connected...` tasks (see [tools/README.md](../../tools/README.md)).

For the large-text run, `adb shell settings put system font_scale 2.0`, and put back `1.0` after.
For right-to-left, `adb shell cmd locale set-app-locales <test package> --locales ar-XB`, and
clear it after with `--locales ''` (quote the whole shell command).


## Run of 2026-12-01 16:00 to 16:55 on the virtual phone (commit af08b60 and the fixes after it)

Run by hand, one module at a time, with `am instrument` (never Gradle's connected tasks). The phone is the
virtual OnePlus 15 (Android 17), so nothing here proves anything about a real phone, a carrier or Bluetooth.

| Module | Passed / run | Notes |
|---|---|---|
| core:storage | 135 / 135 | |
| data:android | 8 / 8 | |
| feature:calls | 51 / 51 | |
| feature:everyday | 15 / 15 | |
| feature:places | 13 / 14 | `SpanishRightToLeftTest.theChoicesAboutTheNoticeAreInSpanish` fails: no radio button with the Spanish "announce" text is found after opening the choice. Not yet understood |
| feature:portraits | 21 / 21 | |
| feature:records | 25 / 25 | |
| feature:settings | 25 / 25 | |
| feature:sound | 19 / 19 | |
| platform:audio | 7 / 7 | |
| platform:telecom | 13 / 16 | 3 skipped: they change the phone's roles and need `-e telecomPath true` |
| platform:widget | 4 / 4 | |
| core:designsystem, core:ui, data:sample | none | They have no installed tests |
| app | see below | |

App tests, by class: `BackupRoundTripTest` 5 / 5 (a real documents provider and two app instances),
`WidgetHostDeviceTest` 6 / 6 (needs `adb shell appwidget grantbind --package dev.smartdialer --user 0`; the locked variant
cannot lock this phone), `CallJourneyDeviceTest` 3 / 3, `TelLinkDeviceTest` 4 / 4, `VideoCallDeviceTest` 1 / 1,
`LiveNoteRestartTest` 1 / 1. **Failing: `WallpaperPaletteTest` (4 tests).** The activity it shows never reports the
light theme, and after a wallpaper change the app keeps the old colors. This may be the emulator not updating system colors,
or the test; it is unproven either way, so dynamic wallpaper colors are not shown to work.

Test fixes made during the run (test code only): the backup document provider moved into the debug app (the test
app lacks the Kotlin libraries when Android starts a provider), call log rows deleted by `_id`, the swap test accepts
Telecom taking the held call back, the tel link test finishes its task, the video test no longer calls a main-thread
helper on the main thread. One real finding: Telecom hands a held call back to the foreground when the front call
ends, which the swap behavior now tolerates.

Real models (see engines.md for how they are pushed): `SpeechToTextDeviceTest` passes (live Moonshine, Parakeet after the
call; the Spanish test skips, there is no `es.wav`), `TwoSidedFixtureTest` 3 / 3 (both sides, words and moments),
`RecordingNoticeVoiceTest` passes with Kokoro (the phone's own voice is skipped: the emulator has none),
`GemmaSummaryDeviceTest` and `GroundedSummaryDeviceTest` pass (stated facts appear, unstated ones do not),
`GemmaTranslationDeviceTest` passes (English and Spanish both ways; spoken orders are treated as text).


## To check on a real phone: the assistant's mute before it answers

The assistant now asks Android to mute the microphone while the call still rings, and answers only once Android reports the microphone off; if Android refuses or never reports it, the phone rings as usual and the assistant never answers. Whether a real phone reports a mute before the call is up is not known: on a phone where the assistant never answers, this is the first place to look (AssistantSession.answer).


## Run of 2026-12-01 18:00 to 19:00 on the virtual phone (commit bfd250b)

New installed tests written by ChatGPT (reviewed and built by Claude), run by hand with `am instrument`:

| Class | Result |
|---|---|
| `OutgoingKeypadDeviceTest` | 3 / 3: typed keypad Call reaches Telecom, saved account used, retry keeps the digits |
| `BackgroundPlaceTagDeviceTest` | 2 / 2 with location permissions granted (`pm grant` fine, coarse and background): a mocked location tags the history row of a real Telecom call |
| `TelecomControlsDeviceTest` | 3 / 3: reply text, DTMF, post-dial wait, observed mute across calls |
| `ModelPickerDeviceTest` | 2 / 2: a picked model folder reaches the engine's damaged-model check |
| `ProviderWriteDeviceTest` | 3 passed, 1 skipped (the vCard import needs `-e localVcard true` and an empty local Contacts profile) |
| `ContactPictureDeviceTest` (data:android) | 9 / 9 after two real-provider fixes below |
| `RttTelecomDeviceTest` | 1 of 3: the two negotiation tests wait 15 s for an active RTT channel; the debug test network may not be able to offer RTT, so this is not shown to be an app bug |
| `InPlaceWallpaperDeviceTest` | skipped: the existing wallpaper cannot be read and restored on this phone |

Real bugs these found, which fake-provider tests had missed: the Contacts provider rejects the column
`raw_contact_is_read_only` on the raw contacts table (contact editing, merging and the picture choice
would have failed on a real phone), and it rewrites the photo row's `DATA14` (the photo file id), so the
ownership tag moved to `DATA12`. The fake provider now rejects columns the real tables lack.

Leftover contacts of an older run ("Aaa Widget Bo") made contact tests skip; delete them with
`adb shell content delete --uri content://com.android.contacts/raw_contacts --where '_id=<id>'`.
