package com.tvcontrol

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.tvcontrol.protocol.KeyDirection
import com.tvcontrol.protocol.VolumeInfo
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlin.math.absoluteValue

/** Owns the transports and publishes [RemoteState]. Stops itself after [IDLE_TIMEOUT_MS] without a key. */
class RemoteService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var settings: Settings

    private lateinit var wifi: WifiTransport

    private lateinit var bluetooth: BluetoothHidTransport
    private lateinit var transports: List<Transport>
    private var wakeMac = ""
    private var tvName: String? = null
    private lateinit var session: MediaSession
    private var volumeProvider: VolumeProvider? = null

    private val mode = MutableStateFlow(Mode.SIMPLE)
    lateinit var state: StateFlow<RemoteState>
        private set
    private var idleJob: Job? = null
    private var foreground = false
    // END_LONG goes where its START_LONG went, even if the mode changed in between.
    private val heldKeys = mutableMapOf<RemoteKey, Transport>()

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
        session = mediaSession()
        transports = listOf(wifi, bluetooth)
        state = combine(wifi.status, bluetooth.status, mode) { w, b, m ->
            RemoteState(w, b, m, tvPowerOn = listOf(w, b).firstNotNullOfOrNull { (it as? TransportStatus.Connected)?.tvPowerOn })
        }.stateIn(scope, SharingStarted.Eagerly, RemoteState(wifi.status.value, bluetooth.status.value, mode.value, null))
        scope.launch {
            settings.currentTv.collect { tv ->
                AppLog.info("current TV: ${tv?.name ?: "none"}")
                wifi.setEndpoint(tv?.wifi)
                bluetooth.setAddress(tv?.bluetoothAddress)
                bluetooth.keyboardLayout = tv?.keyboardLayout ?: KeyboardLayout.US
                wakeMac = tv?.wakeMac.orEmpty()
                tvName = tv?.name
                session.setMetadata(
                    MediaMetadata.Builder()
                        .putString(MediaMetadata.METADATA_KEY_TITLE, tv?.name ?: getString(R.string.widget_no_tv))
                        .putString(MediaMetadata.METADATA_KEY_ARTIST, getString(R.string.app_name))
                        .build(),
                )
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
        scope.launch {
            state.map { (servingStatus(it) as? TransportStatus.Connected)?.volume }.distinctUntilChanged().collect(::setVolume)
        }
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
        RemoteWidget.show(this, tvName, connected = false)
        session.release()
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
        val transport = textTransport(state.value)?.let { kind -> transports.first { it.kind == kind } } ?: run {
            AppLog.error("text dropped: no transport for text in mode ${mode.value.label}")
            return "Not sent: no connection takes text in ${mode.value.label} mode."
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
        // Wi-Fi stays wanted in every mode, also while Bluetooth serves: a text field the TV opens in mouse
        // mode is only reported over Wi-Fi, and text other than US keyboard characters only goes over Wi-Fi.
        // Once asked to connect it reconnects by itself, through backoff and network changes.
        wifi.connect()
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

    /**
     * Remote playback, so the volume keys reach the TV with the screen off, locked or in another app.
     * It stays STATE_PLAYING: a paused session no longer gets the volume keys, so play and pause both toggle.
     */
    private fun mediaSession(): MediaSession {
        val media = MediaSession(this, "remote")
        media.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = mediaKey(RemoteKey.PLAY_PAUSE)
            override fun onPause() = mediaKey(RemoteKey.PLAY_PAUSE)
            override fun onRewind() = mediaKey(RemoteKey.REWIND)
            override fun onFastForward() = mediaKey(RemoteKey.FAST_FORWARD)
            override fun onCustomAction(action: String, extras: Bundle?) {
                RemoteKey.entries.firstOrNull { it.name == action }?.let(::mediaKey)
            }
        })
        media.setPlaybackState(
            PlaybackState.Builder()
                .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                // Previous and next are custom actions, not ACTION_SKIP_*: the Android 13+ media player would put
                // those in slots 2 and 3, and the owner wants Back, Previous, OK, Next after play/pause, in that order.
                .setActions(
                    PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_REWIND or PlaybackState.ACTION_FAST_FORWARD,
                )
                .addCustomAction(customAction(RemoteKey.BACK, R.string.key_back, R.drawable.ic_back))
                .addCustomAction(customAction(RemoteKey.PREVIOUS, R.string.key_previous, R.drawable.ic_previous))
                .addCustomAction(customAction(RemoteKey.OK, R.string.key_ok, R.drawable.ic_ok))
                .addCustomAction(customAction(RemoteKey.NEXT, R.string.key_next, R.drawable.ic_next))
                .build(),
        )
        media.setPlaybackToRemote(volumeProvider(null).also { volumeProvider = it })
        media.isActive = true
        return media
    }

    private fun customAction(key: RemoteKey, title: Int, icon: Int) =
        PlaybackState.CustomAction.Builder(key.name, getString(title), icon).build()

    private fun mediaKey(key: RemoteKey) {
        AppLog.info("media key $key")
        sendKeyWhenConnected(key)
    }

    /** Absolute with the TV's level over Wi-Fi, relative otherwise. A new type or maximum needs a new provider. */
    private fun setVolume(volume: VolumeInfo?) {
        val max = volume?.max?.takeIf { it > 0 }
        val current = volumeProvider
        val absolute = current?.volumeControl == VolumeProvider.VOLUME_CONTROL_ABSOLUTE
        if (current != null && absolute == (max != null) && (max == null || current.maxVolume == max)) {
            if (max != null) current.currentVolume = volume.level.coerceIn(0, max)
            return
        }
        val provider = volumeProvider(volume)
        volumeProvider = provider
        session.setPlaybackToRemote(provider)
    }

    private fun volumeProvider(volume: VolumeInfo?): VolumeProvider {
        val max = volume?.max?.takeIf { it > 0 }
        val type = if (max != null) VolumeProvider.VOLUME_CONTROL_ABSOLUTE else VolumeProvider.VOLUME_CONTROL_RELATIVE
        val level = if (max != null) volume.level.coerceIn(0, max) else RELATIVE_MAX / 2
        return object : VolumeProvider(type, max ?: RELATIVE_MAX, level) {
            override fun onAdjustVolume(direction: Int) {
                when (direction) {
                    AudioManager.ADJUST_RAISE -> mediaKey(RemoteKey.VOLUME_UP)
                    AudioManager.ADJUST_LOWER -> mediaKey(RemoteKey.VOLUME_DOWN)
                }
            }

            // The protocol has no "set level": a slider drag becomes that many up or down presses.
            // currentVolume moves at once, so the next drag step counts from here, not from the TV's last report.
            override fun onSetVolumeTo(volume: Int) {
                val steps = volume - currentVolume
                currentVolume = volume
                repeat(steps.absoluteValue) { mediaKey(if (steps > 0) RemoteKey.VOLUME_UP else RemoteKey.VOLUME_DOWN) }
            }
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
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken))
            .build()
    }

    companion object {
        private const val IDLE_TIMEOUT_MS = 5 * 60_000L
        private const val NOTIFICATION_ID = 1
        private const val CHANNEL_ID = "connection"
        const val EXTRA_KEY = "key"
        private const val CONNECT_WAIT_MS = 10_000L
        // Any range works while the TV reports no level; the system only sends up and down.
        private const val RELATIVE_MAX = 100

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
