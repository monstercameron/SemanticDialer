# Critic findings: who is fixing what

Round 1 ([report](round1.md)): FAIL, 47 findings. Update this table as findings close. "Fixed" means code and computer tests; the next critic round judges it.

| Findings | Area | State on 2026-12-01 |
|---|---|---|
| C-005, C-006, C-007, C-021, C-035 | Backup and restore | Fixed (05f0260); not run on a device |
| C-002, C-013, C-020, C-026, C-028 to C-031 | Keypad, contacts, history | Fixed (3b65942); video, contact merge and SIM choice need a phone. Missed-call "Call back" still ignores the saved SIM |
| C-010, C-011, C-019 | Ringtones and vibration | Fixed (aa75a11); needs the virtual-phone retest |
| C-016, C-018 | Blocking rules and screening tests | Fixed (09e17b0) |
| C-032 | Do-not-call list | Fixed (09e17b0, 90e195a) |
| C-033 | Widgets | Fixed (c0f3240); not placed on a home screen yet |
| C-014 | Audio proof per call setup | Fixed (ecb42ec); needs a real phone |
| C-001 (Hawaii), C-008, C-023 | Recording rules, place tags, voicemail | Fixed (336a5dd) |
| C-001 (area codes) | Full numbering data | Fixed (e63acd8); area code 728 reads as unknown |
| C-003, C-004 | Emergency callback, silencing one call | Fixed (90e195a); needs the virtual-phone retest |
| C-046 | Disk reads while ringing | Fixed (90e195a, a336214) |
| C-022, C-044 | Reply, Add call, Note; spam notification | Fixed (90e195a); needs the virtual-phone retest |
| C-017, C-041, C-042, C-043 | Recording notes, calendar test, clipboard, discard | Fixed (2b78776); the calendar test is not run on a device |
| C-015, C-025, C-027 | Live transcript, captions, type-to-speak gate | Fixed (this batch); captions need a real call |
| C-009 | Portraits and moving themes on calls | Mostly fixed (020b651); video sound as ringtone, use-as-contact-picture and preset notification pictures are open |
| C-034 | RTT/TTY and accessibility | Fixed (bb152d7); starting a call with text is not built; needs a carrier and TalkBack check |
| C-045 | Region text in other languages | Next wave |
| C-037 | Fold hinge | Fixed (a36c5ab); needs a folding screen |
| C-036, C-038 to C-041 | Missing installed-app tests | After the fixes |
| C-047 | Documents match the code | Last |
| C-012 | Watch and car | System controls only; needs the owner's watch and car |
| C-024 | Live translation | Blocked: not designed, and needs a model download the owner has not approved |

Also fixed: callers allowed by Do Not Disturb ring (80644b4, to be re-tested on the virtual phone);
history and search reads are paged (978f9b8); open backlog safety items (c7d0c80).
