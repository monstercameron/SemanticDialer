# Critic findings: who is fixing what

Round 3 ([report](round3.md), 2026-12-01 16:46): FAIL. 107 items (24 done, 11 need hardware, 8 done but
untested, 39 defective, 25 not done); 15 blockers and 26 major findings. Rounds 1 and 2 are in
[round1.md](round1.md) and [round2.md](round2.md). Each round looks deeper and wider than the last, so the
counts do not fall in a straight line. "Fixed" means code and computer tests; the next round judges it.

## Round 3 blockers

| Finding | Area | State |
|---|---|---|
| C-001 | Emergency callback lookup stopped at 500 history rows | Fixed: the whole window is read in pages, and a history too long to be sure about is treated as unreadable |
| C-002 | A waiting call stayed silent once it was the only one | Fixed with tests |
| C-003 | A stale Decline or Hang up could reach another call after a restart | Fixed: call keys start at a random number |
| C-004 | The backup box left transcripts in the file | Fixed: the one box leaves out recordings and full transcripts; Replace keeps this phone's own |
| C-005 | Deleting the last recording could leave the transcript | Fixed: decided inside one storage write |
| C-006 | After-call transcription dropped a user's correction | Fixed: a corrected live line is kept |
| C-007 | Watch and Android Auto screens | Open: a watch screen needs a companion app; the phone's own call controls are wired |
| C-008 | "Use as their contact picture" is a one-time write, not a saved reversible choice | Open |
| C-009 | Region sources not independently validated | Open: sources and dates are recorded; no legal review |
| C-010 | A capped voicemail list was taken as proof of deletion | Fixed with a test |
| C-011 | The assistant answered before the microphone was known to be off | Fixed: asks ahead, and the opening waits for the phone to report it |
| C-012 | A made summary could overwrite a step edited meanwhile | Fixed: merged inside the write |
| C-013 | No installed test of the outgoing keypad journey | Open |
| C-014 | Restore could collapse distinct calls with the same moment and number | Fixed |
| C-015 | No installed test of location tagging of calls | Open |

Majors C-016 to C-041 (translation pipeline test, vibration editor touch targets, a hard-coded list
separator, copying a transcript on the UI thread, document conflicts, more installed-app tests) are open.

## Still true from earlier rounds

Features that need the owner's phones, watch and car cannot be shown to work from here: call audio capture and speech
into calls, Bluetooth, flip to silence, pocket protection, carrier verification, automatic spam blocking, ringtones and
vibration on real hardware, the folding screen, and the owner's approval. Four wallpaper-color installed tests and one
Spanish region test still fail on the virtual phone.
