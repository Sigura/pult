package com.tvcontrol

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tvcontrol.protocol.CONTROL_PORT
import com.tvcontrol.protocol.PAIRING_PORT
import com.tvcontrol.protocol.PairingClient
import com.tvcontrol.protocol.ProtocolException
import com.tvcontrol.protocol.ProtocolLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.security.cert.CertificateEncodingException
import java.util.UUID

private const val SERVICE_TYPE = "_androidtvremote2._tcp"
private const val CONNECT_TIMEOUT_MS = 5_000
private const val WIFI_WAIT_MS = 2_000L

data class FoundTv(val name: String, val host: String, val port: Int)

/** TVs that announce the remote service over mDNS. Discovery runs while the flow is collected. */
fun discoverTvs(context: Context, logger: ProtocolLogger = AppLog): Flow<List<FoundTv>> = callbackFlow {
    val nsd = context.getSystemService(NsdManager::class.java)
    val executor = context.mainExecutor
    // Touched only on the main thread: every callback runs on the main executor.
    val found = mutableMapOf<String, FoundTv>()
    val resolvers = mutableMapOf<String, NsdManager.ServiceInfoCallback>()
    var discovering = true

    fun publish() {
        trySend(found.values.sortedBy { it.name })
    }

    fun forget(name: String) {
        resolvers.remove(name)?.let { nsd.unregisterServiceInfoCallback(it) }
        if (found.remove(name) != null) publish()
    }

    val listener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) = logger.info("mDNS: looking for $serviceType")
        override fun onDiscoveryStopped(serviceType: String) = logger.info("mDNS: stopped")
        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
            discovering = false
            logger.error("mDNS: discovery failed to start, error $errorCode")
        }
        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = logger.error("mDNS: stop failed, error $errorCode")

        override fun onServiceFound(info: NsdServiceInfo) {
            val name = info.serviceName
            if (name in resolvers) return
            logger.info("mDNS: found $name")
            val callback = object : NsdManager.ServiceInfoCallback {
                override fun onServiceUpdated(info: NsdServiceInfo) {
                    val address = info.hostAddresses.firstOrNull { it is Inet4Address } ?: info.hostAddresses.firstOrNull() ?: return
                    val tv = FoundTv(name, address.hostAddress ?: return, info.port)
                    if (found[name] == tv) return
                    logger.info("mDNS: $name is at ${tv.host}:${tv.port}")
                    found[name] = tv
                    publish()
                }

                override fun onServiceLost() = logger.info("mDNS: $name gone")
                override fun onServiceInfoCallbackUnregistered() = Unit
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                    logger.error("mDNS: resolving $name failed, error $errorCode")
                    resolvers.remove(name)
                }
            }
            resolvers[name] = callback
            nsd.registerServiceInfoCallback(info, executor, callback)
        }

        override fun onServiceLost(info: NsdServiceInfo) {
            logger.info("mDNS: lost ${info.serviceName}")
            forget(info.serviceName)
        }
    }
    nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
    awaitClose {
        executor.execute {
            resolvers.values.forEach { nsd.unregisterServiceInfoCallback(it) }
            resolvers.clear()
            if (discovering) nsd.stopServiceDiscovery(listener)
        }
    }
}

data class BondedDevice(val name: String, val address: String)

/** Devices bonded with the phone, refreshed on bond and adapter changes and on [refresh]. Empty without BLUETOOTH_CONNECT. */
fun bondedDevices(context: Context, refresh: Flow<Unit>): Flow<List<BondedDevice>> = callbackFlow {
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            trySend(readBonded(context))
        }
    }
    val filter = IntentFilter().apply {
        addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
    }
    // Bond broadcasts come from the Bluetooth app, which Android does not deliver to a non-exported receiver.
    context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
    launch { refresh.collect { trySend(readBonded(context)) } }
    trySend(readBonded(context))
    awaitClose { context.unregisterReceiver(receiver) }
}

private fun readBonded(context: Context): List<BondedDevice> {
    if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return emptyList()
    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
    return adapter.bondedDevices.orEmpty().map { BondedDevice(it.name ?: it.address, it.address) }
}

/** [replaceId] is the saved TV whose Wi-Fi endpoint the pairing replaces, or null for a new TV. */
data class PairTarget(val name: String, val host: String, val port: Int, val replaceId: String?)

sealed interface PairingStep {
    data object Connecting : PairingStep
    data class EnterCode(val error: String?) : PairingStep
    data object Checking : PairingStep
    data class Failed(val message: String) : PairingStep
    data class Done(val tv: SavedTv) : PairingStep
}

data class Pairing(val target: PairTarget, val step: PairingStep)

/** A Bluetooth-only [tv] that mDNS also sees on Wi-Fi as [found]. */
data class WifiOffer(val tv: SavedTv, val found: FoundTv)

/** Case-insensitive equality: enough to link the two connections of one TV, which shows the same name on both. */
private fun sameName(a: String, b: String) = a.trim().equals(b.trim(), ignoreCase = true)

/** 0 for the same name, 1 when one contains the other, then 2 plus the edit distance. */
fun nameDistance(a: String, b: String): Int {
    val x = a.lowercase()
    val y = b.lowercase()
    if (x == y) return 0
    if (x in y || y in x) return 1
    var previous = IntArray(y.length + 1) { it }
    for (i in 1..x.length) {
        val row = IntArray(y.length + 1)
        row[0] = i
        for (j in 1..y.length) {
            val cost = if (x[i - 1] == y[j - 1]) 0 else 1
            row[j] = minOf(row[j - 1] + 1, previous[j] + 1, previous[j - 1] + cost)
        }
        previous = row
    }
    return 2 + previous[y.length]
}

class TvsViewModel(application: Application) : AndroidViewModel(application) {
    private val settings = Settings(application)
    val saved: StateFlow<List<SavedTv>> = settings.tvs.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val current: StateFlow<SavedTv?> = settings.currentTv.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Collected only by the TVs screen, so discovery stops as soon as it leaves. */
    val found: StateFlow<List<FoundTv>> = discoverTvs(application).stateIn(viewModelScope, SharingStarted.WhileSubscribed(0), emptyList())

    private val bluetoothRefresh = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Collected only by the TVs screen. */
    val bonded: StateFlow<List<BondedDevice>> =
        bondedDevices(application, bluetoothRefresh).stateIn(viewModelScope, SharingStarted.WhileSubscribed(0), emptyList())

    private val network = wifiNetwork(application).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val onWifi: StateFlow<Boolean> = network.map { it != null }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _wifiOffer = MutableStateFlow<WifiOffer?>(null)
    val wifiOffer: StateFlow<WifiOffer?> = _wifiOffer.asStateFlow()

    private val _pairing = MutableStateFlow<Pairing?>(null)
    val pairing: StateFlow<Pairing?> = _pairing.asStateFlow()
    private var socket: Socket? = null
    private var client: PairingClient? = null
    private var job: Job? = null

    fun pairFound(tv: FoundTv) {
        val existing = saved.value.firstOrNull { it.wifi?.host == tv.host }
            ?: saved.value.firstOrNull { it.wifi == null && sameName(it.name, tv.name) }
        startPairing(PairTarget(tv.name, tv.host, tv.port, existing?.id))
    }

    fun pairAgain(tv: SavedTv) {
        val wifi = tv.wifi ?: return
        startPairing(PairTarget(tv.name, wifi.host, wifi.port, tv.id))
    }

    fun pairAddress(host: String) {
        val trimmed = host.trim()
        if (trimmed.isEmpty()) return
        startPairing(PairTarget(trimmed, trimmed, CONTROL_PORT, saved.value.firstOrNull { it.wifi?.host == trimmed }?.id))
    }

    fun retryPairing() {
        _pairing.value?.let { startPairing(it.target) }
    }

    fun submitCode(code: String) {
        val pairing = _pairing.value ?: return
        val client = client ?: return
        setStep(PairingStep.Checking)
        job = viewModelScope.launch {
            try {
                val certificate = client.finish(code)
                val target = pairing.target
                val endpoint = WifiEndpoint.of(target.host, target.port, certificate)
                val existing = saved.value.firstOrNull { it.id == target.replaceId }
                val paired = existing?.copy(wifi = endpoint) ?: SavedTv(UUID.randomUUID().toString(), target.name, endpoint, null)
                val device = if (paired.bluetoothAddress == null) bluetoothMatch(paired) else null
                val tv = device?.let { paired.copy(bluetoothAddress = it.address) } ?: paired
                settings.saveTv(tv, makeCurrent = true)
                AppLog.info("paired with ${tv.name}, saved as current TV")
                device?.let { AppLog.info("Bluetooth for ${tv.name}: ${it.name} (${it.address}), same name") }
                closeConnection()
                setStep(PairingStep.Done(tv))
            } catch (e: ProtocolException) {
                when (e.reason) {
                    ProtocolException.Reason.CODE_MISMATCH, ProtocolException.Reason.BAD_CODE_FORMAT ->
                        setStep(PairingStep.EnterCode("That code does not match the TV. Check it and type it again."))
                    ProtocolException.Reason.TV_REJECTED -> {
                        AppLog.info("TV rejected the code, starting pairing again")
                        closeConnection()
                        open(pairing.target, notice = "The TV rejected the code. Type the new code it shows.")
                    }
                    else -> fail(e)
                }
            } catch (e: IOException) {
                AppLog.error("pairing: saving ${pairing.target.name} failed", e)
                closeConnection()
                setStep(PairingStep.Failed("Paired, but saving the TV failed: ${e.message}"))
            } catch (e: CertificateEncodingException) {
                AppLog.error("pairing: TV certificate could not be encoded for saving", e)
                closeConnection()
                setStep(PairingStep.Failed("The TV's certificate could not be saved. Try pairing again."))
            }
        }
    }

    fun cancelPairing() {
        job?.cancel()
        closeConnection()
        _pairing.value = null
    }

    fun refreshBluetooth() {
        bluetoothRefresh.tryEmit(Unit)
    }

    /**
     * Saves [device] on [tv]. With [tv] null it goes on the saved Wi-Fi TV of the same name, or else becomes a new
     * Bluetooth-only TV, and [wifiOffer] is set when that TV is also on the network.
     */
    fun setBluetooth(tv: SavedTv?, device: BondedDevice) = viewModelScope.launch {
        val sameWifiTv = saved.value.firstOrNull { it.bluetoothAddress == null && it.wifi != null && sameName(it.name, device.name) }
        if (tv == null && sameWifiTv != null) {
            AppLog.info("Bluetooth for ${sameWifiTv.name}: ${device.name} (${device.address}), same name")
            settings.saveTv(sameWifiTv.copy(bluetoothAddress = device.address), makeCurrent = true)
        } else if (tv == null) {
            AppLog.info("saving Bluetooth-only TV ${device.name} (${device.address})")
            val added = SavedTv(UUID.randomUUID().toString(), device.name, null, device.address)
            settings.saveTv(added, makeCurrent = true)
            val onNetwork = found.value.filter { f -> sameName(f.name, added.name) && saved.value.none { it.wifi?.host == f.host } }
            onNetwork.singleOrNull()?.let {
                AppLog.info("${added.name} is also on Wi-Fi at ${it.host}, offering to pair")
                _wifiOffer.value = WifiOffer(added, it)
            }
        } else {
            AppLog.info("Bluetooth for ${tv.name}: ${device.name} (${device.address})")
            settings.saveTv(tv.copy(bluetoothAddress = device.address), makeCurrent = false)
        }
    }

    fun acceptWifiOffer() {
        val offer = _wifiOffer.value ?: return
        _wifiOffer.value = null
        startPairing(PairTarget(offer.tv.name, offer.found.host, offer.found.port, offer.tv.id))
    }

    fun dismissWifiOffer() {
        _wifiOffer.value?.let { AppLog.info("Wi-Fi pairing for ${it.tv.name} not now") }
        _wifiOffer.value = null
    }

    fun select(tv: SavedTv) = viewModelScope.launch { settings.setCurrentTv(tv.id) }

    fun move(tv: SavedTv, by: Int) {
        viewModelScope.launch { settings.moveTv(tv.id, by) }
    }

    fun rename(tv: SavedTv, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { settings.saveTv(tv.copy(name = trimmed), makeCurrent = false) }
    }

    /** A blank [mac] clears it; the dialog only lets a valid one through. */
    fun setWakeMac(tv: SavedTv, mac: String) {
        val trimmed = mac.trim().uppercase().ifEmpty { null }
        AppLog.info("Wake-on-LAN for ${tv.name}: ${trimmed ?: "off"}")
        viewModelScope.launch { settings.updateTv(tv.id) { it.copy(wakeMac = trimmed) } }
    }

    fun setKeyboardLayout(tv: SavedTv, layout: KeyboardLayout) {
        AppLog.info("Bluetooth keyboard for ${tv.name}: ${layout.label}")
        viewModelScope.launch { settings.updateTv(tv.id) { it.copy(keyboardLayout = layout) } }
    }

    fun remove(tv: SavedTv) = viewModelScope.launch {
        AppLog.info("removing saved TV ${tv.name}")
        settings.removeTv(tv.id)
    }

    /** The one bonded device named like [tv] and not used by another saved TV. */
    private fun bluetoothMatch(tv: SavedTv): BondedDevice? =
        bonded.value.filter { d -> sameName(d.name, tv.name) && saved.value.none { it.id != tv.id && it.bluetoothAddress == d.address } }
            .singleOrNull()

    override fun onCleared() {
        closeConnection()
    }

    private fun startPairing(target: PairTarget) {
        cancelPairing()
        _pairing.value = Pairing(target, PairingStep.Connecting)
        job = viewModelScope.launch { open(target, notice = null) }
    }

    private suspend fun open(target: PairTarget, notice: String?) {
        setStep(PairingStep.Connecting)
        val network = withTimeoutOrNull(WIFI_WAIT_MS) { network.filterNotNull().first() }
            ?: return setStep(PairingStep.Failed("Wi-Fi is not connected. Join the TV's network and try again."))
        val socket = Socket().also { socket = it }
        try {
            val identity = withContext(Dispatchers.IO) {
                network.bindSocket(socket)
                AppLog.info("pairing: connecting to ${target.host}:$PAIRING_PORT")
                socket.connect(InetSocketAddress(network.getByName(target.host), PAIRING_PORT), CONNECT_TIMEOUT_MS)
                ClientKey.identity()
            }
            val client = PairingClient(socket, target.host, identity, "TV Control on ${Build.MODEL}", AppLog).also { client = it }
            client.start()
            setStep(PairingStep.EnterCode(notice))
        } catch (e: IOException) {
            if (e !is ProtocolException) AppLog.error("pairing: connecting to ${target.host}:$PAIRING_PORT failed", e)
            closeConnection()
            fail(e)
        }
    }

    private fun fail(e: IOException) {
        val message = if (e is ProtocolException) e.message.orEmpty() else "Could not reach the TV: ${e.message}"
        setStep(PairingStep.Failed(message))
    }

    private fun setStep(step: PairingStep) {
        _pairing.value = _pairing.value?.copy(step = step)
    }

    private fun closeConnection() {
        client?.close() ?: socket?.let {
            try {
                it.close()
            } catch (e: IOException) {
                AppLog.error("closing pairing socket failed", e)
            }
        }
        client = null
        socket = null
    }
}
