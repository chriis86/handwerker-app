package de.handwerker.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.builtins.ListSerializer

/** Einstellungen: Server, Login, VPN-Konfiguration, laufende Stoppuhr */
class Prefs(context: Context, profileId: String = "main", private val defaultServer: String = "http://10.8.0.1:8080") {
    private val sp = context.getSharedPreferences(
        if (profileId == "main") "handwerker" else "handwerker_$profileId", Context.MODE_PRIVATE
    )

    private val _loggedIn = MutableStateFlow(token.isNotBlank())
    val loggedIn: StateFlow<Boolean> = _loggedIn

    var serverUrl: String
        get() = sp.getString("serverUrl", defaultServer) ?: defaultServer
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

@kotlinx.serialization.Serializable
data class Profile(val id: String, val name: String)

/** Liste der Firmen in der App (jede komplett getrennt) */
class Profiles(context: Context) {
    private val sp = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)

    private val _list = MutableStateFlow(load())
    val list: StateFlow<List<Profile>> = _list

    private fun load(): List<Profile> = runCatching {
        json.decodeFromString(ListSerializer(Profile.serializer()), sp.getString("list", "") ?: "")
    }.getOrNull()?.takeIf { it.isNotEmpty() } ?: listOf(Profile("main", "Firma 1"))

    private fun store(l: List<Profile>) {
        sp.edit().putString("list", json.encodeToString(ListSerializer(Profile.serializer()), l)).apply()
        _list.value = l
    }

    var active: String
        get() = sp.getString("active", "main")?.takeIf { id -> _list.value.any { it.id == id } } ?: "main"
        set(v) = sp.edit().putString("active", v).apply()

    /** App-Sperre mit Fingerabdruck / Display-Sperre (gilt für alle Firmen) */
    var lockEnabled: Boolean
        get() = sp.getBoolean("lock", true)
        set(v) = sp.edit().putBoolean("lock", v).apply()

    fun name(id: String) = _list.value.firstOrNull { it.id == id }?.name ?: ""

    /** Standard-Serveradresse: 1. Firma Port 8080, 2. Firma 8081 usw. */
    fun defaultServer(id: String): String {
        val idx = _list.value.indexOfFirst { it.id == id }.coerceAtLeast(0)
        return "http://10.8.0.1:${8080 + idx}"
    }

    fun add(name: String): Profile {
        val p = Profile(newId().take(8), name)
        store(_list.value + p)
        return p
    }

    fun rename(id: String, name: String) = store(_list.value.map { if (it.id == id) it.copy(name = name) else it })

    fun remove(id: String) {
        if (id == "main") return
        store(_list.value.filter { it.id != id })
    }
}
