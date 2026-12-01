# Visual voicemail (B22: F090, F091)

2026-12-01. The data layer is built and tested on the computer against a pretend phone. Nothing
has run on a virtual or real phone, no screen uses it yet, and no real voicemail has been seen.

## The network question

**This app needs no network, and it cannot fetch voicemail.** Carrier voicemail lives on the
carrier's server. Visual voicemail works only when some other app on the phone downloads it into
Android's voicemail store (`VoicemailContract`). As the default phone app we can read that store.
If no app fills it, the list stays empty and calling voicemail is the only way.

So B22 is worth enabling only on a phone and SIM where such an app turns out to work. This cannot
be known from documentation.

## How far to trust each line

The tags are those of [planning/telecom.md](planning/telecom.md): **[doc]** read on
developer.android.com or source.android.com; **[AOSP]** read in Android source through the
LineageOS mirror (`lineage-22.2`, Android 15 era, except where noted); **[infer]** a conclusion;
**[open]** not confirmed. Pages were read through a tool that summarizes, some only in part.
Android 16 and 17 may differ.

## Who fetches the voicemail

- A "source" app inserts voicemails, syncs them with the carrier's server, and downloads the sound
  [doc, S1].
- For carrier visual voicemail of the OMTP family, Android's Telephony service looks for a
  `VisualVoicemailService` in this order: the default phone app, the carrier's app named in the
  carrier settings, the system's voicemail client, the preloaded phone app [AOSP, S6].
- We declare none, on purpose: declaring it would make this app the one that must sync with the
  server, which needs the network [AOSP and infer]. The developer reference says Telephony binds
  only to the default phone app [doc, S4]; the source shows the fallbacks above.
- Android's own OMTP client is described as part of the AOSP phone app. It signs in by text
  message, syncs a mailbox on the carrier's server, downloads sound when asked or in advance, and
  fetches transcripts where the carrier sends them. A carrier app turns it off by default
  [doc, S5]. Some carriers require mobile data [doc, S3 and S5].
- **[open]** Whether the preloaded phone app's client keeps working once ours is the default;
  whether the OnePlus, Fold or RedMagic ships one at all; whether it must first be switched on in
  that app; whether each carrier's own app writes to Android's store or keeps voicemail to itself;
  Google Fi. An older AOSP client (`lineage-17.1`) showed no default-phone-app check [AOSP, S11],
  which proves nothing about these phones.

## Permissions and role

- The voicemail store declares no permission of its own. It lets the default or preloaded phone
  app read and change every voicemail; otherwise reading and changing others' voicemail needs
  `READ_VOICEMAIL` and `WRITE_VOICEMAIL`, which are for system apps. An app with only
  `ADD_VOICEMAIL` sees its own rows [AOSP, S7].
- The phone role grants `ADD_VOICEMAIL`, `READ_VOICEMAIL` and `WRITE_VOICEMAIL` [AOSP, S8]. All
  three are declared in `android/data/android`.
- Listing which package handles visual voicemail now needs `READ_PHONE_STATE` [doc, S9].
- No internet permission, and none is added.

## What works

"Works" means: implemented to the documented contract, **when a source has put voicemail on the
phone**.

| Action | How | Limit |
|---|---|---|
| List | Rows of `VoicemailContract.Voicemails`, newest first, as voice messages marked carrier voicemail, with contact names | At most 1,000 rows |
| Hide stale rows | Deleted rows are left out; OMTP rows are shown only from the package Android now uses [doc, S2] | If Android will not name it, nothing is hidden and nothing is called working |
| Play | `audio(id)` gives a reference once `HAS_CONTENT` is 1; `voicemailAudioUri` gives the address a player opens | The screen's player cannot open it yet (see Wiring). Unusual sound formats may not decode [open] |
| Fetch sound | `ACTION_FETCH_VOICEMAIL` sent to the row's source package [doc, S1; AOSP phone app does the same, S10] | We wait 30 seconds, then say it was not downloaded |
| Mark read | Sets `IS_READ`; Android flags the row for the source to sync [doc, S2] | Reaching the server is up to the source |
| Delete | Android flags the row as deleted and the source removes it later [AOSP, S7]. Treat it as final; the local sound file may go at once [AOSP] | Same |
| Transcript | Shows `TRANSCRIPTION` when the source filled it [doc, S2] | Many carriers send none, or only on a paid plan [infer] |
| Live updates | Watches the voicemail store and the contacts | Call `refresh()` after the app becomes the phone app |
| Ask to sync | `ACTION_SYNC_VOICEMAIL` to the known sources [doc, S1] | Best effort; no answer comes back |

## Saying it is unavailable

The app never reports working voicemail unless a source's own status says it is set up
(`VoicemailContract.Status` [doc, S3]). A status can be out of date, for example after its app is
disabled.

| State | Meaning | Suggested words |
|---|---|---|
| `Blocked` | Not the default phone app, permission refused, or Android did not answer | Say which, offer to set the role |
| `NoSource` | No status and no voicemail | "Visual voicemail is not available here. Call voicemail instead." |
| `NotWorking` | A source exists but is being set up, can be set up, failed, is off, or says nothing clear | Say which; open its settings if it gives an address |
| `Unconfirmed` | Voicemails listed, no status | "New messages may not appear." |
| `Ready` | A source says it is set up; may report no connection, mobile data needed, server or sign-in errors, messages waiting, full mailbox | Show the list and the problem |

`VoicemailInbox.callVoicemailInstead` says when to put "Call voicemail" forward. Keep the button
in every state: on two SIMs, a SIM with no visual voicemail reports nothing.

## Depends on the carrier and the phone

Whether any voicemail appears; how soon; whether sound downloads (and over Wi-Fi or only mobile
data); transcripts and their language; whether reading and deleting reach the server; mailbox
size and expiry; cost (some plans charge).

## What cannot be done

- Fetch, sync or sign in to a voicemail server, or be the OMTP client, without the network.
- Make visual voicemail appear where the carrier or phone provides no source, or tell that case
  apart from "never set up".
- Show voicemail that stays inside a carrier's or internet calling app.
- Greetings, mailbox PIN and other server settings (F092): use the carrier's menu by phone.
- Undo a delete.
- Anything before the first unlock after a restart [infer].

## Not built

- The screen, and "Call voicemail" in it (the app can already call voicemail from the keypad).
- Notifications for new voicemail. As phone app this may become our job [open]; test it.
- F091 transcription on the phone for voicemails without a transcript. It needs the speech engine
  (B13) to read the sound from its address. The result would be kept by this app, which has to be
  decided together with the saving rules in DECISIONS.md.
- Pausing playback during a call.
- Voicemail in the export file. It is not the app's data.

## Wiring

1. `AndroidVoicemailRepository.create(context, androidData.contacts, dispatchers)`; call
   `refresh()` with `AndroidData.refresh()` and `close()` with it.
2. For the real data's messages, use `CombinedMessages(storedMessages, voicemail)`. Keep export
   and import on the stored messages alone.
3. Messages screen: show `inbox()`'s state, call `audio(id)` before playing, `markRead` when
   playing starts, confirm before deleting.
4. `feature/records` player: open a voicemail reference with `voicemailAudioUri` and
   `MediaPlayer.setDataSource(context, uri)`. Today it opens only files inside the app.
5. Switch on `FeatureId.VisualVoicemail` only after the phone checks.

## Tests

On the computer: state rules, the combined list, mapping, filtering, blocked and failing cases,
live updates, read, delete and fetching. `VoicemailDeviceTest` checks the refusal to an app
without the role; it is compiled and has not been run.

On a real phone, per SIM (this decides B22):

1. With the stock app as default, does visual voicemail work there at all?
2. Make ours default, leave a voicemail from another phone. Does it appear, and how soon?
3. Play it, with Wi-Fi only and with mobile data only.
4. Mark read and delete; then check by calling voicemail.
5. Restart, change nothing, and repeat step 2 a day later.
6. Note the state shown, the source package, the sound format and whether a transcript came.

## Sources

`DA/` is `https://developer.android.com/`, `LOS/` is
`https://raw.githubusercontent.com/LineageOS/`.

- S1 DA/reference/android/provider/VoicemailContract
- S2 DA/reference/android/provider/VoicemailContract.Voicemails
- S3 DA/reference/android/provider/VoicemailContract.Status
- S4 DA/reference/android/telephony/VisualVoicemailService
- S5 https://source.android.com/docs/core/permissions/voicemail and
  https://source.android.com/docs/core/config/voicemail
- S6 LOS/android_packages_services_Telephony/lineage-22.2/src/com/android/phone/vvm/RemoteVvmTaskManager.java
- S7 LOS/android_packages_providers_ContactsProvider/lineage-22.2/src/com/android/providers/contacts/
  (`VoicemailPermissions`, `VoicemailContentProvider`, `VoicemailContentTable`,
  `DbModifierWithNotification`)
- S8 https://android.googlesource.com/platform/packages/modules/Permission/+/refs/heads/main/PermissionController/res/xml/roles.xml
- S9 DA/reference/android/telephony/TelephonyManager
- S10 LOS/android_packages_apps_Dialer/lineage-17.1/java/com/android/dialer/app/voicemail/VoicemailPlaybackPresenter.java
- S11 LOS/android_packages_apps_Dialer/lineage-17.1/java/com/android/voicemail/impl/OmtpService.java
