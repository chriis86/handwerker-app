package de.handwerker.app.net

import de.handwerker.app.data.Prefs
import de.handwerker.app.data.Store
import de.handwerker.app.data.T
import de.handwerker.app.vpn.VpnManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

data class SyncState(
    val running: Boolean = false,
    val error: String? = null,
    val lastSync: Long = 0,
    val pending: Int = 0,
)

/** Gleicht lokale Daten mit dem Server ab (über VPN) */
class SyncManager(
    private val store: Store,
    private val prefs: Prefs,
    private val api: Api,
    private val vpn: VpnManager,
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var debounce: Job? = null

    private val _state = MutableStateFlow(SyncState(lastSync = prefs.lastSync, pending = store.dirtyCount()))
    val state: StateFlow<SyncState> = _state

    /** Kurz nach einer Änderung synchronisieren */
    fun requestSoon() {
        _state.value = _state.value.copy(pending = store.dirtyCount())
        debounce?.cancel()
        debounce = scope.launch {
            delay(3000)
            run()
        }
    }

    fun syncNow() {
        scope.launch { run() }
    }

    /** Stellt sicher, dass VPN steht und der Server antwortet */
    suspend fun connect() {
        if (vpn.configured()) {
            if (vpn.permissionIntent() != null) throw ApiException("VPN-Erlaubnis fehlt – bitte in der App erlauben")
            vpn.connect().onFailure {
                throw ApiException("VPN konnte nicht aufgebaut werden: ${it.message ?: it.javaClass.simpleName}")
            }
        }
        // WireGuard braucht nach dem Start einen Moment für den Handshake
        repeat(8) {
            if (api.health()) return
            delay(1000)
        }
        throw ApiException("Server nicht erreichbar (${prefs.serverUrl})")
    }

    suspend fun run() = mutex.withLock {
        if (prefs.token.isBlank()) return@withLock
        _state.value = _state.value.copy(running = true, error = null)
        try {
            connect()
            pushPull()
            photos()
            runCatching { prefs.users = api.users() }
            prefs.lastSync = System.currentTimeMillis()
            _state.value = SyncState(false, null, prefs.lastSync, store.dirtyCount())
        } catch (e: Exception) {
            if (e is ApiException && e.code == 401) prefs.token = ""
            _state.value = _state.value.copy(
                running = false,
                error = e.message ?: e.javaClass.simpleName,
                pending = store.dirtyCount(),
            )
        }
    }

    private fun pushPull() {
        val pending = store.dirty().chunked(300).toMutableList()
        var since = prefs.lastSeq
        while (true) {
            val batch = if (pending.isNotEmpty()) pending.removeAt(0) else emptyList()
            val body = buildJsonObject {
                put("since", since)
                put("changes", buildJsonArray {
                    batch.forEach { r ->
                        add(buildJsonObject {
                            put("type", r.type)
                            put("id", r.id)
                            put("data", r.data)
                            put("updatedAt", r.updatedAt)
                            put("deleted", r.deleted)
                        })
                    }
                })
            }
            val res = api.sync(body)
            val applied = (res["applied"] as? JsonArray)?.map { it.jsonPrimitive.content }?.toSet() ?: emptySet()
            batch.forEach { r -> if ("${r.type}:${r.id}" in applied) store.markClean(r.type, r.id, r.updatedAt) }

            val incoming = res["records"]!!.jsonArray.map { e ->
                val o = e.jsonObject
                Store.Rec(
                    type = o["type"]!!.jsonPrimitive.content,
                    id = o["id"]!!.jsonPrimitive.content,
                    data = o["data"] as? JsonObject ?: JsonObject(emptyMap()),
                    updatedAt = o["updatedAt"]!!.jsonPrimitive.long,
                    deleted = o["deleted"]!!.jsonPrimitive.boolean,
                    dirty = false,
                )
            }
            store.applyRemote(incoming)
            since = res["seq"]!!.jsonPrimitive.long
            prefs.lastSeq = since
            val hasMore = res["hasMore"]?.jsonPrimitive?.boolean ?: false
            if (pending.isEmpty() && !hasMore) break
        }
    }

    private fun photos() {
        for (id in store.allPhotoIds()) {
            val f = store.photoFile(id)
            if (f.exists()) {
                if (!store.isUploaded(id)) {
                    api.upload(id, f)
                    store.setUploaded(id, true)
                }
            } else {
                if (api.download(id, f)) store.setUploaded(id, true)
            }
        }
        store.notifyChanged()
    }

    /** Nach Login: alles neu vom Server holen */
    fun resetCursor() {
        prefs.lastSeq = 0
    }
}
