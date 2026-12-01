# Critic findings: who is fixing what

Round 2 ([report](round2.md), commit 2c049b0): FAIL. 82 items: 18 done, 14 need hardware, 16 done but
untested, 25 defective, 9 not done. 11 blockers and 13 major findings. Round 1 ([report](round1.md))
had 47 findings. "Fixed" means code and computer tests; the next round judges it.

| Round 2 findings | Area | State on 2026-12-01 |
|---|---|---|
| C-001, C-008, C-009, C-023 | Consent commit, place tags, history backup | In progress |
| C-002, C-003 | Strictest "Do not record", assistant recovery marker | In progress |
| C-006, C-007, C-010 | Large contact stores, missed-call SIM, old spam labels | In progress |
| C-012, C-013, C-015 | Voicemail switch and transcription, starting a text call | In progress |
| C-011 | Source for every recording region and area code | In progress |
| C-014 | Live translation, with the language model already on this computer | In progress |
| C-005 | Video sound as ringtone, portrait as contact picture | Fixed (cacbc19); other portrait mockup gaps in progress |
| C-022 | Recording rule explanations in other languages | In progress |
| C-004 | Watch and car controls | Next wave; the final check needs the owner's watch and car |
| C-016 to C-021 | Installed-app tests and model assertions | Next wave |
| C-024 | Documents match the code | Last |
