package com.tvcontrol

/**
 * One HID report descriptor with three reports. Usage numbers are from the USB HID Usage Tables
 * (HUT 1.4); each comment names the page.
 */
object HidDescriptor {
    const val KEYBOARD_ID = 1
    const val MOUSE_ID = 2
    const val CONSUMER_ID = 3

    const val KEYBOARD_SIZE = 8
    const val MOUSE_SIZE = 4
    const val CONSUMER_SIZE = 2

    val BYTES: ByteArray = intArrayOf(
        // Report 1: keyboard. 8 bytes: modifiers, reserved, 6 key slots.
        0x05, 0x01, // Usage Page (Generic Desktop, HUT page 0x01)
        0x09, 0x06, // Usage (Keyboard, Generic Desktop 0x06)
        0xA1, 0x01, // Collection (Application)
        0x85, KEYBOARD_ID, //   Report ID (1)
        0x05, 0x07, //   Usage Page (Keyboard/Keypad, HUT page 0x07)
        0x19, 0xE0, //   Usage Minimum (Left Control, Keyboard/Keypad 0xE0)
        0x29, 0xE7, //   Usage Maximum (Right GUI, Keyboard/Keypad 0xE7)
        0x15, 0x00, //   Logical Minimum (0)
        0x25, 0x01, //   Logical Maximum (1)
        0x75, 0x01, //   Report Size (1 bit)
        0x95, 0x08, //   Report Count (8): one bit per modifier
        0x81, 0x02, //   Input (Data, Variable, Absolute): modifier byte
        0x75, 0x08, //   Report Size (8 bits)
        0x95, 0x01, //   Report Count (1)
        0x81, 0x01, //   Input (Constant): reserved byte
        0x75, 0x08, //   Report Size (8 bits)
        0x95, 0x06, //   Report Count (6): six key slots
        0x15, 0x00, //   Logical Minimum (0)
        0x25, 0x65, //   Logical Maximum (101)
        0x05, 0x07, //   Usage Page (Keyboard/Keypad, HUT page 0x07)
        0x19, 0x00, //   Usage Minimum (0, no event)
        0x29, 0x65, //   Usage Maximum (Keyboard Application, Keyboard/Keypad 0x65)
        0x81, 0x00, //   Input (Data, Array, Absolute): pressed keys
        0xC0, // End Collection

        // Report 2: mouse. 4 bytes: buttons, dx, dy, wheel.
        0x05, 0x01, // Usage Page (Generic Desktop, HUT page 0x01)
        0x09, 0x02, // Usage (Mouse, Generic Desktop 0x02)
        0xA1, 0x01, // Collection (Application)
        0x85, MOUSE_ID, //   Report ID (2)
        0x09, 0x01, //   Usage (Pointer, Generic Desktop 0x01)
        0xA1, 0x00, //   Collection (Physical)
        0x05, 0x09, //     Usage Page (Button, HUT page 0x09)
        0x19, 0x01, //     Usage Minimum (Button 1, primary)
        0x29, 0x03, //     Usage Maximum (Button 3, tertiary)
        0x15, 0x00, //     Logical Minimum (0)
        0x25, 0x01, //     Logical Maximum (1)
        0x75, 0x01, //     Report Size (1 bit)
        0x95, 0x03, //     Report Count (3): one bit per button
        0x81, 0x02, //     Input (Data, Variable, Absolute): buttons
        0x75, 0x05, //     Report Size (5 bits)
        0x95, 0x01, //     Report Count (1)
        0x81, 0x01, //     Input (Constant): padding to a byte
        0x05, 0x01, //     Usage Page (Generic Desktop, HUT page 0x01)
        0x09, 0x30, //     Usage (X, Generic Desktop 0x30)
        0x09, 0x31, //     Usage (Y, Generic Desktop 0x31)
        0x09, 0x38, //     Usage (Wheel, Generic Desktop 0x38)
        0x15, 0x81, //     Logical Minimum (-127)
        0x25, 0x7F, //     Logical Maximum (127)
        0x75, 0x08, //     Report Size (8 bits)
        0x95, 0x03, //     Report Count (3): dx, dy, wheel
        0x81, 0x06, //     Input (Data, Variable, Relative)
        0xC0, //   End Collection
        0xC0, // End Collection

        // Report 3: consumer control. 2 bytes: one 16-bit usage, little-endian, 0 = released.
        0x05, 0x0C, // Usage Page (Consumer, HUT page 0x0C)
        0x09, 0x01, // Usage (Consumer Control, Consumer 0x01)
        0xA1, 0x01, // Collection (Application)
        0x85, CONSUMER_ID, //   Report ID (3)
        0x15, 0x00, //   Logical Minimum (0)
        0x26, 0xFF, 0x03, //   Logical Maximum (0x3FF)
        0x19, 0x00, //   Usage Minimum (0, unassigned)
        0x2A, 0xFF, 0x03, //   Usage Maximum (0x3FF)
        0x75, 0x10, //   Report Size (16 bits)
        0x95, 0x01, //   Report Count (1)
        0x81, 0x00, //   Input (Data, Array, Absolute)
        0xC0, // End Collection
    ).map { it.toByte() }.toByteArray()
}

sealed interface HidUsage {
    data class Keyboard(val usage: Int) : HidUsage
    data class Consumer(val usage: Int) : HidUsage
}

/**
 * Null for a key with no usage that Android's generic HID key layout turns into the same key code;
 * those keys need Wi-Fi. The consumer usages are mapped by Linux hid-input, then Android's Generic.kl.
 */
fun RemoteKey.hidUsage(): HidUsage? = when (this) {
    RemoteKey.UP -> HidUsage.Keyboard(0x52) // Keyboard/Keypad page: UpArrow
    RemoteKey.DOWN -> HidUsage.Keyboard(0x51) // Keyboard/Keypad page: DownArrow
    RemoteKey.LEFT -> HidUsage.Keyboard(0x50) // Keyboard/Keypad page: LeftArrow
    RemoteKey.RIGHT -> HidUsage.Keyboard(0x4F) // Keyboard/Keypad page: RightArrow
    RemoteKey.OK -> HidUsage.Keyboard(0x28) // Keyboard/Keypad page: Return (ENTER)
    RemoteKey.BACK -> HidUsage.Consumer(0x224) // Consumer page: AC Back, Android maps it to KEYCODE_BACK
    RemoteKey.HOME -> HidUsage.Consumer(0x223) // Consumer page: AC Home
    RemoteKey.VOLUME_UP -> HidUsage.Consumer(0xE9) // Consumer page: Volume Increment
    RemoteKey.VOLUME_DOWN -> HidUsage.Consumer(0xEA) // Consumer page: Volume Decrement
    RemoteKey.MUTE -> HidUsage.Consumer(0xE2) // Consumer page: Mute
    RemoteKey.PLAY_PAUSE -> HidUsage.Consumer(0xCD) // Consumer page: Play/Pause
    RemoteKey.POWER -> HidUsage.Consumer(0x30) // Consumer page: Power
    RemoteKey.DELETE -> HidUsage.Keyboard(0x2A) // Keyboard/Keypad page: Backspace (DELETE)
    RemoteKey.ENTER -> HidUsage.Keyboard(0x28) // Keyboard/Keypad page: Return (ENTER)
    RemoteKey.DIGIT_0 -> HidUsage.Keyboard(0x27) // Keyboard/Keypad page: 0
    RemoteKey.DIGIT_1, RemoteKey.DIGIT_2, RemoteKey.DIGIT_3, RemoteKey.DIGIT_4, RemoteKey.DIGIT_5,
    RemoteKey.DIGIT_6, RemoteKey.DIGIT_7, RemoteKey.DIGIT_8, RemoteKey.DIGIT_9,
    -> HidUsage.Keyboard(0x1E + ordinal - RemoteKey.DIGIT_1.ordinal) // Keyboard/Keypad page: 1 to 9
    RemoteKey.CHANNEL_UP -> HidUsage.Consumer(0x9C) // Consumer page: Channel Increment
    RemoteKey.CHANNEL_DOWN -> HidUsage.Consumer(0x9D) // Consumer page: Channel Decrement
    RemoteKey.RED -> HidUsage.Consumer(0x69) // Consumer page: Red Menu Button
    RemoteKey.GREEN -> HidUsage.Consumer(0x6A) // Consumer page: Green Menu Button
    RemoteKey.BLUE -> HidUsage.Consumer(0x6B) // Consumer page: Blue Menu Button
    RemoteKey.YELLOW -> HidUsage.Consumer(0x6C) // Consumer page: Yellow Menu Button
    RemoteKey.GUIDE -> HidUsage.Consumer(0x8D) // Consumer page: Media Select Program Guide
    RemoteKey.INFO -> HidUsage.Consumer(0x60) // Consumer page: Data On Screen
    RemoteKey.CAPTIONS -> HidUsage.Consumer(0x61) // Consumer page: Closed Caption
    RemoteKey.MENU -> HidUsage.Consumer(0x40) // Consumer page: Menu
    RemoteKey.REWIND -> HidUsage.Consumer(0xB4) // Consumer page: Rewind
    RemoteKey.PLAY -> HidUsage.Consumer(0xB0) // Consumer page: Play
    RemoteKey.FAST_FORWARD -> HidUsage.Consumer(0xB3) // Consumer page: Fast Forward
    RemoteKey.PREVIOUS -> HidUsage.Consumer(0xB6) // Consumer page: Scan Previous Track
    RemoteKey.PAUSE -> HidUsage.Consumer(0xB1) // Consumer page: Pause
    RemoteKey.NEXT -> HidUsage.Consumer(0xB5) // Consumer page: Scan Next Track
    RemoteKey.STOP -> HidUsage.Consumer(0xB7) // Consumer page: Stop
    RemoteKey.RECORD -> HidUsage.Consumer(0xB2) // Consumer page: Record
    RemoteKey.INPUT, RemoteKey.HDMI_1, RemoteKey.HDMI_2, RemoteKey.HDMI_3, RemoteKey.HDMI_4,
    RemoteKey.AUDIO_TRACK, RemoteKey.SETTINGS, RemoteKey.TV,
    -> null
}

const val MODIFIER_LEFT_SHIFT = 0x02

/** A character typed on a US keyboard: Keyboard/Keypad page usage and whether Shift is held. Null if none. */
fun usKeyboardUsage(c: Char): Pair<Int, Boolean>? = when (c) {
    in 'a'..'z' -> 0x04 + (c - 'a') to false // Keyboard/Keypad page: a..z (0x04..0x1D)
    in 'A'..'Z' -> 0x04 + (c - 'A') to true
    in '1'..'9' -> 0x1E + (c - '1') to false // Keyboard/Keypad page: 1..9 (0x1E..0x26)
    '0' -> 0x27 to false // Keyboard/Keypad page: 0
    '\n' -> 0x28 to false // Keyboard/Keypad page: Return (ENTER)
    '\t' -> 0x2B to false // Keyboard/Keypad page: Tab
    ' ' -> 0x2C to false // Keyboard/Keypad page: Spacebar
    else -> US_SYMBOLS[c]
}

// Keyboard/Keypad page usages of the US symbol keys, unshifted and shifted.
private val US_SYMBOLS: Map<Char, Pair<Int, Boolean>> = buildMap {
    fun key(usage: Int, plain: Char, shifted: Char) {
        put(plain, usage to false)
        put(shifted, usage to true)
    }
    "!@#$%^&*()".forEachIndexed { i, c -> put(c, 0x1E + i to true) } // shifted 1..0 (0x1E..0x27)
    key(0x2D, '-', '_') // - and _
    key(0x2E, '=', '+') // = and +
    key(0x2F, '[', '{') // [ and {
    key(0x30, ']', '}') // ] and }
    key(0x31, '\\', '|') // \ and |
    key(0x33, ';', ':') // ; and :
    key(0x34, '\'', '"') // ' and "
    key(0x35, '`', '~') // Grave Accent and Tilde
    key(0x36, ',', '<') // , and <
    key(0x37, '.', '>') // . and >
    key(0x38, '/', '?') // / and ?
}
