# Critic findings: who is fixing what

Round 2 ([report](round2.md), commit 2c049b0): FAIL. 82 items: 18 done, 14 need hardware, 16 done but
untested, 25 defective, 9 not done. 11 blockers and 13 major findings. Round 1 ([report](round1.md))
had 47 findings. "Fixed" means code and computer tests; the next round judges it.

| Round 2 findings | Area | State on 2026-12-01 |
|---|---|---|
| C-001, C-008, C-009, C-023 | Consent commit, place tags, history backup | Fixed (1097f9d); not run on a device |
| C-002, C-003 | Strictest "Do not record", assistant recovery marker | Fixed (87e5c0b) |
| C-006, C-007, C-010 | Large contact stores, missed-call SIM, old spam labels | Fixed (7f4ba2e); not run on a device |
| C-012, C-013, C-015 | Voicemail switch and transcription, starting a text call | Fixed (142897d); real voicemail audio untested |
| C-011 | Source for every recording region and area code | Sources recorded for every entry (21042ee); unconfirmed entries listed in DECISIONS.md; no legal review |
| C-014 | Live translation, with the language model already on this computer | Fixed for English and Spanish speech (e566496, 471b293); never run with the real model on a phone |
| C-005 | Video sound as ringtone, portrait as contact picture | Fixed (cacbc19); other portrait mockup gaps in progress |
| C-022 | Recording rule explanations in other languages | In progress |
| C-004 | Watch and car controls | Wired as far as the platform allows (05d4921); needs the owner's watch and car; a watch screen would need a companion app |
| C-016 to C-021 | Installed-app tests and model assertions | Tests written and compiled (112eb71, c83a1c1); a full run on the virtual phone is in progress |
| C-024 | Documents match the code | Last |

Found on the virtual phone after round 2 and fixed: bottom bar showing only Home (05a46d9), calls wrongly held as emergency callbacks and a missed-call broadcast freeze (09d3c16), quiet-mode fallback ringing (4b12c1c; Android's per-app notification cooldown can still quiet repeat rings within a minute). Call-notes accessibility is in progress.
