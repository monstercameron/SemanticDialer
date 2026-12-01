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
| `adb -s emulator-5584 install -r android\app\build\outputs\apk\debug\app-debug.apk` | Installs the build on the virtual OnePlus (run `android-env.ps1` first) |
| `adb -s emulator-5584 shell cmd role add-role-holder android.app.role.DIALER dev.smartdialer` | Makes the app the virtual phone's default dialer; use `com.android.dialer` to switch back |
| `node tools/generate-android-data.mjs` | Rebuilds the app's colors and recording-region table from the mockup |
| `python tools/build_inventory.py` | Rebuilds the feature research files |

## Notes for this PC (Windows ARM64)

- The emulator is Google's **preview** build for Windows ARM64, from the developer channel.
- Port 5555 is refused by Windows, so the phones use ports 5584 to 5590. `adb devices` may also
  list a dead `emulator-5554`; choose a phone with `adb -s emulator-5584 ...`.
- `sdkmanager` is replaced by `android sdk`, and package names use slashes.
- The standard virtual-phone creator needs the x64 emulator, so our script writes the files.
- The old `adb emu gsm` commands no longer work; calls are simulated with `netsim`.
- The Java kit is in `%LOCALAPPDATA%\Programs\android-dev`, the Android tools in
  `%LOCALAPPDATA%\Android\Sdk`. No permanent system settings were changed.
