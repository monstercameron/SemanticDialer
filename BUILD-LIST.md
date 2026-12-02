# Build list

Order (your choice): build the whole UI first, then enable features one at a time.

## Stage A: the UI

Stage A began as a permission-free sample preview of the designed screens; the app is now wired as a
live default dialer while keeping sample previews isolated in their own database. It never includes
the internet permission (F102). Where the mockup and [DECISIONS.md](DECISIONS.md) differ, the
decisions win.

It is the default phone app on the virtual phone, places calls from its own keypad and shows call
notifications. It has not been used on a real phone, so keep the stock dialer installed there.

Status on 2026-12-01. "Checked" means on the virtual phone only; nothing has run on a real one.

| # | Piece | Done when | Status |
|---|---|---|---|
| A0 | Build tools on the PC (see tools/README.md) | The app installs on a phone | Virtual phone only |
| A1 | Theme: colors, type, shapes, motion | Light, dark and wallpaper colors work | Checked. Uses the system font |
| A2 | Shared components | Lists, buttons, switches, chips, players match the mockup | Checked by eye |
| A3 | Adaptive frame: bottom bar, side rail, two panes | Correct on phone, Fold closed and Fold open | Checked at each screen size. The hinge layout is tested with injected hinge bounds; no folding phone has been used |
| A4 | Everyday screens: Home, Keypad, Search, Contacts, Contact, History | Navigation works end to end | Checked. Edit, New contact, Message and Video work where the phone allows them |
| A5 | Call screens: incoming, screening, in call, keypad, transcript, two calls, after the call | Every call state can be previewed | Checked on the virtual phone, with the real voice for the spoken notice. No real call has been made |
| A6 | Messages, recordings, call notes | Playback controls and tabs behave | Built and checked on the virtual phone: playback, the voicemail list, Discard and call notes |
| A7 | Portraits, sounds, vibration, places, recording rules | Editors work on sample data | Built with real picture and sound files and real vibration; checked on the virtual phone, not by ear or hand on a real one |
| A8 | Settings and setup screens | Every setting has a screen | Built and checked on the virtual phone |
| A9 | Pass on your phones | You approve the look on the devices you have | Waiting for you |

Watch and car screens are left to B20. Notifications are drawn by Android and arrive with calls.

### What is saved

What you change now survives closing and restarting the app ([DECISIONS.md](DECISIONS.md),
Storage). Checked on the virtual phone for a sample of these; the rest by tests on the computer.

- Saved: appearance, answer style and layouts; places, "you are here" and region choices;
  recording rule choices; ringtones, ring modes and vibration melodies; portrait choices; blocking
  rules and blocked numbers; the other settings pages; favorites, SIM choice and contact notes;
  deleted history, messages and places; call notes, timed notes, next steps, highlights,
  transcript fixes, summary edits, tags and consent records.
- Not saved: the current page, filters, search text, typed digits, simulated calls and simulated
  statuses (Shizuku, audio test, imports, export results), and the dismissed Home banner.
- Real data: recordings, the export and import file, your contacts and the call log are real in the app.
  The sample preview keeps its own invented data, in its own database.

## Stage B: enable features

Each feature has a switch in the code (every one is now on, behind what the phone proves it can do). Where a switch is off or the phone lacks a capability, screens say why and
can show a clearly marked sample preview, so sample data never mixes with your real calls.

| # | Feature | IDs | Needs | Done when | Status |
|---|---|---|---|---|---|
| B1 | Real calls as the phone app | F003 F011-F013 F016 F032 | A | Reliable locked, on Bluetooth and with two calls | On. Real calls use the designed incoming, in-call, keypad and two-call screens, with Reply, Add call, Note, Record, captions and type to speak where the phone allows them. Hold, swap and conference pass on the virtual phone; Bluetooth and a real carrier are untested |
| B2 | Call audio tests on each phone | none | B1 | We know what each phone allows | On, when the phone allows it |
| B3 | Recents, contacts, name search, favorites, SIM choice, speed dial | F001 F002 F004-F006 F010 | B1 | You can stop using the stock app | On, when the phone allows it |
| B4 | Gestures and appearance | F033 F034 F110 F111 | B1 | Flip to silence works while locked | On, when the phone allows it |
| B5 | Portraits and typography | F030 F031 | B3 | Photo, GIF and video show on incoming calls | On, when the phone allows it |
| B6 | Ringtones and per-person ringing | F120 F121 | B3 | Silent and Do Not Disturb are respected | On, when the phone allows it |
| B7 | Vibration melodies | F122 | B6 | Melodies play on a ringing phone | On, when the phone allows it |
| B8 | Blocking and rules | F060 F061 F063 F065 | B1 | Rules work with the screen off | On, when the phone allows it |
| B9 | Spam lists and caller verification | F053-F055 F057 F062 | B8 | Imported lists flag and block calls | On, when the phone allows it |
| B10 | Places and call tags | F123 | B3 | Calls show where you were | On, when the phone allows it |
| B11 | Export and import file | none | B5-B10 | A second phone restores your setup | On, when the phone allows it |
| B12 | Recording with location rules | F079 F080 F124 | B2 B10, hearing calls; speaking into calls where a notice is needed | Where a notice is needed, nothing records until it has finished with the caller still there | On, when the phone allows it |
| B13 | Transcripts | F081 F082 | B12 | Both sides are readable and searchable | On, when the phone allows it |
| B14 | Summaries and call notes | F083 F018 | B13 | Notes, steps and transcript work together | On, when the phone allows it |
| B15 | Take a Message | F073 F074 | B13, speaking into calls | A caller hears the notice and leaves a message by staying on the line | On, when the phone allows it |
| B16 | Manual screening | F071 F072 | B15 | You can screen and take over at any moment | On, when the phone allows it |
| B17 | Automatic screening | F070 | B16 | Unknown callers are handled by your setting | On, when the phone allows it |
| B18 | Type-to-speak | F086 | B2, speaking into calls | Typed words reach the caller | On, when the phone allows it |
| B19 | Backup check with recordings | none | B11 B14 | Recordings and notes restore correctly | On, when the phone allows it |
| B20 | Watch and car | F113 F114 | B1 | Answer and decline from both | On, when the phone allows it |
| B21 | Caller names from an imported list | F050 F052 | B9 | Unknown numbers show names offline | On, when the phone allows it |
| B22 | Visual voicemail (check network need first) | F090 F091 | B3 | Voicemails list in the app | On, when the phone allows it |
| B23 | Translation of captions and typed replies, English and Spanish | F085 | Live captions, the summary model; B18 to speak replies | Captions are translated and a reply is spoken on a real call | On, when the phone allows it |

Not planned: Hold for Me, phone-menu navigation, in-call scam detection.

If B2 shows that a phone cannot hear or speak on calls, the features that need it stay off on
that phone and explain why. That includes recording wherever the spoken notice is needed.
