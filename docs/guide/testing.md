# Testing

## Layers

| Layer | Where | Needs a device | Proves |
|---|---|---|---|
| Unit tests | `src/test` in each module | No | Rules, view models, adapters, with fakes and test time |
| Contract tests | `core:testing`, run by each implementation | No (storage also on device) | Fake, sample and real data behave alike |
| Build checks | Gradle tasks | No | Module rules, no internet permission, no forbidden libraries |
| Lint and style | Gradle tasks | No | Android lint; ktlint is reported but does not fail the run yet |
| Device tests | `src/androidTest` | Virtual phone | Real SQLite and Keystore, screens, accessibility checks |
| Engine tests | `androidTest` in `engine:*` | Virtual phone and models | Speech, voice and summaries with the real models |
| Manual calls | [manual-calls.md](../testing/manual-calls.md) | Virtual phone | Real call behavior with a simulated modem |
| Benchmarks | `:benchmark` | Phone for real numbers | Startup and the baseline profile |
| Real phone | none yet | Real phone | Audio, Bluetooth, SIMs, carriers: all unproven |

## Shared test tools

- Fakes: [core/testing](../../android/core/testing/src/main/kotlin/dev/smartdialer/testing), including
  `FakeRepositories`, `TestTimeSource` and `testAppDispatchers`.
- Contracts:
  [Contract.kt](../../android/core/testing/src/main/kotlin/dev/smartdialer/testing/data/Contract.kt),
  run by
  [FakeContractsTest](../../android/core/testing/src/test/kotlin/dev/smartdialer/testing/data/FakeContractsTest.kt),
  [SampleContractsTest](../../android/data/sample/src/test/kotlin/dev/smartdialer/sample/SampleContractsTest.kt),
  the storage
  [ContractTests](../../android/core/storage/src/sharedTest/kotlin/dev/smartdialer/storage/db/ContractTests.kt)
  and the
  [data:android ContractsTest](../../android/data/android/src/test/kotlin/dev/smartdialer/androiddata/ContractsTest.kt).
- `core:storage` keeps its behavior tests in `src/sharedTest`, so they run on the computer and, with
  real SQLite, on a device.
- Keep decisions in plain Kotlin so they can be tested without a phone. Fakes are written by hand;
  there is no mocking library.

## Run

From the project folder, in PowerShell:

```powershell
.\tools\gradle.ps1 testDebugUnitTest --offline                 # all unit tests
.\tools\gradle.ps1 :core:domain:testDebugUnitTest --offline    # one module
.\tools\gradle.ps1 checkModuleDependencies --offline
.\tools\test-all.ps1                                           # everything on the computer
.\tools\test-all.ps1 -Device                                   # plus the app's device tests
```

Drop `--offline`, or add `-Online` to `test-all.ps1`, when Gradle has to download something.
`test-all.ps1` carries on after a failure and prints a summary; where each report lands is listed in
[tools/README.md](../../tools/README.md).

Some engine unit tests compare the model catalog with downloaded files, where present.
`'-Psmartdialer.verifyModels=true'` also checks every checksum.

## Device tests

Start a virtual phone first (`.\tools\start-phone.ps1`). `test-all.ps1 -Device` runs only the
**app's** tests, and [tools/README.md](../../tools/README.md) has a note on one accessibility check
among them. For a library module, build its test APK, install it and start it, as described in
[device-tests.md](../testing/device-tests.md):

1. `.\tools\gradle.ps1 :<module>:assembleDebugAndroidTest`
2. `adb install -r -t <test apk>`
3. `adb shell am instrument -w <test package>/androidx.test.runner.AndroidJUnitRunner`

Rules:

- **Never use Gradle's `connected...` tasks.** They remove the app, with its saved data and its
  default phone app role.
- App tests start on the app's saved data. They may only look, or must put back what they change.
- Ring the virtual phone with `.\tools\fake-call.ps1`. Use `555-01xx` numbers only, **never an
  emergency number**.
- The virtual phone has no call audio. Passing there says nothing about recording or speaking.

## Recording a result

Note the date, the commit, the device and what was not covered, as the files in
[docs/testing](../testing) do. A result applies to that commit only. The wider plan, including parts
not yet built, is in [planning/testing.md](../planning/testing.md).
