# Using TV Control

Step by step, from first start to the lock screen. You need an Android TV or Google TV device (a
TV, or a box such as one on a Sony TV) and the phone on the same Wi-Fi.

## 1. First start

1. Open **TV Control**.
2. The app explains why it wants **Nearby devices** (Bluetooth), then Android asks. Allow it if
   you want Bluetooth or mouse mode. Without it, Wi-Fi still works. This is asked once; later,
   **Add Bluetooth** asks again.
3. The app explains why it wants notifications, then Android asks. Allow it to get the media card
   (play/pause, Back, Previous, OK, Next) on the lock screen.
4. With no TV saved yet, the **TVs** screen opens by itself.

## 2. Pair a TV over Wi-Fi

1. Turn the TV on and make sure it is on the same Wi-Fi as the phone.
2. On the **TVs** screen, wait a few seconds while it shows "Looking for TVs on this Wi-Fi…". The TV appears with its name and
   "192.168.x.x · Wi-Fi: found, tap to pair" under it.
3. Tap it. The TV shows a six-character code.
4. Type the code. It is sent as soon as you type the sixth character.
   - "That code does not match the TV" means a typo: type it again.
   - If the TV rejected the code, it shows a new one. Type that.
5. If the phone is already bonded over Bluetooth with a device of the same name, it is added to
   the TV by itself. Otherwise the app asks **Add Bluetooth too?** (section 3); **Not now** skips it.
6. The remote opens with the new TV as the current TV.

A saved TV shows "Wi-Fi: paired, not seen on this network" when the phone is on another network
or the TV is off.

The TV is not in the list? Tap **Enter IP address** and type the address from the TV's network
settings (Settings › Network & Internet on most TVs).

The pairing is kept, so later starts connect without a code. If the TV is reset or forgets the
phone, the remote says the TV may need pairing again. Open **TVs**, tap **⋮** next to the TV, and
choose **Pair again**.

## 3. Add Bluetooth (for mouse mode, or a TV without Android TV)

Bluetooth needs the TV bonded with the phone first. There are two ways to do it:

- **From the phone:** open the phone's Bluetooth settings, pair with the TV, then come back.
- **From the TV:** in the app, choose **Make this phone discoverable**. On the TV open
  Settings › Remotes & Accessories › Add accessory, and pick the phone.

Then:

1. On the **TVs** screen, tap **⋮** next to the TV and choose **Add Bluetooth**.
   For a TV that you only use over Bluetooth, tap **Add Bluetooth-only TV** instead.
2. Pick the TV from the list. The closest name match comes first.
3. The app connects to it by itself whenever the remote is open.

With **Add Bluetooth-only TV**, a device with the same name as a saved Wi-Fi TV is added to that
TV instead. If a new Bluetooth-only TV is also on the Wi-Fi, the app offers to pair it over Wi-Fi
too.

Over Bluetooth the phone is a keyboard, and the TV decides which letters its keys type. To type
Cyrillic over Bluetooth:

1. With the phone connected, open the TV's settings, find the physical keyboard (under Device
   Preferences → Keyboard, or Language & input) and pick **Russian** for TV Control.
2. On the **TVs** screen, tap **⋮** next to the TV and choose **Bluetooth keyboard: Russian**.

Both steps must match. Latin letters still work: the app types them with Right Alt.

## 4. Use the remote

The top line shows the current TV. Tap its name (▾) to switch TV or to open **Manage TVs…**.

Under it are the three modes:

| Mode | What you get | Connection |
|---|---|---|
| **Remote** | D-pad, OK, Back, Home, volume, mute, play/pause, power. A text field (type and tap **Send**, plus **⌫** and **Enter**) shows up whenever the TV can take text | Wi-Fi, or Bluetooth when Wi-Fi is not there. Text goes over Wi-Fi once the TV has a text field selected, or over Bluetooth while Wi-Fi is not connected |
| **More** | The rest of a TV remote: Input and HDMI 1–4, numbers, Ch ±, colour keys, Guide, Info, subtitles, audio track, menu, media keys | Wi-Fi, or Bluetooth when Wi-Fi is not there; inputs, Setup, TV and Audio need Wi-Fi and are dimmed over Bluetooth |
| **Mouse** | A touchpad: drag to move, tap to click, long-press to right-click, two fingers to scroll | Bluetooth only |

- A greyed-out mode cannot be used right now. Tap it to see why for a few seconds.
- The status line says how the remote is connected, for example "Wi-Fi connected · TV on".
- When the remote is not connected, the line turns red and says why, and the keys dim. Tap
  **Retry** to connect at once instead of waiting. A key press also starts the connection.
- When the phone's Bluetooth is off and the TV has Bluetooth, **Turn on Bluetooth** (**BT on** on
  a short screen such as the cover screen) shows up next to the status line. Android asks you to
  confirm. On a locked phone it asks for an unlock first.
- Hold an arrow, a volume key or **⌫** to repeat it.
- The phone's volume buttons change the TV's volume while the remote is open.
- The **Power** key lights up while the TV is on. Over Wi-Fi it wakes a TV that is off.

Input and HDMI keys go to the selected device. To switch the Sony's inputs, pair the Sony
itself as a second TV and select it: a box on HDMI cannot switch the TV's inputs.

To type into a TV search field over Wi-Fi: select the field on the TV with the D-pad. The text
field appears in **Remote** mode; type, and tap **Send**.

## 5. From the lock screen and the cover screen

1. Add the tile once: pull down Quick Settings, tap the edit (pencil) button, and drag
   **TV remote** into your tiles.
2. On the lock screen, tap the **TV remote** tile. The remote opens without unlocking.
3. Or use the TV Control media card on the lock screen: play/pause, Back, Previous, OK and Next.
4. While the connection is up, the phone's volume keys change the TV's volume, also with the screen
   off, on the lock screen or in another app. Mute is not passed on by Android; use the widget or
   the remote. Five minutes after the last key (with the remote closed) the connection stops, and
   the volume keys control the phone again.
5. Add the **TV remote** widget: on a home screen as any widget, or on a Flip's cover screen under
   **Settings > Cover screen > Widgets**. Its keys work on a locked phone; the first one connects.
   The keys look dimmed while there is no connection. Tap the TV name to open the remote.
6. To lay out your own remote, add one-key widgets instead: **TV Power**, **TV Volume up**, **TV Up**
   and so on, 12 in all, each one cell. Place and resize them as you like on the home screen.
7. The **Phone connections** widget has Bluetooth, Wi-Fi, Cell and Data keys. Android lets no app
   switch these itself, so each key opens Android's own switch: Wi-Fi and Data open a panel with
   the switch, Bluetooth opens Bluetooth settings, and Cell opens the page with airplane mode and
   the SIM manager. On a locked phone Android asks for an unlock first.

The layout follows the window, on any phone:

- A tall window (most phones, a flip's inner screen, a fold's cover screen): the D-pad sits in the
  lower half, with Back and Home under it.
- A short or square window (a flip's cover screen, a pop-up window, landscape): the modes move
  behind one button next to the TV name, and the D-pad sits beside Back, Home, volume and power.
  The Mouse chip next to that button switches to Mouse in one tap, and back to the mode you had.
- A wide window (a fold's inner screen, a tablet): the D-pad and the keys side by side. In More
  mode the D-pad stays next to the extra keys.
- Half-opened like a laptop (tabletop): the status and the touchpad or text field above the hinge,
  the keys below it.
- Half-opened like a book: the D-pad on one side of the hinge, the keys on the other.

Folding, unfolding and changing posture keep the connection and the mode.

The **TVs** screen and **Settings** stay behind the lock: opening them asks you to unlock first.

The connection stops by itself after 5 minutes without a key press, to save the battery. The
next key press or tile tap connects again.

## 6. Settings

Tap the gear on the remote.

- **TVs**: the TVs screen. Tap **⋮** next to a TV to rename it, set its Wake-on-LAN MAC, add or
  change its Bluetooth, pair it again, or remove it.
  - **Wake-on-LAN MAC**: optional, per TV. If the TV does not turn on from the Power key over
    Wi-Fi, type its MAC address (for example AA:BB:CC:DD:EE:FF). Power then also sends a
    wake-up packet while that TV is off. A MAC set in an older version moves to the current TV.
- **Connection log**: the last 200 connection events. Use **Copy all** to send them with a bug report.
- **Version**: the build and its git commit.

## 7. Troubleshooting

| Problem | What to try |
|---|---|
| The TV is not in the found list | Check that both are on the same Wi-Fi, and that the network is not a guest network that keeps devices apart. Use **Enter IP address**. |
| "TV may need pairing again" | **TVs** › **⋮** › **Pair again**. |
| "TV certificate changed; pair again" | The TV was reset or its remote service was reinstalled. Pair again. |
| Power turns the TV off but not on | Turn on HDMI-CEC on the TV and the box (Sony: Bravia Sync). Or set the TV's Wake-on-LAN MAC on the TVs screen (**⋮**). |
| The TV got a new IP address | Nothing to do: when the saved address fails, the app finds the TV on the network and checks its pairing certificate. If that fails, open **TVs** and check the TV is on. |
| Mouse mode is greyed out | Tap it to see why: usually Bluetooth is off, the permission is missing, or the TV has no Bluetooth device yet (section 3). |
| Keys do nothing | Read the red status line, tap **Retry**, then look at **Settings › Connection log**. |
| The app crashed | The next start shows the crash report. Tap **Copy report** and send it along with the log. |

Bug reports: copy the log (**Settings › Connection log › Copy all**) right after the problem
happens, and say what you pressed.
