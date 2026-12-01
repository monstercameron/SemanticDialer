# Call audio: recording, speaking into calls, hearing the caller

Research dated 2026-12-01. Nothing here has run on any of the three phones or on the virtual
phone. This covers build item B2 and the features that depend on it (B12-B18).

## Short answer

- The planned route is sound on paper. In AOSP the adb shell identity holds the call-audio
  permissions on Android 13, 14 and 17, so a Shizuku user service can ask for call audio.
- Permission is not proof. The phone's audio hardware and vendor software decide whether samples
  actually flow. Only a real call on each phone settles it.
- Biggest risk: Android 17. The Fold 8 and RedMagic 12 Pro ship with it and the OnePlus 15 is
  receiving it. The official Shizuku release notes do not mention Android 17, and users report
  problems.
- Silent failure is the normal failure. A wrong setup can record the microphone, or play speech
  through the phone speaker, with no error. The app must check where audio is really routed.

## How to read the labels

| Label | Meaning |
|---|---|
| **AOSP** | Read in Android's source |
| **Official** | Google or vendor documentation, or a library's own repository or Maven listing |
| **Reported** | Third-party README, issue, blog or press. Not verified by us |
| **Unknown** | No evidence found. Probe it |
| **Proposal** | Our design suggestion, to be approved |

Source pages were read through a web fetch tool that summarizes long pages, and some AOSP files
were cut off. Re-read the linked source before writing code against any detail. "AOSP" says
nothing about what OnePlus, Samsung or nubia changed.

## Architecture

1. A Shizuku **user service** runs as shell (uid 2000) and owns every privileged audio object.
   ([Shizuku-API](https://github.com/RikkaApps/Shizuku-API), Official)
2. It passes raw audio to and from the app over file descriptors. The app does file writing,
   transcription and speech synthesis. The service never writes call audio to storage.
3. Its binder interface stays narrow: probe, open and close capture, open and close speech. No
   general command execution. (Proposal)
4. The app, as default dialer, keeps call control (answer, mute, hang up).

Shizuku facts (Official, same source):

- The user service is not subject to hidden-API restrictions. The app's own process is.
- It is not a normal app process; parts of `Context` do not work there.
- Handle the binder dying at any moment, including mid-call.
- Without root, Shizuku must be started again after each reboot. Wireless debugging start needs
  Android 11 or later ([setup guide](https://shizuku.rikka.app/guide/setup/)). Plan for "no Wi-Fi
  after a reboot" to mean "call audio paused".

Reported: audio objects created in the shell process must identify themselves as package
`com.android.shell`, or the audio server rejects them
([gateway write-up](https://blog.sparktour.me/en/posts/2026/10/10/android-shizuku-cellular-sip-gateway/)).
[scrcpy](https://github.com/Genymobile/scrcpy) solves the same problem for capture and is
[Apache-2.0](https://raw.githubusercontent.com/Genymobile/scrcpy/master/LICENSE), so it can be a
reference we may copy from, once recorded in REFERENCES.md.

## Permissions

### Held by shell, used inside the user service

All are declared by the AOSP shell package on
[Android 13](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android13-release/packages/Shell/AndroidManifest.xml)
and [Android 17](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android17-release/packages/Shell/AndroidManifest.xml)
(AOSP; [Android 14](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android14-release/packages/Shell/AndroidManifest.xml)
also checked). A vendor can restrict them.

| Permission (`android.permission.`) | Used for |
|---|---|
| `CALL_AUDIO_INTERCEPTION` | The call redirection APIs and the voice-call capture sources |
| `CAPTURE_AUDIO_OUTPUT` | Older fallback check for the voice-call sources |
| `MODIFY_PHONE_STATE` | Playing into the telephony output without redirection; requesting call audio modes |
| `MODIFY_AUDIO_ROUTING` | System audio usages and policy routes |
| `RECORD_AUDIO` | Required alongside capture on some paths |

`CALL_AUDIO_INTERCEPTION`, `CAPTURE_AUDIO_OUTPUT` and `MODIFY_AUDIO_ROUTING` are
`signature|privileged|role`
([framework manifest, Android 14](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android14-release/core/res/AndroidManifest.xml),
AOSP). The dialer role does **not** grant interception or output capture
([roles.xml](https://android.googlesource.com/platform/packages/modules/Permission/+/refs/heads/main/PermissionController/res/xml/roles.xml),
AOSP). Being the default phone app is not enough.

The [official audio sharing guide](https://developer.android.com/media/platform/sharing-audio-input)
says that during a call, an ordinary app's capture does not get the call, and that voice-call
capture is for pre-installed apps. Do not record from the app process.

### Declared by our app (Proposal unless marked)

| Item | Why |
|---|---|
| `rikka.shizuku.ShizukuProvider`, authority `${applicationId}.shizuku`, exported, guarded by `INTERACT_ACROSS_USERS_FULL` | Shizuku connection (Official) |
| Shizuku's runtime permission, requested through its API | User consent for our app (Official) |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_PHONE_CALL` | Visible recording indicator and staying alive. The default dialer qualifies for `phoneCall` ([service types](https://developer.android.com/develop/background-work/services/fgs/service-types), Official) |
| `RECORD_AUDIO`, `FOREGROUND_SERVICE_MICROPHONE` | Only if the app process itself ever opens the microphone. Not needed for this design |
| Never `INTERNET` | The build already fails if it appears. Re-check after adding libraries |

## APIs for each need

### Capability check (no call needed)

| Call | Access | Status |
|---|---|---|
| `AudioManager.isPstnCallAudioInterceptable()` | Hidden system API, `CALL_AUDIO_INTERCEPTION`, call from shell | AOSP. On Android 14 it only checks that a telephony transmit and a telephony receive device both exist ([AudioService](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android14-release/services/core/java/com/android/server/audio/AudioService.java)). `true` does not prove audio flows |
| `AudioManager.isCallScreeningModeSupported()` | Public, API 30 | [Official](https://developer.android.com/reference/android/media/AudioManager#MODE_CALL_SCREENING) |
| `AudioManager.getDevices()`, looking for `AudioDeviceInfo.TYPE_TELEPHONY` | Public | Official |

### Rules for the call redirection APIs

From [AudioManager on Android 13](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android13-release/media/java/android/media/AudioManager.java)
and [14](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android14-release/media/java/android/media/AudioManager.java)
(AOSP):

- `getCallDownlinkExtractionAudioRecord(format)` reads the caller.
- `getCallUplinkInjectionAudioTrack(format)` speaks to the caller.
- Both are hidden system APIs needing `CALL_AUDIO_INTERCEPTION`.
- PCM 16-bit or float, mono or stereo, 8,000 to 48,000 Hz.
- They work only while the audio mode is in-call, call screening or call redirect; otherwise
  `IllegalStateException`. `UnsupportedOperationException` means no interception or creation failed.
- The system releases the objects when the mode leaves that set. Reopen after mode changes.

There is no matching redirection helper for our own side of the call.

### 1. Recording both sides (F079, F080, F124)

| Route | Calls | Notes |
|---|---|---|
| A (try first) | Caller: `getCallDownlinkExtractionAudioRecord`. You: `AudioRecord` with `VOICE_UPLINK` | Two streams, so speakers are separated |
| B | `AudioRecord` with `VOICE_DOWNLINK` and `VOICE_UPLINK` | Same layout without the helper |
| C | `AudioRecord` with `VOICE_CALL` | One mixed stream; may be stereo on some phones (Unknown) |

- Permission for the three sources: `CALL_AUDIO_INTERCEPTION`, with `CAPTURE_AUDIO_OUTPUT` as the
  older fallback
  ([Android 17 audio policy](https://android.googlesource.com/platform/frameworks/av/+/refs/heads/android17-release/services/audiopolicy/service/AudioPolicyInterfaceImpl.cpp);
  [Android 13](https://android.googlesource.com/platform/frameworks/av/+/refs/heads/android13-release/services/audiopolicy/service/AudioPolicyInterfaceImpl.cpp)
  accepts either), plus a record permission or app-op check
  ([ServiceUtilities, Android 14](https://android.googlesource.com/platform/frameworks/av/+/refs/heads/android14-release/media/utils/ServiceUtilities.cpp);
  downlink has its own incoming-phone-audio app-op) (AOSP).
- The [public documentation](https://developer.android.com/reference/android/media/MediaRecorder.AudioSource)
  lists these sources as unavailable to third-party apps (Official).
- Reported to record both sides through shell on some phones:
  [ShizuCallRecorder](https://kitsumed.github.io/ShizuCallRecorder/) (GPL, ideas only; user
  reports include Galaxy S25+ and Pixel 8),
  [CallVault](https://github.com/madkongo/CallVault) (GPL; its listed verified phones, OnePlus 12
  and Galaxy S24 FE, are for app calls), and
  [JemRec](https://f-droid.org/en/packages/com.jemcik.jemrec/) (Apache-2.0; several Honor and
  Galaxy phones). None of these pages covers our three models. A search summary mentioned one XDA
  post of a Shizuku recorder working on a OnePlus 15; the forum refused automated reading, so it
  is unchecked.
- Unknown: whether injected speech appears in the uplink capture on each phone. One report says it
  does on a Pixel. If it does not, mix our own synthesized samples into the recording.
- Unknown: whether both capture streams stay aligned over a long call.

### 2. Speaking into the call (consent notice, screening, take a message, type-to-speak)

| Route | Calls | Permission | Status |
|---|---|---|---|
| A (try first) | `getCallUplinkInjectionAudioTrack`. It sets usage call assistant, content speech, redirect to the phone network | `CALL_AUDIO_INTERCEPTION` (shell also holds `MODIFY_PHONE_STATE`, which some versions of the policy check may ask for) | AOSP |
| B | Ordinary `AudioTrack` with the telephony output set as preferred device | `MODIFY_PHONE_STATE` | Permission check is AOSP; a "direct telephony" route is Reported to work (below) |

- Synthesize in the app (Kokoro), resample, and stream to the service. Do not use the system
  `speak()` playback; it goes to the phone speaker.
- [android-voice-sip-agent](https://github.com/sparkcyf/android-voice-sip-agent) (GPL, ideas
  only) offers both routes. It lists a Pixel 11 Pro (Android 17) as its main device and a
  Motorola (Android 16) as working. Community reports there give two-way audio over direct
  telephony, with its local mute off, on some Xiaomi, vivo and Samsung A15 phones (Android
  13-16). [callbridge](https://github.com/Yahyaali1/callbridge) (MIT) says Pixels work and
  other vendors may not. A
  [Galaxy M35 project](https://github.com/MukhilDharan5/Android_Privilaged_Call_Audio_Bridge)
  confirmed permissions and routes but no audio.
- Reported: your microphone is mixed with the injected speech unless muted. Use
  `InCallService.setMuted(true)` (public) while the assistant talks, and restore the previous
  state afterwards. Unmuted by default for type-to-speak is a user choice to make later.
- Reported: if the redirection attributes are missing, speech plays on the phone speaker without
  an error. Required guard (Proposal): after start, read `getRoutedDevice()`; if it is not the
  telephony output, stop at once. This also enforces the no-loudspeaker rule. Do the equivalent
  check on capture so the microphone is never mistaken for the caller. The probe must first show
  what a good route reports on each phone.
- The app cannot tell whether the far end heard anything. Only the probe call proves it.

### 3. Hearing the caller (live transcript, F081, F087; screening F072)

- Same downlink stream as recording. Resample to what the speech model needs.
- If recording and transcription run together, open one capture and share it.
- Android's `SpeechRecognizer` is not planned; its
  [documentation](https://developer.android.com/reference/android/speech/SpeechRecognizer) warns
  it may send audio to servers. Use the imported on-device model.
- Consent: audio heard before a "yes" stays in memory, is used only to find the yes, and is
  discarded (PLAN.md; legal acceptability still to be verified).

### Screening and Take a Message: call control

| Step | API | Status |
|---|---|---|
| Answer quietly | Hidden `Call.enterBackgroundAudioProcessing()` | [AOSP Call.java](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android14-release/telecomm/java/android/telecom/Call.java): system API, documented for the default dialer, valid when ringing or active |
| Hand back, ringing | `exitBackgroundAudioProcessing(true)` | Call moves to simulated ringing (AOSP) |
| Hand back, talking | `exitBackgroundAudioProcessing(false)` | Call becomes active (AOSP) |
| Mute your microphone | `InCallService.setMuted` | [Official](https://developer.android.com/reference/android/telecom/InCallService) |
| Plain fallback | `Call.answer`, mute | Public. Whether the caller stays inaudible in your earpiece is Unknown |

- These two hidden calls run in the **app** process, so they need a hidden-API bypass library or
  they are expected to be blocked
  ([non-SDK rules](https://developer.android.com/guide/app-compatibility/restrictions-non-sdk-interfaces)).
  Whether they are blocked, and whether the bypass works on Android 17, is Unknown.
- Telecom's Android 14 code showed no permission or dialer check on them
  ([InCallAdapter](https://android.googlesource.com/platform/packages/services/Telecomm/+/refs/heads/android14-release/src/com/android/server/telecom/InCallAdapter.java),
  [CallsManager, LineageOS 21 mirror](https://raw.githubusercontent.com/LineageOS/android_packages_services_Telecomm/lineage-21.0/src/com/android/server/telecom/CallsManager.java)).
  Later versions or vendors may add one.
- Telecom then asks for call screening mode. If the phone does not support that mode, the request
  is ignored ([Official](https://developer.android.com/reference/android/media/AudioManager#MODE_CALL_SCREENING)),
  and capture or speech may fail. Probe both.
- `MODE_CALL_REDIRECT` (API 33) can be requested by a holder of `MODIFY_PHONE_STATE` (AOSP).
  Reported to silence the earpiece and microphone on a Pixel, and to break call audio on some
  vendors. Test last, and only if needed.

## Android 13 to 17

| Version | What matters here | Label |
|---|---|---|
| 13 (33) | Redirection APIs and `MODE_CALL_REDIRECT` present. Voice sources accept interception or output capture. Our minimum | AOSP, Official |
| 14 (34) | Foreground service types are mandatory. `setAudioRoute` deprecated for call endpoints. Shizuku-API 13.1.5 fixes a provider crash. Redirection rules as on 13 | AOSP, Official |
| 15 (35) | New limits on starting some foreground services after boot, including `phoneCall` ([types](https://developer.android.com/develop/background-work/services/fgs/service-types)). No call-audio change found, but not compared line by line | Official, Unknown |
| 16 (36) | Downlink helper unchanged in the part read ([AudioManager](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android16-release/media/java/android/media/AudioManager.java)). Shizuku 13.6.0 notes 16 QPR1 support ([releases](https://github.com/RikkaApps/Shizuku/releases)) | AOSP, Official |
| 17 (37) | Shell still holds the permissions. Voice sources check interception first, output capture as legacy fallback. [Background audio hardening](https://developer.android.com/about/versions/17/changes/bg-audio) silently mutes playback from apps without a visible screen or suitable foreground service | AOSP, Official |

Android 17 unknowns:

- Whether hardening affects speech played by the shell user service. Failures are silent.
  The app's own audio (ringing after screening) also needs a qualifying foreground service.
- Shizuku. Reported: authorized-app list and app-ops service broken on
  [One UI 9 and HyperOS 4](https://github.com/RikkaApps/Shizuku/issues/2681) (no maintainer
  reply); a fork's [13.7.0](https://github.com/thedjchi/Shizuku/releases) adds Android 17 support,
  is described by its author as the last for now, and has a
  [repeated device-picker report](https://github.com/thedjchi/Shizuku/issues/302) on a Galaxy S24
  Ultra. The fork is Apache-2.0. Try the official app first; choosing a fork is your decision,
  since it gets shell power.

## Per phone

Read the real Android version and build from each phone; do not rely on this table.

| Phone | Known | Unknown or to watch |
|---|---|---|
| OnePlus 15 (test first) | Android 17 arrives as ColorOS 17, staged by region ([9to5Google](https://9to5google.com/2026/10/23/oneplus-stable-android-17-rollout-begins/), Reported). OnePlus adb limits are lifted by turning off "Permission monitoring" ([Shizuku guide](https://shizuku.rikka.app/guide/setup/)), called "Disable system optimization" on newer builds ([CallVault](https://github.com/madkongo/CallVault), Reported) | All capture and speech routes. Region or carrier blocks on recording. Whether an OS update removes working routes |
| Galaxy Z Fold 8 | Ships with One UI 9, Android 17 ([press](https://gadgets.beebom.com/news/samsung-officially-releases-stable-one-ui-9-update-with-galaxy-z-fold-8-series), Reported). [Auto Blocker](https://www.samsung.com/us/support/answer/ANS10003636) blocks USB commands and apps from outside the stores (Official) | Whether Auto Blocker affects wireless debugging. Reported silent or one-sided recordings with Wi-Fi calling on other Galaxy models ([issue 13](https://github.com/kitsumed/ShizuCallRecorder/issues/13)). Speech injection. Folding during a call |
| RedMagic 12 Pro | Ships with RedMagic OS 12 on Android 17 ([specs](https://global.redmagic.gg/pages/redmagic-12-pro-specs), Official) | Everything about call audio and Shizuku: no report found. Game or battery modes killing Shizuku. Fan noise does not affect telephony capture, but confirm |

Also unknown on all three: Bluetooth and wired headsets, VoLTE against Wi-Fi calling against
older networks, each SIM, carrier differences, hold and call waiting, long calls.

## Probe plan

### Safety rules

- Never call or test on an emergency number. All features stay off on emergency calls and
  callbacks.
- Call only a second phone that you hold, or a person who has agreed. Say it is a recording test.
- Keep the stock dialer installed. Know how to switch the default phone app back.
- Delete test recordings afterwards. Do not share raw `dumpsys` output; it can contain personal
  data.
- No root, no changed system properties, no `settings put` commands.
- If call audio breaks: hang up, stop Shizuku, reboot.

### Stage 1: today, from the PC, no new code

Run `. .\tools\android-env.ps1` first. The `adb` commands only read. If more than one device is
listed by `adb devices`, add `-s <device>` after `adb`.

1. Enable Developer options and debugging. Prefer wireless debugging. Record any vendor switch you
   change, and restore it afterwards if you stop using the feature.
2. Versions:
   `adb shell getprop ro.build.version.sdk` and `adb shell getprop ro.build.fingerprint`
3. Audio routes:
   `adb shell dumpsys media.audio_policy | Select-String 'telephony|incall|voice_(tx|rx|call)'`
   Note whether telephony transmit and receive devices and routes into them appear.
4. Shell permissions:
   `adb shell dumpsys package com.android.shell | Select-String 'CALL_AUDIO_INTERCEPTION|CAPTURE_AUDIO_OUTPUT|MODIFY_PHONE_STATE|MODIFY_AUDIO_ROUTING|RECORD_AUDIO'`
   Each should show `granted=true`.
5. Repeat step 3 during a test call from the stock dialer, and add
   `adb shell dumpsys audio | Select-String 'mode'`.

Missing telephony devices or permissions means the route is unlikely; keep the result and continue
only to learn why.

### Stage 2: with the probe screen (to be built in B2)

The probe is a screen in our app. It runs one step per tap, shows pass or fail with the exact
error, and saves a report without phone numbers. Install Shizuku yourself from its official
source.

Steps 1-10 and 13-15 can use the stock dialer for the call (mute with its button). Steps 11 and
12 need our app as the default phone app, so leave them until B1 is safe on a real phone
(BUILD-LIST.md says it is not yet), and skip step 11 within step 13 until then.

| # | Step | Pass when |
|---|---|---|
| 1 | Start Shizuku, grant our app | Service reports uid 2000 |
| 2 | Service checks each permission on itself | All granted |
| 3 | Read both capability checks and the telephony devices. No call | Values recorded |
| 4 | Place a normal test call to your second phone and answer, with the probe open | Both people hear each other as usual |
| 5 | Capture the caller for 10 s while they count aloud; you stay silent (routes A, B, C in turn) | Their voice only, clear; routed device is telephony |
| 6 | Capture your side while you count and they stay silent | Your voice |
| 7 | Capture both together; alternate speaking | Two clean, aligned sides |
| 8 | Play a quiet 2 s tone, then a spoken sentence, into the call (route A, then B). You are muted | Far phone hears it clearly; nothing comes from your speaker |
| 9 | Repeat 8 unmuted, speaking softly | Note whether the far end hears both |
| 10 | Speak and capture at once; check whether your capture contains the speech | Both work; result noted |
| 11 | Incoming call: enter background audio processing. Record mode, earpiece and microphone leakage, then capture and speak | You hear nothing, far end hears only the assistant |
| 12 | Exit with ringing, then answer; repeat and exit straight to talking | Normal two-way audio returns every time |
| 13 | Screen off and locked: repeat 5, 8 and 11 | Same results; no silent mute |
| 14 | Kill Shizuku during capture and during speech | Call continues normally; app says what stopped |
| 15 | 15-minute capture | No gaps, drift or drop |

Then repeat 5, 7, 8 and 11 for: outgoing calls, Bluetooth, wired headset, Wi-Fi calling on and
off, each SIM, hold and a second call, Fold open and closed, and after a reboot.

Judge by ear at the far phone and by listening to the file. A level meter, a success return code
or a non-empty file is not a pass. Store results per phone, build fingerprint, route and call
type. An OS update returns them to "not tested". (Proposal)

## What the virtual phone can and cannot show

| Can test | Cannot show |
|---|---|
| Install, connect and kill Shizuku (you install it) | Whether any real phone passes call audio |
| Shell permissions on Android 33 and 37 images | Vendor audio routing and limits |
| Capability checks and errors (result for this image is Unknown) | What the far end hears. Call signalling is simulated with `netsim` (`tools\fake-call.ps1`); real caller audio is not expected |
| Wrong-state errors: opening capture or speech with no call | Wi-Fi calling, SIMs, Bluetooth headsets |
| Quiet answer and hand-back call states, if hidden calls work there | Earpiece and microphone isolation |
| The whole pipeline with a fake audio source fed from sound files: recording, transcript, speech pacing, consent timing | Latency and echo on hardware |
| Every unavailable message and mid-call failure | Reboot behaviour of vendor software |
| Android 17 hardening: `adb -s emulator-5584 shell cmd audio set-enable-hardening throw` ([Official](https://developer.android.com/about/versions/17/changes/bg-audio)); virtual phone only, reboot afterwards | Whether vendors behave the same |

An Android 33 image is needed in addition to the current Android 37 one. The Windows ARM64
emulator is a preview build (tools/README.md).

## When something is unavailable

Your rule: pause the feature, say why and how to fix it, offer ordinary actions. No loudspeaker
workaround. Track four abilities separately: hear caller, capture you, speak to caller, quiet
screening. Each is `works`, `does not work`, `not tested` or `paused`. Treat `not tested` as off.

**Superseded:** confirm-by-tap (the spoken-notice row below and open question 2) is dropped by [DECISIONS.md](../../DECISIONS.md): where the phone cannot speak the notice, recording that needs it stays off.

| Feature | Needs | If missing | Offer instead |
|---|---|---|---|
| Manual recording | Both captures, plus the required notice or consent | "This phone can't record both sides." Never save one side as if complete | Typed notes |
| Automatic recording | Same | Rule shows as paused; notify once per call that it was not recorded | Manual notes |
| Consent notice, spoken | Speak | **You say it yourself** (already decided). Saving starts only after you confirm; with no clear yes, nothing is saved (confirm-by-tap is a Proposal) | Do not record |
| Live transcript and captions | Hear caller (both captures for both sides) | Paused. If only the caller works, a clearly labelled caller-only caption is a choice for you; consent rules still apply | Typed notes |
| Manual screening | Hear, speak, quiet screening | Screen button disabled with the reason | Answer, decline, block |
| Automatic screening | Same | Phone rings normally | Answer, decline |
| Take a Message | Hear, speak, quiet screening, recording rules | Do not answer; let carrier voicemail take it | Voicemail, text back |
| Type-to-speak | Speak | Text box disabled | Talk normally, send a text |

| Reason | Message and fix (Proposal) |
|---|---|
| Shizuku not installed | "Call audio needs Shizuku." Open setup |
| Not running, often after a reboot | "Shizuku stopped. Start it again." Open Shizuku |
| Permission not granted | "Allow Smart Dialer in Shizuku." Ask again |
| Vendor adb restriction | Name the exact switch for this phone |
| Failed the probe | "This phone doesn't allow this." Show test date and build |
| Updated since the test | "Test call audio again." Open the probe |
| This call type or headset untested or failed | Say which; ordinary call continues |

Failure during a call:

- Say so on screen with a short vibration. Do not play a warning through the loudspeaker.
- Recording: stop, keep what was saved after consent, mark it incomplete.
- If audio is exactly silent, the system reports capture as silenced, or the route changed: treat
  as a failure. Ordinary pauses in speech are not.
- Screening or message: never strand a caller in silence. Return the call to ringing so you can
  answer, and restore mute and audio state. If you do not answer, end the call. (Proposal)
- Consent still pending: discard the held audio.

## Libraries

No files were downloaded. Sizes are from Maven Central listings, in bytes.

| Coordinates | Version | AAR size | License | Needed |
|---|---|---|---|---|
| [`dev.rikka.shizuku:api`](https://repo1.maven.org/maven2/dev/rikka/shizuku/api/13.1.5/) | 13.1.5 | 24,652 | MIT | Yes |
| [`dev.rikka.shizuku:provider`](https://repo1.maven.org/maven2/dev/rikka/shizuku/provider/13.1.5/) | 13.1.5 | 7,056 | MIT | Yes |
| [`dev.rikka.shizuku:aidl`](https://repo1.maven.org/maven2/dev/rikka/shizuku/aidl/13.1.5/) | 13.1.5 | 23,673 | MIT | Pulled in by api |
| [`dev.rikka.shizuku:shared`](https://repo1.maven.org/maven2/dev/rikka/shizuku/shared/13.1.5/) | 13.1.5 | 2,614 | MIT | Pulled in by api |
| `androidx.annotation:annotation` | 1.3.0 requested | not checked | Apache-2.0 (not re-checked) | Pulled in; likely resolved newer |
| [`org.lsposed.hiddenapibypass:hiddenapibypass`](https://repo1.maven.org/maven2/org/lsposed/hiddenapibypass/hiddenapibypass/6.2/) | 6.2 | 18,831 | Apache-2.0 ([POM](https://repo1.maven.org/maven2/org/lsposed/hiddenapibypass/hiddenapibypass/6.2/hiddenapibypass-6.2.pom)) | Only for quiet screening's hidden calls |

- The four Shizuku AARs total 57,995 bytes. 13.1.5 is still the latest
  ([metadata](https://repo1.maven.org/maven2/dev/rikka/shizuku/api/maven-metadata.xml), dated
  2023-09-21). License per [POM](https://repo1.maven.org/maven2/dev/rikka/shizuku/api/13.1.5/api-13.1.5.pom).
- Compatibility of this 2023 library with Android 17 and the project's build tools is Unknown.
- The Shizuku app is a separate install with its own permissions, outside our no-internet check.
  Its size was not checked.
- The project is MIT. Keep each library's license notice. Copy no code from the GPL projects
  named above.

## Open questions for you

1. If only the caller's side can be captured on a phone, do you want caller-only captions?
2. Is confirm-by-tap acceptable when you speak the consent notice yourself?
3. If the official Shizuku fails on Android 17, may a fork be used?
