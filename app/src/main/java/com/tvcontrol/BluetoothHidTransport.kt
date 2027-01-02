package com.tvcontrol

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import com.tvcontrol.protocol.KeyDirection
import com.tvcontrol.protocol.ProtocolLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val RETRY_MS = 10_000L
private const val TYPING_GAP_MS = 10L

fun bluetoothStateName(state: Int) = when (state) {
    BluetoothProfile.STATE_DISCONNECTED -> "disconnected"
    BluetoothProfile.STATE_CONNECTING -> "connecting"
    BluetoothProfile.STATE_CONNECTED -> "connected"
    BluetoothProfile.STATE_DISCONNECTING -> "disconnecting"
    else -> "state $state"
}

/**
 * The phone as a Bluetooth HID keyboard, mouse and media remote for the current TV's address.
 * The HID app is registered between [start] and [close], which the service calls while it is in
 * the foreground. While registered it keeps the current TV connected, so mouse mode can be offered.
 */
class BluetoothHidTransport(private val context: Context, private val logger: ProtocolLogger = AppLog) : Transport {
    override val kind = TransportKind.BLUETOOTH
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val _status = MutableStateFlow<TransportStatus>(TransportStatus.Unavailable(NOT_CONNECTED))
    override val status: StateFlow<TransportStatus> = _status.asStateFlow()

    // Every callback and receiver runs on the main thread, so this state needs no lock.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val typing = Mutex()
    private var started = false
    private var proxyRequested = false
    private var hid: BluetoothHidDevice? = null
    private var registering = false
    private var registered = false
    private var address: String? = null
    private var retryJob: Job? = null
    private var waitReason: String? = null

    /** The layout the current TV applies to this keyboard; typed text is turned into keys for it. */
    var keyboardLayout = KeyboardLayout.US

    private val sdp = BluetoothHidDeviceAppSdpSettings(
        "TV Control",
        "Phone remote: keyboard, mouse, media keys",
        "TV Control",
        BluetoothHidDevice.SUBCLASS1_COMBO,
        HidDescriptor.BYTES,
    )

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    logger.info("Bluetooth adapter ${adapterStateName(state)}")
                    if (state == BluetoothAdapter.STATE_ON) ensureRegistered()
                    if (state == BluetoothAdapter.STATE_OFF) registered = false
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> connectTarget()
            }
            update()
        }
    }

    private val proxyListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            logger.info("Bluetooth: HID device profile ready")
            proxyRequested = false
            hid = proxy as BluetoothHidDevice
            ensureRegistered()
            update()
        }

        override fun onServiceDisconnected(profile: Int) {
            logger.info("Bluetooth: HID device profile gone")
            hid = null
            registered = false
            registering = false
            update()
        }
    }

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            logger.info("HID onAppStatusChanged: registered $registered, plugged device ${pluggedDevice?.address ?: "none"}")
            this@BluetoothHidTransport.registered = registered
            registering = false
            if (registered) connectTarget()
            update()
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            logger.info("HID onConnectionStateChanged: ${device.address} ${bluetoothStateName(state)}")
            if (device.address == address && state == BluetoothProfile.STATE_DISCONNECTED) scheduleRetry()
            update()
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            logger.info("HID onGetReport: type $type, id $id, buffer $bufferSize")
            val size = when (id.toInt()) {
                HidDescriptor.KEYBOARD_ID -> HidDescriptor.KEYBOARD_SIZE
                HidDescriptor.MOUSE_ID -> HidDescriptor.MOUSE_SIZE
                HidDescriptor.CONSUMER_ID -> HidDescriptor.CONSUMER_SIZE
                else -> 0
            }
            replyReport(device, type, id, ByteArray(size))
        }

        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) {
            logger.info("HID onSetReport: type $type, id $id, ${data.size} bytes")
            reportSuccess(device)
        }

        override fun onSetProtocol(device: BluetoothDevice, protocol: Byte) = logger.info("HID onSetProtocol: $protocol")

        override fun onInterruptData(device: BluetoothDevice, reportId: Byte, data: ByteArray) =
            logger.info("HID onInterruptData: report $reportId, ${data.size} bytes")

        override fun onVirtualCableUnplug(device: BluetoothDevice) = logger.info("HID onVirtualCableUnplug: ${device.address}")
    }

    /** Registers the HID app, or retries a step that waited for the permission. Call while in the foreground. */
    fun start() {
        if (!started) {
            started = true
            val filter = IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
                addAction(BluetoothHidDevice.ACTION_CONNECTION_STATE_CHANGED)
            }
            // Bond and HID connection broadcasts come from the Bluetooth app (its own UID, not the system's),
            // which Android does not deliver to a non-exported receiver. Each one only triggers a re-read.
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        }
        ensureRegistered()
        update()
    }

    /** Unregisters the HID app, which drops the connection. */
    fun close() {
        scope.cancel()
        if (started) context.unregisterReceiver(receiver)
        started = false
        val hid = hid ?: return
        if (registered || registering) unregister(hid)
        adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid)
        this.hid = null
        registered = false
        registering = false
    }

    /** The current TV's Bluetooth address; a different host is disconnected. */
    fun setAddress(value: String?) {
        if (value == address) return
        address = value
        logger.info("Bluetooth: current TV address ${value ?: "none"}")
        connectTarget()
        update()
    }

    override suspend fun connect() = connectTarget()

    /** Does nothing: the connection stays up while the HID app is registered, so mouse mode stays available. */
    override fun disconnect() = Unit

    override fun sendKey(key: RemoteKey, direction: KeyDirection) {
        val device = connectedTarget() ?: return logger.error("Bluetooth: not connected, dropped key $key")
        val (id, press, release) = when (val usage = key.hidUsage()) {
            is HidUsage.Keyboard -> Triple(HidDescriptor.KEYBOARD_ID, keyboardReport(0, usage.usage), keyboardReport(0, 0))
            is HidUsage.Consumer -> Triple(HidDescriptor.CONSUMER_ID, consumerReport(usage.usage), consumerReport(0))
            null -> return logger.error("Bluetooth: $key has no Bluetooth equivalent; it needs Wi-Fi")
        }
        // Same gap and queue as typing, so a quick series of keys keeps its order and every report.
        scope.launch {
            typing.withLock {
                if (direction != KeyDirection.END_LONG) {
                    sendReport(device, id, press)
                    delay(TYPING_GAP_MS)
                }
                if (direction != KeyDirection.START_LONG) {
                    sendReport(device, id, release)
                    delay(TYPING_GAP_MS)
                }
            }
        }
    }

    override fun sendText(text: String): String? {
        val device = connectedTarget() ?: run {
            logger.error("Bluetooth: not connected, dropped text")
            return "Not sent: Bluetooth is not connected."
        }
        val layout = keyboardLayout
        val skipped = text.filter { layout.keyFor(it) == null }
        scope.launch {
            // Reports sent in a burst can be dropped; a short gap keeps each press and release.
            typing.withLock {
                for (c in text) {
                    val (usage, modifiers) = layout.keyFor(c) ?: continue
                    sendReport(device, HidDescriptor.KEYBOARD_ID, keyboardReport(modifiers, usage))
                    delay(TYPING_GAP_MS)
                    sendReport(device, HidDescriptor.KEYBOARD_ID, keyboardReport(0, 0))
                    delay(TYPING_GAP_MS)
                }
            }
        }
        if (skipped.isEmpty()) return null
        logger.info("Bluetooth: skipped ${skipped.length} characters with no ${layout.label} key")
        return when (layout) {
            KeyboardLayout.US -> "Not sent: $skipped. Bluetooth types only what a US keyboard has; " +
                "for Cyrillic, set this TV's Bluetooth keyboard to Russian, or use Wi-Fi."
            KeyboardLayout.RUSSIAN -> "Not sent: $skipped. The Russian Bluetooth keyboard has no key for it; other letters need Wi-Fi."
        }
    }

    override fun movePointer(dx: Int, dy: Int) {
        val device = connectedTarget() ?: return
        var x = dx
        var y = dy
        while (x != 0 || y != 0) {
            val stepX = x.coerceIn(-127, 127)
            val stepY = y.coerceIn(-127, 127)
            sendReport(device, HidDescriptor.MOUSE_ID, mouseReport(0, stepX, stepY, 0))
            x -= stepX
            y -= stepY
        }
    }

    override fun click(right: Boolean) {
        val device = connectedTarget() ?: return logger.error("Bluetooth: not connected, dropped click")
        scope.launch {
            typing.withLock {
                sendReport(device, HidDescriptor.MOUSE_ID, mouseReport(if (right) 0x02 else 0x01, 0, 0, 0))
                delay(TYPING_GAP_MS)
                sendReport(device, HidDescriptor.MOUSE_ID, mouseReport(0, 0, 0, 0))
                delay(TYPING_GAP_MS)
            }
        }
    }

    override fun scroll(steps: Int) {
        val device = connectedTarget() ?: return
        var left = steps
        while (left != 0) {
            val step = left.coerceIn(-127, 127)
            sendReport(device, HidDescriptor.MOUSE_ID, mouseReport(0, 0, 0, step))
            left -= step
        }
    }

    private fun ensureRegistered() {
        val adapter = adapter ?: return
        if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return
        if (!started || !adapter.isEnabled) return
        val hid = hid
        if (hid == null) {
            if (!proxyRequested) {
                proxyRequested = adapter.getProfileProxy(context, proxyListener, BluetoothProfile.HID_DEVICE)
                if (!proxyRequested) logger.error("Bluetooth: HID device profile not available on this phone")
            }
            return
        }
        if (registered || registering) return
        logger.info("Bluetooth: registering HID app")
        registering = hid.registerApp(sdp, null, null, context.mainExecutor, callback)
        if (!registering) logger.error("Bluetooth: registerApp returned false")
    }

    private fun unregister(hid: BluetoothHidDevice) {
        if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return
        logger.info("Bluetooth: unregistering HID app")
        if (!hid.unregisterApp()) logger.error("Bluetooth: unregisterApp returned false")
    }

    private fun connectTarget() {
        retryJob?.cancel()
        val adapter = adapter ?: return
        val address = address ?: return
        val hid = hid?.takeIf { registered } ?: return waitFor("HID app not registered yet")
        if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            return waitFor("Bluetooth permission missing")
        }
        val device = adapter.getRemoteDevice(address)
        if (device.bondState != BluetoothDevice.BOND_BONDED) return waitFor("TV $address not paired in Bluetooth settings")
        waitReason = null
        hid.connectedDevices.filter { it.address != address }.forEach {
            logger.info("Bluetooth: disconnecting ${it.address}, not the current TV")
            hid.disconnect(it)
        }
        val state = hid.getConnectionState(device)
        if (state == BluetoothProfile.STATE_CONNECTED || state == BluetoothProfile.STATE_CONNECTING) return
        logger.info("Bluetooth: connecting to $address")
        if (!hid.connect(device)) {
            logger.error("Bluetooth: connect returned false")
            scheduleRetry()
        }
    }

    /** Logs why [connectTarget] did nothing, once until the reason changes. */
    private fun waitFor(reason: String) {
        if (reason == waitReason) return
        waitReason = reason
        logger.info("Bluetooth: not connecting: $reason")
    }

    private fun scheduleRetry() {
        retryJob?.cancel()
        if (!registered || address == null) return
        retryJob = scope.launch {
            delay(RETRY_MS)
            connectTarget()
        }
    }

    private fun connectedTarget(): BluetoothDevice? {
        val hid = hid?.takeIf { registered } ?: return null
        val address = address ?: return null
        if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return null
        return hid.connectedDevices.firstOrNull { it.address == address }
    }

    private fun sendReport(device: BluetoothDevice, id: Int, data: ByteArray) {
        val hid = hid ?: return
        if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return
        if (!hid.sendReport(device, id, data)) logger.error("HID sendReport returned false: report $id")
    }

    private fun replyReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) {
        val hid = hid ?: return
        if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return
        if (!hid.replyReport(device, type, id, data)) logger.error("HID replyReport returned false: report $id")
    }

    private fun reportSuccess(device: BluetoothDevice) {
        val hid = hid ?: return
        if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return
        if (!hid.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)) logger.error("HID reportError returned false")
    }

    private fun update() {
        _status.value = currentStatus()
    }

    private fun currentStatus(): TransportStatus {
        val adapter = adapter ?: return TransportStatus.Unavailable("this phone has no Bluetooth")
        if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            return TransportStatus.Unavailable("Bluetooth permission needed")
        }
        if (!adapter.isEnabled) return TransportStatus.Unavailable(BLUETOOTH_OFF)
        val address = address ?: return TransportStatus.Unavailable(NOT_PAIRED)
        val device = adapter.getRemoteDevice(address)
        if (device.bondState != BluetoothDevice.BOND_BONDED) return TransportStatus.Unavailable(NOT_PAIRED)
        val hid = hid?.takeIf { registered } ?: return TransportStatus.Unavailable(NOT_CONNECTED)
        return when (hid.getConnectionState(device)) {
            BluetoothProfile.STATE_CONNECTED -> TransportStatus.Connected()
            BluetoothProfile.STATE_CONNECTING -> TransportStatus.Connecting
            else -> TransportStatus.Unavailable(NOT_CONNECTED)
        }
    }

    private companion object {
        const val NOT_PAIRED = "TV not paired"
        const val NOT_CONNECTED = "TV not connected"
    }
}

private fun adapterStateName(state: Int) = when (state) {
    BluetoothAdapter.STATE_OFF -> "off"
    BluetoothAdapter.STATE_TURNING_ON -> "turning on"
    BluetoothAdapter.STATE_ON -> "on"
    BluetoothAdapter.STATE_TURNING_OFF -> "turning off"
    else -> "state $state"
}

private fun keyboardReport(modifiers: Int, usage: Int) = byteArrayOf(modifiers.toByte(), 0, usage.toByte(), 0, 0, 0, 0, 0)

private fun mouseReport(buttons: Int, dx: Int, dy: Int, wheel: Int) =
    byteArrayOf(buttons.toByte(), dx.toByte(), dy.toByte(), wheel.toByte())

private fun consumerReport(usage: Int) = byteArrayOf((usage and 0xFF).toByte(), (usage shr 8 and 0xFF).toByte())
