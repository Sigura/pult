package com.tvcontrol

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.view.KeyEvent
import com.tvcontrol.protocol.ConnectionState
import com.tvcontrol.protocol.KeyDirection
import com.tvcontrol.protocol.ProtocolException
import com.tvcontrol.protocol.ProtocolLogger
import com.tvcontrol.protocol.RemoteClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.cert.CertificateException
import java.security.cert.X509Certificate

private const val CONNECT_TIMEOUT_MS = 5_000
private val BACKOFF_MS = listOf(1_000L, 2_000L, 4_000L)
private const val RETRY_MS = 10_000L
private const val WOL_PORT = 9
private const val SEARCH_MS = 4_000L
private const val MAX_CANDIDATES = 5
private const val SEARCH_EVERY_FAILURES = 6

/** The current Wi-Fi network, null while there is none. Sockets bound to it never go over mobile data. */
fun wifiNetwork(context: Context, logger: ProtocolLogger = AppLog): Flow<Network?> = callbackFlow {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    // A TV LAN may have no internet; without this the request would ignore such networks.
    val request = NetworkRequest.Builder()
        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        .build()
    var current: Network? = null
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            logger.info("Wi-Fi network available")
            current = network
            trySend(network)
        }

        override fun onLost(network: Network) {
            if (network != current) return
            logger.info("Wi-Fi network lost")
            current = null
            trySend(null)
        }
    }
    trySend(null)
    connectivity.registerNetworkCallback(request, callback)
    awaitClose { connectivity.unregisterNetworkCallback(callback) }
}.distinctUntilChanged()

/** Six hex pairs separated by ':' or '-', or null. */
fun parseMac(text: String): ByteArray? {
    val parts = text.trim().split(':', '-')
    if (parts.size != 6 || parts.any { it.length != 2 }) return null
    return parts.map { it.toIntOrNull(16)?.toByte() ?: return null }.toByteArray()
}

/**
 * Android TV Remote protocol v2 to the current TV's [WifiEndpoint]; reconnects with backoff while wanted.
 * When the TV is not at its saved address, [onMoved] gets the address where mDNS and the pinned certificate found it.
 */
class WifiTransport(
    private val context: Context,
    private val onMoved: (old: WifiEndpoint, new: WifiEndpoint) -> Unit,
    private val logger: ProtocolLogger = AppLog,
) : Transport {
    override val kind = TransportKind.WIFI
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _status = MutableStateFlow<TransportStatus>(TransportStatus.Unavailable(NO_WIFI))
    override val status: StateFlow<TransportStatus> = _status.asStateFlow()

    private val network = wifiNetwork(context, logger).stateIn(scope, SharingStarted.Eagerly, null)
    private val endpoint = MutableStateFlow<WifiEndpoint?>(null)
    private val wanted = MutableStateFlow(false)
    private val retry = Channel<Unit>(Channel.CONFLATED)
    private var client: RemoteClient? = null

    init {
        scope.launch {
            combine(wanted, endpoint, network, ::Triple).collectLatest { (wanted, endpoint, network) ->
                when {
                    endpoint == null -> _status.value = TransportStatus.Unavailable("no TV paired over Wi-Fi")
                    network == null -> _status.value = TransportStatus.Unavailable(NO_WIFI)
                    !wanted -> _status.value = TransportStatus.Available
                    else -> keepConnected(endpoint, network)
                }
            }
        }
    }

    /** Changing the endpoint drops the old TV's connection and connects to the new one if wanted. */
    fun setEndpoint(value: WifiEndpoint?) {
        endpoint.value = value
    }

    override suspend fun connect() {
        if (!wanted.value) logger.info("Wi-Fi: connect requested")
        wanted.value = true
    }

    /** Cuts the current reconnect wait short. */
    fun retryNow() {
        retry.trySend(Unit)
    }

    override fun disconnect() {
        if (wanted.value) logger.info("Wi-Fi: disconnect requested")
        wanted.value = false
    }

    /** Ends the connection for good; the service calls it when it stops. */
    fun close() {
        disconnect()
        scope.cancel()
    }

    override fun sendKey(key: RemoteKey, direction: KeyDirection) {
        val client = readyClient() ?: return logger.error("Wi-Fi: not connected, dropped key $key")
        val code = if (key == RemoteKey.POWER && client.state.value.isOn == false) KeyEvent.KEYCODE_WAKEUP else key.keyCode
        client.sendKey(code, direction)
    }

    override fun sendText(text: String): String? {
        if (text.isEmpty()) return null
        val client = readyClient() ?: run {
            logger.error("Wi-Fi: not connected, dropped text")
            return "Not sent: Wi-Fi is not connected."
        }
        if (client.state.value.textFieldFocused) {
            client.sendText(text)
            return null
        }
        logger.info("Wi-Fi: no focused text field on the TV, sending letters, digits and space as key codes")
        val skipped = StringBuilder()
        for (c in text) {
            val lower = c.lowercaseChar()
            val code = when (lower) {
                in 'a'..'z' -> KeyEvent.KEYCODE_A + (lower - 'a')
                in '0'..'9' -> KeyEvent.KEYCODE_0 + (lower - '0')
                ' ' -> KeyEvent.KEYCODE_SPACE
                else -> null
            }
            if (code == null) skipped.append(c) else client.sendKey(code)
        }
        if (skipped.isEmpty()) return null
        logger.info("Wi-Fi: skipped ${skipped.length} characters that have no key code")
        return "Not sent: $skipped. Select a text field on the TV to send any character."
    }

    override fun movePointer(dx: Int, dy: Int) = logger.error(NO_POINTER)
    override fun click(right: Boolean) = logger.error(NO_POINTER)
    override fun scroll(steps: Int) = logger.error(NO_POINTER)

    fun sendWakeOnLan(mac: String) {
        val bytes = parseMac(mac) ?: return logger.error("Wake-on-LAN: '$mac' is not a MAC address")
        val network = network.value ?: return logger.error("Wake-on-LAN: Wi-Fi not connected")
        val packet = ByteArray(6) { 0xFF.toByte() } + ByteArray(16 * 6) { bytes[it % 6] }
        scope.launch(Dispatchers.IO) {
            try {
                DatagramSocket().use { socket ->
                    network.bindSocket(socket)
                    socket.broadcast = true
                    socket.send(DatagramPacket(packet, packet.size, InetAddress.getByName("255.255.255.255"), WOL_PORT))
                }
                logger.info("Wake-on-LAN packet sent to $mac")
            } catch (e: IOException) {
                logger.error("Wake-on-LAN failed", e)
            }
        }
    }

    private fun readyClient() = client?.takeIf { it.state.value.connection == ConnectionState.READY }

    private suspend fun keepConnected(saved: WifiEndpoint, network: Network) {
        var endpoint = saved
        val certificate = try {
            endpoint.x509()
        } catch (e: CertificateException) {
            logger.error("Wi-Fi: saved TV certificate is unreadable", e)
            _status.value = TransportStatus.Unavailable("saved TV certificate is unreadable; pair again")
            return
        }
        var failures = 0
        while (true) {
            _status.value = TransportStatus.Connecting
            val (wasReady, error) = connectOnce(endpoint, certificate, network)
            val mismatch = error is ProtocolException && error.reason == ProtocolException.Reason.SERVER_CERT_MISMATCH
            // A router may hand the TV a new address; another device may even take the old one (the mismatch).
            if (!wasReady && (mismatch || failures % SEARCH_EVERY_FAILURES == 1)) {
                val moved = findMoved(endpoint, certificate, network)
                if (moved != null) {
                    onMoved(endpoint, moved)
                    endpoint = moved
                    failures = 0
                    continue
                }
            }
            if (mismatch) {
                _status.value = TransportStatus.Unavailable("TV certificate changed; pair again on the TVs screen")
                return
            }
            if (wasReady) failures = 0
            val wait = BACKOFF_MS.getOrElse(failures) { RETRY_MS }
            failures++
            logger.info("Wi-Fi: reconnecting in ${wait / 1000} s")
            _status.value = TransportStatus.Unavailable("${error.message}; retrying in ${wait / 1000} s")
            retry.tryReceive()
            if (withTimeoutOrNull(wait) { retry.receive() } != null) logger.info("Wi-Fi: retrying now")
        }
    }

    /** Looks for the TV on the network by mDNS; a found device counts only if it presents the pinned certificate. */
    private suspend fun findMoved(endpoint: WifiEndpoint, certificate: X509Certificate, network: Network): WifiEndpoint? {
        logger.info("Wi-Fi: TV not reached at ${endpoint.host}, looking for it on the network")
        var found = emptyList<FoundTv>()
        withTimeoutOrNull(SEARCH_MS) { discoverTvs(context, logger).collect { found = it } }
        for (tv in found.filter { it.host != endpoint.host }.take(MAX_CANDIDATES)) {
            val candidate = endpoint.copy(host = tv.host, port = tv.port)
            if (probe(candidate, certificate, network)) {
                logger.info("Wi-Fi: TV moved from ${endpoint.host} to ${tv.host}, saved address updated")
                return candidate
            }
        }
        logger.info("Wi-Fi: TV not found at another address")
        return null
    }

    private suspend fun probe(endpoint: WifiEndpoint, certificate: X509Certificate, network: Network): Boolean = coroutineScope {
        val socket = Socket()
        val closer = launch {
            try {
                awaitCancellation()
            } finally {
                closeQuietly(socket)
            }
        }
        try {
            open(endpoint, certificate, network, socket).use { it.connect() }
            true
        } catch (e: IOException) {
            if (e !is ProtocolException) logger.info("Wi-Fi: ${endpoint.host}:${endpoint.port} is not the TV: ${e.message}")
            false
        } finally {
            closer.cancel()
        }
    }

    private suspend fun open(endpoint: WifiEndpoint, certificate: X509Certificate, network: Network, socket: Socket): RemoteClient {
        val identity = withContext(Dispatchers.IO) {
            network.bindSocket(socket)
            logger.info("Wi-Fi: connecting to ${endpoint.host}:${endpoint.port}")
            socket.connect(InetSocketAddress(network.getByName(endpoint.host), endpoint.port), CONNECT_TIMEOUT_MS)
            ClientKey.identity()
        }
        return RemoteClient(socket, endpoint.host, identity, certificate, logger, endpoint.port)
    }

    /** Runs one connection until it ends. Returns whether the TV got ready, and why it ended. */
    private suspend fun connectOnce(
        endpoint: WifiEndpoint,
        certificate: X509Certificate,
        network: Network,
    ): Pair<Boolean, IOException> = coroutineScope {
        val socket = Socket()
        // Blocking connect and TLS handshake ignore cancellation; closing the socket ends them at once.
        val closer = launch {
            try {
                awaitCancellation()
            } finally {
                closeQuietly(socket)
            }
        }
        var ready = false
        var remote: RemoteClient? = null
        try {
            remote = open(endpoint, certificate, network, socket).also { client = it }
            remote.connect()
            ready = true
            remote.state.takeWhile { it.connection != ConnectionState.CLOSED }.collect { state ->
                _status.value = TransportStatus.Connected(state.isOn, state.textFieldFocused, state.volume)
            }
            ready to (remote.state.value.error ?: ProtocolException(ProtocolException.Reason.CLOSED, "connection closed"))
        } catch (e: IOException) {
            if (e !is ProtocolException && isActive) logger.error("Wi-Fi: connecting to ${endpoint.host}:${endpoint.port} failed", e)
            ready to e
        } finally {
            client = null
            remote?.close()
            closer.cancel()
        }
    }

    private fun closeQuietly(socket: Socket) {
        try {
            socket.close()
        } catch (e: IOException) {
            logger.error("closing socket failed", e)
        }
    }

    private companion object {
        const val NO_WIFI = "Wi-Fi not connected"
        const val NO_POINTER = "Wi-Fi has no pointer; mouse mode needs Bluetooth"
    }
}
