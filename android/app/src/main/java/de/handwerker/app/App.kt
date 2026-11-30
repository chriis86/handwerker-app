package de.handwerker.app

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import de.handwerker.app.data.Prefs
import de.handwerker.app.data.Profiles
import de.handwerker.app.data.Store
import de.handwerker.app.net.Api
import de.handwerker.app.net.SyncManager
import de.handwerker.app.vpn.VpnManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class App : Application() {

    lateinit var profiles: Profiles

    // Alles hier gehört zur gerade aktiven Firma
    lateinit var prefs: Prefs
    lateinit var store: Store
    lateinit var api: Api
    lateinit var sync: SyncManager

    lateinit var vpn: VpnManager

    private val _active = MutableStateFlow("main")
    val active: StateFlow<String> = _active

    val foreground = MutableStateFlow(false)

    /** true = App ist gesperrt und wartet auf Fingerabdruck */
    val locked = MutableStateFlow(true)
    private var backgroundSince = 0L
    private var loop: Job? = null
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        I = this
        profiles = Profiles(this)
        vpn = VpnManager(this) { prefs }
        open(profiles.active)
        locked.value = profiles.lockEnabled

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                foreground.value = true
                // Nach mehr als einer Minute im Hintergrund wieder sperren
                if (profiles.lockEnabled && backgroundSince > 0 && System.currentTimeMillis() - backgroundSince > 60_000) {
                    locked.value = true
                }
                startLoop()
            }

            override fun onStop(owner: LifecycleOwner) {
                foreground.value = false
                backgroundSince = System.currentTimeMillis()
                loop?.cancel()
                // App geschlossen: letzte Änderungen senden, dann VPN abbauen
                val s = sync
                appScope.launch {
                    s.run()
                    delay(15_000)
                    if (!foreground.value) vpn.disconnect()
                }
            }
        })
    }

    private fun open(id: String) {
        prefs = Prefs(this, id, profiles.defaultServer(id))
        store = Store(this, id)
        api = Api(prefs)
        sync = SyncManager(store, prefs, api, vpn)
        store.onLocalChange = { if (foreground.value) sync.requestSoon() }
        _active.value = id
    }

    /** App ist offen: sofort und dann alle 5 Minuten synchronisieren */
    private fun startLoop() {
        loop?.cancel()
        val s = sync
        loop = appScope.launch {
            while (true) {
                s.run()
                delay(5 * 60 * 1000L)
            }
        }
    }

    /** Zu einer anderen Firma wechseln */
    suspend fun switchTo(id: String) {
        if (id == _active.value) return
        loop?.cancel()
        withContext(Dispatchers.IO) { vpn.disconnect() }
        val old = store
        profiles.active = id
        open(id)
        runCatching { old.close() }
        if (foreground.value) startLoop()
    }

    /** Firma samt lokaler Daten von diesem Handy entfernen */
    fun deleteProfile(id: String) {
        if (id == "main" || id == _active.value) return
        profiles.remove(id)
        deleteDatabase("handwerker_$id.db")
        File(filesDir, "photos_$id").deleteRecursively()
        File(filesDir.parentFile, "shared_prefs/handwerker_$id.xml").delete()
    }

    companion object {
        lateinit var I: App
    }
}
