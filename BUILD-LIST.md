# Build list

Order (your choice): build the whole UI first, then enable features one at a time.

## Stage A: the UI

An installable app showing the designed screens with sample data. It asks for no permissions and
never includes the internet permission (F102). Where the mockup and [DECISIONS.md](DECISIONS.md)
differ, the decisions win.

It can be set as the default phone app, which brought part of B1 forward. Do this on the virtual
phone only: it cannot place calls from its own keypad and shows no call notification, so it is
not ready for a real phone.

Status on 2026-12-01. "Checked" means on the virtual phone only; nothing has run on a real one.

| # | Piece | Done when | Status |
|---|---|---|---|
| A0 | Build tools on the PC (see tools/README.md) | The app installs on a phone | Virtual phone only |
| A1 | Theme: colors, type, shapes, motion | Light, dark and wallpaper colors work | Checked. Uses the system font |
| A2 | Shared components | Lists, buttons, switches, chips, players match the mockup | Checked by eye |
| A3 | Adaptive frame: bottom bar, side rail, two panes | Correct on phone, Fold closed and Fold open | Checked at each screen size; the hinge is untested |
| A4 | Everyday screens: Home, Keypad, Search, Contacts, Contact, History | Navigation works end to end | Checked. Edit, New contact, Message, Video and More say "Not enabled yet" |
| A5 | Call screens: incoming, screening, in call, keypad, transcript, two calls, after the call | Every call state can be previewed | Checked |
| A6 | Messages, recordings, call notes | Playback controls and tabs behave | Built; playback is simulated. Call voicemail does nothing yet |
| A7 | Portraits, sounds, vibration, places, recording rules | Editors work on sample data | Built. Own pictures, sound files and real vibration come in Stage B |
| A8 | Settings and setup screens | Every setting has a screen | Built |
| A9 | Pass on your phones | You approve the look on the devices you have | Waiting for you |

Watch and car screens are left to B20. Notifications are drawn by Android and arrive with calls.

## Stage B: enable features

Each feature has a switch in the code. While it is off, its screens say "Not enabled yet" and
can show a clearly marked sample preview, so sample data never mixes with your real calls.

| # | Feature | IDs | Needs | Done when | Status |
|---|---|---|---|---|---|
| B1 | Real calls as the phone app | F003 F011-F013 F016 F032 | A | Reliable locked, on Bluetooth and with two calls | Started: basic call screen, virtual phone only. Hold unreliable there |
| B2 | Call audio tests on each phone | none | B1 | We know what each phone allows | Off |
| B3 | Recents, contacts, name search, favorites, SIM choice, speed dial | F001 F002 F004-F006 F010 | B1 | You can stop using the stock app | Off |
| B4 | Gestures and appearance | F033 F034 F110 F111 | B1 | Flip to silence works while locked | Off |
| B5 | Portraits and typography | F030 F031 | B3 | Photo, GIF and video show on incoming calls | Off |
| B6 | Ringtones and per-person ringing | F120 F121 | B3 | Silent and Do Not Disturb are respected | Off |
| B7 | Vibration melodies | F122 | B6 | Melodies play on a ringing phone | Off |
| B8 | Blocking and rules | F060 F061 F063 F065 | B1 | Rules work with the screen off | Off |
| B9 | Spam lists and caller verification | F053-F055 F057 F062 | B8 | Imported lists flag and block calls | Off |
| B10 | Places and call tags | F123 | B3 | Calls show where you were | Off |
| B11 | Export and import file | none | B5-B10 | A second phone restores your setup | Off |
| B12 | Recording with location rules | F079 F080 F124 | B2 B10, hearing calls | Nothing records before the required yes | Off |
| B13 | Transcripts | F081 F082 | B12 | Both sides are readable and searchable | Off |
| B14 | Summaries and call notes | F083 F018 | B13 | Notes, steps and transcript work together | Off |
| B15 | Take a Message | F073 F074 | B13, speaking into calls | A caller can leave a message after consent | Off |
| B16 | Manual screening | F071 F072 | B15 | You can screen and take over at any moment | Off |
| B17 | Automatic screening | F070 | B16 | Unknown callers are handled by your setting | Off |
| B18 | Type-to-speak | F086 | B2, speaking into calls | Typed words reach the caller | Off |
| B19 | Backup check with recordings | none | B11 B14 | Recordings and notes restore correctly | Off |
| B20 | Watch and car | F113 F114 | B1 | Answer and decline from both | Off |
| B21 | Caller names from an imported list | F050 F052 | B9 | Unknown numbers show names offline | Off |
| B22 | Visual voicemail (check network need first) | F090 F091 | B3 | Voicemails list in the app | Off |
| B23 | Translation (not yet designed) | F085 | B13 B18 | To be designed | Off |

Not planned: Hold for Me, phone-menu navigation, in-call scam detection.

If B2 shows that a phone cannot hear or speak on calls, the features that need it stay off on
that phone and explain why.
