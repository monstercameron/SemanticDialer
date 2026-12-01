# Tools

Run these from the project folder in PowerShell.

| Command | Does |
|---|---|
| `.\tools\setup-android.ps1` | Installs the Android tools; asks you to accept licenses |
| `. .\tools\android-env.ps1` | Makes `java`, `adb` and `android` available in this window |
| `.\tools\create-virtual-phones.ps1` | Creates the four virtual phones |
| `.\tools\start-phone.ps1 OnePlus_15` | Starts one: `OnePlus_15`, `Fold8_closed`, `Fold8_open`, `RedMagic_12_Pro` |
| `.\tools\fake-call.ps1` | Rings the virtual phone; add the same number and `-End` to stop |
| `.\tools\stop-phones.ps1` | Closes the virtual phones |
| `.\tools\gradle.ps1 assembleDebug testDebugUnitTest` | Builds the app and runs its tests, one build at a time |
| `.\tools\test-all.ps1` | Runs every check on the computer; add `-Device` for the tests on the virtual phone |
| `adb -s emulator-5584 install -r android\app\build\outputs\apk\debug\app-debug.apk` | Installs the build on the virtual OnePlus (run `android-env.ps1` first) |
| `adb -s emulator-5584 shell cmd role add-role-holder android.app.role.DIALER dev.smartdialer` | Makes the app the virtual phone's default dialer; use `com.android.dialer` to switch back |
| `node tools/generate-android-data.mjs` | Rebuilds the app's colors and recording-region table from the mockup, and the area-code table from `data\numbering.json` and `data\numbering-nanpa.json`; add `--regions-only` for the two tables alone |
| `python -I tools\extract-numbering-data.py <system.img>` | Refreshes `data\numbering.json` from the phone number data inside an Android system image in the SDK; then run the generator and review the changes |
| `python tools/build_inventory.py` | Rebuilds the feature research files |

## Checks

`.\tools\test-all.ps1` runs these in order, carries on after a failure and ends with a summary.
It works offline; add `-Online` when Gradle has to download something.

| Step | What runs | Report, under `android\` |
|---|---|---|
| Unit tests and coverage | `testDebugUnitTest coverageReport` | `build\reports\coverage\html\index.html` |
| Module rules, no internet permission, no Google Play libraries | `checkModuleDependencies`, `:app:forbidInternet<Variant>`, `checkOffline<Variant>` | in the window |
| Android lint, app and Android libraries | `:app:lintDebug` | `app\build\reports\lint-results-debug.html` |
| Style (counted; does not fail the run) | `ktlintCheck` | `build\reports\ktlint\ktlint.json` |
| Builds | `assembleDebug assembleRelease assembleDebugAndroidTest :benchmark:assemble` | `app\build\outputs\apk` |
| Device tests (`-Device`) | `adb install -r`, then `am instrument` | `app\build\reports\instrumented.txt` |

- `ktlintFormat` rewrites the whole tree. The tree has not been formatted yet: do that once, as
  a change of its own, then let `ktlintCheck` fail the run. The style is in `android\.editorconfig`.
- The module rules are in `android\gradle\module-rules.gradle.kts`; every `check`, `assemble` and
  `bundle` task runs them. A new kind of module needs a rule there.
- `homePassesAccessibilityChecks` failed on a review button smaller than 48dp under the page.
  The review buttons are 48dp now; the test has not been run on a virtual phone since.
- Device tests start the app on its saved data. They must only look, or put back what they change.

## Never run Gradle's device tasks on the app

`:app:connectedAndroidTest`, `connectedAndroidTest`, `connectedDebugAndroidTest`, `connectedCheck`
and `testAllSuitesWithDependencies` remove the app afterwards. On the virtual phone that deletes
its saved data, its home-screen icon and its role as the default phone app. Do not uninstall
`dev.smartdialer` or run `pm clear` on it either. Use `test-all.ps1 -Device`.

## Release build and benchmarks

`assembleRelease` makes a shrunk build signed with this computer's **debug key**. It is **not for
distribution**, and its version name says so.

The benchmarks and the profile generator use their own copy of the app, `dev.smartdialer.bench`,
so they leave the real one alone. To try them on the virtual phone, in a window where
`android-env.ps1` has run:

```powershell
.\tools\gradle.ps1 :app:assembleBenchmarkRelease :benchmark:assembleBenchmarkRelease --offline
adb -s emulator-5584 install -r android\app\build\outputs\apk\benchmarkRelease\app-benchmarkRelease.apk
adb -s emulator-5584 install -r android\benchmark\build\outputs\apk\benchmarkRelease\benchmark-benchmarkRelease.apk
adb -s emulator-5584 shell am instrument -w -e targetAppId dev.smartdialer.bench `
    -e androidx.benchmark.suppressErrors EMULATOR -e androidx.benchmark.dryRunMode.enable true `
    -e class dev.smartdialer.benchmark.StartupBenchmark `
    dev.smartdialer.benchmark/androidx.test.runner.AndroidJUnitRunner
```

For the profile generator, build and install the `nonMinifiedRelease` pair instead, name the class
`dev.smartdialer.benchmark.BaselineProfileGenerator`, replace the dry-run argument with
`-e androidx.benchmark.enabledRules BaselineProfile`, and copy the `.txt` files from
`/sdcard/Android/media/dev.smartdialer.benchmark`. No profile of ours is in the repository yet.
Emulator timings mean nothing; measure on a real phone.

## Downloads

New libraries must be approved first (see `docs\planning\testing.md`). Some Gradle settings hold
versions to the approved list, or leave out parts that would need more: look for `force`,
`exclude`, `constraints` and `includeComposeMappingFile` in the build files before upgrading.

## Notes for this PC (Windows ARM64)

- The emulator is Google's **preview** build for Windows ARM64, from the developer channel.
- Port 5555 is refused by Windows, so the phones use ports 5584 to 5590. `adb devices` may also
  list a dead `emulator-5554`; choose a phone with `adb -s emulator-5584 ...`.
- `sdkmanager` is replaced by `android sdk`, and package names use slashes.
- The standard virtual-phone creator needs the x64 emulator, so our script writes the files.
- The old `adb emu gsm` commands no longer work; calls are simulated with `netsim`.
- The Java kit is in `%LOCALAPPDATA%\Programs\android-dev`, the Android tools in
  `%LOCALAPPDATA%\Android\Sdk`. No permanent system settings were changed.
