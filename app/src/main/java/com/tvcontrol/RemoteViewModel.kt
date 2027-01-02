package com.tvcontrol

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tvcontrol.protocol.KeyDirection
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class Screen { REMOTE, TVS, SETTINGS, LOG }

private const val SERVICE_STOPPED = "service stopped, press a key to start it"

class RemoteViewModel(application: Application) : AndroidViewModel(application) {
    private val settings = Settings(application)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<RemoteState> = RemoteService.running
        .flatMapLatest { service ->
            service?.state ?: settings.mode.map { mode -> stoppedState(mode) }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, stoppedState(Mode.SIMPLE))

    val tvs: StateFlow<List<SavedTv>> = settings.tvs.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val currentTv: StateFlow<SavedTv?> = settings.currentTv.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val tvShapedTouchpad: StateFlow<Boolean> = settings.tvShapedTouchpad.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun setTvShapedTouchpad(on: Boolean) {
        viewModelScope.launch { settings.setTvShapedTouchpad(on) }
    }

    private val _screen = MutableStateFlow(Screen.REMOTE)
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    fun show(screen: Screen) {
        _screen.value = screen
    }

    fun sendKey(key: RemoteKey, direction: KeyDirection = KeyDirection.SHORT) {
        val service = RemoteService.running.value
        when {
            service != null -> service.sendKey(key, direction)
            direction != KeyDirection.END_LONG -> {
                AppLog.info("service not running, starting it for key $key")
                RemoteService.start(getApplication(), key)
            }
        }
    }

    /** True once the saved TVs are loaded and there are none. */
    suspend fun hasNoTvs(): Boolean = settings.tvs.first().isEmpty()

    fun selectTv(tv: SavedTv) {
        viewModelScope.launch { settings.setCurrentTv(tv.id) }
    }

    fun setKeyboardLayout(tv: SavedTv, layout: KeyboardLayout) {
        AppLog.info("${tv.name}: Bluetooth keyboard ${layout.label}")
        viewModelScope.launch { settings.updateTv(tv.id) { it.copy(keyboardLayout = layout) } }
    }

    fun sendText(text: String): String? {
        val service = RemoteService.running.value ?: run {
            AppLog.error("service not running, text dropped")
            return "Not sent: $SERVICE_STOPPED."
        }
        return service.sendText(text)
    }

    fun movePointer(dx: Int, dy: Int) {
        RemoteService.running.value?.movePointer(dx, dy)
    }

    fun click(right: Boolean) {
        val service = RemoteService.running.value ?: return AppLog.error("service not running, click dropped")
        service.click(right)
    }

    fun scroll(steps: Int) {
        RemoteService.running.value?.scroll(steps)
    }

    fun bluetoothPermissionResult(granted: Boolean) {
        AppLog.info("Bluetooth permission ${if (granted) "granted" else "denied"}")
        if (granted) RemoteService.running.value?.refreshBluetooth()
    }

    /** True the first time only: at launch the Bluetooth permission is asked once; "Add Bluetooth" asks again. */
    suspend fun firstBluetoothAsk(): Boolean {
        if (settings.bluetoothAsked.first()) return false
        settings.setBluetoothAsked()
        return true
    }

    /** True the first time only: the notification permission is asked once. */
    suspend fun firstNotificationAsk(): Boolean {
        if (settings.notificationsAsked.first()) return false
        settings.setNotificationsAsked()
        return true
    }

    fun notificationPermissionResult(granted: Boolean) {
        AppLog.info("notification permission ${if (granted) "granted" else "denied"}")
        if (granted) RemoteService.running.value?.showNotification()
    }

    fun reconnect() {
        val service = RemoteService.running.value
        if (service != null) service.reconnect() else RemoteService.start(getApplication())
    }

    fun setMode(mode: Mode) {
        val service = RemoteService.running.value
        if (service != null) service.setMode(mode) else viewModelScope.launch { settings.setMode(mode) }
    }

    private fun stoppedState(mode: Mode) = RemoteState(
        wifi = TransportStatus.Unavailable(SERVICE_STOPPED),
        bluetooth = TransportStatus.Unavailable(SERVICE_STOPPED),
        mode = mode,
        tvPowerOn = null,
    )
}
