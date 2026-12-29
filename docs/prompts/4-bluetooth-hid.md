Add the Bluetooth transport: the phone acts as a HID keyboard, mouse and media remote.

1. BluetoothHidTransport implements Transport using BluetoothHidDevice.
2. One HID descriptor with three reports: keyboard (id 1, 8 bytes: modifiers, reserved, 6 keys),
   mouse (id 2: buttons, dx, dy, wheel), consumer control (id 3, one 16-bit usage). Keep the
   descriptor bytes in one file with a comment per item.
3. A key map from the app's keys to HID: arrows and Enter on the keyboard report; Back 0x224 (AC
   Back, which Android maps to KEYCODE_BACK), Home 0x223, volume up 0xE9, volume down 0xEA, mute 0xE2, play/pause 0xCD and power 0x30 on the
   consumer report. Every press is followed by a release report.
4. Register the HID app only while RemoteService is in the foreground and unregister when it stops.
   registerApp needs BLUETOOTH_CONNECT: ask for it from the unlocked app before the first
   registration; without it the transport is unavailable with the reason "Bluetooth permission
   needed". Handle onAppStatusChanged(false) by marking the transport unavailable.
5. Pairing lives on the existing TVs screen; do not add a second setup screen. Each row gets a
   Bluetooth badge next to the Wi-Fi one. "Add Bluetooth" on a saved TV asks for BLUETOOTH_CONNECT,
   lists bonded devices with the closest name match first, and saves the chosen address on that TV.
   Once an address is saved and the HID app is registered, the app calls
   BluetoothHidDevice.connect(device) itself, so a bond made from the phone's own Bluetooth
   settings is enough. If the TV is not bonded, offer two ways: bond from the phone's Bluetooth
   settings, or make the phone discoverable (ACTION_REQUEST_DISCOVERABLE, which needs
   BLUETOOTH_ADVERTISE) and follow the steps on the TV: open Bluetooth settings, add accessory, pick
   the phone. A device that is not an Android TV can be added as a Bluetooth-only entry.
6. Availability comes from adapter state and HID connection state broadcasts. Reasons shown under
   the chip: "Bluetooth is off", "TV not paired", "TV not connected".
7. Keyboard mode: a text field whose characters turn into key reports (US layout, with Shift for
   capitals and symbols).
8. Mouse mode: a touchpad area. Drag moves the pointer, tap is left click, two-finger drag scrolls,
   long press is right click. Scale the movement so a full swipe across the cover screen crosses a
   1080p TV.

9. Write every HID callback to the app's log screen: onAppStatusChanged, onConnectionStateChanged
   with the state name, and any sendReport that returns false.

Do not write tests; I test by hand after all the code is written. Take the usage codes from the USB
HID Usage Tables and name the table next to each one in a comment.

Done when scripts/check.sh exits 0. Show me the last 20 lines of its output.
