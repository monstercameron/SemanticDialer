# Critic findings: who is fixing what

Round 1 ([report](round1.md)): FAIL, 47 findings. Update this table as findings close. "Fixed" means code and computer tests; the next critic round judges it.

| Findings | Area | State on 2026-12-01 |
|---|---|---|
| C-005, C-006, C-007, C-021, C-035 | Backup and restore | Fixed (05f0260); not run on a device |
| C-002, C-013, C-020, C-026, C-028 to C-031 | Keypad, contacts, history | In progress |
| C-010, C-011, C-019 | Ringtones and vibration | Fixed (aa75a11); needs the virtual-phone retest |
| C-016, C-018 | Blocking rules and screening tests | Fixed (09e17b0) |
| C-032 | Do-not-call list | Data fixed (09e17b0); showing it on calls is in progress |
| C-033 | Widgets | Fixed (c0f3240); not placed on a home screen yet |
| C-014 | Audio proof per call setup | Fixed (ecb42ec); needs a real phone |
| C-001 (Hawaii), C-008, C-023 | Recording rules, place tags, voicemail | In progress with the feature-gap work |
| C-001 (area codes) | Full numbering data | Waiting for the feature-gap work |
| C-003, C-004, C-046 | Emergency callback, hidden calls, cold ringing | Next wave |
| C-015, C-017, C-022, C-025, C-042, C-043 | Transcript, captions, live call actions, clipboard | Next wave |
| C-009, C-044, C-027 | Portraits on calls, spam notification, type-to-speak gate | Next wave |
| C-034, C-037, C-045 | RTT/TTY and accessibility, fold hinge, region text | Next wave |
| C-036, C-038 to C-041 | Missing installed-app tests | After the fixes |
| C-047 | Documents match the code | Last |
| C-012 | Watch and car | System controls only; needs the owner's watch and car |
| C-024 | Live translation | Blocked: not designed, and needs a model download the owner has not approved |
