@file:OptIn(ExperimentalMaterial3Api::class)

package de.handwerker.app.ui

import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.handwerker.app.App

/** Alle Bildschirme der App */
sealed interface Screen {
    data object Jobs : Screen
    data object Customers : Screen
    data object Appointments : Screen
    data object Stock : Screen
    data object More : Screen

    data class JobDetail(val id: String) : Screen
    data class JobEdit(val id: String?, val customerId: String? = null) : Screen
    data class CustomerDetail(val id: String) : Screen
    data class CustomerEdit(val id: String?) : Screen
    data class AppointmentEdit(val id: String?, val jobId: String? = null, val date: String? = null) : Screen
    data class ItemDetail(val id: String) : Screen
    data class ItemEdit(val id: String?) : Screen
    data class TimeEdit(val id: String?, val jobId: String? = null) : Screen
    data class MeasureEdit(val id: String?, val jobId: String) : Screen
    data class StockEdit(val jobId: String?, val itemId: String?, val incoming: Boolean) : Screen
    data class PhotoView(val id: String) : Screen
    data object Times : Screen
    data object Users : Screen
    data object Settings : Screen
    data object Chat : Screen
    data object Companies : Screen
}

class Nav {
    val stack = mutableStateListOf<Screen>(Screen.Jobs)
    val current: Screen get() = stack.last()
    fun go(s: Screen) { stack.add(s) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun tab(s: Screen) { stack.clear(); stack.add(s) }
    /** Ersetzt den aktuellen Bildschirm (z. B. nach dem Anlegen direkt zur Detailansicht) */
    fun replace(s: Screen) { stack[stack.lastIndex] = s }
}

val LocalNav = staticCompositionLocalOf { Nav() }
val app: App get() = App.I

class MainActivity : FragmentActivity() {

    private var askedVpn = false
    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) app.sync.syncNow()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            HandwerkerTheme {
                val locked by app.locked.collectAsState()
                Box(Modifier.fillMaxSize()) {
                val active by app.active.collectAsState()
                // Jede Firma bekommt ihre eigene Oberfläche
                androidx.compose.runtime.key(active) {
                    val nav = remember { Nav() }
                    CompositionLocalProvider(LocalNav provides nav) {
                        Box(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.background)) {
                            val loggedIn by app.prefs.loggedIn.collectAsState()
                            if (!loggedIn) SetupScreen() else MainContent(nav)
                        }
                    }
                }
                // Sperrbildschirm liegt über allem, damit man danach dort weitermacht, wo man war
                if (locked && app.profiles.lockEnabled) {
                    androidx.compose.runtime.LaunchedEffect(Unit) { unlock() }
                    LockScreen { unlock() }
                }
                }
            }
        }
    }

    /** Fingerabdruck oder Display-Sperre des Handys abfragen */
    fun unlock() {
        val auth = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) {
            // Handy hat keine Display-Sperre eingerichtet: dann geht es nicht, App öffnet normal
            app.locked.value = false
            return
        }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                app.locked.value = false
            }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Handwerker entsperren")
                .setSubtitle("Fingerabdruck oder PIN des Handys")
                .setAllowedAuthenticators(auth)
                .build()
        )
    }

    override fun onResume() {
        super.onResume()
        // Beim ersten Öffnen einmal die VPN-Erlaubnis von Android holen
        if (!app.locked.value && !askedVpn && app.prefs.token.isNotBlank() && app.vpn.configured()) {
            app.vpn.permissionIntent()?.let {
                askedVpn = true
                vpnPermission.launch(it)
            }
        }
    }
}

@Composable
private fun MainContent(nav: Nav) {
    BackHandler(enabled = nav.stack.size > 1) { nav.back() }
    when (val s = nav.current) {
        Screen.Jobs -> JobsScreen()
        Screen.Customers -> CustomersScreen()
        Screen.Appointments -> AppointmentsScreen()
        Screen.Stock -> StockScreen()
        Screen.More -> MoreScreen()
        is Screen.JobDetail -> JobDetailScreen(s.id)
        is Screen.JobEdit -> JobEditScreen(s.id, s.customerId)
        is Screen.CustomerDetail -> CustomerDetailScreen(s.id)
        is Screen.CustomerEdit -> CustomerEditScreen(s.id)
        is Screen.AppointmentEdit -> AppointmentEditScreen(s.id, s.jobId, s.date)
        is Screen.ItemDetail -> ItemDetailScreen(s.id)
        is Screen.ItemEdit -> ItemEditScreen(s.id)
        is Screen.TimeEdit -> TimeEditScreen(s.id, s.jobId)
        is Screen.MeasureEdit -> MeasureEditScreen(s.id, s.jobId)
        is Screen.StockEdit -> StockEditScreen(s.jobId, s.itemId, s.incoming)
        is Screen.PhotoView -> PhotoViewScreen(s.id)
        Screen.Times -> TimesScreen()
        Screen.Users -> UsersScreen()
        Screen.Settings -> SettingsScreen()
        Screen.Chat -> ChatScreen()
        Screen.Companies -> CompaniesScreen()
    }
}

private data class TabDef(val screen: Screen, val label: String, val icon: ImageVector)

private val tabs = listOf(
    TabDef(Screen.Jobs, "Aufträge", Icons.Default.Build),
    TabDef(Screen.Customers, "Kunden", Icons.Default.Person),
    TabDef(Screen.Appointments, "Termine", Icons.Default.DateRange),
    TabDef(Screen.Stock, "Lager", Icons.Default.ShoppingCart),
    TabDef(Screen.More, "Mehr", Icons.Default.Menu),
)

/** Gerüst für die Hauptbereiche mit unterer Leiste */
@Composable
fun TabScaffold(
    title: String,
    fab: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val nav = LocalNav.current
    val sync by app.sync.state.collectAsState()
    val profs by app.profiles.list.collectAsState()
    Scaffold(
        topBar = {
            Bar(
                title,
                subtitle = profs.firstOrNull { it.id == app.active.value }?.name,
                onTitleClick = { nav.go(Screen.Companies) },
                actions = { ChatButton(); SyncButton() },
            )
        },
        floatingActionButton = fab,
        bottomBar = {
            NavigationBar(containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant) {
                tabs.forEach { t ->
                    NavigationBarItem(
                        selected = nav.current == t.screen,
                        onClick = { nav.tab(t.screen) },
                        icon = { Icon(t.icon, null) },
                        label = { Text(t.label, fontSize = 11.sp) },
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            sync.error?.let {
                Text(
                    "Sync: $it",
                    color = Danger,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Danger.copy(alpha = 0.12f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            content(PaddingValues(0.dp))
        }
    }
}

@Composable
fun SyncButton() {
    val st by app.sync.state.collectAsState()
    if (st.running) {
        Box(Modifier.padding(12.dp)) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) }
    } else {
        IconButton(onClick = { app.sync.syncNow() }) {
            Icon(
                Icons.Default.Refresh, "Synchronisieren",
                tint = when {
                    st.error != null -> Danger
                    st.pending > 0 -> Orange
                    else -> Ok
                },
            )
        }
    }
}

@Composable
fun LockScreen(onUnlock: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(androidx.compose.material3.MaterialTheme.colorScheme.background)
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
            ) {},
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        Icon(androidx.compose.material.icons.Icons.Default.Lock, null, tint = Orange, modifier = Modifier.size(64.dp))
        Gap(16)
        Text("Handwerker ist gesperrt", fontSize = 20.sp)
        Gap(16)
        androidx.compose.material3.Button(onClick = onUnlock) { Text("Entsperren") }
    }
}
