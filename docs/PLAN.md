# Android TV remote for Android phones

Files: this plan, `CHECKLIST.md` (hand test), `prompts/` (one coding session each, run in order).

The Android and protocol facts here come from memory of the Android docs and the open-source
`androidtvremote2` library. None was run on hardware. The hand test is the first real check.

## Goal

A phone app that controls an Android TV over Wi-Fi or Bluetooth, from the lock screen and the
cover screen. Any Android 14+ phone: slab, flip or fold (the owner's is a flip on Android 16),
personal build, no Play Store. It pairs with any
number of Android TV or Google TV devices. First target: an Android TV box on a Sony TV.

Controls: up, down, left, right, OK, Back, Home, volume up/down, mute, power. Then keyboard and mouse.

## Decisions

1. The app pairs with the box. HDMI-CEC (Sony: Bravia Sync) carries power to the screen; turn it
   on once at both ends.
2. minSdk 34, targetSdk 36. No store review.
3. Builds run in the devbox only, no CI. `build-apk.sh` (adapted from media_viewer) builds the APK
   into `release/`; `scripts/check.sh` runs it with lint and prints the APK path.
4. The Android SDK is the host's, mounted read-only at `/usr/lib/android-sdk` (platform 36 and
   build-tools 36.0.0 present). Nothing is installed in the devbox. Gradle versions come from
   media_viewer, whose dependencies are already cached. Google Maven, Maven Central and the Gradle
   hosts are reachable.
5. Testing is by hand, with no automated tests and no fake TV. One optional early hand test after
   Wi-Fi and Bluetooth (milestone 4), the full checklist after all coding.
6. Nothing is installed on the TV or box. The APK goes on the phone only.
7. IR is parked: it needs a code table per TV brand and the owner's phone has no emitter to test with.

Open: the box's make and model, needed only if power-on or Bluetooth pairing fails in the hand test.

## Transports

| Transport | Keys | Power | Keyboard | Mouse |
|---|---|---|---|---|
| Wi-Fi: Android TV Remote protocol v2 (TLS + protobuf, pairing on 6467, control on 6466) | all | Off: yes. On: yes if the box keeps the service up in standby. WoL only with a MAC typed by the user | yes while a TV text field has focus, single key codes otherwise | no pointer in the protocol |
| Bluetooth: phone as HID device with keyboard, mouse and consumer-control reports | all | Off: yes. On: depends on the device | yes | yes |

The user picks a mode (remote, more, mouse). The app picks the transport: Wi-Fi first for
remote and more, Bluetooth for mouse. Remote mode shows a text field while the TV can take text
(a focused field over Wi-Fi, or Bluetooth connected while Wi-Fi is not). A mode with no transport is greyed out with a one-line
reason. The app opens straight to the last mode and the last TV.

## What the original plan missed

| Gap | Fix |
|---|---|
| HID descriptor had keyboard and mouse only; Home, volume, mute, power are consumer-control usages | three reports: keyboard, mouse, consumer control |
| Bluetooth HID assumed to work on the phone and the box | found in the hand test; if it fails, Wi-Fi still ships and only mouse mode is lost |
| Wake-on-LAN needs a MAC, and apps cannot read the ARP table since Android 11 | wake key on the normal connection first; optional MAC per TV on the TVs screen |
| Client certificate not mentioned; a key that needs an unlocked device breaks the lock screen | RSA key in Android Keystore with no user-auth requirement; pin the TV's certificate at pairing |
| Notification actions that open an activity ask for an unlock; Samsung shows icons only by default; ongoing notifications can be swiped away | actions are broadcasts, public visibility, the Quick Settings tile is the main entry |
| Service held a connection whenever the notification showed (TV pings every ~5 s) | connect on open or on a notification tap; stop after 5 minutes idle |
| Transport and mode picked on every launch | restore the last mode; chips to switch; transport is automatic |
| No manual IP entry when mDNS fails | "enter IP address" row on the TVs screen |
| Wi-Fi text input works only with a focused TV field and must echo the TV's counters | enable keyboard when the TV reports focus; else single key codes |
| Anyone with the locked phone could pair or change settings | TVs screen and settings call `requestDismissKeyguard` |
| TLS 1.3 client auth with an RSA key signs with PSS; a key with PKCS1 padding only fails the handshake | keystore key gets PKCS1 and PSS paddings, digests NONE and SHA-256 |
| A wrong pairing code was only caught by the TV | the first byte of the pairing hash must match the first two code characters; checked before sending |
| A `connectedDevice` service also needs a qualifying permission, and Bluetooth ones need a prompt | declare `CHANGE_NETWORK_STATE` (no prompt) |
| Bluetooth pairing only from the TV's "add accessory", which needs a discoverable phone | app calls `BluetoothHidDevice.connect` on a device bonded from the phone; discoverable request as the second way |
| `registerApp` needs `BLUETOOTH_CONNECT`, which was asked for only in "Add Bluetooth" | ask before the first registration; reason under the chip without it |
| Back sent as Escape, which not every TV app treats as Back | consumer usage 0x224 (AC Back), mapped to `KEYCODE_BACK` |
| Also missing | Home and volume keys, the notification permission prompt, binding sockets to Wi-Fi, the local network permission once targetSdk passes 36 |

## Quick wins

- Phone volume rocker sends TV volume while the remote is open.
- Haptic tick on every key. Hold a direction to repeat (protocol has start-long and end-long).
- Power button shows the TV's reported power state.
- Keystore's own self-signed certificate, so no certificate library.
- Pairing code field submits on the sixth character.
- `.proto` files and message order from `tronikos/androidtvremote2` (Apache 2.0). Google publishes no spec.
- A log screen with the last 200 connection events and "copy all", so a failed hand-test row
  comes back with the exact error.

## Design

Code layout:
- `:protocol`: plain Kotlin, no Android imports. Framing, pairing, control connection, protobuf.
- `:app`: Compose UI, service, Bluetooth HID transport, lock-screen entry points.
- One `Transport` interface (`connect`, `disconnect`, `sendKey`, `sendText`, `movePointer`, status
  flow). The UI talks only to it. A fake transport drives Compose previews.

TVs screen, the only place pairing happens:
- Lists saved and discovered devices. Each row: name, a Wi-Fi badge and a Bluetooth badge
  ("connected", "paired", "found, tap to pair", "not found").
- Wi-Fi rows come from mDNS (`_androidtvremote2._tcp`) while the screen is open.
- Tap a found TV, type the six-character code the TV shows.
- A saved TV has a Wi-Fi endpoint, a Bluetooth device, or both. "Add Bluetooth" lists bonded
  devices, best name match first, with steps to bond from the TV if it is missing.
- The remote screen shows the current TV's name; tapping it switches TV.
- Tizen, webOS and Roku devices do not appear over Wi-Fi. Some accept Bluetooth-only.

Lock screen and cover screen:
1. Quick Settings tile opens the remote activity (`showWhenLocked`). Main entry.
2. Ongoing public MediaStyle notification tied to a media session with remote playback. The
   Android 13+ media player builds its buttons from the session: play/pause, then Back, Previous,
   OK and Next as custom actions (compact view: the first three). Notification actions are not shown
   there, so there are none. The session's VolumeProvider sends the volume keys to the TV with the
   screen off, locked or in another app: absolute with the TV's level over Wi-Fi, relative over
   Bluetooth. Android drops mute for remote sessions. The session stays "playing" while the service
   runs, because a paused one loses the volume keys.
3. Widget for the home screen and the Flip cover screen (Samsung's Flex Window meta-data, 352 x 339 dp
   from Samsung's codelab): D-pad, OK, Back, Home, volume, mute, play/pause, power and the TV name.
   Keys are broadcasts that start the service, so they work without an unlock and after the service
   stopped. The flip's cover screen has no Quick Settings tile, so this is its entry point.
   One-key 1x1 widgets (the same 12 keys, one provider class each, as the picker lists providers)
   let the user lay out their own remote. They dim the same way and carry no Samsung meta-data.
4. Layout from the window size class and the FoldingFeature (state, orientation, hinge bounds) only,
   never the device model, and no orientation lock: stacked on a tall phone, compact with the modes
   behind one button (plus a one-tap Remote/Mouse chip) on a short or square window (flip cover screen, pop-up), side by side from
   medium width, split at the hinge in tabletop and book posture. Connection lives in the service and
   screen state in a ViewModel, so fold and unfold change neither.

Connection service: foreground, type `connectedDevice`, started by the visible activity or a widget
key, stops after 5 minutes without input and with the remote not on screen.
- Wi-Fi: `ConnectivityManager` callback for Wi-Fi up/down. The control connection is the
  reachability check. Reconnect backoff 1, 2, 4 s, then every 10 s.
- Bluetooth: adapter and HID connection broadcasts. The HID app is registered only while the
  service is in the foreground; Android unregisters it when the process drops lower.
- Publishes one `StateFlow`; a pure function maps it to enabled modes.

Stack: Kotlin, Compose, Jetpack WindowManager, coroutines, protobuf-javalite, DataStore,
Android Keystore. No dependency injection framework.

## Milestones

Each coding milestone is done when `scripts/check.sh` exits 0 (compiles, lint passes, APK built).

| # | Work | Prompt |
|---|---|---|
| 0 | Repo, git, Gradle setup from media_viewer, check script | `0-repo-and-build.md` |
| 1 | Protocol module | `1-wifi-protocol.md` |
| 2 | App skeleton, service, fake transport, log screen | `2-app-skeleton.md` |
| 3 | Wi-Fi in the app, TVs screen, pairing | `3-wifi-in-app.md` |
| 4 | Bluetooth HID | `4-bluetooth-hid.md` |
| 4a | Optional hand test: `CHECKLIST.md` rows 1–9 (Wi-Fi and Bluetooth); failed rows go to a fix session | `7-fixes.md` |
| 5 | Lock screen and cover screen | `5-lock-screen.md` |
| 6 | Read-only code review, then fix its findings | `6-review.md` |
| 7 | Hand test with `CHECKLIST.md`, then fix sessions until every row is a yes | `7-fixes.md` |

Wi-Fi and Bluetooth come first because they hold the two biggest unknowns: a mistake in the
pairing handshake, and a phone that refuses the Bluetooth HID profile. The hand test at 4a finds
both before the lock-screen work. Skipping it moves them to milestone 7.
