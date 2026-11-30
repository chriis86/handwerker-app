package de.handwerker.app.vpn

import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import com.wireguard.config.Interface
import de.handwerker.app.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.StringReader

/**
 * Eingebautes WireGuard.
 * Der Tunnel gilt NUR für diese App (andere Apps auf dem Handy laufen normal weiter).
 */
class VpnManager(private val context: Context, private val prefsOf: () -> Prefs) {
    private val prefs: Prefs get() = prefsOf()

    private val backend by lazy { GoBackend(context.applicationContext) }

    private val _up = MutableStateFlow(false)
    val up: StateFlow<Boolean> = _up

    private val tunnel = object : Tunnel {
        override fun getName(): String = "handwerker"
        override fun onStateChange(newState: Tunnel.State) {
            _up.value = newState == Tunnel.State.UP
        }
    }

    fun configured(): Boolean = prefs.useVpn && prefs.wgConfig.isNotBlank()

    /** Liefert ein Intent, wenn Android noch nach der VPN-Erlaubnis fragen muss */
    fun permissionIntent(): Intent? = VpnService.prepare(context)

    /** Prüft eine Konfiguration. null = in Ordnung, sonst Fehlertext */
    fun validate(text: String): String? = try {
        buildConfig(text)
        null
    } catch (e: Exception) {
        "Ungültige WireGuard-Konfiguration: ${e.message ?: e.javaClass.simpleName}"
    }

    private fun buildConfig(text: String): Config {
        val parsed = Config.parse(BufferedReader(StringReader(text)))
        val iface = parsed.`interface`
        val ib = Interface.Builder()
            .setKeyPair(iface.keyPair)
            .addAddresses(iface.addresses)
            .includeApplication(context.packageName)  // nur diese App durch den Tunnel
        iface.mtu.ifPresent { ib.setMtu(it) }
        return Config.Builder()
            .setInterface(ib.build())
            .addPeers(parsed.peers)
            .build()
    }

    suspend fun connect(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (_up.value) return@runCatching
            val state = backend.setState(tunnel, Tunnel.State.UP, buildConfig(prefs.wgConfig))
            _up.value = state == Tunnel.State.UP
        }
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        runCatching {
            backend.setState(tunnel, Tunnel.State.DOWN, null)
            _up.value = false
        }
    }
}
