# Testing strategy

Written 2026-12-01. Nothing here has been installed, built or run. "Expected" means read from
documentation or package metadata and still to be proved on this PC.

## Short answer

- **Today, with nothing new:** JUnit tests, Android lint (expected to work offline), and a
  script that drives the virtual phone with `adb` and `netsim`.
- **To add (about 112 MiB, 123 files):** device and Compose tests with accessibility checks,
  coverage, ktlint, startup and jank benchmarks. The list is at the end.
- **Do not add:** Robolectric, Roborazzi, Paparazzi or Compose Preview screenshot tests. They
  render on the PC and have no Windows ARM64 support. Take screenshots on the emulator instead.

## Starting point

| Item | Now |
|---|---|
| Build | AGP 9.5.3, Kotlin 2.4.21, Gradle 9.9.3, Compose BOM 2026.11.01 (UI 1.13.0) |
| SDK levels | min 33, target 37, compile 37.1 |
| PC | Windows 11 ARM64, Microsoft JDK 21 (`aarch64`) |
| Emulator | Preview 37.1.10, API 37 `default` arm64 image, four virtual phones |
| Tests | JUnit 4.13.2 only: `core/designsystem`, `core/storage`, `core/ui` |
| Calls | `DialerInCallService`, `CallActivity`, `LiveCalls` in `:app` |

## What runs on Windows ARM64

| Tool | Runs on | Status |
|---|---|---|
| JUnit, build | PC (JVM) | In use |
| Android lint | PC (JVM) | Expected; lint 32.5.3 jars are already cached |
| ktlint, JaCoCo, baseline profile plugin | PC (JVM) | Expected |
| AndroidX Test, Compose tests, UI Automator, accessibility checks | Emulator | Expected |
| Macrobenchmark, profile generation | Emulator or phone | Expected; emulator timings are not representative |
| Robolectric, and so Roborazzi | PC (native) | **No.** Its loader accepts Windows only on x86_64 [R1] |
| Compose Preview screenshot tests, Paparazzi | PC (native layoutlib) | **No.** `layoutlib-runtime` 17.0.4 ships only `win`, `linux`, `mac`, `mac-arm` [S3]; that `win` means x86-64 is my inference |
| Gradle Managed Devices | PC | Unverified. Do not rely on it: this PC has the preview emulator in a non-standard folder |

An x64 JDK under Windows emulation might make the PC-rendered tools work. It is untested, adds a
second JDK, and is not in the download list.

## Test layers

| Layer | Where | Needs a phone | When to run |
|---|---|---|---|
| Unit | `src/test` | No | Every change |
| Lint, format | all modules | No | Every change |
| Integration (storage, manifest, intents) | `src/androidTest` | Yes | Before sharing work |
| Compose UI and accessibility | `src/androidTest` | Yes | Before sharing work |
| Screenshots | `src/androidTest` | Yes, one fixed phone | When UI changes |
| Real calls | `:app` androidTest plus host script | Yes, exactly one emulator | When call code changes |
| Benchmarks, baseline profile | `:benchmark` | Yes; real phone for numbers | Before a release |

## Possible with nothing new

```powershell
.\tools\gradle.ps1 assembleDebug testDebugUnitTest lintDebug --offline --continue
```

If `--offline` reports a missing artifact, stop and add it to the approval list.
`assembleDebug` also runs the project's no-internet-permission check.

A host script can also do the following with the installed tools. Start one phone first.

| Check | Command (after `. .\tools\android-env.ps1`) |
|---|---|
| Cold start time | `adb -s emulator-5584 shell am start -S -W -n dev.smartdialer/.MainActivity` and read `TotalTime` [P1] |
| Jank | `adb -s emulator-5584 shell dumpsys gfxinfo dev.smartdialer framestats` [P2] |
| Screenshot | start the app with `--es page InCall --ez dark true`, then `adb shell screencap` |
| Basic accessibility | `adb shell uiautomator dump`; flag clickable nodes with no text or description, or under 48 dp |
| Calls | `netsim gsm ...`, then `adb shell dumpsys telecom` and a UI dump |

Coverage is not possible without new files (JaCoCo is not cached).

## Module layout

```
android/
  core/testing/            new library: shared fakes, screenshot comparer,
                           accessibility rule, page and theme helpers
  core/storage/src/test            fakes and logic (exists)
  core/storage/src/androidTest     SQLite, Keystore, org.json, AppStorage
  core/ui/src/test                 logic (exists)
  core/ui/src/androidTest          components: behaviour, accessibility, screenshots
  feature/*/src/test               page logic
  feature/*/src/androidTest        page behaviour, accessibility, screenshots
  app/src/test                     pure call and intent logic
  app/src/androidTest              navigation, manifest, DIAL intents, real calls
  benchmark/               new com.android.test module: startup, frames, profile
tools/
  test-all.ps1             new: the one command
  call-test.ps1            new: pairs netsim commands with app tests
```

Use `:core:testing` through `testImplementation` and `androidTestImplementation` only. Add test
source sets to a module when it gets its first test, not before.

## Unit tests

No new dependency. Keep decisions in plain Kotlin and test them on the PC.

- Priorities: recording and consent rules (`feature/places`, `core/ui` data), number matching and
  search (`feature/everyday`), navigator and layout choices, settings defaults and migration.
- Two small refactors make call logic testable. `android.telecom.Call` cannot be built in a PC
  test, so move the "which call is in front" choice to a function over states. Move the DIAL
  number filtering out of `MainActivity.openKeypad` into a pure function.
- Keep hand-written fakes, as in `Fakes.kt`. No mocking library is needed.
- `FakeFormat` stands in for `org.json`, so the real format needs a device test.

## Integration tests (device)

- `:core:storage`: write, reopen and read through the real `SqliteRows`; upgrade and downgrade
  keep rows; a damaged database is left in place; `KeystoreCipher` round trip, wrong context and
  tampered bytes fail; the `org.json` format round trip.
- `:app`: the installed package requests no `INTERNET` permission; backup is off; `ACTION_DIAL`
  with a `tel:` link fills the keypad and places no call.
- Connected tests install and then remove their APKs. On `:app` this removes the app's data and
  its default-dialer role on that virtual phone.

## Compose UI tests

```kotlin
androidTestImplementation(platform(libs.compose.bom))
androidTestImplementation("androidx.compose.ui:ui-test-junit4")        // 1.13.0
debugImplementation("androidx.compose.ui:ui-test-manifest")            // 1.13.0
androidTestImplementation("androidx.test:runner:1.7.0")
androidTestImplementation("androidx.test:rules:1.7.0")
androidTestImplementation("androidx.test.ext:junit:1.3.0")
```

Per module: `defaultConfig { testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }`
and `testOptions { animationsDisabled = true }`.

- Use the v2 rules (`androidx.compose.ui.test.junit4.v2.createComposeRule`). The older ones are
  deprecated [C2].
- Find nodes by text, role and description. Add a test tag only when nothing else is stable.
- Cover widths, font scale and dark theme with `DeviceConfigurationOverride`; run the four
  virtual phones only for layout checks before a release.
- Run device tasks with `--max-workers=1`, because the project builds in parallel and all modules
  share one phone. Pick the phone with `$env:ANDROID_SERIAL = 'emulator-5584'`.

## Real call tests

Android binds the real `InCallService` when the app holds the dialer role and a call exists
[T1]. The emulator "doesn't support call audio" [E1].

`netsim.exe` in the installed preview offers these (read from `netsim gsm --help` on this PC; I
found no public page for it, and the public netsim CLI source has no `gsm` command [E2]). The
documented console `gsm` commands [E1] no longer work here, per `tools/README.md`.

| Command | Effect |
|---|---|
| `netsim gsm call <number>` | Incoming call |
| `netsim gsm accept <number>` | Remote side answers an outgoing call |
| `netsim gsm cancel <number>` | Remote side rejects or ends |
| `netsim gsm hold <number>` | Toggles hold |
| `netsim gsm list`, `status` | Inspect calls and registration |

An instrumented test runs on the phone and cannot start `netsim`, so `call-test.ps1` pairs them:

1. Require exactly one running emulator, so the right phone rings.
2. Install the app and test APKs with `adb install -r`, then grant the role:
   `adb shell cmd role add-role-holder android.app.role.DIALER dev.smartdialer`.
3. For each scenario, start `adb shell am instrument -w -e class <test> -e number 5550134
   dev.smartdialer.test/androidx.test.runner.AndroidJUnitRunner` in the background.
4. The test logs a marker such as `CALLTEST ready:ring`. The script reads logcat, runs the
   `netsim` command, and the test waits for the new state with a timeout. No fixed sleeps.
5. Read the instrumentation output for `OK` or failures; do not trust the exit code alone.
6. In `finally`: cancel the call and give the role back to `com.android.dialer`.

| Scenario | Host action | Test asserts |
|---|---|---|
| Incoming | `call` | Service bound, `CallActivity` shown, number correct, state ringing |
| Locked screen | lock, then `call` | Call screen visible over the lock screen |
| Answer, remote hang-up | `call`, tap Answer, `cancel` | Active, timer runs, screen closes, call list empty |
| Reject | `call`, tap Decline | Call removed |
| Caller gives up | `call`, `cancel` | Screen closes |
| Outgoing | `adb shell am start -a android.intent.action.CALL -d tel:5550134`, then `accept` | Dialing, then active |
| Hold | answer, `hold` or tap Hold | State shown matches `gsm list` |
| Two calls | `call` twice with different numbers | Front call and "others" count |
| Return to call | answer, open the app | Button reopens the call screen |

The test shares the app's process, so it can read `LiveCalls` as well as the UI (UI Automator
for the lock screen). Use only made-up `555-01xx` numbers, never emergency numbers. All of the
table is expected behaviour; prove "Incoming" first.

Still manual on real phones (see `PLAN.md`): audio, Bluetooth, dual SIM, Wi-Fi calling,
recording, vendor lock-screen behaviour.

## Screenshot tests

Recommended: compare on the emulator with `captureToImage()` from `ui-test`, plus a small
comparer of our own in `:core:testing`. This needs nothing beyond the Compose test libraries.

- Reference images: `src/androidTest/assets/screenshots/<phone>/<name>.png`.
- Fix the phone (`OnePlus_15`), theme seed, font scale, locale, sample data and test clock.
  Turn off wallpaper colors.
- Allow a small per-pixel tolerance; the phones use `hw.gpu.mode=auto`, so a graphics driver
  update can move pixels.
- On failure, save actual and difference images to the test output folder. Update references
  only with an explicit runner argument, then review the images before keeping them.
- Start with light and dark of the call screens, keypad, home and one wide fold layout.

Google's Compose Preview tool is the later option. The standalone plugin is no longer maintained
[S1]; its replacement through AGP test suites is experimental [S2] and still needs layoutlib.

## Accessibility checks

```kotlin
androidTestImplementation("androidx.compose.ui:ui-test-junit4-accessibility")  // 1.13.0
```

- Call `enableAccessibilityChecks()` on the Compose rule, then
  `onRoot().tryPerformAccessibilityChecks()`. It uses Google's Accessibility Test Framework
  (labels, contrast, touch target size, traversal order) [A1].
- Loop over every `Page` in both themes and at 200% font scale. Checks cover what is on screen,
  so scroll long pages and check again.
- Add direct assertions for what matters in a call: Answer and Decline have roles and labels,
  and work without a swipe.
- Manual TalkBack and Switch Access passes on a real phone. The `default` system image has no
  Google apps, so do not expect TalkBack there.

## Lint and formatting

**Android lint** (built in) [L1]. In `app/build.gradle.kts`:

```kotlin
android { lint { checkDependencies = true; baseline = file("lint-baseline.xml") } }
```

`:app:lintDebug` then gives one report for all modules. Create the baseline once, fix errors
first, and tighten with `warningsAsErrors` when the baseline is empty.

**Formatting:** ktlint 1.8.0 (MIT) [F1] as two `JavaExec` tasks, with no extra Gradle plugin:

```kotlin
// android/build.gradle.kts
val ktlint by configurations.creating
dependencies {
    ktlint("com.pinterest.ktlint:ktlint-cli:1.8.0") {
        attributes { attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL)) }
    }
}
fun ktlintTask(name: String, vararg extra: String) = tasks.register<JavaExec>(name) {
    classpath = ktlint
    mainClass.set("com.pinterest.ktlint.Main")
    args(*extra, "**/src/**/*.kt", "**/*.kts", "!**/build/**",
        "!**/GeneratedColors.kt", "!**/RegionTable.kt")
}
ktlintTask("ktlintCheck")
ktlintTask("ktlintFormat", "-F")
```

Add `android/.editorconfig` with
`ktlint_function_naming_ignore_when_annotated_with = Composable`. Risk: ktlint 1.8.0 embeds
Kotlin 2.2.21, older than the project's 2.4.21, so newer syntax may not parse. Format the whole
tree once, as its own change. detekt is left out: 1.23.8 is old and 2.0 is still alpha.

## Startup, jank and baseline profiles

| Add | Coordinate |
|---|---|
| `:benchmark` plugin | `com.android.test` 9.5.3 (already cached with AGP) |
| Plugin on `:benchmark` and `:app` | `androidx.baselineprofile` 1.5.0 |
| `:benchmark` libraries | `androidx.benchmark:benchmark-macro-junit4:1.5.0`, `androidx.test.ext:junit:1.3.0`, `androidx.test:runner:1.7.0`, `androidx.test.uiautomator:uiautomator:2.4.1` |
| `:app` | `implementation("androidx.profileinstaller:profileinstaller:1.4.1")`, `baselineProfile(project(":benchmark"))` |

- Tests: cold start (`StartupTimingMetric`), comparing no compilation with the baseline profile;
  frames (`FrameTimingMetric`) for history and contacts scrolling, page changes and portrait
  playback; one profile generator covering start, home, keypad, history and contacts.
- Add `ReportDrawnWhen { storage.ready }` so "fully drawn" excludes the blank loading window.
- Generate with `.\tools\gradle.ps1 :app:generateBaselineProfile`. API 33 and higher needs no
  root [B1]. Keep the generated file in the repository.
- The app has no release signing. For local benchmark builds, sign release variants with the
  debug key; never publish such a build.
- On the emulator, only check that benchmarks run:
  `'-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR'`
  (quote it in PowerShell). Take real numbers on the OnePlus 15 [B2].
- The no-internet check covers every `:app` variant, including new benchmark ones. It does not
  cover test APKs, which may request permissions of their own; the shipped app must not.

## Coverage

Use AGP's built-in JaCoCo (0.8.14 by default), which covers PC and device tests [V1].

```kotlin
android { buildTypes { debug { enableUnitTestCoverage = true; enableAndroidTestCoverage = true } } }
```

| Report | Task | Output |
|---|---|---|
| PC tests, per module | `createDebugUnitTestCoverageReport` | `<module>/build/reports/coverage/test/debug/` |
| Device tests, per module | `createDebugAndroidTestCoverageReport` | `<module>/build/reports/coverage/androidTest/debug/connected/` |
| All modules, merged | `:app:testAllSuitesWithDependencies --continue` | `app/build/reports/testAllSuitesWithDependencies/coverage-report/` |

The merged report is experimental and needs
`android.experimental.reportAggregationSupport=true` in `gradle.properties`. No report is made
when tests fail. Watch the trend and the rule-heavy packages; set no overall target yet. Kover
is not needed, since it would not add device coverage here.

## One command

Today:

```powershell
.\tools\gradle.ps1 assembleDebug testDebugUnitTest lintDebug --offline --continue
```

After the downloads, with one phone started (`.\tools\start-phone.ps1`):

```powershell
.\tools\test-all.ps1            # add -Bench to check the benchmarks too
```

Proposed content of that script (not yet written):

```powershell
param([switch]$Bench)
$ErrorActionPreference = 'Stop'
$gradle = Join-Path $PSScriptRoot 'gradle.ps1'
$env:ANDROID_SERIAL = 'emulator-5584'
$failed = @()
function Invoke-Step($name, [scriptblock]$step) {
    & $step
    if ($LASTEXITCODE -ne 0) { $script:failed += $name }
}
Invoke-Step 'checks' { & $gradle ktlintCheck :app:lintDebug testDebugUnitTest assembleDebug --offline --continue }
Invoke-Step 'device' { & $gradle :app:testAllSuitesWithDependencies --offline --continue --max-workers=1 }
Invoke-Step 'calls'  { & (Join-Path $PSScriptRoot 'call-test.ps1') }
if ($Bench) {
    Invoke-Step 'bench' { & $gradle :benchmark:connectedBenchmarkReleaseAndroidTest --offline `
        '-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.dryRunMode.enable=true' `
        '-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR' }
}
if ($failed) { Write-Host "Failed: $($failed -join ', ')"; exit 1 }
```

Prove two things when building it. First, that the merged task runs every module's device tests;
if not, call `connectedDebugAndroidTest` as well. Call tests must be skipped there (mark them
with an annotation the Gradle run excludes), because they wait for the host script. Second, the
benchmark task name.

## Order of work

1. Nothing new: lint baseline, more unit tests, the two refactors.
2. Group A: device, Compose, accessibility, screenshot and call tests.
3. Groups B and C: coverage and formatting.
4. Group D: benchmarks and the baseline profile.

## Download list for approval

| Group | For | Files | Size |
|---|---|---|---|
| A | Device, Compose and accessibility tests, test runner | 50 | 11.25 MiB |
| B | Coverage | 5 | 0.94 MiB |
| C | ktlint | 40 | 63.59 MiB |
| D | Benchmarks and baseline profiles | 28 | 36.67 MiB |
| **Total** | | **123** | **112.45 MiB (117,909,965 bytes)** |

- **From:** `https://dl.google.com/android/maven2/` (Google Maven) for `androidx.*`,
  `com.android.*`, `com.google.android.*` and `com.google.testing.*`; Maven Central
  (`https://repo.maven.apache.org/maven2/`) for the rest. Sizes were read from
  `repo1.maven.org` and Google Maven file headers.
- **Also fetched:** each item's small `.pom` and `.module` files, and the plugin marker POMs
  `com.android.test:com.android.test.gradle.plugin:9.5.3` and
  `androidx.baselineprofile:androidx.baselineprofile.gradle.plugin:1.5.0`. Not counted above.
- **How it was made:** a script followed published metadata and skipped versions already in the
  Gradle cache. It is not Gradle's resolver, so Gradle may choose slightly different versions.
  The test-runner entries (`com.android.tools.utp`, `com.android.tools.androidtest`,
  `org.junit.platform`, `org.opentest4j`) are the least certain. The merged coverage report may
  need files not listed. If Gradle wants anything else, stop and ask.
- **Licenses:** as declared in each POM. Apache-2.0 unless a line says otherwise. Only
  `profileinstaller` would ship in the app; everything else is for building and testing.
- **Nothing else:** no SDK package, system image, JDK or emulator download.

### A. Device, Compose, accessibility, runner (50 files, 11,795,117 bytes)

Each line: `group:artifact:version`, file type, bytes, and the license if not Apache-2.0.

```
androidx.appcompat:appcompat:1.1.0 aar  1,068,080
androidx.appcompat:appcompat-resources:1.1.0 aar  63,726
androidx.cardview:cardview:1.0.0 aar  22,527
androidx.compose.ui:ui-test-android:1.13.0 aar  593,339
androidx.compose.ui:ui-test-junit4-accessibility-android:1.13.0 aar  9,193
androidx.compose.ui:ui-test-junit4-android:1.13.0 aar  51,240
androidx.compose.ui:ui-test-manifest:1.13.0 aar  16,762
androidx.concurrent:concurrent-futures:1.2.0 jar  26,311
androidx.concurrent:concurrent-futures-ktx:1.2.0 jar  15,903
androidx.coordinatorlayout:coordinatorlayout:1.1.0 aar  45,020
androidx.cursoradapter:cursoradapter:1.0.0 aar  10,591
androidx.customview:customview:1.0.0 aar  33,238
androidx.drawerlayout:drawerlayout:1.0.0 aar  32,470
androidx.fragment:fragment:1.1.0 aar  166,608
androidx.recyclerview:recyclerview:1.1.0 aar  358,254
androidx.test:core:1.7.0 aar  83,477
androidx.test:monitor:1.8.0 aar  103,877
androidx.test:rules:1.7.0 aar  43,579
androidx.test:runner:1.7.0 aar  288,955
androidx.test.espresso:espresso-core:3.7.0 aar  472,033
androidx.test.espresso:espresso-idling-resource:3.7.0 aar  5,441
androidx.test.ext:junit:1.3.0 aar  10,493
androidx.test.services:storage:1.6.0 aar  17,607
androidx.test.uiautomator:uiautomator:2.4.1 aar  230,567
androidx.test.uiautomator:uiautomator-shell-android:2.4.1 aar  76,613
androidx.vectordrawable:vectordrawable:1.1.0 aar  33,236
androidx.vectordrawable:vectordrawable-animated:1.1.0 aar  34,496
androidx.viewpager:viewpager:1.0.0 aar  53,513
androidx.viewpager2:viewpager2:1.0.0 aar  61,552
com.google.android.apps.common.testing.accessibility.framework:accessibility-test-framework:4.1.1 aar  772,988
com.google.android.material:material:1.2.0-rc01 aar  1,231,700
com.google.errorprone:error_prone_annotations:2.30.0 jar  19,367
com.google.guava:failureaccess:1.0.1 jar  4,617
com.google.guava:guava:31.0.1-android jar  2,804,059
com.google.j2objc:j2objc-annotations:1.3 jar  8,781
com.google.protobuf:protobuf-javalite:3.19.1 jar  697,487  [BSD-3-Clause]
org.checkerframework:checker-compat-qual:2.5.5 jar  5,852  [GPL-2.0 with classpath exception, or MIT]
org.checkerframework:checker-qual:3.22.1 jar  222,171  [MIT]
org.hamcrest:hamcrest-library:1.3 jar  53,070  [BSD-3-Clause]
org.jetbrains.kotlinx:kotlinx-coroutines-test-jvm:1.9.0 jar  135,030
org.jsoup:jsoup:1.23.1 jar  529,560  [MIT]
com.android.tools.androidtest:android-test-engine:1.0.8 jar  222,792
com.android.tools.androidtest:android-test-engine-result-listener:1.0.8 jar  25,971
com.android.tools.androidtest:test-result-event-proto:1.0.8 jar  67,068
com.android.tools.androidtest:test-result-proto:1.0.8 jar  281,153
com.android.tools.utp:gradle-work-action:32.5.3 jar  20,327
org.junit.platform:junit-platform-commons:1.13.3 jar  158,639  [EPL-2.0]
org.junit.platform:junit-platform-engine:1.13.3 jar  268,497  [EPL-2.0]
org.junit.platform:junit-platform-launcher:1.13.3 jar  222,983  [EPL-2.0]
org.opentest4j:opentest4j:1.3.0 jar  14,304
```

### B. Coverage (5 files, 982,502 bytes)

Each line: `group:artifact:version`, file type, bytes, and the license if not Apache-2.0.

```
org.jacoco:org.jacoco.agent:0.8.14 jar  278,974  [EPL-2.0]
org.jacoco:org.jacoco.ant:0.8.14 jar  35,308  [EPL-2.0]
org.jacoco:org.jacoco.core:0.8.14 jar  230,316  [EPL-2.0]
org.jacoco:org.jacoco.report:0.8.14 jar  131,095  [EPL-2.0]
org.jacoco:org.jacoco.agent:0.8.14 jar (runtime classifier)  306,809  [EPL-2.0]
```

### C. ktlint (40 files, 66,678,158 bytes)

Each line: `group:artifact:version`, file type, bytes, and the license if not Apache-2.0.

```
ch.qos.logback:logback-classic:1.3.16 jar  274,469  [EPL-1.0 or LGPL]
ch.qos.logback:logback-core:1.3.16 jar  571,946  [EPL-1.0 or LGPL]
com.github.ajalt.clikt:clikt-core-jvm:5.0.3 jar  514,305
com.github.ajalt.clikt:clikt-jvm:5.0.3 jar  42,227
com.github.ajalt.colormath:colormath-jvm:3.6.0 jar  352,563  [MIT]
com.github.ajalt.mordant:mordant-core-jvm:3.0.1 jar  652,597
com.github.ajalt.mordant:mordant-jvm:3.0.1 jar  436
com.github.ajalt.mordant:mordant-jvm-ffm-jvm:3.0.1 jar  229,120
com.github.ajalt.mordant:mordant-jvm-graal-ffi-jvm:3.0.1 jar  35,776
com.github.ajalt.mordant:mordant-jvm-jna-jvm:3.0.1 jar  38,316
com.pinterest.ktlint:ktlint-cli:1.8.0 jar  91,748  [MIT]
com.pinterest.ktlint:ktlint-cli-reporter-baseline:1.8.0 jar  21,263  [MIT]
com.pinterest.ktlint:ktlint-cli-reporter-checkstyle:1.8.0 jar  7,268  [MIT]
com.pinterest.ktlint:ktlint-cli-reporter-core:1.8.0 jar  8,244  [MIT]
com.pinterest.ktlint:ktlint-cli-reporter-format:1.8.0 jar  10,261  [MIT]
com.pinterest.ktlint:ktlint-cli-reporter-html:1.8.0 jar  7,739  [MIT]
com.pinterest.ktlint:ktlint-cli-reporter-json:1.8.0 jar  7,346  [MIT]
com.pinterest.ktlint:ktlint-cli-reporter-plain:1.8.0 jar  15,770  [MIT]
com.pinterest.ktlint:ktlint-cli-reporter-plain-summary:1.8.0 jar  10,721  [MIT]
com.pinterest.ktlint:ktlint-cli-reporter-sarif:1.8.0 jar  7,920  [MIT]
com.pinterest.ktlint:ktlint-cli-ruleset-core:1.8.0 jar  2,327  [MIT]
com.pinterest.ktlint:ktlint-logger:1.8.0 jar  2,876  [MIT]
com.pinterest.ktlint:ktlint-rule-engine:1.8.0 jar  215,509  [MIT]
com.pinterest.ktlint:ktlint-rule-engine-core:1.8.0 jar  129,812  [MIT]
com.pinterest.ktlint:ktlint-ruleset-standard:1.8.0 jar  773,796  [MIT]
dev.drewhamilton.poko:poko-annotations-jvm:0.20.1 jar  6,453
io.github.detekt.sarif4k:sarif4k-jvm:0.6.0 jar  520,788
io.github.oshai:kotlin-logging-jvm:7.0.13 jar  109,019
net.java.dev.jna:jna:5.14.0 jar  1,878,533  [LGPL-2.1+ or Apache-2.0]
org.ec4j.core:ec4j-core:1.1.1 jar  113,384
org.jetbrains.kotlin:kotlin-compiler-embeddable:2.2.21 jar  56,908,512
org.jetbrains.kotlin:kotlin-daemon-embeddable:2.2.21 jar  347,987
org.jetbrains.kotlin:kotlin-script-runtime:2.2.21 jar  44,769
org.jetbrains.kotlin:kotlin-stdlib:2.2.21 jar  1,761,445
org.jetbrains.kotlin:kotlin-stdlib-common:1.7.20 jar  212,210
org.jetbrains.kotlin:kotlin-stdlib-jdk7:1.7.20 jar  45,709
org.jetbrains.kotlin:kotlin-stdlib-jdk8:1.7.20 jar  19,805
org.jetbrains.kotlinx:kotlinx-serialization-core-jvm:1.4.1 jar  391,429
org.jetbrains.kotlinx:kotlinx-serialization-json-jvm:1.4.1 jar  230,125
org.slf4j:slf4j-api:2.0.7 jar  63,635  [MIT]
```

### D. Benchmarks and baseline profiles (28 files, 38,454,188 bytes)

Each line: `group:artifact:version`, file type, bytes, and the license if not Apache-2.0.

```
androidx.annotation:annotation-jvm:1.8.1 jar  56,126
androidx.arch.core:core-common:2.1.0 jar  11,257
androidx.arch.core:core-runtime:2.1.0 aar  6,059
androidx.benchmark:benchmark-common:1.5.0 aar  25,206,679
androidx.benchmark:benchmark-macro:1.5.0 aar  250,198
androidx.benchmark:benchmark-macro-junit4:1.5.0 aar  18,356
androidx.benchmark:benchmark-traceprocessor-android:1.5.0 aar  1,841,931
androidx.collection:collection:1.0.0 jar  41,692
androidx.core:core:1.9.0 aar  1,115,684
androidx.lifecycle:lifecycle-common:2.3.1 jar  23,505
androidx.lifecycle:lifecycle-runtime:2.3.1 aar  11,230
androidx.profileinstaller:profileinstaller:1.4.1 aar  54,044
androidx.test:annotation:1.0.1 aar  1,503
androidx.test:rules:1.5.0 aar  47,559
androidx.tracing:tracing:1.1.0 aar  5,149
androidx.tracing:tracing-ktx:1.1.0 aar  4,749
androidx.tracing:tracing-perfetto:1.0.1 aar  37,929
androidx.tracing:tracing-perfetto-binary:1.0.1 aar  4,147,855
androidx.tracing:tracing-perfetto-handshake:1.0.1 jar  26,730
com.squareup.moshi:moshi:1.13.0 jar  162,202
com.squareup.okio:okio-jvm:3.17.0 jar  381,985
com.squareup.wire:wire-runtime-jvm:6.4.0 jar  262,388
org.jetbrains.kotlin:kotlin-stdlib:2.1.21 jar  1,724,058
org.jetbrains.kotlin:kotlin-stdlib-jdk7:1.6.0 jar  22,357
org.jetbrains.kotlin:kotlin-stdlib-jdk8:1.6.0 jar  16,201
androidx.benchmark:benchmark-baseline-profile-gradle-plugin:1.5.0 jar  219,767
com.google.testing.platform:core-proto:0.0.8-alpha08 jar  1,032,938
org.jetbrains.kotlin:kotlin-stdlib:2.1.20 jar  1,724,057
```

### Considered and left out

| Item | Latest seen | Why |
|---|---|---|
| `org.robolectric:robolectric` | 4.18.1 (4.19-beta-1) | No Windows ARM64 |
| `io.github.takahirom.roborazzi:roborazzi` | 1.80.0 | Needs Robolectric |
| `app.cash.paparazzi:paparazzi` | 2.0.0-alpha05 | Needs layoutlib |
| AGP screenshot suite (`com.android.tools.screenshot`) | 0.0.1-alpha17 | Needs layoutlib (`win` runtime alone is 77 MB) |
| `com.dropbox.dropshots:dropshots` | 0.6.0 | Own comparer is enough; revisit if it grows |
| `dev.detekt:detekt-cli` | 2.0.0-alpha.7 | Alpha |
| `io.nlopez.compose.rules:ktlint` | 0.6.10 | Optional later |
| `org.jetbrains.kotlinx:kover-gradle-plugin` | 0.9.11 | AGP coverage is enough |
| `androidx.test:orchestrator` | 1.6.1 | Add only if tests leak state |
| `com.google.truth:truth` | 1.4.5 | JUnit assertions are enough |

Licenses for the left-out items were not checked.

## Sources

Versions come from `maven-metadata.xml` and group indexes on
[Google Maven](https://maven.google.com/web/index.html),
[Maven Central](https://repo1.maven.org/maven2/) and the
[Gradle Plugin Portal](https://plugins.gradle.org/), read 2026-12-01.

- A1: https://developer.android.com/develop/ui/compose/accessibility/testing
- B1: https://developer.android.com/topic/performance/baselineprofiles/create-baselineprofile
- B2: https://developer.android.com/topic/performance/benchmarking/macrobenchmark-instrumentation-args
- C1: https://developer.android.com/develop/ui/compose/testing (test dependencies)
- C2: https://developer.android.com/develop/ui/compose/testing/migrate-v2
- E1: https://developer.android.com/studio/run/emulator-console
- E2: https://android.googlesource.com/platform/tools/netsim/+/refs/heads/main/rust/cli/src/args.rs
- F1: https://github.com/pinterest/ktlint and
  https://repo1.maven.org/maven2/com/pinterest/ktlint/ktlint-cli/1.8.0/ktlint-cli-1.8.0.pom
- L1: https://developer.android.com/studio/write/lint
- P1: https://developer.android.com/topic/performance/vitals/launch-time
- P2: https://developer.android.com/tools/dumpsys
- R1: https://raw.githubusercontent.com/robolectric/robolectric/master/nativeruntime/src/main/java/org/robolectric/nativeruntime/DefaultNativeRuntimeLoader.java
- S1: https://developer.android.com/studio/preview/compose-screenshot-testing
- S2: https://developer.android.com/studio/preview/compose-screenshot-testing-with-testsuites
- S3: https://dl.google.com/android/maven2/com/android/tools/layoutlib/group-index.xml (versions;
  platform files checked by header request)
- T1: https://developer.android.com/reference/android/telecom/InCallService
- V1: https://developer.android.com/studio/test/coverage-report
