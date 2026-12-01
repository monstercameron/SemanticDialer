# On-device tests

Results on the virtual OnePlus 15 (`emulator-5584`, Android 17). No real phone has been used.

| Date | Commit | Suite | Result |
|---|---|---|---|
| 2026-12-01 | `0aab471` | `core:storage` (real SQLite and Keystore) | 46 passed |
| 2026-12-01 | `0aab471` | `data:android` (contacts and call log, reading only) | 4 passed |

Real calls tested by hand are in [manual-calls.md](manual-calls.md).

To run a library module's device tests, build with `:<module>:assembleDebugAndroidTest`, install
the test APK with `adb install -r -t`, and run it with `adb shell am instrument -w`. Never use
Gradle's `connected...` tasks (see [tools/README.md](../../tools/README.md)).
