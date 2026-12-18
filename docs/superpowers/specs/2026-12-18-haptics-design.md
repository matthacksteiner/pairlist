# Haptics in the Android app

## Intent

The Android app should feel more physical. Important moments get a short, fitting vibration; ordinary taps stay quiet so the important ones still stand out. The web app keeps its current `navigator.vibrate` calls, as the browser only knows durations, not strengths.

## Goals

- Completing a task: a clear `Confirm`. Reopening: a lighter `ToggleOff`.
- Pull to sync: a tick (`GestureThresholdActivate`) the moment the pull is far enough to sync when released. When the spinner stops: a light `ContextClick` after a successful sync, `Reject` when offline, on a conflict or an error.
- Holding the plus button (only when voice input is available): a rising train of ticks while the finger is down, then the existing click when voice input starts.
- A tap on the plus button, the primary button (`PairButton`) and the round send button: a light `VirtualKey` click.
- Voice input: `Confirm` when the recognized tasks appear for review, `Reject` when recording or recognition fails.
- Switches: `ToggleOn`/`ToggleOff` on the favorite star and the Live switch.

## Non-goals

- Haptics on every button, list row or menu entry.
- Haptics for deleting. Android has no fitting constant, and `Reject` reads as an error.
- Changes to the web app, the widgets or notification actions.
- A setting inside Pairlist to turn haptics off. The system setting "Touch feedback" decides.

## Anti-goals

- A vibration on a plain tap of the plus button that feels like the start of the hold.
- Haptics while the user has touch feedback switched off in Android.

## Constraints

- Everything except the rising ramp uses Compose's `LocalHapticFeedback`. It needs no permission and follows the system setting by itself.
- The ramp needs `android.permission.VIBRATE` (a normal permission, no prompt) and the `Vibrator` service. It has to follow the system setting itself: on Android 13+ through `VibrationAttributes.USAGE_TOUCH`, below that by reading `Settings.System.HAPTIC_FEEDBACK_ENABLED`.
- `minSdk` is 26. Tick primitives (`VibrationEffect.Composition`) exist from Android 11 and not on every device.

## Approaches

1. **System constants only.** No ramp is possible; holding the plus button would only get its single click. Rejected: the rising pattern was asked for.
2. **System constants plus one custom ramp (chosen).** Everything uses the constants the system tunes for the device; only the hold on the plus button gets a composed pattern.
3. **Custom waveforms everywhere.** Full control over every pattern, but it ignores the device's own tuning, needs the system setting checked everywhere and is likely to feel worse on most phones. Rejected.

## Design

- New file `mobile/androidApp/src/main/kotlin/app/pairlist/ui/Haptics.kt` with the ramp: a pure function for its steps (rising strength, shrinking gaps, fitting the time it may take) and two calls, start and stop.
- The ramp starts 100 ms after the press, so a quick tap never feels it, and fills the rest of the long-press timeout. Releasing early or reaching the long press stops it; the long press then plays the existing `LongPress` click.
- Android 11+ with tick support: a composition of `PRIMITIVE_TICK`s. Android 8 to 10 with amplitude control: a waveform with rising amplitude. Otherwise no ramp.
- `PairModel.pull` reports whether the sync went through, so the pull can end with the matching haptic as the spinner stops.

## Left to the builder

The exact strengths and gaps of the ramp, as long as the train clearly rises and ends by the long press.
