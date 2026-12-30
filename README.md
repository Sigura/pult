# TV Control

An Android phone app that works as a remote for Android TV and Google TV, over Wi-Fi or Bluetooth.
It runs on any Android 14+ phone, including flips and folds, and works from the lock screen. The
layout follows the window size and the fold's posture, never the phone model. It is a personal
build, not on the Play Store, and nothing is installed on the TV.

| Phone | Not connected | Mouse mode | Flip cover screen |
|---|---|---|---|
| ![Remote on a phone](docs/screenshots/remote-phone.png) | ![Remote while not connected](docs/screenshots/remote-not-connected.png) | ![Touchpad in mouse mode](docs/screenshots/remote-mouse.png) | ![Remote on a small cover screen](docs/screenshots/remote-flip-cover.png) |

| Tabletop posture | Book posture | Wide screen, keyboard | Wide screen, More |
|---|---|---|---|
| ![Half-opened flip, keys below the hinge](docs/screenshots/remote-tabletop.png) | ![Half-opened fold, D-pad and keys on either side](docs/screenshots/remote-book.png) | ![Remote mode with the text field on a wide screen](docs/screenshots/remote-wide-keyboard.png) | ![More mode with the D-pad on a wide screen](docs/screenshots/remote-wide-more.png) |

| Widget (cover screen or home screen) |
|---|
| ![Widget with the D-pad, volume and power](docs/screenshots/widget-cover.png) |

## What it does

- D-pad, OK, Back, Home, volume, mute, play/pause and power. Arrows, volume and Backspace repeat while held; holding OK, Back or Home is a long press on the TV.
- Three modes: **Remote** (keys, plus a text field while the TV can take text), **More** (the rest of a TV remote) and **Mouse** (touchpad).
- The app picks the connection: Wi-Fi for Remote and More, Bluetooth for Mouse. A mode it cannot serve is greyed out; tap it to see why.
- Wi-Fi uses the Android TV Remote protocol v2: TLS with a client key in Android Keystore, pairing on port 6467, control on 6466.
- Bluetooth makes the phone a HID keyboard, mouse and media remote, so it also works with TVs that do not run Android TV.
- From the lock screen: a Quick Settings tile opens the remote, and the media card has play/pause, Back, Previous, OK and Next.
- A widget for the home screen and a Flip's cover screen (Settings > Cover screen > Widgets) with the D-pad, volume, mute, play/pause and power. It works on a locked phone and starts the connection by itself. One-key widgets (Power, Vol +, Up…) let you lay out your own.
- The phone's volume keys control the TV's volume while the connection is up: with the remote open, the screen off, the phone locked or in another app. Over Wi-Fi the system volume slider shows the TV's level.
- A connection log (last 200 events, "Copy all") and a crash screen with a copyable report.

## Getting started

You need the Android SDK (platform 36, build-tools 36) and JDK 17. `build-apk.sh` finds both and
tells you what is missing.

1. Build the debug APK:

   ```
   ./build-apk.sh
   ```

   It is written to `release/tvcontrol-debug.apk`.
2. Install it on the phone over USB or wireless debugging:

   ```
   adb install -r release/tvcontrol-debug.apk
   ```

3. Put the phone on the TV's Wi-Fi, open TV Control and pair: see [docs/USAGE.md](docs/USAGE.md).

`scripts/check.sh` builds and checks the protocol module, runs lint and builds the APK. Run it
after every change. For a release build, run `./build-apk.sh --variant release`; the header
comment of `build-apk.sh` explains how it is signed.

## Documentation

- [docs/USAGE.md](docs/USAGE.md): step by step, from pairing to the lock screen, plus troubleshooting.
- [docs/PLAN.md](docs/PLAN.md): goals, decisions and design.
- [docs/CHECKLIST.md](docs/CHECKLIST.md): the hand test on the phone and the TV.

## Project layout

- `protocol/`: plain Kotlin with no Android imports. It handles pairing, the control connection and the protobuf messages. The `.proto` files come from [tronikos/androidtvremote2](https://github.com/tronikos/androidtvremote2) (Apache 2.0).
- `app/`: the Compose UI, the connection service with its media session, Bluetooth HID, the tile, the widget and the notification.

## Screenshots

The screenshots are rendered on the JVM by Roborazzi, without a device:

```
./gradlew :app:testDebugUnitTest --tests '*ScreenshotTest*'
```

This rewrites `docs/screenshots/`.
