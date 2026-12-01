# On-device inference plan

Researched 2026-12-01 from the publishers' repositories, package indexes and documentation.
Nothing was downloaded into the project, built or run. Sizes are in bytes.

Labels: **Published** = the cited source says it. **Read** = seen in the publisher's source or
package metadata. **Estimate** and **Untested** = to be measured on the app.

## 1. Findings that change the plan

1. **Three runtimes are needed, not two.** sherpa-onnx does not load the downloaded Moonshine v2
   streaming files (see [models/stt/MANIFEST.md](../../models/stt/MANIFEST.md)). They need the
   maker's library, Moonshine Voice.
2. **Moonshine's Android library asks for the INTERNET permission** (also ACCESS_NETWORK_STATE
   and RECORD_AUDIO) in its manifest. The app manifest must remove them (section 4).
3. **Use the statically linked sherpa-onnx AAR.** The standard one and Moonshine each carry a
   different `libonnxruntime.so`.
4. **LiteRT-LM pulls in proprietary Google Play libraries** through its dependencies. Plan to
   exclude them.
5. **sherpa-onnx 2.x Kokoro silently drops numbers and unknown words** in English. This matters
   for spoken replies and greetings. It needs a fix in our code or another Kokoro runtime.

## 2. Runtimes and exact Android artifacts

### 2.1 sherpa-onnx 2.0.3 (Parakeet, Kokoro, voice activity detection)

| Item | Value |
|---|---|
| Release | v2.0.3, 2026-11-22: <https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.3> |
| **Chosen file** | `sherpa-onnx-static-link-onnxruntime-2.0.3.aar` |
| URL | <https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.3/sherpa-onnx-static-link-onnxruntime-2.0.3.aar> |
| Size | 39999115 |
| SHA-256 | `7744a3a8f08f017d59c2d8ed8d9b700345561f5abe9f4e06dc6eaef3a0b977b4` |
| Checksum source | Release `checksum.txt` and the GitHub asset digest (both agree) |
| Not chosen | `sherpa-onnx-2.0.3.aar`, 52411426, SHA-256 `4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50` (ships a separate `libonnxruntime.so`) |
| Maven | No official Maven Central artifact found. The repository's [jitpack.yml](https://github.com/k2-fsa/sherpa-onnx/blob/v2.0.3/jitpack.yml) republishes the standard AAR only, as `com.github.k2-fsa:sherpa-onnx` |
| License | Apache-2.0 ([LICENSE](https://github.com/k2-fsa/sherpa-onnx/blob/v2.0.3/LICENSE)); contains ONNX Runtime (MIT) |
| ONNX Runtime | 1.28.2 ([build script](https://github.com/k2-fsa/sherpa-onnx/blob/v2.0.3/build-android-arm64-v8a.sh)) |
| ABIs | The [static AAR workflow](https://github.com/k2-fsa/sherpa-onnx/blob/v2.0.3/.github/workflows/android-static.yaml) packs arm64-v8a, armeabi-v7a, x86, x86_64. Filter to arm64-v8a |
| API | Kotlin, `com.k2fsa.sherpa.onnx` ([sources](https://github.com/k2-fsa/sherpa-onnx/tree/v2.0.3/sherpa-onnx/kotlin-api)). Pass `assetManager = null` to load from file paths |
| Library manifest | Declares no permissions (Read) |

A local `.aar` cannot be a direct file dependency of an Android library module. Put the verified
file in a small Maven-layout folder inside `android/`, declare that folder in
`settings.gradle.kts` (the project forbids per-module repositories), and give it local
coordinates.

### 2.2 Moonshine Voice 0.1.6 (live transcription)

| Item | Value |
|---|---|
| Maven Central | `ai.moonshine:moonshine-voice:0.1.6` |
| URL | <https://repo1.maven.org/maven2/ai/moonshine/moonshine-voice/0.1.6/moonshine-voice-0.1.6.aar> |
| Size | 24520197 |
| SHA-256 | `65282ac1a1381ee99ecf1190f9059c9ef41684e8afb3fea90db8ca150865b52d` |
| Checksum source | Maven Central `.aar.sha256` and Gradle `.module` file |
| License | Library MIT ([LICENSE](https://github.com/moonshine-ai/moonshine/blob/v0.1.6/LICENSE)). Bundled third-party code includes ONNX Runtime (MIT), Eigen (MPL-2.0), KissFFT and others under [core/third-party](https://github.com/moonshine-ai/moonshine/tree/v0.1.6/core/third-party) |
| minSdk, ABIs | 26; arm64-v8a, armeabi-v7a, x86_64 ([build file](https://github.com/moonshine-ai/moonshine/blob/v0.1.6/language-bindings/android/build.gradle.kts)) |
| ONNX Runtime | Own reduced build of 1.23.2 that loads `.ort` models only, CPU only ([notes](https://github.com/moonshine-ai/moonshine/blob/v0.1.6/core/third-party/onnxruntime/lib/android/README.md), [version](https://github.com/moonshine-ai/moonshine/blob/v0.1.6/scripts/ort-build-common.sh), [providers](https://github.com/moonshine-ai/moonshine/blob/v0.1.6/docs/execution-providers.md)) |
| Declared dependencies | appcompat 1.6.1, material 1.10.0, okhttp 4.12.0, work-runtime 2.9.1 ([POM](https://repo1.maven.org/maven2/ai/moonshine/moonshine-voice/0.1.6/moonshine-voice-0.1.6.pom)). The last two serve the model downloader |
| Manifest | INTERNET, ACCESS_NETWORK_STATE, RECORD_AUDIO and one permission activity ([manifest](https://github.com/moonshine-ai/moonshine/blob/v0.1.6/language-bindings/android/java/main/AndroidManifest.xml)) |
| API | `Transcriber.loadFromFiles(dir, JNI.MOONSHINE_MODEL_ARCH_SMALL_STREAMING)`, then streams and `addAudioToStream` ([source](https://github.com/moonshine-ai/moonshine/blob/v0.1.6/language-bindings/android/java/main/java/ai/moonshine/voice/Transcriber.java)) |

### 2.3 LiteRT-LM 0.20.0 (Gemma summaries)

| Item | Value |
|---|---|
| Google Maven | `com.google.ai.edge.litertlm:litertlm-android:0.20.0` (released 2026-11-23). Pin it; the [guide](https://developers.google.com/edge/litert-lm/android) shows `latest.release` |
| URL | <https://dl.google.com/dl/android/maven2/com/google/ai/edge/litertlm/litertlm-android/0.20.0/litertlm-android-0.20.0.aar> |
| Size | 9850771 |
| SHA-256 | `9cd2699d796a7120ff567316de85e797250cc10b2b67cb616c48567b719e7ed8` |
| Checksum source | The `.sha256` file beside the artifact on Google Maven |
| License | Apache-2.0 ([POM](https://dl.google.com/dl/android/maven2/com/google/ai/edge/litertlm/litertlm-android/0.20.0/litertlm-android-0.20.0.pom)) |
| Dependencies | litert 2.4.0, litert-gpu 2.4.0, gson 2.14.0, kotlin-reflect 2.4.0, coroutines-android 1.11.0 |
| Pulled in by litert | litert-api 2.4.0, which depends on lifecycle-runtime, guava, coroutines-guava and `com.google.android.play:ai-delivery:0.1.1-alpha01` ([POM](https://dl.google.com/dl/android/maven2/com/google/ai/edge/litert/litert-api/2.4.0/litert-api-2.4.0.pom)). ai-delivery is under the [Play Core SDK terms](https://developer.android.com/guide/playcore/license) and brings further Play libraries |
| Kotlin | Recent versions need Kotlin 2.3 or newer ([guide](https://github.com/google-ai-edge/LiteRT-LM/blob/v0.20.0/docs/api/kotlin/getting_started.md)); the project uses 2.4.21 |
| GPU | Add optional `<uses-native-library>` entries for `libOpenCL.so` and `libvndksupport.so` ([guide](https://developers.google.com/edge/litert-lm/android)) |
| minSdk, ABIs | Not stated in the guide. Confirm at first build |

## 3. Which model runs where

| Model on disk | Runtime | Format | Files the app imports | Total size |
|---|---|---|---|---|
| Moonshine v2 Small Streaming, English | Moonshine Voice | ONNX Runtime `.ort` | `adapter.ort`, `cross_kv.ort`, `decoder_kv.ort`, `encoder.ort`, `frontend.model.ort`, `frontend.weights.ort`, `streaming_config.json`, `tokenizer.bin` | 142465862 |
| Parakeet TDT 0.6B v3 int8 | sherpa-onnx `OfflineRecognizer`, `modelType = "nemo_transducer"` | ONNX | `encoder.int8.onnx`, `decoder.int8.onnx`, `joiner.int8.onnx`, `tokens.txt` | 670576784 |
| Kokoro v1.0 multi-language, float32 | sherpa-onnx `OfflineTts`, Kokoro config | ONNX | `model.onnx`, `voices.bin`, `tokens.txt`, `lexicon-us-en.txt` | 359719088 |
| Gemma 4 E2B instruction-tuned | LiteRT-LM `Engine` | `.litertlm` | `gemma-4-E2B-it.litertlm` | 2588147712 |

All four sets: 3760909446 (3.76 GB). Add Silero VAD (643854) for Parakeet.
**Untested:** no file has been loaded by any runtime. Moonshine accepting exactly these eight files
is the first thing to prove.

Notes:

- Moonshine v2 on sherpa-onnx is not an option; its "moonshine v2" packages are older
  non-streaming models (manifest above).
- Parakeet is offline only here. Split calls at silences into 15-20 s pieces (package README).
  Use greedy search. A report of poor results on very quiet audio led to a
  [proposed fix](https://github.com/k2-fsa/sherpa-onnx/pull/4024) that was closed unmerged; a
  related [change](https://github.com/k2-fsa/sherpa-onnx/pull/3999) is in 2.0.0. Test quiet audio
  and normalize level if needed.
- Gemma's local size and SHA-256 match the pinned revision on
  [Hugging Face](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm).

### 3.1 The Kokoro text problem

Since [2.0.0](https://github.com/k2-fsa/sherpa-onnx/pull/4055), sherpa-onnx turns English into
sounds by dictionary lookup only; `dataDir` and `lang` are ignored. A
[report on 2.0.1](https://github.com/k2-fsa/sherpa-onnx/issues/4139), open on 2026-12-01, shows
numbers, currency, percentages and unknown names being skipped. The maintainer replied that
unknown words stay ignored. [Number rules](https://github.com/k2-fsa/sherpa-onnx/pull/4144) are
proposed, not merged.

| Option | Cost | Gaps |
|---|---|---|
| A. sherpa-onnx plus our own Kotlin text cleanup (numbers, dates, money, phone numbers) and a user lexicon file for names (several lexicons can be comma-separated) | Our code; no new dependency | Unknown words need a spelled-out fallback, or they vanish |
| B. Google's [Kokoro `.litertlm`](https://huggingface.co/litert-community/Kokoro-82M) via MediaPipe `tasks-audio` | New 295 MB model and two libraries. Card says Apache-2.0, built-in text rules and no GPL phonemizer | `tasks-core` [depends](https://dl.google.com/dl/android/maven2/com/google/mediapipe/tasks-core/1.2.3/tasks-core-1.2.3.pom) on Google's data-transport (telemetry) libraries; permissions must be stripped and behavior tested. Newly published; Untested |

Recommendation: start with A, keep B as the replacement behind the same interface. Either way,
never speak text without first checking that every word is covered.

The same publisher also offers a
[Parakeet `.litertlm`](https://huggingface.co/litert-community/parakeet-tdt-0.6b-v3) (614588752)
for MediaPipe. It is not needed while sherpa-onnx works.

## 4. Build rules

```kotlin
implementation("<local group>:sherpa-onnx-static-link-onnxruntime:2.0.3")
implementation("ai.moonshine:moonshine-voice:0.1.6") {
    exclude(group = "com.squareup.okhttp3")
    exclude(group = "androidx.work")
}
implementation("com.google.ai.edge.litertlm:litertlm-android:0.20.0") {
    exclude(group = "com.google.android.play")
}
```

```xml
<!-- app manifest; needs xmlns:tools -->
<uses-permission android:name="android.permission.INTERNET" tools:node="remove" />
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" tools:node="remove" />
<!-- remove until live transcription asks for it on purpose -->
<uses-permission android:name="android.permission.RECORD_AUDIO" tools:node="remove" />
```

- The existing `forbidInternet` build check in `android/app/build.gradle.kts` stays. Extend it to
  ACCESS_NETWORK_STATE, and review the whole merged manifest after adding each library (the
  LiteRT and Play manifests were not inspected).
- **Untested:** both exclusions. They are safe only if the excluded classes are never reached.
  `Transcriber` imports neither OkHttp nor WorkManager (Read). Never call Moonshine's
  `AssetDownloader`, `MicTranscriber.load()` or its text-to-speech. If LiteRT fails without the
  Play library, keep it, record its terms, and recheck permissions.
- **Native libraries.** sherpa's static AAR [limits exported symbols](https://github.com/k2-fsa/sherpa-onnx/blob/v2.0.3/sherpa-onnx/jni/CMakeLists.txt),
  so Moonshine's ONNX Runtime should coexist (inferred, Untested). Do not settle a duplicate
  library error with `pickFirst`: Moonshine's reduced runtime cannot load the `.onnx` models.
- Turn on Gradle [dependency verification](https://docs.gradle.org/current/userguide/dependency_verification.html)
  with the SHA-256 values here.
- Check [16 KB page alignment](https://developer.android.com/guide/practices/page-sizes) with
  `zipalign -c -P 16 -v 4` on the APK.
- Keep R8 off for the first tests; when enabling it, keep the JNI classes.

## 5. Licenses and GPL

| Component | License | Meaning for an MIT app |
|---|---|---|
| eSpeak NG, including the `espeak-ng-data/` folder inside the Kokoro archive | [GPL-3.0-or-later](https://github.com/espeak-ng/espeak-ng) | Do not ship or import it. Shipping it with the app would bring GPL duties. The importer accepts only the four Kokoro files listed |
| sherpa-onnx 1.x | Apache-2.0 but links espeak-ng | Do not use any 1.x build |
| sherpa-onnx 2.x | Apache-2.0; espeak-ng and piper-phonemize [removed](https://github.com/k2-fsa/sherpa-onnx/pull/4055) | Fine. Do not add an external piper-phonemize; it is [treated as GPL](https://github.com/k2-fsa/sherpa-onnx/issues/3731) |
| Moonshine Voice | MIT plus third-party notices | No GPL component seen in its source tree or build files (binary not audited). Its [TTS data has separate terms](https://github.com/moonshine-ai/moonshine/blob/v0.1.6/LICENSE); we do not use it. Only the legacy non-English models are non-commercial |
| LiteRT-LM, LiteRT | Apache-2.0 | No GPL component seen (binaries not audited) |
| Play Core libraries | Google SDK terms | Not GPL, not open source. Excluded by default |
| Eigen (inside native libraries) | MPL-2.0 | File-level copyleft; keep notices. Our code stays MIT |
| Moonshine model | MIT | Keep copyright notice |
| Parakeet model | CC BY 4.0 | Credit NVIDIA, state conversion and int8 quantization, link the license |
| Kokoro model | Apache-2.0 | Include license; model card lists CC BY training audio to credit (see tts manifest) |
| Gemma 4 E2B | [Apache-2.0](https://ai.google.dev/gemma/docs/gemma_4_license) | Include license if redistributed |
| Silero VAD | [MIT](https://github.com/snakers4/silero-vad/blob/master/LICENSE) | Keep notice |

Add an in-app licenses page. Models are imported, not bundled, but keep the attributions anyway.
This is a reading of license labels, not legal advice.

## 6. Speed and memory

### 6.1 Published figures

| Model | Figure | Conditions and source |
|---|---|---|
| Moonshine Small Streaming | 234 ms from end of speech to final text; 95 ms on an iPad A16 | Pixel 10a. [Maker's table](https://github.com/moonshine-ai/moonshine/blob/v0.1.6/docs/moonshine-vs-whisper.md) |
| Moonshine Small Streaming | Word error 7.84% (8-set average, float); 2.61% (clean LibriSpeech, quantized) | [Models](https://github.com/moonshine-ai/moonshine/blob/v0.1.6/docs/models/available-models.md), [accuracy](https://github.com/moonshine-ai/moonshine/blob/v0.1.6/docs/models/accuracy.md). Call audio will be worse |
| Parakeet int8 in sherpa-onnx | Real-time factor 0.325 (3.8 s clip), 0.028 (334 s file with VAD), 2 threads | [Docs](https://k2-fsa.github.io/sherpa/onnx/pretrained_models/offline-transducer/nemo-transducer-models.html); not a phone benchmark |
| Parakeet int8 in **LiteRT** (a different build) | RTF 0.06-0.11, peak 765-779 MB | Galaxy S24 Ultra CPU, [card](https://huggingface.co/litert-community/parakeet-tdt-0.6b-v3). A rough guide only |
| Kokoro fp32 in sherpa-onnx | RTF 3.19, 4 threads | Raspberry Pi 4, [docs](https://k2-fsa.github.io/sherpa/onnx/tts/pretrained_models/kokoro.html). No phone or memory figure |
| Kokoro int8 in **LiteRT** (option B) | CPU RTF 0.26, peak 915-930 MB; GPU RTF 0.12, 340-360 MB | Galaxy S26, 8 Elite Gen 5, [card](https://huggingface.co/litert-community/Kokoro-82M) |
| Gemma 4 E2B, GPU | Read 3808 tokens/s, write 52.1 tokens/s, first token 0.3 s, CPU memory 676 MB | Galaxy S26 Ultra, 2048 context, [card](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm). Load time excluded; GPU memory not listed |
| Gemma 4 E2B, CPU | Read 557, write 46.9 tokens/s, first token 1.8 s, memory 1733 MB | Same, 4 threads |

Real-time factor = compute time / audio time; below 1 is faster than real time.
The int8 Kokoro build for sherpa-onnx was rejected for
[reported ARM problems](https://github.com/k2-fsa/sherpa-onnx/issues/3754); a
[fix](https://github.com/k2-fsa/sherpa-onnx/pull/4087) for corrupt output is in 2.0.1, speed was
not re-reported.

### 6.2 Estimates to budget against (replace with measurements)

| Item | Estimate |
|---|---|
| Moonshine memory | 0.2-0.4 GB |
| Parakeet memory | 0.8-1.2 GB; grows with chunk length |
| Kokoro fp32 memory | 0.5-0.9 GB |
| Gemma memory | 0.7-2 GB plus GPU memory; grows with context |
| Parakeet, 10-minute call | Under 2 minutes on a target phone |
| Summary, 4000-token transcript, 300-token answer | About 7 s GPU, 14 s CPU on the card's phone, plus load (the guide says up to about 10 s) |
| Transcript length | About 200 tokens per minute of speech |

Kokoro speed on our phones is the biggest unknown for screening. Pre-generate fixed phrases
(greetings, reply buttons) when the voice is imported or a greeting is edited, and cache the audio.

### 6.3 Memory policy

- During a call: Moonshine, plus Kokoro only while screening or type-to-speak is in use.
- After a call: Parakeet, unload, then Gemma, unload. Never both.
- Never run post-call work during a call; cancel and queue it.
- Set Gemma's `maxNumTokens` explicitly. The model supports up to 32k, but start at 8192 and
  summarize long calls in parts.

## 7. Threading and lifecycle

General: one single-thread dispatcher per loaded model; load, use and close on it. No engine call
on the main or audio capture thread. None of these APIs should be assumed thread-safe.

| Engine | Behavior (Read) | Rule |
|---|---|---|
| Moonshine | `addAudioToStream` runs transcription on the calling thread and calls listeners there; `close()` is not synchronized | Capture thread only pushes into a bounded queue; the model thread drains it. One stream per call side. `stop`, free streams, then `close` |
| sherpa-onnx recognizer | `createStream`, `acceptWaveform`, `decode`, `getResult`; blocking | Release each stream in `finally`; call `release()` on the recognizer. Do not rely on finalizers. Start with 4 threads |
| sherpa-onnx TTS | `generateWithCallback` hands over audio in pieces; callback return value stops or continues | Copy into a playback queue; return 0 to cancel. Start with 2-4 threads |
| LiteRT-LM | `initialize()` is slow; `Engine` and `Conversation` must be closed, and closing twice throws; `cancelProcess()` stops generation ([source](https://github.com/google-ai-edge/LiteRT-LM/tree/v0.20.0/kotlin/java/com/google/ai/edge/litertlm)) | One engine, one new conversation per call. Stream with the `Flow` API. Try `Backend.GPU()`, fall back to `Backend.CPU()`. Set `cacheDir`. Turn thinking off for summaries |

Android side:

- Live work belongs to the in-call service's lifetime. Start loading when the user opens the
  transcript or screening; unload when the last call ends.
- Run Parakeet and Gemma in a separate process (for example `:inference`), so a native crash or
  memory kill cannot take down call handling.
- Post-call work runs in a [foreground service](https://developer.android.com/develop/background-work/services/fgs/service-types):
  `mediaProcessing` on Android 15+ (6 hours per 24), `dataSync` on 13-14. Test that starting it at
  call end is allowed. Save progress per chunk so it can resume.
- On `onTrimMemory` and thermal warnings (`PowerManager.addThermalStatusListener`), unload idle
  models and delay queued work.
- A failed or missing model pauses the feature and explains why (DECISIONS.md). Audio is kept, so
  transcription can be retried.

## 8. Importing models without internet permission

The user gets files onto the phone (copy from the PC over USB, a USB drive, or the phone's own
browser), then picks them in the app with the
[Storage Access Framework](https://developer.android.com/training/data-storage/shared/documents-files).
No permission is needed.

1. Settings, Models shows each model, its size, source link as text, and license.
2. Pick with `ACTION_OPEN_DOCUMENT` (multiple selection), or `ACTION_OPEN_DOCUMENT_TREE` on a
   folder holding the files. Android 11+ does not grant the Download folder itself or the storage
   root as a tree; use a subfolder, or pick single files.
3. Match names and sizes against a catalog compiled into the app. Ignore everything else.
4. Check free space with [`StorageManager.getAllocatableBytes`](https://developer.android.com/training/data-storage/app-specific).
5. Stream each file into `noBackupFilesDir/models/<id>/<version>.partial/`, computing SHA-256 while
   copying. Show progress and allow cancel. Run in a `dataSync` foreground service.
6. When every file matches, rename the folder atomically. Delete partial folders on start.
7. Tell the user the source copy can be deleted. Offer delete and re-import in the app.

- Copy rather than reference the picked file: the runtimes take file paths, and a picked URI can
  stop working if the file moves.
- Peak storage is about twice the model size (source plus copy): about 7.5 GB for all four.
- Do not extract `.tar.bz2` on the phone in the first version. Use the already extracted files.
- Catalog hashes come from the three `MANIFEST.md` files. Moonshine publishes no SHA-256, so those
  are our own computed values (its CRC32C matched).
- An unknown file is refused by default: native model parsers should only see verified files.
- Leave models out of the encrypted backup; record which were installed.

## 9. What the emulator can and cannot test

The virtual phones are arm64, so the arm64 libraries run natively. They are configured with
4 CPU cores, 4096 MB RAM and a 6G data partition (`tools/create-virtual-phones.ps1`). **Raise one
to about 8192 MB and 20G** before importing all models; edit its `config.ini`, because the script
skips existing phones.

| Can test | Cannot trust or test |
|---|---|
| Merged manifest, no network permission | Speed, battery, heat, throttling |
| Native libraries load together | Real memory pressure and vendor background limits |
| Import: picker, hashing, cancel, low space | GPU and NPU acceleration (assume CPU only; Untested) |
| Each model on WAV files; compare text output | Call audio capture and speech into calls |
| Chunking, cancel, process death, resume | Quality at real phone-call audio |
| Kokoro audio saved to file or played | Microphone behavior of the preview emulator (Untested) |
| 16 KB alignment check on the APK | 16 KB runtime, unless `adb shell getconf PAGE_SIZE` reports 16384 |

Test audio: Parakeet's `test_wavs` and self-made recordings. Push files with
`adb -s emulator-5584 push <file> /sdcard/Download/`.

Order of proof: (1) build with all three libraries and check the manifest; (2) one smoke test per
model; (3) importer; (4) measure on the OnePlus 15: load time, real-time factor, peak memory
(`adb shell dumpsys meminfo`), temperature over a 10-minute call.

## 10. Kotlin interface

A plain Kotlin module (`:core:inference`) holds the contracts. One module per runtime implements
them, so only those modules see vendor types. A fake implementation serves previews and tests.

```kotlin
package dev.smartdialer.inference

import java.io.File
import kotlinx.coroutines.flow.Flow

class Pcm(val samples: FloatArray, val sampleRate: Int)          // mono, -1..1
data class Segment(val id: Long, val text: String, val startMs: Long, val isFinal: Boolean)
data class Turn(val speaker: String, val text: String)

data class InstalledModel(val id: String, val format: String, val version: String, val dir: File)
data class EngineOptions(val threads: Int, val preferGpu: Boolean, val cacheDir: File)

interface LoadedModel {
    suspend fun close()                                          // safe to call twice
}

interface EngineProvider<T : LoadedModel> {
    val engineId: String
    fun supports(model: InstalledModel): Boolean
    suspend fun load(model: InstalledModel, options: EngineOptions): T
}

interface LiveTranscriber : LoadedModel {
    suspend fun openStream(): LiveStream                         // one per call side
}

interface LiveStream {
    val updates: Flow<Segment>                                   // same id is revised
    fun offer(audio: Pcm): Boolean                               // never blocks; false = dropped
    suspend fun finish()                                         // flush, then release
}

interface BatchTranscriber : LoadedModel {
    fun transcribe(audio: Flow<Pcm>): Flow<Segment>              // adapter does the chunking
}

interface SpeechSynthesizer : LoadedModel {
    fun unsupportedWords(text: String): List<String>
    fun speak(text: String, voice: Int, speed: Float = 1f): Flow<Pcm>
}

interface Summarizer : LoadedModel {
    fun summarize(turns: List<Turn>, instructions: String): Flow<String>
}
```

- Cancelling the collecting coroutine cancels the work (sherpa callback returns 0; LiteRT-LM
  `cancelProcess()`). A blocking Parakeet decode stops only between chunks.
- An `InferenceCoordinator` owns the providers, enforces the memory policy and is the only caller
  of `load` and `close`. Features depend on it, never on a runtime.
- Silero VAD stays inside the sherpa adapter.
- Kokoro voice 3 is `af_heart` (tts manifest).
- Process separation needs a small binder interface around `BatchTranscriber` and `Summarizer`
  that passes file paths and text, not audio buffers.

## 11. Download list for approval

Nothing below has been downloaded by this research.

### 11.1 Required: runtimes and one small model

| # | Name | Source | Size | License | SHA-256 |
|---|---|---|---|---|---|
| 1 | sherpa-onnx static AAR 2.0.3 | [GitHub release](https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.3/sherpa-onnx-static-link-onnxruntime-2.0.3.aar) | 39999115 | Apache-2.0, includes MIT ONNX Runtime | `7744a3a8f08f017d59c2d8ed8d9b700345561f5abe9f4e06dc6eaef3a0b977b4` |
| 2 | moonshine-voice 0.1.6 | [Maven Central](https://repo1.maven.org/maven2/ai/moonshine/moonshine-voice/0.1.6/moonshine-voice-0.1.6.aar) | 24520197 | MIT plus notices | `65282ac1a1381ee99ecf1190f9059c9ef41684e8afb3fea90db8ca150865b52d` |
| 3 | litertlm-android 0.20.0 | [Google Maven](https://dl.google.com/dl/android/maven2/com/google/ai/edge/litertlm/litertlm-android/0.20.0/litertlm-android-0.20.0.aar) | 9850771 | Apache-2.0 | `9cd2699d796a7120ff567316de85e797250cc10b2b67cb616c48567b719e7ed8` |
| 4 | litert 2.4.0 | [Google Maven](https://dl.google.com/dl/android/maven2/com/google/ai/edge/litert/litert/2.4.0/litert-2.4.0.aar) | 8120235 | Apache-2.0 | `13926c98f35417b6fe4f104f780ab869747b4a69f08a91ccd224013c6bf71615` |
| 5 | litert-gpu 2.4.0 | [Google Maven](https://dl.google.com/dl/android/maven2/com/google/ai/edge/litert/litert-gpu/2.4.0/litert-gpu-2.4.0.aar) | 4953677 | Apache-2.0 | `9bf935660d3ba33c45e43345fe77b7f4cc0d8f63ec8e007e45994863254385b2` |
| 6 | litert-api 2.4.0 | [Google Maven](https://dl.google.com/dl/android/maven2/com/google/ai/edge/litert/litert-api/2.4.0/litert-api-2.4.0.aar) | 616137 | Apache-2.0 | `96faeff454aedd64c3cbe375c0b507b6732053cf4f36ea013ffe90755edd5b91` |
| 7 | `silero_vad.onnx` | [sherpa-onnx asr-models](https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx) | 643854 | MIT | `9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6` (release `checksum.txt` and asset digest) |

Subtotal: 88703986.

### 11.2 Required: libraries those pull in (fetched by Gradle)

| Name | Source | Size | License |
|---|---|---|---|
| `com.google.code.gson:gson:2.14.0` | Maven Central | 313604 | Apache-2.0 |
| `org.jetbrains.kotlin:kotlin-reflect:2.4.0` | Maven Central | 3750099 | Apache-2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0` | Maven Central | 17819 | Apache-2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.11.0` | Maven Central | 1577052 | Apache-2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-guava:1.8.0` | Maven Central | 20285 | Apache-2.0 |
| `com.google.guava:guava:33.5.0-android` | Maven Central | 2932219 | Apache-2.0 |
| `androidx.lifecycle:lifecycle-runtime-android:2.10.0` | Google Maven | 80161 | Apache-2.0 |
| `androidx.appcompat:appcompat:1.6.1` | Google Maven | 1135853 | Apache-2.0 |
| `com.google.android.material:material:1.10.0` | Google Maven | 2273198 | Apache-2.0 |

Subtotal: 12100290. Total required: about 100.8 MB.

This is not the full dependency tree: smaller AndroidX, Kotlin and Guava companion artifacts
follow, and Gradle may pick newer versions. Approval should cover them; review
`gradlew :app:dependencies` after the first resolve and stop on any license other than those above.
Excluded on purpose: okhttp, work-runtime, `com.google.android.play:*` and what only they require.

### 11.3 Optional: only if Kokoro option B is chosen

| Name | Source | Size | License | SHA-256 |
|---|---|---|---|---|
| `kokoro_int8_fp16.litertlm` (repository revision `bf1c2405642aa310bd210205c22d3ae1abc253fb`) | [Hugging Face](https://huggingface.co/litert-community/Kokoro-82M/resolve/bf1c2405642aa310bd210205c22d3ae1abc253fb/kokoro_int8_fp16.litertlm) | 294783298 | Apache-2.0 (card) | `e7b931ee5d4b7104012a838c9eee240d19ea69cb3ca269041a3274f83dbb7fa1` |
| `com.google.mediapipe:tasks-audio:1.2.3` | [Google Maven](https://dl.google.com/dl/android/maven2/com/google/mediapipe/tasks-audio/1.2.3/tasks-audio-1.2.3.aar) | 31131289 | Apache-2.0 expected; confirm | `745809088d3f3c1ab714731dc9eed8b44b9310f25cbb9e67eebb2107403b7575` |
| `com.google.mediapipe:tasks-core:1.2.3` | [Google Maven](https://dl.google.com/dl/android/maven2/com/google/mediapipe/tasks-core/1.2.3/tasks-core-1.2.3.aar) | 32552186 | Apache-2.0 expected; confirm | `39dafa4a851b520839cea7cf1a80e873082bd2eb3a136990dfd89061569638d7` |

Their further dependencies (flogger, protobuf-javalite, data-transport and others) need a separate
review.

### 11.4 Already downloaded or being downloaded (no new approval; for reference)

| Name | Source | Size | License |
|---|---|---|---|
| Moonshine Small Streaming files | `download.moonshine.ai` | 142465862 | MIT |
| Parakeet int8 archive | sherpa-onnx `asr-models` release | 487211443 | CC BY 4.0 |
| Kokoro v1.0 archive (contains GPL data; see section 5) | sherpa-onnx `tts-models` release | 349886476 | Apache-2.0 model; GPL `espeak-ng-data` |
| Gemma 4 E2B `.litertlm` | Hugging Face `litert-community` | 2588147712 | Apache-2.0 |

Source URLs and hashes are in the manifests under `models/`.

## 12. Still unproven

- All three libraries in one APK, with both exclusions.
- Every model loading, especially the Moonshine file set with the 0.1.6 library.
- Phone speed, memory and heat on all three phones.
- LiteRT-LM GPU on each phone, and its behavior on the emulator.
- Kokoro text coverage with option A.
- Foreground service start at call end.
