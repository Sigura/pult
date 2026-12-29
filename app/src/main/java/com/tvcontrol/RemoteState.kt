package com.tvcontrol

enum class Mode(val label: String) { SIMPLE("Simple"), MORE("More"), KEYBOARD("Keyboard"), MOUSE("Mouse") }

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

private fun TransportStatus.works() = this !is TransportStatus.Unavailable

private fun TransportStatus.connected() = this is TransportStatus.Connected

private fun TransportStatus.reason() = (this as? TransportStatus.Unavailable)?.reason.orEmpty()

private fun TransportStatus.textFieldFocused() = (this as? TransportStatus.Connected)?.textFieldFocused == true

/**
 * Wi-Fi serves simple, more and keyboard, Bluetooth serves all four. A connected transport wins over
 * one still connecting, so keys are not dropped; between two of the same kind, Wi-Fi wins.
 * Wi-Fi keyboard turns on when the TV reports a focused text field and stays on while selected,
 * so the D-pad keeps working after the TV hides its keyboard.
 */
fun enabledModes(state: RemoteState): Map<Mode, ModeAvailability> = Mode.entries.associateWith { mode ->
    val wifiServes = when (mode) {
        Mode.SIMPLE, Mode.MORE -> state.wifi.works()
        Mode.KEYBOARD -> state.wifi.works() && (state.wifi.textFieldFocused() || state.mode == Mode.KEYBOARD)
        Mode.MOUSE -> false
    }
    when {
        wifiServes && state.wifi.connected() -> ModeAvailability.On(TransportKind.WIFI)
        state.bluetooth.connected() -> ModeAvailability.On(TransportKind.BLUETOOTH)
        wifiServes -> ModeAvailability.On(TransportKind.WIFI)
        state.bluetooth.works() -> ModeAvailability.On(TransportKind.BLUETOOTH)
        mode == Mode.MOUSE -> ModeAvailability.Off("Mouse needs Bluetooth: ${state.bluetooth.reason()}")
        mode == Mode.KEYBOARD && state.wifi.works() ->
            ModeAvailability.Off("Wi-Fi: select a text field on the TV first. Bluetooth: ${state.bluetooth.reason()}")
        else -> ModeAvailability.Off("Wi-Fi: ${state.wifi.reason()}. Bluetooth: ${state.bluetooth.reason()}")
    }
}
