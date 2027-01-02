package com.tvcontrol

import android.content.Context
import android.util.Base64
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

private val MODE = stringPreferencesKey("mode")
private val TVS = stringPreferencesKey("tvs")
private val CURRENT_TV = stringPreferencesKey("current_tv")
private val WAKE_MAC = stringPreferencesKey("wake_mac")
private val NOTIFICATIONS_ASKED = booleanPreferencesKey("notifications_asked")
private val BLUETOOTH_ASKED = booleanPreferencesKey("bluetooth_asked")
private val TV_SHAPED_TOUCHPAD = booleanPreferencesKey("tv_shaped_touchpad")

/** [certificate] is the TV's DER certificate in Base64, pinned at pairing. */
data class WifiEndpoint(val host: String, val port: Int, val certificate: String) {
    fun x509(): X509Certificate =
        CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(Base64.decode(certificate, Base64.NO_WRAP))) as X509Certificate

    companion object {
        fun of(host: String, port: Int, certificate: X509Certificate) =
            WifiEndpoint(host, port, Base64.encodeToString(certificate.encoded, Base64.NO_WRAP))
    }
}

/**
 * [wakeMac]: if set, Power on a TV that is off also sends a Wake-on-LAN packet to it.
 * [keyboardLayout]: the layout picked on the TV for this phone's Bluetooth keyboard.
 */
data class SavedTv(
    val id: String,
    val name: String,
    val wifi: WifiEndpoint?,
    val bluetoothAddress: String?,
    val wakeMac: String? = null,
    val keyboardLayout: KeyboardLayout = KeyboardLayout.US,
)

/** The Wake-on-LAN MAC used to be one global setting; it moves to the current TV once there is one. */
private object WakeMacMigration : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences) =
        currentData[WAKE_MAC] != null && decodeTvs(currentData[TVS]).isNotEmpty()

    override suspend fun migrate(currentData: Preferences): Preferences {
        val prefs = currentData.toMutablePreferences()
        val mac = prefs.remove(WAKE_MAC).orEmpty()
        val tvs = decodeTvs(prefs[TVS])
        val current = tvs.firstOrNull { it.id == prefs[CURRENT_TV] } ?: tvs.first()
        if (mac.isNotBlank() && current.wakeMac == null) {
            prefs.putTvs(tvs.map { if (it.id == current.id) it.copy(wakeMac = mac) else it })
        }
        return prefs.toPreferences()
    }

    override suspend fun cleanUp() = Unit
}

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(
    name = "settings",
    produceMigrations = { listOf(WakeMacMigration) },
)

class Settings(context: Context) {
    private val store = context.applicationContext.settingsStore

    val mode: Flow<Mode> = store.data.map { prefs ->
        Mode.entries.firstOrNull { it.name == prefs[MODE] } ?: Mode.SIMPLE
    }

    val tvs: Flow<List<SavedTv>> = store.data.map { decodeTvs(it[TVS]) }.distinctUntilChanged()

    /** The current TV, or the first saved one if the stored id is gone. */
    val currentTv: Flow<SavedTv?> = store.data.map { prefs ->
        val tvs = decodeTvs(prefs[TVS])
        tvs.firstOrNull { it.id == prefs[CURRENT_TV] } ?: tvs.firstOrNull()
    }.distinctUntilChanged()

    val notificationsAsked: Flow<Boolean> = store.data.map { it[NOTIFICATIONS_ASKED] == true }

    suspend fun setNotificationsAsked() {
        store.edit { it[NOTIFICATIONS_ASKED] = true }
    }

    val bluetoothAsked: Flow<Boolean> = store.data.map { it[BLUETOOTH_ASKED] == true }

    suspend fun setBluetoothAsked() {
        store.edit { it[BLUETOOTH_ASKED] = true }
    }

    /** Mouse mode: the touchpad is a 16:9 picture of the TV screen, as wide as the window allows. */
    val tvShapedTouchpad: Flow<Boolean> = store.data.map { it[TV_SHAPED_TOUCHPAD] ?: true }.distinctUntilChanged()

    suspend fun setTvShapedTouchpad(on: Boolean) {
        store.edit { it[TV_SHAPED_TOUCHPAD] = on }
    }

    suspend fun setMode(mode: Mode) {
        store.edit { it[MODE] = mode.name }
    }

    /** Adds [tv] or replaces the saved TV with the same id. */
    suspend fun saveTv(tv: SavedTv, makeCurrent: Boolean) {
        store.edit { prefs ->
            val tvs = decodeTvs(prefs[TVS])
            prefs.putTvs(if (tvs.any { it.id == tv.id }) tvs.map { if (it.id == tv.id) tv else it } else tvs + tv)
            if (makeCurrent) prefs[CURRENT_TV] = tv.id
        }
    }

    /** Applies [change] to the saved TV as stored now, so edits made meanwhile (a new address) are kept. */
    suspend fun updateTv(id: String, change: (SavedTv) -> SavedTv) {
        store.edit { prefs ->
            prefs.putTvs(decodeTvs(prefs[TVS]).map { if (it.id == id) change(it) else it })
        }
    }

    suspend fun removeTv(id: String) {
        store.edit { prefs ->
            val tvs = decodeTvs(prefs[TVS]).filter { it.id != id }
            prefs.putTvs(tvs)
            if (prefs[CURRENT_TV] == id) {
                tvs.firstOrNull()?.let { prefs[CURRENT_TV] = it.id } ?: prefs.remove(CURRENT_TV)
            }
        }
    }

    /** Moves the saved TV [id] by [by] places in the list, which is also the order of the TV picker. */
    suspend fun moveTv(id: String, by: Int) {
        store.edit { prefs ->
            val tvs = decodeTvs(prefs[TVS]).toMutableList()
            val from = tvs.indexOfFirst { it.id == id }
            if (from < 0) return@edit
            val to = (from + by).coerceIn(0, tvs.lastIndex)
            if (to != from) {
                tvs.add(to, tvs.removeAt(from))
                prefs.putTvs(tvs)
            }
        }
    }

    suspend fun setCurrentTv(id: String) {
        store.edit { it[CURRENT_TV] = id }
    }
}

private fun MutablePreferences.putTvs(tvs: List<SavedTv>) {
    this[TVS] = JSONArray(tvs.map { it.toJson() }).toString()
}

private fun SavedTv.toJson() = JSONObject().apply {
    put("id", id)
    put("name", name)
    wifi?.let { put("wifi", JSONObject().put("host", it.host).put("port", it.port).put("certificate", it.certificate)) }
    bluetoothAddress?.let { put("bluetoothAddress", it) }
    wakeMac?.let { put("wakeMac", it) }
    if (keyboardLayout != KeyboardLayout.US) put("keyboardLayout", keyboardLayout.name)
}

private fun decodeTvs(json: String?): List<SavedTv> {
    if (json.isNullOrEmpty()) return emptyList()
    val array = JSONArray(json)
    return List(array.length()) { i ->
        val o = array.getJSONObject(i)
        SavedTv(
            id = o.getString("id"),
            name = o.getString("name"),
            wifi = o.optJSONObject("wifi")?.let { WifiEndpoint(it.getString("host"), it.getInt("port"), it.getString("certificate")) },
            bluetoothAddress = if (o.has("bluetoothAddress")) o.getString("bluetoothAddress") else null,
            wakeMac = if (o.has("wakeMac")) o.getString("wakeMac") else null,
            keyboardLayout = KeyboardLayout.entries.firstOrNull { it.name == o.optString("keyboardLayout") } ?: KeyboardLayout.US,
        )
    }
}
