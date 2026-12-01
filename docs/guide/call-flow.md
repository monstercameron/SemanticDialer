# Call flow: from ringing to the screen

This is the path of a real call while the app is the default phone app. See the
[README](../../README.md) for how much of it has been run.

## Incoming call

```mermaid
sequenceDiagram
    participant A as Android Telecom
    participant S as SmartCallScreeningService
    participant I as DialerInCallService
    participant R as Ringer and notifications
    participant C as CallActivity
    participant U as LiveCallScreen

    A->>S: Screen this call
    S-->>A: Ring, silence or reject (3 s limit)
    A->>I: onCallAdded
    I->>I: LiveCalls.add, screening link
    I->>R: refresh: notification, then ringing
    R->>C: Full-screen intent, or opened directly
    C->>U: Shows the calls from TelecomGateway
    U->>A: Answer or Decline, through the gateway
    A->>I: onCallRemoved
    I->>R: Stop ringing, clear notifications
```

### 1. Screening, before the phone rings

[SmartCallScreeningService](../../android/platform/telecom/src/main/kotlin/dev/smartdialer/platform/telecom/screening/SmartCallScreeningService.kt)
reaches the app's `CallModule` and asks
[DeadlineScreening](../../android/platform/telecom/src/main/kotlin/dev/smartdialer/platform/telecom/screening/DeadlineScreening.kt)
for an answer within three seconds.
[CallScreener](../../android/platform/telecom/src/main/kotlin/dev/smartdialer/platform/telecom/screening/CallScreener.kt)
decides:

1. Possible emergency callbacks, emergency numbers and contacts ring.
2. If the contacts cannot be checked, the call rings.
3. Otherwise the blocking rules, imported lists and screening choices go to `OrderedRulesEngine`.

A failure or timeout lets the call ring. Android does not ask this service about hidden numbers, or
about contacts unless the app may read them. The decision is kept in a small journal.

### 2. The call service takes over

[DialerInCallService.onCallAdded](../../android/app/src/main/kotlin/dev/smartdialer/phone/DialerInCallService.kt):

- `LiveCalls.add`. [LiveCalls](../../android/app/src/main/kotlin/dev/smartdialer/phone/LiveCalls.kt)
  is the only holder of Android's `Call` objects.
- `CallScreeningLink` hands the call to
  [InCallCoordinator](../../android/platform/telecom/src/main/kotlin/dev/smartdialer/platform/telecom/incall/InCallCoordinator.kt),
  which judges hidden callers, publishes what is known about the caller and starts the gestures.
- Recording and the assistant are started in a later step on the main thread, so they cannot hold up
  the call.
- `refresh` updates the proximity screen lock, then the notifications, then the ringing.

### 3. Notifications and ringing

- [CallNotifications](../../android/app/src/main/kotlin/dev/smartdialer/phone/CallNotifications.kt)
  makes the service a foreground service and posts the call notification. The decisions are plain
  functions in [CallAlerts.kt](../../android/app/src/main/kotlin/dev/smartdialer/phone/CallAlerts.kt):
  on a phone in use you get a banner; on a locked or sleeping phone the app also opens the call
  screen itself. It does not do so for a caller Do Not Disturb keeps out (Android 14 and later say
  which), unless the call is or may be an emergency callback.
- The app rings, not Android. [CallRinging](../../android/app/src/main/kotlin/dev/smartdialer/ringing/AppRinging.kt)
  drives the ringer in `feature:sound`, with a backup ringer if that fails.
- If the assistant is available it may hold the ringing for a moment while it decides. See
  [AssistantCoordinator](../../android/app/src/main/kotlin/dev/smartdialer/assistant/AssistantCoordinator.kt).

### 4. The screen

```mermaid
flowchart LR
    calls["LiveCalls"] --> board["LiveCallBoard"] --> gateway["RealTelecomGateway"]
    gateway --> user["AssistantGateway"] --> screen["CallActivity, CallViewModel, screens"]
```

- [LiveCallBoard](../../android/app/src/main/kotlin/dev/smartdialer/phone/LiveCallBoard.kt) turns
  Android's calls into `PhoneCall` values.
- Screens see only the
  [TelecomGateway](../../android/core/domain/src/main/kotlin/dev/smartdialer/domain/telecom/TelecomGateway.kt)
  interface. Sample previews use the same screens with a pretend gateway.
- [AssistantGateway](../../android/app/src/main/kotlin/dev/smartdialer/assistant/AssistantGateway.kt)
  asks the assistant first about Answer, Decline, End and unmute.
- [CallActivity](../../android/app/src/main/kotlin/dev/smartdialer/phone/CallActivity.kt) shows over
  the lock screen and closes when no call is left. It draws
  [LiveCallScreen](../../android/feature/calls/src/main/kotlin/dev/smartdialer/feature/calls/LiveCallScreen.kt),
  which picks the incoming, in-call, keypad, several-calls, SIM choice, transcript or assistant page.
- Names, portraits and spam marks arrive when they can
  ([CallScreenSupport.kt](../../android/app/src/main/kotlin/dev/smartdialer/callscreen/CallScreenSupport.kt)).
  A ringing call never waits for them.

### 5. Answering and ending

A request is only a request: the screen changes when Android reports the new state. The
notification's Answer button opens `CallActivity`, which sends `CallAction.Answer`. Decline and
Hang up go to
[CallActionReceiver](../../android/app/src/main/kotlin/dev/smartdialer/phone/CallActionReceiver.kt).
When the call goes, `onCallRemoved` releases it and shows a message if it failed. Missed call
notifications are handled by
[MissedCalls.kt](../../android/app/src/main/kotlin/dev/smartdialer/phone/MissedCalls.kt).

## Outgoing call

- Pages of real data call `TelecomGateway.place`.
  [RealTelecomGateway](../../android/app/src/main/kotlin/dev/smartdialer/telecom/RealTelecomGateway.kt)
  uses `OutgoingCallRouter`
  ([Placing.kt](../../android/core/domain/src/main/kotlin/dev/smartdialer/domain/telecom/Placing.kt)).
- A missed call's "Call back" uses
  [AndroidDialer](../../android/app/src/main/kotlin/dev/smartdialer/phone/AndroidDialer.kt), and
  widgets use their own phone, each through the same router.
- All pass the number on unchanged. If the app may not place calls, or Android refuses, an
  emergency number goes to the phone's own dialer. A number the phone cannot judge counts as an
  emergency number.
- `tel:` links and dial requests only fill in the keypad. They never call.
