@file:OptIn(ExperimentalMaterial3Api::class)

package de.handwerker.app.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import de.handwerker.app.data.UserInfo
import de.handwerker.app.util.fmtDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** WireGuard-Konfiguration: QR-Code scannen, Datei laden oder einfügen */
@Composable
fun VpnConfigCard(onChanged: () -> Unit = {}) {
    val ctx = LocalContext.current
    var cfg by remember { mutableStateOf(app.prefs.wgConfig) }
    var useVpn by remember { mutableStateOf(app.prefs.useVpn) }
    var error by remember { mutableStateOf<String?>(null) }
    var pasteOpen by remember { mutableStateOf(false) }

    fun take(text: String) {
        val err = app.vpn.validate(text)
        if (err != null) {
            error = err
        } else {
            error = null
            app.prefs.wgConfig = text
            cfg = text
            onChanged()
        }
    }

    val scan = rememberLauncherForActivityResult(ScanContract()) { r -> r.contents?.let { take(it) } }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { u ->
            runCatching { ctx.contentResolver.openInputStream(u)!!.bufferedReader().readText() }
                .onSuccess { take(it) }
                .onFailure { error = "Datei konnte nicht gelesen werden" }
        }
    }

    ItemCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Title("VPN (WireGuard)")
                Sub(
                    when {
                        !useVpn -> "Aus – Server wird direkt angesprochen"
                        cfg.isBlank() -> "Noch keine Konfiguration"
                        else -> "Konfiguration geladen ✓"
                    },
                    if (useVpn && cfg.isNotBlank()) Ok else Muted,
                )
            }
            Switch(checked = useVpn, onCheckedChange = { useVpn = it; app.prefs.useVpn = it; onChanged() })
        }
        if (useVpn) {
            Gap()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    scan.launch(
                        ScanOptions()
                            .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            .setPrompt("QR-Code aus der WireGuard-Oberfläche scannen")
                            .setBeepEnabled(false)
                            .setOrientationLocked(false)
                    )
                }) { Text("QR scannen") }
                OutlinedButton(onClick = { file.launch(arrayOf("*/*")) }) { Text("Datei") }
                OutlinedButton(onClick = { pasteOpen = true }) { Text("Einfügen") }
            }
            if (cfg.isBlank()) {
                app.profiles.list.value.filter { it.id != app.active.value }.forEach { pr ->
                    val other = de.handwerker.app.data.Prefs(ctx, pr.id).wgConfig
                    if (other.isNotBlank()) TextButton(onClick = { take(other) }) { Text("VPN von „${pr.name}“ übernehmen") }
                }
            }
            Sub("Der Tunnel gilt nur für diese App. Andere Apps laufen normal weiter.")
        }
        error?.let { Gap(4); Sub(it, Danger) }
    }

    if (pasteOpen) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pasteOpen = false },
            confirmButton = { TextButton(onClick = { take(text); pasteOpen = false }) { Text("Übernehmen") } },
            dismissButton = { TextButton(onClick = { pasteOpen = false }) { Text("Abbrechen") } },
            title = { Text("WireGuard-Konfiguration") },
            text = { Field("Inhalt der .conf-Datei", text, { text = it }, singleLine = false, minLines = 6) },
        )
    }
}

/** Erster Start: VPN einrichten, Server eintragen, anmelden */
@Composable
fun SetupScreen() {
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(app.prefs.serverUrl) }
    var user by remember { mutableStateOf(app.prefs.username) }
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingLogin by remember { mutableStateOf(false) }

    fun doLogin() {
        busy = true
        error = null
        scope.launch {
            try {
                app.prefs.serverUrl = url
                withContext(Dispatchers.IO) {
                    app.sync.connect()
                    val r = app.api.login(user.trim(), pw)
                    app.prefs.username = user.trim()
                    app.prefs.userId = r.user.id
                    app.prefs.userName = r.user.displayName
                    app.sync.resetCursor()
                    app.prefs.token = r.token
                }
                app.sync.syncNow()
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            } finally {
                busy = false
            }
        }
    }

    val vpnPerm = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK && pendingLogin) doLogin()
        else if (it.resultCode != Activity.RESULT_OK) error = "Ohne VPN-Erlaubnis kann die App den Server nicht erreichen"
        pendingLogin = false
    }

    val profiles by app.profiles.list.collectAsState()
    Scaffold(topBar = { Bar("Handwerker einrichten", subtitle = app.profiles.name(app.active.value)) }) { p ->
        Form(p) {
            if (profiles.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    profiles.filter { it.id != app.active.value }.forEach { pr ->
                        OutlinedButton(onClick = { scope.launch { app.switchTo(pr.id) } }) { Text("Zu ${pr.name}") }
                    }
                }
            }
            Text("1. VPN", fontWeight = FontWeight.Bold, color = Orange)
            Column(Modifier.padding(horizontal = 0.dp)) { VpnConfigCard() }
            Text("2. Server", fontWeight = FontWeight.Bold, color = Orange)
            Field("Server-Adresse", url, { url = it })
            Sub("Im VPN normalerweise http://10.8.0.1:8080")
            Text("3. Anmelden", fontWeight = FontWeight.Bold, color = Orange)
            Field("Benutzername", user, { user = it })
            Field("Passwort", pw, { pw = it }, password = true)
            error?.let { Sub(it, Danger) }
            Button(
                onClick = {
                    val intent = if (app.vpn.configured()) app.vpn.permissionIntent() else null
                    if (intent != null) {
                        pendingLogin = true
                        vpnPerm.launch(intent)
                    } else doLogin()
                },
                enabled = !busy && user.isNotBlank() && pw.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (busy) "Verbinde …" else "Anmelden") }
        }
    }
}

@Composable
fun SettingsScreen() {
    val nav = LocalNav.current
    val sync by app.sync.state.collectAsState()
    val vpnUp by app.vpn.up.collectAsState()
    var url by remember { mutableStateOf(app.prefs.serverUrl) }
    var confirmLogout by remember { mutableStateOf(false) }
    var confirmWipe by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Scaffold(topBar = { Bar("Einstellungen", onBack = { nav.back() }) }) { p ->
        Form(p) {
            ItemCard {
                Title("Angemeldet als ${app.prefs.userName}")
                Sub("Benutzername: ${app.prefs.username}")
            }
            ItemCard {
                var lock by remember { mutableStateOf(app.profiles.lockEnabled) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Title("App-Sperre")
                        Sub("Beim Öffnen Fingerabdruck oder PIN des Handys abfragen")
                    }
                    Switch(checked = lock, onCheckedChange = { lock = it; app.profiles.lockEnabled = it })
                }
            }
            VpnConfigCard(onChanged = { scope.launch { app.vpn.disconnect() } })
            ItemCard {
                Title("Server")
                Gap(4)
                Field("Server-Adresse", url, { url = it })
                Gap(4)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { app.prefs.serverUrl = url; app.sync.syncNow() }) { Text("Speichern & testen") }
                }
            }
            ItemCard {
                Title("Synchronisation")
                Sub("VPN: " + if (vpnUp) "verbunden" else "getrennt", if (vpnUp) Ok else Muted)
                Sub("Letzter Abgleich: ${fmtDateTime(sync.lastSync)}")
                Sub("Noch nicht gesendet: ${sync.pending}")
                sync.error?.let { Sub("Fehler: $it", Danger) }
                Gap(4)
                Button(onClick = { app.sync.syncNow() }, enabled = !sync.running) {
                    Text(if (sync.running) "Läuft …" else "Jetzt synchronisieren")
                }
            }
            ItemCard {
                Title("Konto")
                Gap(4)
                OutlinedButton(onClick = { confirmLogout = true }) { Text("Abmelden") }
                Gap(4)
                OutlinedButton(onClick = { confirmWipe = true }) { Text("Lokale Daten neu vom Server laden", color = Danger) }
            }
            Sub("Version ${appVersion()}")
        }
    }
    if (confirmLogout) ConfirmDialog(
        "Abmelden? Lokale Daten bleiben auf dem Handy. Noch nicht gesendete Änderungen gehen erst nach erneuter Anmeldung raus.",
        "Abmelden",
        onConfirm = {
            scope.launch(Dispatchers.IO) {
                app.api.logout()
                app.prefs.token = ""
                app.vpn.disconnect()
            }
        },
        onDismiss = { confirmLogout = false },
    )
    if (confirmWipe) ConfirmDialog(
        "Alle Daten auf diesem Handy löschen und neu vom Server laden? Nicht gesendete Änderungen (${sync.pending}) gehen verloren.",
        "Neu laden",
        onConfirm = {
            app.store.wipe()
            app.sync.resetCursor()
            app.sync.syncNow()
        },
        onDismiss = { confirmWipe = false },
    )
}

@Composable
private fun appVersion(): String {
    val ctx = LocalContext.current
    return runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
}

/** Benutzerverwaltung (alle Nutzer haben die gleichen Rechte) */
@Composable
fun UsersScreen() {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var users by remember { mutableStateOf(app.prefs.users) }
    var error by remember { mutableStateOf<String?>(null) }
    var edit by remember { mutableStateOf<UserInfo?>(null) }
    var create by remember { mutableStateOf(false) }

    fun reload() {
        scope.launch {
            try {
                val u = withContext(Dispatchers.IO) { app.sync.connect(); app.api.users() }
                app.prefs.users = u
                users = u
                error = null
            } catch (e: Exception) {
                error = e.message
            }
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { reload() }

    Scaffold(
        topBar = { Bar("Benutzer", onBack = { nav.back() }) },
        floatingActionButton = { FloatingActionButton(onClick = { create = true }) { Icon(Icons.Default.Add, "Neu") } },
    ) { p ->
        LazyColumn(Modifier.padding(p)) {
            item { error?.let { Sub("Nur mit Serververbindung: $it", Danger); Gap() } }
            items(users, key = { it.id }) { u ->
                ItemCard(onClick = { edit = u }) {
                    Title(u.displayName)
                    Sub("@${u.username}" + if (!u.active) " · gesperrt" else "", if (u.active) Muted else Danger)
                }
            }
        }
    }

    if (create) {
        var name by remember { mutableStateOf("") }
        var login by remember { mutableStateOf("") }
        var pw by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { create = false },
            title = { Text("Neuer Benutzer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Name (z. B. Max Müller)", name, { name = it })
                    Field("Benutzername (z. B. max)", login, { login = it })
                    Field("Passwort (min. 6 Zeichen)", pw, { pw = it }, password = true)
                    err?.let { Sub(it, Danger) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { app.api.createUser(login.trim(), name.trim(), pw) }
                            create = false
                            reload()
                        } catch (e: Exception) {
                            err = e.message
                        }
                    }
                }) { Text("Anlegen") }
            },
            dismissButton = { TextButton(onClick = { create = false }) { Text("Abbrechen") } },
        )
    }

    edit?.let { u ->
        var name by remember(u.id) { mutableStateOf(u.displayName) }
        var pw by remember(u.id) { mutableStateOf("") }
        var active by remember(u.id) { mutableStateOf(u.active) }
        var err by remember(u.id) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { edit = null },
            title = { Text("@${u.username}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Name", name, { name = it })
                    Field("Neues Passwort (leer = unverändert)", pw, { pw = it }, password = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Aktiv", Modifier.weight(1f))
                        Switch(checked = active, onCheckedChange = { active = it })
                    }
                    err?.let { Sub(it, Danger) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                app.api.patchUser(u.id, buildJsonObject {
                                    put("displayName", name.trim())
                                    if (pw.isNotBlank()) put("password", pw)
                                    put("active", active)
                                })
                            }
                            if (u.id == app.prefs.userId) app.prefs.userName = name.trim()
                            edit = null
                            reload()
                        } catch (e: Exception) {
                            err = e.message
                        }
                    }
                }) { Text("Speichern") }
            },
            dismissButton = { TextButton(onClick = { edit = null }) { Text("Abbrechen") } },
        )
    }
}

@Composable
fun MoreScreen() {
    val nav = LocalNav.current
    TabScaffold("Mehr") {
        Column {
            Gap()
            ItemCard(onClick = { nav.go(Screen.Companies) }) {
                Title("Firmen")
                Sub("Aktiv: ${app.profiles.name(app.active.value)} · wechseln oder neue Firma anlegen")
            }
            ItemCard(onClick = { nav.go(Screen.Chat) }) {
                Title("Team-Chat")
                Sub("Nachrichten an alle Mitarbeiter")
            }
            ItemCard(onClick = { nav.go(Screen.Times) }) {
                Title("Zeiten-Übersicht")
                Sub("Stunden pro Mitarbeiter und Monat")
            }
            ItemCard(onClick = { nav.go(Screen.Users) }) {
                Title("Benutzer")
                Sub("Mitarbeiter anlegen, Passwörter ändern, sperren")
            }
            ItemCard(onClick = { nav.go(Screen.Settings) }) {
                Title("Einstellungen")
                Sub("VPN, Server, Synchronisation, Abmelden")
            }
        }
    }
}

/** Firmen verwalten: wechseln, anlegen, umbenennen, entfernen */
@Composable
fun CompaniesScreen() {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val list by app.profiles.list.collectAsState()
    val active by app.active.collectAsState()
    var add by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf<de.handwerker.app.data.Profile?>(null) }
    var remove by remember { mutableStateOf<de.handwerker.app.data.Profile?>(null) }

    Scaffold(
        topBar = { Bar("Firmen", onBack = { nav.back() }) },
        floatingActionButton = { FloatingActionButton(onClick = { add = true }) { Icon(Icons.Default.Add, "Neue Firma") } },
    ) { p ->
        LazyColumn(Modifier.padding(p)) {
            item { Sub("Jede Firma hat eigene Aufträge, Kunden, Benutzer und einen eigenen Server. Antippen zum Wechseln.") }
            items(list, key = { it.id }) { pr ->
                ItemCard(onClick = { scope.launch { app.switchTo(pr.id) } }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Title(pr.name + if (pr.id == active) "  ✓" else "")
                            Sub(de.handwerker.app.data.Prefs(LocalContext.current, pr.id, app.profiles.defaultServer(pr.id)).serverUrl)
                        }
                        TextButton(onClick = { rename = pr }) { Text("Umbenennen") }
                        if (pr.id != "main" && pr.id != active) TextButton(onClick = { remove = pr }) { Text("Entfernen", color = Danger) }
                    }
                }
            }
        }
    }

    if (add) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { add = false },
            title = { Text("Neue Firma") },
            text = { Field("Name der Firma", name, { name = it }) },
            confirmButton = {
                TextButton(onClick = {
                    val pr = app.profiles.add(name.trim())
                    add = false
                    scope.launch { app.switchTo(pr.id) }
                }, enabled = name.isNotBlank()) { Text("Anlegen") }
            },
            dismissButton = { TextButton(onClick = { add = false }) { Text("Abbrechen") } },
        )
    }
    rename?.let { pr ->
        var name by remember(pr.id) { mutableStateOf(pr.name) }
        AlertDialog(
            onDismissRequest = { rename = null },
            title = { Text("Firma umbenennen") },
            text = { Field("Name", name, { name = it }) },
            confirmButton = {
                TextButton(onClick = { app.profiles.rename(pr.id, name.trim()); rename = null }, enabled = name.isNotBlank()) { Text("Speichern") }
            },
            dismissButton = { TextButton(onClick = { rename = null }) { Text("Abbrechen") } },
        )
    }
    remove?.let { pr ->
        ConfirmDialog(
            "„${pr.name}“ von diesem Handy entfernen? Die Daten auf dem Server bleiben erhalten.",
            "Entfernen",
            onConfirm = { app.deleteProfile(pr.id) },
            onDismiss = { remove = null },
        )
    }
}
