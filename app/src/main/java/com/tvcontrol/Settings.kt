package com.tvcontrol

import android.content.Context
import android.util.Base64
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

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")
private val MODE = stringPreferencesKey("mode")
private val TVS = stringPreferencesKey("tvs")
private val CURRENT_TV = stringPreferencesKey("current_tv")
private val WAKE_MAC = stringPreferencesKey("wake_mac")
private val NOTIFICATIONS_ASKED = booleanPreferencesKey("notifications_asked")
private val BLUETOOTH_ASKED = booleanPreferencesKey("bluetooth_asked")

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

data class SavedTv(val id: String, val name: String, val wifi: WifiEndpoint?, val bluetoothAddress: String?)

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

    /** Wake-on-LAN MAC address, empty when not set. */
    val wakeMac: Flow<String> = store.data.map { it[WAKE_MAC].orEmpty() }.distinctUntilChanged()

    val notificationsAsked: Flow<Boolean> = store.data.map { it[NOTIFICATIONS_ASKED] == true }

    suspend fun setNotificationsAsked() {
        store.edit { it[NOTIFICATIONS_ASKED] = true }
    }

    val bluetoothAsked: Flow<Boolean> = store.data.map { it[BLUETOOTH_ASKED] == true }

    suspend fun setBluetoothAsked() {
        store.edit { it[BLUETOOTH_ASKED] = true }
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

    suspend fun removeTv(id: String) {
        store.edit { prefs ->
            val tvs = decodeTvs(prefs[TVS]).filter { it.id != id }
            prefs.putTvs(tvs)
            if (prefs[CURRENT_TV] == id) {
                tvs.firstOrNull()?.let { prefs[CURRENT_TV] = it.id } ?: prefs.remove(CURRENT_TV)
            }
        }
    }

    suspend fun setCurrentTv(id: String) {
        store.edit { it[CURRENT_TV] = id }
    }

    suspend fun setWakeMac(mac: String) {
        store.edit { it[WAKE_MAC] = mac }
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
        )
    }
}
