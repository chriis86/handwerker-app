package de.handwerker.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.builtins.ListSerializer

/** Einstellungen: Server, Login, VPN-Konfiguration, laufende Stoppuhr */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("handwerker", Context.MODE_PRIVATE)

    private val _loggedIn = MutableStateFlow(token.isNotBlank())
    val loggedIn: StateFlow<Boolean> = _loggedIn

    var serverUrl: String
        get() = sp.getString("serverUrl", "http://10.8.0.1:8080") ?: "http://10.8.0.1:8080"
        set(v) = sp.edit().putString("serverUrl", v.trim().trimEnd('/')).apply()

    var token: String
        get() = sp.getString("token", "") ?: ""
        set(v) {
            sp.edit().putString("token", v).apply()
            _loggedIn.value = v.isNotBlank()
        }

    var userId: String
        get() = sp.getString("userId", "") ?: ""
        set(v) = sp.edit().putString("userId", v).apply()

    var userName: String
        get() = sp.getString("userName", "") ?: ""
        set(v) = sp.edit().putString("userName", v).apply()

    var username: String
        get() = sp.getString("username", "") ?: ""
        set(v) = sp.edit().putString("username", v).apply()

    var wgConfig: String
        get() = sp.getString("wgConfig", "") ?: ""
        set(v) = sp.edit().putString("wgConfig", v.trim()).apply()

    var useVpn: Boolean
        get() = sp.getBoolean("useVpn", true)
        set(v) = sp.edit().putBoolean("useVpn", v).apply()

    var lastSeq: Long
        get() = sp.getLong("lastSeq", 0)
        set(v) = sp.edit().putLong("lastSeq", v).apply()

    var lastSync: Long
        get() = sp.getLong("lastSync", 0)
        set(v) = sp.edit().putLong("lastSync", v).apply()

    var chatRead: Long
        get() = sp.getLong("chatRead", 0)
        set(v) = sp.edit().putLong("chatRead", v).apply()

    // Stoppuhr
    var timerJobId: String
        get() = sp.getString("timerJobId", "") ?: ""
        set(v) = sp.edit().putString("timerJobId", v).apply()

    var timerStart: Long
        get() = sp.getLong("timerStart", 0)
        set(v) = sp.edit().putLong("timerStart", v).apply()

    var users: List<UserInfo>
        get() = runCatching {
            json.decodeFromString(ListSerializer(UserInfo.serializer()), sp.getString("users", "[]") ?: "[]")
        }.getOrDefault(emptyList())
        set(v) = sp.edit().putString("users", json.encodeToString(ListSerializer(UserInfo.serializer()), v)).apply()
}
