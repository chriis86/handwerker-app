package de.handwerker.app

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import de.handwerker.app.data.Prefs
import de.handwerker.app.data.Store
import de.handwerker.app.net.Api
import de.handwerker.app.net.SyncManager
import de.handwerker.app.vpn.VpnManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class App : Application() {

    lateinit var prefs: Prefs
    lateinit var store: Store
    lateinit var api: Api
    lateinit var vpn: VpnManager
    lateinit var sync: SyncManager

    val foreground = MutableStateFlow(false)
    private var loop: Job? = null

    override fun onCreate() {
        super.onCreate()
        I = this
        prefs = Prefs(this)
        store = Store(this)
        api = Api(prefs)
        vpn = VpnManager(this, prefs)
        sync = SyncManager(store, prefs, api, vpn)
        store.onLocalChange = { if (foreground.value) sync.requestSoon() }

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                foreground.value = true
                // App ist offen: VPN aufbauen, sofort und dann alle 5 Minuten synchronisieren
                loop?.cancel()
                loop = sync.scope.launch {
                    while (true) {
                        sync.run()
                        delay(5 * 60 * 1000L)
                    }
                }
            }

            override fun onStop(owner: LifecycleOwner) {
                foreground.value = false
                loop?.cancel()
                // App geschlossen: letzte Änderungen senden, dann VPN abbauen
                sync.scope.launch {
                    sync.run()
                    delay(15_000)
                    if (!foreground.value) vpn.disconnect()
                }
            }
        })
    }

    companion object {
        lateinit var I: App
    }
}
