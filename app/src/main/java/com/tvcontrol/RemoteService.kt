package com.tvcontrol

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.tvcontrol.protocol.KeyDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers

/** Owns the transports and publishes [RemoteState]. Stops itself after [IDLE_TIMEOUT_MS] without a key. */
class RemoteService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var settings: Settings

    private lateinit var wifi: WifiTransport

    private lateinit var bluetooth: BluetoothHidTransport
    private lateinit var transports: List<Transport>
    private var wakeMac = ""
    private var tvName: String? = null

    private val mode = MutableStateFlow(Mode.SIMPLE)
    lateinit var state: StateFlow<RemoteState>
        private set
    private var idleJob: Job? = null
    private var foreground = false
    // END_LONG goes where its START_LONG went, even if the mode changed in between.
    private val heldKeys = mutableMapOf<RemoteKey, Transport>()

    private val actionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val key = keyOf(intent) ?: return
            AppLog.info("notification action $key")
            sendKeyWhenConnected(key)
        }
    }

    override fun onCreate() {
        super.onCreate()
        AppLog.info("service started")
        settings = Settings(this)
        wifi = WifiTransport(this, onMoved = { old, new ->
            scope.launch {
                settings.tvs.first().firstOrNull { it.wifi == old }?.let { settings.saveTv(it.copy(wifi = new), makeCurrent = false) }
            }
        })
        bluetooth = BluetoothHidTransport(this)
        transports = listOf(wifi, bluetooth)
        state = combine(wifi.status, bluetooth.status, mode) { w, b, m ->
            RemoteState(w, b, m, tvPowerOn = listOf(w, b).firstNotNullOfOrNull { (it as? TransportStatus.Connected)?.tvPowerOn })
        }.stateIn(scope, SharingStarted.Eagerly, RemoteState(wifi.status.value, bluetooth.status.value, mode.value, null))
        scope.launch {
            settings.currentTv.collect { tv ->
                AppLog.info("current TV: ${tv?.name ?: "none"}")
                wifi.setEndpoint(tv?.wifi)
                bluetooth.setAddress(tv?.bluetoothAddress)
                wakeMac = tv?.wakeMac.orEmpty()
                tvName = tv?.name
            }
        }
        scope.launch {
            combine(settings.currentTv, state) { tv, s -> tv?.name to (servingStatus(s) is TransportStatus.Connected) }
                .distinctUntilChanged()
                .collect { (name, connected) -> RemoteWidget.show(this@RemoteService, name, connected) }
        }
        scope.launch {
            mode.value = settings.mode.first()
            connectForMode()
        }
        scope.launch { activityStarted.collect { resetIdleTimer() } }
        registerReceiver(actionReceiver, IntentFilter(ACTION_KEY), RECEIVER_NOT_EXPORTED)
        _running.value = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Only once: calling startForeground again would repost a notification the user swiped away.
        if (!foreground) {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            foreground = true
            // The HID app may only be registered while the service is in the foreground.
            bluetooth.start()
        }
        intent?.let(::keyOf)?.let { sendKeyWhenConnected(it) }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        _running.value = null
        unregisterReceiver(actionReceiver)
        RemoteWidget.show(this, tvName, connected = false)
        transports.forEach { it.disconnect() }
        wifi.close()
        bluetooth.close()
        scope.cancel()
        AppLog.info("service stopped")
        super.onDestroy()
    }

    fun sendKey(key: RemoteKey, direction: KeyDirection = KeyDirection.SHORT) {
        resetIdleTimer()
        if (key == RemoteKey.POWER && direction == KeyDirection.SHORT && state.value.tvPowerOn != true && wakeMac.isNotEmpty()) {
            wifi.sendWakeOnLan(wakeMac)
        }
        val held = if (direction == KeyDirection.END_LONG) heldKeys.remove(key) else null
        val transport = held ?: servingTransport() ?: run {
            AppLog.error("key $key dropped: no transport for mode ${mode.value.label}")
            return
        }
        if (direction == KeyDirection.START_LONG) heldKeys[key] = transport
        transport.sendKey(key, direction)
    }

    /** For keys from outside the remote screen: connects first if needed, then sends. */
    fun sendKeyWhenConnected(key: RemoteKey) {
        resetIdleTimer()
        if (servingStatus(state.value) is TransportStatus.Connected) return sendKey(key)
        AppLog.info("key $key waits for a connection")
        scope.launch {
            connectForMode()
            val connected = withTimeoutOrNull(CONNECT_WAIT_MS) {
                state.first { servingStatus(it) is TransportStatus.Connected }
            }
            if (connected == null) AppLog.error("not connected after ${CONNECT_WAIT_MS / 1000} s, trying key $key anyway")
            sendKey(key)
        }
    }

    fun refreshWidget() = RemoteWidget.show(this, tvName, servingStatus(state.value) is TransportStatus.Connected)

    /** After POST_NOTIFICATIONS is granted, so the notification shows without a restart. */
    fun showNotification() {
        if (foreground) getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
    }

    /** Returns what [Transport.sendText] says about characters it skipped. */
    fun sendText(text: String): String? {
        resetIdleTimer()
        val transport = servingTransport() ?: run {
            AppLog.error("text dropped: no transport for mode ${mode.value.label}")
            return null
        }
        AppLog.info("text, ${text.length} chars via ${transport.kind.label}")
        return transport.sendText(text)
    }

    fun movePointer(dx: Int, dy: Int) {
        resetIdleTimer()
        servingTransport()?.movePointer(dx, dy)
    }

    fun click(right: Boolean) {
        resetIdleTimer()
        val transport = servingTransport() ?: return AppLog.error("click dropped: no transport for mode ${mode.value.label}")
        transport.click(right)
    }

    fun scroll(steps: Int) {
        resetIdleTimer()
        servingTransport()?.scroll(steps)
    }

    /** Call after BLUETOOTH_CONNECT is granted, so the HID app registers without a restart. */
    fun refreshBluetooth() = bluetooth.start()

    /** The remote's Retry: connects the mode's transport now instead of after the backoff. */
    fun reconnect() {
        resetIdleTimer()
        AppLog.info("retry requested")
        wifi.retryNow()
        scope.launch { connectForMode() }
    }

    fun setMode(newMode: Mode) {
        if (newMode == mode.value) return
        AppLog.info("mode ${newMode.label}")
        mode.value = newMode
        scope.launch {
            settings.setMode(newMode)
            connectForMode()
        }
    }

    private fun servingTransport(): Transport? =
        when (val availability = enabledModes(state.value)[mode.value]) {
            is ModeAvailability.On -> transports.first { it.kind == availability.transport }
            else -> null
        }

    private fun servingStatus(state: RemoteState): TransportStatus? =
        when (val availability = enabledModes(state)[state.mode]) {
            is ModeAvailability.On -> if (availability.transport == TransportKind.WIFI) state.wifi else state.bluetooth
            else -> null
        }

    private suspend fun connectForMode() {
        // Wi-Fi stays wanted outside mouse mode even while Bluetooth serves, so it takes over once it is back.
        // Once asked to connect it reconnects by itself, through backoff and network changes.
        if (mode.value == Mode.MOUSE) wifi.disconnect() else wifi.connect()
        bluetooth.connect()
    }

    private fun resetIdleTimer() {
        idleJob?.cancel()
        if (activityStarted.value) return
        idleJob = scope.launch {
            delay(IDLE_TIMEOUT_MS)
            AppLog.info("no key for ${IDLE_TIMEOUT_MS / 60_000} minutes, stopping service")
            stopSelf()
        }
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.channel_connection), NotificationManager.IMPORTANCE_LOW)
        channel.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        manager.createNotificationChannel(channel)
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_remote)
            .setContentTitle(getString(R.string.app_name))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(MainActivity.pendingIntent(this))
            .addAction(keyAction(RemoteKey.OK, R.drawable.ic_ok, R.string.key_ok))
            .addAction(keyAction(RemoteKey.BACK, R.drawable.ic_back, R.string.key_back))
            .addAction(keyAction(RemoteKey.POWER, R.drawable.ic_power, R.string.key_power))
            .build()
    }

    private fun keyAction(key: RemoteKey, icon: Int, title: Int): Notification.Action {
        val intent = Intent(ACTION_KEY).setPackage(packageName).putExtra(EXTRA_KEY, key.name)
        val pending = PendingIntent.getBroadcast(this, key.ordinal, intent, PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(Icon.createWithResource(this, icon), getString(title), pending).build()
    }

    companion object {
        private const val IDLE_TIMEOUT_MS = 5 * 60_000L
        private const val NOTIFICATION_ID = 1
        private const val CHANNEL_ID = "connection"
        const val EXTRA_KEY = "key"
        private const val ACTION_KEY = "com.tvcontrol.action.KEY"
        private const val CONNECT_WAIT_MS = 10_000L

        fun keyOf(intent: Intent): RemoteKey? =
            intent.getStringExtra(EXTRA_KEY)?.let { name -> RemoteKey.entries.firstOrNull { it.name == name } }

        private val _running = MutableStateFlow<RemoteService?>(null)

        // While MainActivity is started the idle timer is off; it starts over on onStop.
        private val activityStarted = MutableStateFlow(false)

        fun setActivityStarted(started: Boolean) {
            activityStarted.value = started
        }

        /** The running service, or null. Main thread only. */
        val running: StateFlow<RemoteService?> = _running.asStateFlow()

        /** Starts the service if needed; [key], if given, is sent once it is connected. */
        fun start(context: Context, key: RemoteKey? = null) {
            running.value?.let { service ->
                key?.let(service::sendKeyWhenConnected)
                return
            }
            val intent = Intent(context, RemoteService::class.java)
            if (key != null) intent.putExtra(EXTRA_KEY, key.name)
            context.startForegroundService(intent)
        }
    }
}
