# TapRepeat

TapRepeat is a focused, offline Android auto-clicker for repeating taps at one screen position. It uses Android's `AccessibilityService` and `dispatchGesture` APIs, and stores all settings locally on the device.

> Use automation only where it is permitted. You are responsible for following the rules of any app or service you automate.

## Features

- One draggable tap target with an optional position lock
- A compact, draggable floating control panel that snaps to either screen edge
- A stop control that remains available while automation is running
- A newly randomized delay before every tap, inclusive of the configured range
- A finite tap count, or unlimited operation when the count is `0`
- Optional 0, 3, or 5 second start countdown
- Optional maximum run time
- Optional automatic stop when the screen turns off or locks
- Fast, Standard, Slow, and custom presets
- Optional haptic feedback and automatic panel minimization
- English and Japanese in-app language selection
- Settings and overlay positions stored locally on the device
- No automatic tapping after a device restart

## Privacy and permissions

TapRepeat works fully offline: it has no Internet permission and no advertising, analytics, or telemetry. It requires only two Android capabilities:

1. **Accessibility service** — used only to dispatch tap gestures. The service does not read window content or accessibility events.
2. **Display over other apps** — used to show the draggable target and controls.

See [PRIVACY.md](PRIVACY.md) for the complete privacy statement.

## Install

Download the APK and its SHA-256 checksum from the project's GitHub Releases page, and verify them as described in [Release verification](#release-verification).

With Android platform tools and a connected device, install or update the app with:

```bash
adb install -r TapRepeat-v1.0.0.apk
```

Android accepts an update, and `-r` preserves app data, only when the application ID and signing certificate match the installed app.

## Grant the required access

1. Open TapRepeat and select **Show floating controls**.
2. In Android's Accessibility settings, open **TapRepeat automation service** and enable it.
3. Return to TapRepeat.
4. When Android opens **Display over other apps**, allow TapRepeat.
5. Select **Show floating controls** again if the overlay is not already visible.

Some Android variants place downloaded accessibility services under a restricted-settings policy. If the TapRepeat service is disabled or dimmed, open TapRepeat's system **App info** page, use its menu to allow restricted settings, and then return to Accessibility settings. Menu wording varies by device manufacturer.

## Use

1. Select English or Japanese under **App language**.
2. Enter the minimum delay, maximum delay, and tap count. A count of `0` means unlimited.
3. Configure the optional safety settings.
4. Show the floating controls.
5. While stopped, drag the target to the desired position and optionally lock it.
6. Drag the control panel if it covers part of the screen.
7. Select **Start**. Select **Stop**, **Stop now**, or the compact stop control at any time.

Every delay is sampled independently and includes both endpoints. For example, a range of `800` to `1200` ms selects a new value from that range before each tap.

## Build from source

Requirements:

- JDK 17
- Android SDK 35
- Android SDK Build Tools 35.0.0

Open the project root in Android Studio and let Gradle sync, or build from a terminal.

Linux or macOS:

```bash
./gradlew assembleDebug
```

Windows:

```powershell
.\gradlew.bat assembleDebug
```

The debug APK is generated at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Run the same checks used by continuous integration:

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

## Project information

| Property | Value |
| --- | --- |
| Application ID | `net.kitagy.taprepeat` |
| Version | `1.0.0` (`versionCode` 1) |
| Minimum SDK | 24 (Android 7.0) |
| Target SDK | 35 |
| Compile SDK | 35 |

## Release verification

Each GitHub Release provides a signed APK and its SHA-256 checksum. Before installing, confirm that the APK's checksum matches the published value and that the APK is signed with the official certificate, [`docs/signing/taprepeat-release.pem`](docs/signing/taprepeat-release.pem):

- Signing certificate SHA-256: `5A:2C:4E:62:2E:1D:CD:27:A9:F0:5A:FB:AE:90:AA:98:38:20:79:71:A8:62:C3:88:F8:17:A8:59:4C:FE:65:FA`

## Contributing and security

See [CONTRIBUTING.md](CONTRIBUTING.md) before submitting a change. Report security issues according to [SECURITY.md](SECURITY.md).

## License

TapRepeat's original source code and artwork are licensed under the [Apache License 2.0](LICENSE). Dependency acknowledgements are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md), and runtime copies are included under `app/src/main/assets/legal/`.

Copyright 2026 Yu Kitagawa
