package com.tvcontrol

// SIMPLE keeps its name, so a saved mode still reads back; a saved KEYBOARD falls back to it.
enum class Mode(val label: String) { SIMPLE("Remote"), MORE("More"), MOUSE("Mouse") }

data class RemoteState(
    val wifi: TransportStatus,
    val bluetooth: TransportStatus,
    val mode: Mode,
    val tvPowerOn: Boolean?,
)

sealed interface ModeAvailability {
    data class On(val transport: TransportKind) : ModeAvailability
    data class Off(val reason: String) : ModeAvailability
}

const val BLUETOOTH_OFF = "Bluetooth is off"

/** The phone's Bluetooth is off while the current TV has a Bluetooth address, so turning it on would help. */
fun RemoteState.bluetoothOff(tv: SavedTv?) = tv?.bluetoothAddress != null && bluetooth == TransportStatus.Unavailable(BLUETOOTH_OFF)

private fun TransportStatus.works() = this !is TransportStatus.Unavailable

private fun TransportStatus.connected() = this is TransportStatus.Connected

private fun TransportStatus.reason() = (this as? TransportStatus.Unavailable)?.reason.orEmpty()

private fun TransportStatus.textFieldFocused() = (this as? TransportStatus.Connected)?.textFieldFocused == true

/**
 * Wi-Fi serves remote and more, Bluetooth serves all three. A connected transport wins over
 * one still connecting, so keys are not dropped; between two of the same kind, Wi-Fi wins.
 */
fun enabledModes(state: RemoteState): Map<Mode, ModeAvailability> = Mode.entries.associateWith { mode ->
    val wifiServes = when (mode) {
        Mode.SIMPLE, Mode.MORE -> state.wifi.works()
        Mode.MOUSE -> false
    }
    when {
        wifiServes && state.wifi.connected() -> ModeAvailability.On(TransportKind.WIFI)
        state.bluetooth.connected() -> ModeAvailability.On(TransportKind.BLUETOOTH)
        wifiServes -> ModeAvailability.On(TransportKind.WIFI)
        state.bluetooth.works() -> ModeAvailability.On(TransportKind.BLUETOOTH)
        mode == Mode.MOUSE -> ModeAvailability.Off("Mouse needs Bluetooth: ${state.bluetooth.reason()}")
        else -> ModeAvailability.Off("Wi-Fi: ${state.wifi.reason()}. Bluetooth: ${state.bluetooth.reason()}")
    }
}

/**
 * Where typed text goes in remote mode: Wi-Fi once the TV reports a focused text field. Bluetooth,
 * which types what the TV's keyboard layout has (US, or Russian if set for the TV), only while Wi-Fi is down: it stays connected next to Wi-Fi,
 * so the field would never hide. Null hides the text field.
 */
fun textTransport(state: RemoteState): TransportKind? = when {
    state.mode != Mode.SIMPLE -> null
    state.wifi.connected() -> TransportKind.WIFI.takeIf { state.wifi.textFieldFocused() }
    state.bluetooth.connected() -> TransportKind.BLUETOOTH
    else -> null
}
