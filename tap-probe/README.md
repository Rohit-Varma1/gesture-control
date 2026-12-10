# Local tap delivery probe

A separate blank Android app counts input delivered beneath Gesture Control's current handle
windows. It compares an interior control with slow, fast, and alternating edge presses. Its
receiver logs DOWN/UP/CANCEL, event time, tool type, and counts; it never reads typed text from
another app. It requests no app permissions and does not modify Gesture Control preferences.

The probe uses `UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES`. Android's usual
`UiAutomation.injectInputEvent` bypasses the accessibility input filter and synchronizes window
transactions around DOWN/UP, which would change this failure scenario. Instead this probe uses
the platform test-only `injectInputEventToInputFilter` entry point, with finger tool type. It
resolves that entry point before issuing any touch and stops if unavailable. Accessibility's
replacement tap uses UNKNOWN tool type, so receiver logs distinguish the two paths.

This is a controlled synthetic input test, not proof of physical keyboard acceptance. Pair its
receiver logs with GestureTap to verify that the tested presses were intercepted by a handle.
A passing pad test still requires checking the actual keyboard and overlapping physical fingers.

## Build

```sh
JAVA_HOME='/Applications/Android Studio.app/Contents/jbr/Contents/Home' ./gradlew :tap-probe:assembleDebug :tap-probe:lintDebug
```

## Run only after Rohit authorizes phone interaction

The run opens the blank probe, reads Gesture Control overlay bounds, injects test presses, and
closes the probe. It stops before another press if the probe loses the active window. The
hidden-API exemption below applies to this instrumentation process; no system setting is edited.
Do not run it during Rohit's own phone interaction. The existing device permission rules apply.

```sh
adb -s <authorized-pixel> install -r tap-probe/build/outputs/apk/debug/tap-probe-debug.apk
adb -s <authorized-pixel> shell am instrument --no-hidden-api-checks -w -r com.rohitvarma.gesturecontrol.tapprobe/.TapProbeInstrumentation
```

Capture only `GestureTap`, `GestureTapProbe`, and the previously authorized input-delivery warning
tags. Do not clear the device log buffer. Read the per-phase expected/received strings, cancellations,
and failedPhases; build success and injection submission are not receiver acceptance.

Sources:

- [UiAutomation input-filter test method](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/app/UiAutomation.java)
- [UiAutomationConnection synchronization behavior](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/app/UiAutomationConnection.java)

Local status: APK and lint passed. Rohit authorized the Pixel run on 2026-09-05.
Both the full suite and a follow-up comparison completed. Very fast repeats failed
at the receiver, while slow taps and alternating 1010 passed. See
`../docs/tap-through-investigation.md` for exact counts, timing, and evidence.

Run the shorter control/repeat/1010 comparison by adding `-e suite comparison`
before the instrumentation component name. Device authorization still applies.
