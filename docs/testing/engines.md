# On-device engines with the real models

Run on 2026-12-01 on the virtual OnePlus 15 (`emulator-5584`): Android 17 (API 37), arm64, 4 CPU
cores, 4 GB RAM, 5.8 GB data partition, on a Windows ARM64 PC that was also running builds.

**Emulator timings and memory do not predict a phone's.** They show that the engines load, run and
give usable output. The same test took up to five times longer when the PC was busy. No real phone,
no real call audio and no background noise were used. Apart from one short recording that comes
with Parakeet, all speech was made by Kokoro, which is far cleaner than a phone call: expect worse
accuracy in real use.

## Results

| Engine | Tests | Result |
|---|---|---|
| Moonshine, live transcription | `SpeechToTextDeviceTest`, `EngineMeasureDeviceTest` | Works. Garbles words where it cuts long unbroken speech (see open problems) |
| Parakeet with Silero VAD, after-call transcription | same | Works, after the line-splitting fix |
| Parakeet with Silero VAD, live Spanish captions a stretch at a time | `SpeechToTextDeviceTest.writesDownSpanishSpeechAStretchAtATimeWithParakeet` | **Assembled only, not run.** Needs `test_wavs/es.wav` beside the models (skipped without it) |
| Kokoro voice, including the recording notice | `RecordingNoticeVoiceTest`, `EngineMeasureDeviceTest` | Works, after the word-form fix. Refuses names it does not know |
| Phone's own voice (fallback) | `RecordingNoticeVoiceTest` | **Not tested**: skipped, the emulator image has no text-to-speech engine |
| Gemma 4 E2B summary, CPU | `GemmaSummaryDeviceTest`, `GemmaMeasureDeviceTest` | Works. Wording can be wrong in ways the checks do not catch |
| Gemma on the GPU | `GemmaMeasureDeviceTest` | GPU start fails on the emulator and the CPU takes over. Untested on a phone |

## Speed and memory

Real-time factor is working time divided by sound length; below 1 is faster than real time. Peak
memory is the whole test process (`VmHWM`, which counts mapped model files); "unshared" is the
largest anonymous memory seen. The test process alone holds about 130-165 MB.

| Engine | Load | Speed | Peak memory (unshared) |
|---|---|---|---|
| Moonshine | 0.4-1.0 s | 3.8 s clip: 0.26-0.27. 60 s with pauses: 0.08-0.09. Slowest 100 ms piece: 175-400 ms | 510-555 MB (280-315 MB) |
| Parakeet + VAD | 2.0-2.8 s | 3.8 s clip: 0.067. 60 s with pauses: 0.021-0.025. Two 60 s sides, with loading: 5.0-6.5 s | 1.01-1.09 GB (0.91-0.98 GB) |
| Kokoro | 1.9-3.9 s | 0.25-0.36; 0.36-1.37 on a busy PC. First sound 0.5-1.3 s; up to 4.6 s busy | 715-720 MB (610 MB) |
| Gemma, short call | 9 s the first time, then 0.5-2.2 s | First words 2-4 s after loading; done in 10-15 s | 1.5-1.6 GB (0.47 GB) |
| Gemma, 3 parts (about 2,500 estimated tokens) | | 46 s | 1.4 GB (0.33 GB) |
| Gemma, one full part (about 6,170 estimated tokens) | | First words after 23 s; 62 s. Mostly numbers: 79 s | 2.5 GB (1.43 GB) |

- **Live use:** two Moonshine streams fed at the pace of a call skipped no sound. A line's first
  words appeared 0.6-1.5 s after it began.
- **Stopping:** Kokoro released its model about 0.2-0.3 s after a stop. A cancelled summary was
  released after 142 ms, and one interrupted by a call after 195 ms; the model then worked again.
- **Storage:** on first load the summary runtime writes a **752 MB** cache into the app's cache
  folder, on top of the 2.6 GB model. The very first summary on the emulator took 38 s, while
  Android's low-memory killer closed about 30 background processes.

## What was said and what was heard

Parakeet's own recording (3.8 s), which both recognizers wrote down correctly:
"Ask not what your country can do for you, ask what you can do for your country." (Moonshine puts
a full stop after the first "you".)

Kokoro (voice `af_heart`) said each sentence; both recognizers wrote it down. Errors are the share
of words changed, missing or added, after digits are turned into words on both sides.

| Said | Parakeet | Moonshine |
|---|---|---|
| This call is about to be recorded. If you don't agree, please hang up now. | exact (0%) | exact (0%) |
| Hi, this is Sarah from the furniture shop about your blue sofa. | exact (0%) | exact (0%) |
| The delivery is delayed. We can bring it next Tuesday afternoon. | exact (0%) | exact (0%) |
| Please call me back at 3:30 p.m. about the $45.50 invoice. | "...at 3 30 pm about the$45.50 invoice." (0%) | "...at 3.30 p.m. about the $45.50 invoice." (18%, from "3.30") |
| My number is (555) 123-4567. | all digits, as words (0%) | "My number is 555-123-4567. My number is 555-123" (23%) |
| Dr. Smith moved the appointment to Dec. 14 at 9 a.m. | "...to december 14 at 9 a.m." (0%; 25% in another run) | "...to December 14 at 9:00 a.m." (0%) |
| A 13 s sentence about an apartment | exact (0%) | "...Saturday morning before the 344, the market opens..." (10%) |

A made-up call of 60 s with the two sides in turn: Parakeet 4-6% errors on one side (it twice
dropped words of "is delayed") and 0% on the other; Moonshine live 0% and 2%.

## The synthesized sound

24 kHz, level (RMS) 0.059-0.066, peak 0.36-0.62 of full scale, no clipped samples. The recording
notice lasts 4.05 s; the 13 s sentence is made in 5 pieces. Pitch estimates were about 120 Hz for
`am_michael` and 190 Hz for `af_heart`. Intelligibility was judged only by the two recognizers
(table above, voice `af_heart`); nobody listened.

## Network permissions

Both merged test APKs request neither `INTERNET` nor `ACCESS_NETWORK_STATE` (read with
`aapt2 dump permissions`), and neither does `:checks:engines`, whose `checkOffline` task passed.
The speech test APK requests `REORDER_TASKS`; the summary one `REORDER_TASKS`,
`FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_DATA_SYNC`. No transcript words were found in the
device logs outside the tests' own lines (searched for phrases from the test calls); sherpa-onnx
logs model file paths.

## Fixed

1. **Transcript lines ran across long pauses.** Parakeet times a sentence's full stop at the start
   of the *next* sentence ("now" at 3.92 s, "." at 9.68 s, "The" at 10.08 s). The splitter saw only
   a 0.4 s gap, so one line held both sentences and the other side's turn between them appeared
   after it. The pause is now measured from the last token with a letter or digit
   (`stt/Heard.kt`; test in `HeardTest`). Confirmed on the emulator.
2. **The Kokoro voice refused everyday sentences.** Its dictionary lacks forms such as "delayed",
   "arranged", "returned" and "receipt's", so `speak` failed with `UnsupportedWords`. The list of
   derived forms grew from about 100 to 272 and now handles "verified" (`tts/KokoroLexicon.kt`;
   tests in `KokoroLexiconTest` and `DownloadedLexiconTest`). The list is still hand-picked: other
   forms and most unusual names are still refused ("Dana" is one).

## Open problems

- **Moonshine at forced cuts.** In speech without a long pause it starts a new line after about
  10 s, and that line can begin with nonsense ("344,", "Osh", "Hall,") or repeat words. Errors on
  four 13-18 s passages, by its `vad_max_segment_duration` option:

  | Setting | Errors | Work per passage |
  |---|---|---|
  | default | 10%, 9%, 2%, 3% | 5-8 s |
  | 20 | 0%, 5%, 4%, 4% | 6-16 s |
  | 30 | 0%, 3%, 0%, 1% | 9-15 s; single updates up to 2 s instead of about 1 s |

  Not changed: the longer setting costs speed that live use may not have, and the evidence is four
  synthetic passages. Compare on a real phone with real calls.
- **Moonshine can repeat itself at the end of sound** (the phone number above). A longer
  segment limit did not remove it.
- **Parakeet** sometimes drops words ("The delivery. We can bring it...") and writes "the$45.50".
  Cutting the silence out between two sentences did not reduce errors in 120 comparisons, so the
  way pieces are cut was left alone.
- **Summaries** can say things the call did not: "The owner wants to repair the kitchen before
  moving in" (said: "before you move in"), or "she" for a caller whose sex was never said. A next
  step can appear both with and without its day. The word check cannot catch this.
- **Not covered:** real phones, real call audio, 16 KB memory pages (the emulator uses 4 KB), the
  shrunk release build, model import through the app, long calls of an hour, heat and battery.

## Running it again

Never use Gradle's `connected...` tasks. These steps install separate test apps and leave
`dev.smartdialer` alone. They need about 4.5 GB free on the phone.

```powershell
. .\tools\android-env.ps1
.\tools\gradle.ps1 :engine:speech:assembleDebugAndroidTest :engine:summary:assembleDebugAndroidTest --offline
adb -s emulator-5584 install -r -t android\engine\speech\build\outputs\apk\androidTest\debug\speech-debug-androidTest.apk
adb -s emulator-5584 install -r -t android\engine\summary\build\outputs\apk\androidTest\debug\summary-debug-androidTest.apk
```

Speech models: push them to a folder under `/data/local/tmp`, copy it in with
`adb shell run-as dev.smartdialer.engine.speech.test cp -r <folder> files/<name>`, then delete the
pushed folder. Inside the app's `files`:

| Folder | Files |
|---|---|
| `models/moonshine-v2-small-streaming-en-26.11.02/` | the eight Moonshine files |
| `models/parakeet-tdt-0.6b-v3-int8/` | the four Parakeet files and `silero_vad.onnx` |
| `models/test_wavs/` | `en.wav` and `es.wav` from the Parakeet package |
| `kokoro/` | `model.onnx`, `voices.bin`, `tokens.txt`, `lexicon-us-en.txt` |

The summary model is too large to copy twice; push it straight in:

```powershell
$dir = '/sdcard/Android/data/dev.smartdialer.engine.summary.test/files'
adb -s emulator-5584 shell mkdir -p $dir
adb -s emulator-5584 push <models>\summary\gemma-4-E2B-it.litertlm $dir/
```

```powershell
$speech = 'dev.smartdialer.engine.speech.test'
adb -s emulator-5584 shell am instrument -w -r -e kokoroDir /data/user/0/$speech/files/kokoro `
    -e class dev.smartdialer.engine.speech.stt.SpeechToTextDeviceTest,dev.smartdialer.engine.speech.tts.RecordingNoticeVoiceTest `
    $speech/androidx.test.runner.AndroidJUnitRunner
# One measurement at a time, so that the peak memory is its own. Numbers: adb logcat -s EngineMeasure
adb -s emulator-5584 shell am instrument -w -r `
    -e class dev.smartdialer.engine.speech.EngineMeasureDeviceTest#kokoroSpeed `
    $speech/androidx.test.runner.AndroidJUnitRunner
adb -s emulator-5584 shell am instrument -w -r `
    -e class dev.smartdialer.engine.summary.GemmaMeasureDeviceTest#aShortCall `
    dev.smartdialer.engine.summary.test/androidx.test.runner.AndroidJUnitRunner
```

For the 60 s call to be measured by `moonshineSpeed` and `parakeetOnTheRecordingAndALongCall`,
first run `parakeetWritesDownBothSidesAndResumes`, which makes it. A test without its model is skipped, which `-r` shows as status `-4`;
plain output counts it as passed. Moonshine logs a lot, so enlarge the log first
(`adb logcat -G 4M`). Uninstalling the two test apps afterwards removes the copied models.
