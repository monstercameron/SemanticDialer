# Recording consent

When the app may record a call. **This is information about the code, not legal advice.** Whether
staying on the line counts as consent in a given place has not been checked. Recording has never run
on a real phone.

## The short version

- Unless every side is listed as one-party, the app speaks this notice first: "This call is about to
  be recorded. If you don't agree, please hang up now."
- Recording starts only after the whole notice has played and the call is still connected.
- Staying on the line is taken as acceptance. The saved record says the notice was given and when.
  It never says that anyone agreed.
- Anything missing or unreadable means no recording.

## Who does what

| Part | Job |
|---|---|
| [LocationConsentPolicy](../../android/core/domain/src/main/kotlin/dev/smartdialer/domain/recording/LocationConsentPolicy.kt) | Applies the rules. A pure function |
| [NoticeRecordingController](../../android/core/domain/src/main/kotlin/dev/smartdialer/domain/recording/NoticeRecordingController.kt) | Speaks the notice and issues the only `RecordingGrant` |
| [LiveRecording](../../android/app/src/main/kotlin/dev/smartdialer/recording/LiveRecording.kt) | Gathers the facts about real calls and captures while a grant lasts. Decides nothing about consent |
| `platform:audio` | Speaks into the call, captures it, encrypts the file |

Capturing audio takes a `RecordingGrant`
([RecordingController.kt](../../android/core/domain/src/main/kotlin/dev/smartdialer/domain/recording/RecordingController.kt)).
The interface is sealed and its only implementation is private to the controller, so no screen or
service can make one. Speaking takes no grant, because the notice has to come first.

## Flow

```mermaid
flowchart TD
    ask["Record button, automatic rule, or assistant"] --> pause{"Phone ready?<br/>saved data, Shizuku, audio test"}
    pause -- no --> paused["Paused, with the reason"]
    pause -- yes --> wait{"Call connected?"}
    wait -- no --> waiting["Waiting"]
    wait -- yes --> policy{"Policy"}
    policy -- "Off" --> blocked["Blocked: nothing spoken or recorded"]
    policy -- "No notice" --> grant["Grant: recording"]
    policy -- "Notice" --> speak["Speak the notice"]
    speak -- "cut off or failed" --> failed["Notice failed: nothing recorded"]
    speak -- "played in full, nothing changed" --> grant
    grant -- "stop, hold, end, or a change" --> withdrawn["Grant withdrawn"]
```

## Before anything is asked

The phone must be proven
([RecordingFacts.kt](../../android/app/src/main/kotlin/dev/smartdialer/recording/RecordingFacts.kt)):
saved data is usable, Shizuku is running and allowed, and the call audio test (opened from Setup)
has heard both sides on a call configured like the one now in progress. A test result counts only
for the same system build and security patch, Shizuku server and app, SIM or phone account, network
(VoLTE, 5G, 3G, 2G or Wi-Fi calling), audio output and Bluetooth device. If any of these changes or
cannot be told, the call is not qualified
([CallSetup.kt](../../android/platform/audio/src/main/kotlin/dev/smartdialer/platform/audio/capability/CallSetup.kt)).
Two wired headsets are not told apart.

The test itself needs a real call with your own second phone or a person who agreed, never an
emergency number. It keeps no sound
([AudioProbe.kt](../../android/platform/audio/src/main/kotlin/dev/smartdialer/platform/audio/probe/AudioProbe.kt)).

## Who starts it

- The **Record** button. Pressing it during the notice cancels; pressing again starts over.
- **Automatic rules**. By default, calls with numbers that are not in your contacts are recorded
  automatically once the phone is proven (`RecordingSettings` in
  [Recording.kt](../../android/core/model/src/main/kotlin/dev/smartdialer/model/Recording.kt)).
  Transcripts and summaries are also on by default. If the saved choices cannot be read, nothing
  starts by itself.
- The **assistant**, when it screens a call or takes a message.

## The rules, in order

1. Emergency calls and callbacks: off.
2. Recording choices, location or a contact's set region unreadable: off.
3. A saved place marked "never record": off.
4. Any side in Australia or its external territories: off. No setting changes this.
5. Otherwise every side brings your choice for its rule, and the strictest of those wins: off, then
   a notice, then recording without one. A region you treat as stricter also keeps the choice for its
   listed rule.

| A side's rule | Default | Other choice |
|---|---|---|
| One-party (silence only if every side is) | Record without notice | Notice, or off |
| Rule unknown | Notice, then record | Off |
| Everyone must consent, or disputed | Notice, then record | Off |

6. A notice that cannot be spoken on this phone and audio output: off.

The sides are where you are, a guess from each other person's number, and any region you set for
them. A set region can only add strictness. Number guesses are rough: mobile numbers move. While any
part of where you are is unknown, ten digits starting `02`, `03`, `04`, `07` or `08` count as an
Australian number. If your
position is uncertain or unavailable, the app adds an unknown region and applies your strictest
choice
([PlaceUse.kt](../../android/core/domain/src/main/kotlin/dev/smartdialer/domain/location/PlaceUse.kt)).

The region table is
[RegionTable.kt](../../android/core/domain/src/main/kotlin/dev/smartdialer/domain/recording/RegionTable.kt),
generated from the mockup by `tools/generate-android-data.mjs`. A test pins that the places
[DECISIONS.md](../../DECISIONS.md) names get the notice.

## Where the entries come from

`CHECKS` in [regions.js](../../mockup/src/regions.js) gives each entry its citations, the day each
was read, how directly it was read and a short note in the app's own words. This is a record of
reading, not a legal review.

| Status | Means |
|---|---|
| confirmed | A source that was read supports the listed rule |
| held | A source that was read is looser; the app stays stricter |
| unconfirmed | Nothing solid enough was read; such an entry is never listed as one-party |

The generator and the tests refuse an entry without a dated source. When updating one, change a rule
only toward stricter unless the owner decides otherwise.

Area codes come from [numbering.json](../../data/numbering.json) and
[numbering-nanpa.json](../../data/numbering-nanpa.json), which adds codes from the numbering
administrator's report. A code that report placed in a one-party state is still judged unknown
until the owner accepts it. Codes not in service are unknown.

## Notice and grant

The notice counts only if it played completely, lasted at least one second, and afterwards the call
is still connected with the same people, places, sides and outcome.

A grant is withdrawn for good when you stop recording, the call is held or ends, or the people,
your place or the rules for the call change. A write still being saved at that moment is not kept.
Recording again needs a new decision and, where required, a new notice. If capture or saving fails, the screen says so and the app does not restart
it by itself.

## Screening and Take a Message

The assistant
([CallAssistant.kt](../../android/core/domain/src/main/kotlin/dev/smartdialer/domain/assistant/CallAssistant.kt))
uses the same controller, with two differences:

- It **always** gives the notice, even where every side is one-party. A greeting may come before the
  notice but never replaces it.
- It captures the caller only. Where the rules say "off", it says it cannot record.

By default Take a Message applies to both missed and declined calls. So once it becomes available,
the assistant answers a call you miss (after about 25 seconds) or decline, without being asked.
Contacts are never screened automatically, and emergency calls and callbacks are left alone.
