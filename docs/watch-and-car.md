# Watch and car (B20: F113, F114)

2026-12-01. Answer, decline and hang up from a watch or a car go through Android's own call system.
The app follows what happens to a call, wherever it was asked. This has computer tests with pretend
calls. **Nothing has been tried with a real watch, car, headset or phone.** The checks below decide
whether B20 is done.

The app has **no watch app and no car screen**, uses no Google Play library, and adds no permission
for any of this.

## How far to trust each line

The tags are those of [planning/telecom.md](planning/telecom.md): **[doc]** read on
developer.android.com; **[AOSP]** read in Android's source; **[infer]** a conclusion; **[open]**
not confirmed. Pages were read through a tool that summarizes, some only in part. Phone makers can
change all of it.

## What Android gives the phone app

| Fact | Trust | Source |
|---|---|---|
| The phone app role forbids `IN_CALL_SERVICE_CAR_MODE_UI`, so this app cannot draw a car call screen | AOSP | [roles.xml](https://android.googlesource.com/platform/packages/modules/Permission/+/refs/heads/main/PermissionController/res/xml/roles.xml) |
| The phone app provides the call screen while the phone is not in car mode | doc | [InCallService](https://developer.android.com/reference/android/telecom/InCallService) |
| Android's call system has a place for the Bluetooth system's own call service, beside the phone app | AOSP | [InCallController](https://android.googlesource.com/platform/packages/services/Telecomm/+/refs/heads/main/src/com/android/server/telecom/InCallController.java) |
| So a car, headset or watch connected for calls can answer, decline and hang up whichever phone app is chosen, and the app sees the call change | infer | |
| In car mode, where another app offers a car call screen, Android disconnects the phone app and connects that one, and swaps back afterwards | AOSP | InCallController, [LineageOS copy](https://raw.githubusercontent.com/LineageOS/android_packages_services_Telecomm/lineage-22.2/src/com/android/server/telecom/InCallController.java) |
| Whether Android Auto does this on your phone | open | |
| Wear OS does not copy ongoing notifications to the watch. Call notifications here are ongoing. Some versions may copy "Live Updates", which this app does not ask for | doc | [Bridging](https://developer.android.com/training/wearables/notifications/bridger) |
| What your watch shows for a call on the phone | open | |
| A watch's companion app can be given calls itself (`MANAGE_ONGOING_CALLS` and a paired watch). Whether yours does, and works beside this app | open | InCallService |

## What the app does when a call is handled elsewhere

| Elsewhere | In the app |
|---|---|
| Answer | Ringing and the flip-to-silence sensor stop. The notification and call screen show the call as under way. An assistant that had not answered yet leaves the call alone |
| Decline or hang up | Ringing stops, notifications and the call screen go, a recording is closed. No message is taken for a decline made there |
| Silence | Ringing stops and the call goes on ringing |
| Hold or swap | Screen and notification follow. Recording stops while the call is held. The assistant gives up a call that is put on hold |
| Microphone on while the assistant has the call | You take the call over |
| Sound moved to or from Bluetooth | The screen no longer darkens at your ear while the sound is elsewhere. Recording, captions, typed speech and the assistant work only on outputs the call audio test has proven, and stop on others. An assistant stopped this way rings you, and ends the call if nobody takes it (never an emergency callback) |
| The car takes the calls away from the app | Ringing, notifications, call screen, recording and the assistant stop. A microphone the assistant had turned off is turned on first (infer: needs a car to confirm). When Android gives the call back, the app treats it as newly arrived: automatic recording starts over, with its notice where one is needed, and notes typed before and after are saved separately |
| A button pressed late on a copied notification | Decline never ends an answered call. Answer works once, and only while the call rings |

Notifications:

- **Incoming and current calls** are ongoing, so Wear OS is not expected to show them. Another kind
  of watch whose app reads the phone's notifications may show them with their buttons. Decline and
  Hang up need no unlocking. Answer opens the call screen over the lock screen and answers; the app
  allows another app that presses it to open that screen (**[open]** whether it then does).
- **Missed calls** are ordinary notifications, so a watch may copy them. **Call back** asks for the
  phone to be unlocked, on purpose: a caller's number can be faked. A watch may hide that button or
  ask you to unlock. Swiping the notification away while the phone is locked brings it back.

## Not available

These are drawn in the mockup or could be expected, and are not built:

- A watch screen of this app, with the caller's portrait, and **Screen on phone**. That needs a
  separate app installed on the watch, and a link between the two: Google's watch libraries are
  part of Google Play services, which this app does not use, and a link of our own over Bluetooth
  has not been designed.
- Switches to turn watch or car buttons off. Android handles them.
- A car call screen, or this app inside Android Auto. Google's car library for calling apps is for
  apps that carry their own calls, and is not used.
- Taking a message when you decline on a watch or in a car. Only the app's own Decline does.
- Calls of the watch's own number, or calls heard on another device (`INCLUDE_EXTERNAL_CALLS` is
  not declared).

## Checks on your watch and car

You need the phone with this app as the phone app, a second phone to call from, and the person on it
agreeing to be recorded where a check records. Never call an emergency number. Park the car; do not
do these while driving. Keep the stock dialer installed. If something fails, switch the phone app
back to the stock one, repeat the step, and note whether the stock one does better.

Note the watch model, the car, the phone, Android's version, and the date. For each step write
**pass**, **fail**, or **not offered** (the watch or car has no such button).

To see who holds the calls, with USB debugging on: `adb shell dumpsys telecom` during a call lists
the connected call services. `adb logcat -s SmartDialerCalls` shows `Answering a call` only when
the app itself asked.

### Watch

Run W1 to W9 with the phone locked and the screen off, then W1 to W3 again with the phone in use.

| # | Do | Expect |
|---|---|---|
| W1 | Call the phone; look at the watch | The watch shows an incoming call. Write down whether it shows the name, the number or neither, and whether you see one screen or two |
| W2 | Answer on the watch | The call connects, the phone stops ringing at once, the phone shows the call as under way. Write down where the sound is |
| W3 | Call again, decline on the watch | The caller is disconnected or sent to voicemail, ringing stops, no call notification stays on the phone, no assistant message is taken |
| W4 | Answer, then hang up on the watch | Both ends disconnect; screen and notification go |
| W5 | During a call, mute and unmute on the watch | The caller hears the change. Write down whether the phone's Mute button follows |
| W6 | During a call, move the sound to the phone and back | The sound moves; the phone's audio button shows where it is |
| W7 | Silence the ringing on the watch | The phone goes quiet and the call goes on ringing |
| W8 | Walk out of Bluetooth range during a call, and while ringing | The call goes on, on the phone. Nothing is lost; the phone still rings and its buttons work |
| W9 | Miss a call; use the watch's notification | It names the caller once. Try **Call back** locked and unlocked and write down what happens |
| W10 | Any watch that copies phone notifications (not Wear OS): press its Answer, Decline and Hang up, phone locked | Each does what it says; Answer also opens the call screen. If Answer does nothing, write that down |

### Car by Bluetooth, without Android Auto

| # | Do | Expect |
|---|---|---|
| C1 | Call the phone | The car shows the call, with the name or number, and rings in the car or on the phone. Write down which, and whether both ring |
| C2 | Answer with the car's button | Ringing stops, sound is in the car, the phone shows the call with Bluetooth as the output, and the screen does not darken |
| C3 | Decline; then answer and hang up, from the car | As W3 and W4 |
| C4 | Second call during the first: answer, swap, hang up one, from the car | Phone screen and notification show which call is on hold each time |
| C5 | Mute from the car | Write down what the caller hears and what the phone shows |
| C6 | Move the sound to the phone and back; switch the car off during a call | The call goes on; the phone shows the output in use |
| C7 | With automatic recording on and the consenting caller: answer in the car | Either the recording works, or the call screen says this output is not tested. Where a notice is needed, it never records without it |
| C8 | With the assistant available: let a call go unanswered, and separately press unmute while it has a call | It takes the message, or leaves the call ringing. If it stops mid-call it rings you. Unmute gives you the call |

### Android Auto

| # | Do | Expect |
|---|---|---|
| A1 | Connect, call the phone | The call appears on the car screen with Answer and Decline, drawn by the car. Run `adb shell dumpsys telecom` (wireless debugging) and write down which call service is connected |
| A2 | Answer, hang up; call again and decline, from the car screen and the steering wheel | Each works; the phone stops ringing every time |
| A3 | During a call: mute, keypad, hold, from the car | Write down which are offered and whether they work |
| A4 | Start Android Auto during a call, and unplug it during a call | The call goes on with sound. Afterwards the phone's call screen or notification is back, and Hang up works |
| A5 | Receive a call just after disconnecting | This app rings and shows its own screen again |
| A6 | With the assistant on a call, start Android Auto | The caller can hear you afterwards: the microphone is not left off |

B20's "done when" is W2 to W4 and A2 or C2 to C3 passing: answer and decline from both.

## If a check fails

- **The watch or car shows nothing, but does with the stock dialer:** note both
  `adb shell dumpsys telecom` outputs. This app cannot add a watch or car screen without a watch app
  (above) and the role forbids a car screen.
- **The phone keeps ringing after answering elsewhere, or a screen or notification stays:** that is
  a bug in this app.
- **A4 or A6 leaves a silent or stuck call:** a bug to report with the log.
