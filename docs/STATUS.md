# Where the project stands

Written 2026-12-02, after merging and stabilizing `codex-y` and `codex-x` onto `main`, fixing the
real-device `SensitiveClipboard` null-extras crash and RTL/Spanish test failures, and re-verifying
all desktop checks and emulator instrumented suites. Nothing has run on a real phone, watch or car
yet. Keep the stock dialer installed on any real phone.

## In one paragraph

The app is built and wired end to end: calls, screening and Take a Message, recording with location rules,
transcripts, summaries, translation (English and Spanish), voicemail, portraits and sounds, widgets, backup,
contacts, history, settings, accessibility and Spanish. On the computer it builds (debug, release, installed-test
builds), passes lint and code style, and passes 2,654 unit tests. On the virtual phone almost every installed test
passes. Five adversarial reviews by GPT-6.2 Sol (the critic) all say **FAIL**, but the number of blockers fell from
21 (round 1) to 7 (round 5). The review can reach "blocked on the owner" at best, because items that only real
hardware can prove remain.

## The five critic reviews

| Round | Verdict | Items | Done | Needs hardware | Blockers | Majors | Report |
|---|---|---|---|---|---|---|---|
| 1 | FAIL | 87 | 6 | 1 | 21 | 26 | [round1.md](critic/round1.md) |
| 2 | FAIL | 82 | 18 | 14 | 11 | 13 | [round2.md](critic/round2.md) |
| 3 | FAIL | 107 | 24 | 11 | 15 | 26 | [round3.md](critic/round3.md) |
| 4 | FAIL | 107 | 21 | 12 | 12 | 31 | [round4.md](critic/round4.md) |
| 5 | FAIL | 107 | 27 | 18 | 7 | 26 | [round5.md](critic/round5.md) |

The scope the critic reads widens between rounds, so counts do not fall in a straight line. How each finding was
handled is in [critic/triage.md](critic/triage.md) (up to round 3; rounds 4 and 5 are in their own reports and below).

## Round 5 blockers

| Finding | What | State |
|---|---|---|
| C-001 | One SIM that cannot confirm it logs emergencies keeps ordinary calls "possible callbacks" on both SIMs | Fixed on `main` (from `codex-x`, verified on desktop and emulator) |
| C-002 | Recording-region rules: sources are recorded for every entry, but nobody has checked them legally | Open. Needs a person to review the entries listed in DECISIONS.md |
| C-003 | After-call transcription could erase unrelated live words | Fixed on `main` (from `codex-x`, export format bumped to v5) |
| C-004 | Watch and Android Auto journeys | Open. A watch screen needs a companion app (Google's watch libraries are excluded); the phone-side call controls are wired |
| C-005 | A Do Not Disturb allowed call could lose both sound and vibration if Android refuses the ringing notification | Fixed on `main` (from `codex-y`, verified on desktop and emulator) |
| C-006 | The location-tag installed test bypassed the real startup | Fixed on `main` (from `codex-y`, passes on emulator) |
| C-007 | The contact-picture choice and Android Contacts could diverge across process death | Fixed on `main` (from `codex-x`, `FakeProvider` updated for `Data.DATA11`, verified on desktop and emulator) |

## Branches merged (2026-12-02)

Both `codex-y` and `codex-x` have been cherry-picked and stabilized on `main` (including fixing a
real `NullPointerException` in `SensitiveClipboard` when copying long manual selections without
existing `ClipDescription` extras, bumping `ExportFormat.VERSION` to 5 for `TranscriptLine`'s new
reconciliation fields, and fixing `SpanishRightToLeftTest` and `EverydayPagesTest` RTL support).
Old local worktrees (`codex-*`, `snapshot5`) can now be cleaned up with `git worktree remove` and
`git branch -D`.

## What was tested, and how

- **Computer:** 2,654 unit tests, `checkModuleDependencies` (module rules), `ktlintCheck`, `:app:lintDebug`, the
  `checkTranslations` build check (Spanish present, same placeholders), the no-internet-permission and no-Play-library
  checks, release build. Run with `tools\gradle.ps1 testDebugUnitTest test checkModuleDependencies ktlintCheck :app:lintDebug assembleDebug assembleRelease assembleDebugAndroidTest --offline`.
- **Virtual phone** (OnePlus 15, Android 17): all module instrumented suites pass 100% (`app` 66/66
  across all core test classes, `core:storage` 141/141, `data:android` 9/9, `platform:telecom` 18/18
  with `-e telecomPath true`, `platform:audio` 7/7, `platform:widget` 4/4, `feature:calls` 52/52,
  `feature:everyday` 18/18, `feature:places` 14/14 including `SpanishRightToLeftTest`,
  `feature:portraits` 22/22, `feature:records` 28/28, `feature:settings` 25/25, `feature:sound`
  19/19). Only environment-gated tests skip (vCard import needing `-e localVcard true`, in-place
  wallpaper readback, locked-screen widget, emulator TTS voice).
- **Real models on the virtual phone:** live and after-call speech to text (both sides), the recording-notice
  voice, call summaries, and translation both ways pass. Spanish speech has no test clip (skipped). The phone's
  own text-to-speech voice is untested (the emulator has none).
- **Calls on the virtual phone:** ringing in every Do Not Disturb case, answer, hold, swap, conference, outgoing
  keypad, reply text, DTMF, mute, text calls, tagging with a mocked location. See
  [testing/manual-telephony.md](testing/manual-telephony.md).
- **Real bugs the phone tests found** (and fake tests had missed): the Contacts provider rejects a column the app
  asked for, and rewrites the photo row's file id; every call was held as a possible emergency callback because of a
  code-order bug; the bottom bar showed only Home; a missed-call broadcast ran out of time.

## Needs your hardware (the critic's 18 items)

None of this can be shown to work from here. Checklists are in
[testing/manual-telephony.md](testing/manual-telephony.md), [testing/device-tests.md](testing/device-tests.md) and
[watch-and-car.md](watch-and-car.md).

- Call audio capture and speaking into calls (needs Shizuku), recording and captions on a real call, type-to-speak.
- Audio routing and Bluetooth, DTMF to a real far end, reply by SMS when declining.
- Flip to silence, pocket protection.
- Carrier caller verification and STIR/SHAKEN labels, automatic spam blocking from a cold start.
- Ringtones, per-contact sounds, vibration melodies, ringing under Do Not Disturb with a real ringer, by ear and hand.
- The folding screen layout, and your approval of the screens on each phone.
- Watch and car controls.
- Whether a real phone reports a muted microphone while a call still rings: the assistant answers only after Android
  reports it; if it never does, the assistant never answers (see device-tests.md).

## Decisions made for you that you may want to change

All are in [DECISIONS.md](../DECISIONS.md). The notable ones: live captions follow the recording notice rules even
though nothing is saved; a caller Do Not Disturb keeps out does not open the locked screen (possible emergency
callbacks always do); Maine and India became stricter and France needs everyone's consent; Australia is never
recorded; one box leaves recordings and full transcripts out of a backup; Replace never leaves a phone with less
than before.

## Not built

Quiet screening, a history menu and other small everyday extras, spam marks on the recordings and sounds screens,
encryption of portraits, ringtones and greetings, the watch screen and car screen, the spoken recording notice and
assistant voice in languages other than English, some third-party license texts (see `android/app/src/main/assets/notices/about.txt`).

## How to continue

1. Build and run everything: the command above, then `tools\start-phone.ps1 OnePlus_15` and the
   steps in `testing/device-tests.md`. Never uninstall or clear `dev.smartdialer`; use `adb install -r`.
2. Merge ChatGPT's branches: fix `codex-x` first (run its unit tests in its worktree), then
   `git cherry-pick codex-x codex-y`, rebuild, run the installed tests again.
3. Run the critic again (about 30 minutes): freeze a copy with `git worktree add --detach <folder> HEAD`, then
   `Get-Content docs\planning\critic-prompt.md -Raw | codex exec -m gpt-6.2-sol -s read-only -C <folder> -o round6.md -`
   using the signed-in Codex CLI at `%LOCALAPPDATA%\OpenAI\Codex\bin\<version>\codex.exe`.
4. For coding with ChatGPT: make a worktree (`git worktree add <folder> -b <branch> HEAD`), copy `models\runtimes`
   into it (the build needs the sherpa-onnx library), run `codex exec -m gpt-6.2-sol -s workspace-write -C <folder>`
   with a prompt that names the finding in `docs/critic/roundN.md`, then build and test in that worktree, review the
   diff, and cherry-pick. ChatGPT cannot run Gradle or the phone itself, so every result needs a build and a phone run.
5. A leftover temporary Git stash (`stash@{0}`, from an earlier helper) is harmless; drop it when you like.

## Important rules that still hold

No internet permission anywhere (a build check enforces it). Follow recording consent rules; never loosen them.
Emergency calls and callbacks are never blocked, silenced, recorded or delayed; never test with emergency numbers.
Copy no code from apps with no license or a proprietary one. Information about recording law is not legal advice.
