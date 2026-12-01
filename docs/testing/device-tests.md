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
