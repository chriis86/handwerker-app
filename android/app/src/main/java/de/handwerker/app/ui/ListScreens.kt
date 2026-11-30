@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package de.handwerker.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.handwerker.app.data.Appointment
import de.handwerker.app.data.Customer
import de.handwerker.app.data.Item
import de.handwerker.app.data.StockMove
import de.handwerker.app.data.SupplyStatus
import de.handwerker.app.data.T
import de.handwerker.app.data.newId
import de.handwerker.app.util.fmtDate
import de.handwerker.app.util.fmtDay
import de.handwerker.app.util.fmtHours
import de.handwerker.app.util.fmtMonth
import de.handwerker.app.util.fmtNum
import de.handwerker.app.util.hmToMin
import de.handwerker.app.util.minToHm
import de.handwerker.app.util.parseDate
import de.handwerker.app.util.parseNum
import de.handwerker.app.util.today
import java.time.LocalDate

// ================================================================= Kunden
@Composable
fun CustomersScreen() {
    val nav = LocalNav.current
    val v by app.store.version.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val list = remember(v, query) {
        app.store.customers().filter {
            query.isBlank() || listOf(it.name, it.company, it.city, it.phone, it.contactPerson).any { s -> s.contains(query, true) }
        }
    }
    TabScaffold(
        "Kunden",
        fab = { FloatingActionButton(onClick = { nav.go(Screen.CustomerEdit(null)) }) { Icon(Icons.Default.Add, "Neuer Kunde") } },
    ) {
        LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
            item { Field("Suchen", query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) }
            if (list.isEmpty()) item { Empty("Keine Kunden") }
            items(list, key = { it.id }) { c ->
                ItemCard(onClick = { nav.go(Screen.CustomerDetail(c.id)) }) {
                    Title(c.displayName)
                    Sub(c.address)
                    Sub(c.phone)
                }
            }
        }
    }
}

@Composable
fun CustomerDetailScreen(id: String) {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val v by app.store.version.collectAsState()
    val c = remember(v) { app.store.customer(id) }
    var confirm by remember { mutableStateOf(false) }
    if (c == null) {
        LaunchedEffect(Unit) { nav.back() }
        return
    }
    val jobs = remember(v) { app.store.jobs().filter { it.customerId == id }.sortedByDescending { it.number } }

    Scaffold(
        topBar = {
            Bar(c.displayName, onBack = { nav.back() }) {
                IconButton(onClick = { nav.go(Screen.CustomerEdit(id)) }) { Icon(Icons.Default.Edit, "Bearbeiten") }
                IconButton(onClick = { confirm = true }) { Icon(Icons.Default.Delete, "Löschen") }
            }
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { nav.go(Screen.JobEdit(null, id)) }) { Icon(Icons.Default.Add, "Neuer Auftrag") }
        },
    ) { p ->
        LazyColumn(Modifier.padding(p), contentPadding = PaddingValues(vertical = 8.dp)) {
            item {
                ItemCard {
                    if (c.company.isNotBlank()) { Sub("Firma"); Text(c.company) }
                    if (c.name.isNotBlank()) { Sub("Name"); Text(c.name) }
                    if (c.address.isNotBlank()) { Sub("Adresse"); Text(c.address) }
                    if (c.phone.isNotBlank()) { Sub("Telefon"); Text(c.phone) }
                    if (c.email.isNotBlank()) { Sub("E-Mail"); Text(c.email) }
                    Gap(6)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (c.phone.isNotBlank()) Button(onClick = {
                            ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${c.phone}")))
                        }) { Text("Anrufen") }
                        if (c.email.isNotBlank()) OutlinedButton(onClick = {
                            ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${c.email}")))
                        }) { Text("E-Mail") }
                        if (c.address.isNotBlank()) OutlinedButton(onClick = {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(c.address))))
                        }) { Text("Karte") }
                    }
                }
            }
            if (c.contactPerson.isNotBlank() || c.contactPhone.isNotBlank()) item {
                ItemCard {
                    Sub("Ansprechpartner")
                    Title(c.contactPerson)
                    Sub(c.contactPhone)
                    if (c.contactPhone.isNotBlank()) {
                        Gap(4)
                        OutlinedButton(onClick = {
                            ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${c.contactPhone}")))
                        }) { Text("Ansprechpartner anrufen") }
                    }
                }
            }
            if (c.notes.isNotBlank()) item { ItemCard { Sub("Notizen"); Text(c.notes) } }
            item { Section("Aufträge (${jobs.size})") }
            if (jobs.isEmpty()) item { Empty("Noch keine Aufträge") }
            items(jobs, key = { it.id }) { j -> JobCard(j) { nav.go(Screen.JobDetail(j.id)) } }
        }
    }
    if (confirm) ConfirmDialog(
        "Kunde „${c.displayName}“ löschen? Die Aufträge bleiben erhalten.",
        onConfirm = { app.store.delete(T.CUSTOMER, id); nav.back() },
        onDismiss = { confirm = false },
    )
}

@Composable
fun CustomerEditScreen(id: String?) {
    val nav = LocalNav.current
    val old = remember { app.store.customer(id) }
    var c by remember { mutableStateOf(old ?: Customer(id = newId())) }
    Scaffold(topBar = {
        Bar(if (old == null) "Neuer Kunde" else "Kunde bearbeiten", onBack = { nav.back() }) {
            IconButton(onClick = {
                app.store.save(c)
                if (old == null) nav.replace(Screen.CustomerDetail(c.id)) else nav.back()
            }, enabled = c.name.isNotBlank() || c.company.isNotBlank()) { Icon(Icons.Default.Check, "Speichern") }
        }
    }) { p ->
        Form(p) {
            Field("Firma", c.company, { c = c.copy(company = it) })
            Field("Name", c.name, { c = c.copy(name = it) })
            Field("Straße, Nr.", c.street, { c = c.copy(street = it) })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("PLZ", c.zip, { c = c.copy(zip = it) }, Modifier.weight(1f), keyboard = KeyboardType.Number)
                Field("Ort", c.city, { c = c.copy(city = it) }, Modifier.weight(2f))
            }
            Field("Telefon", c.phone, { c = c.copy(phone = it) }, keyboard = KeyboardType.Phone)
            Field("E-Mail", c.email, { c = c.copy(email = it) }, keyboard = KeyboardType.Email)
            Section("Ansprechpartner")
            Field("Name Ansprechpartner", c.contactPerson, { c = c.copy(contactPerson = it) })
            Field("Telefon Ansprechpartner", c.contactPhone, { c = c.copy(contactPhone = it) }, keyboard = KeyboardType.Phone)
            Field("Notizen", c.notes, { c = c.copy(notes = it) }, singleLine = false, minLines = 3)
        }
    }
}

// ================================================================= Termine
@Composable
fun AppointmentsScreen() {
    val nav = LocalNav.current
    val v by app.store.version.collectAsState()
    var onlyMine by rememberSaveable { mutableStateOf(false) }
    var showPast by rememberSaveable { mutableStateOf(false) }
    val me = app.prefs.userName
    val list = remember(v, onlyMine, showPast) {
        app.store.appointments()
            .filter { showPast || it.date >= today() }
            .filter { !onlyMine || me in it.assignees }
            .sortedWith(compareBy<Appointment> { it.date }.thenBy { it.start })
            .let { if (showPast) it.reversed() else it }
    }
    TabScaffold(
        "Termine",
        fab = { FloatingActionButton(onClick = { nav.go(Screen.AppointmentEdit(null)) }) { Icon(Icons.Default.Add, "Neuer Termin") } },
    ) {
        LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
            item {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = onlyMine, onClick = { onlyMine = !onlyMine }, label = { Text("Nur meine") })
                    FilterChip(selected = showPast, onClick = { showPast = !showPast }, label = { Text("Vergangene") })
                }
            }
            if (list.isEmpty()) item { Empty("Keine Termine") }
            list.groupBy { it.date }.forEach { (date, l) ->
                item(key = "h$date") {
                    Section((if (date == today()) "Heute · " else "") + fmtDay(date))
                }
                items(l, key = { it.id }) { a -> AppointmentCard(a, showJob = true) { nav.go(Screen.AppointmentEdit(a.id)) } }
            }
        }
    }
}

@Composable
fun AppointmentCard(a: Appointment, showJob: Boolean, onClick: () -> Unit) {
    ItemCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.padding(end = 12.dp)) {
                Text(a.start.ifBlank { "ganztg." }, fontWeight = FontWeight.Bold, color = Orange)
                val end = hmToMin(a.start)?.let { minToHm((it + a.durationMin) % (24 * 60)) }
                if (end != null) Sub(end)
            }
            Column(Modifier.weight(1f)) {
                Title(a.title.ifBlank { "Termin" })
                if (!showJob) Sub(fmtDay(a.date))
                if (showJob) app.store.job(a.jobId)?.let { j ->
                    Sub(listOf(j.title, app.store.customer(j.customerId)?.displayName ?: "").filter { it.isNotBlank() }.joinToString(" · "))
                }
                Sub(a.assignees.joinToString(", "))
            }
        }
    }
}

private val durations = listOf(30, 60, 90, 120, 180, 240, 360, 480, 600)

@Composable
fun AppointmentEditScreen(id: String?, jobId: String?, date: String?) {
    val nav = LocalNav.current
    val old = remember { app.store.get(T.APPOINTMENT, id, Appointment.serializer()) }
    var a by remember {
        mutableStateOf(
            old ?: Appointment(
                id = newId(),
                jobId = jobId,
                title = app.store.job(jobId)?.title ?: "",
                date = date ?: today(),
                start = "08:00",
                assignees = listOf(app.prefs.userName).filter { it.isNotBlank() },
            )
        )
    }
    var confirm by remember { mutableStateOf(false) }

    Scaffold(topBar = {
        Bar(if (old == null) "Neuer Termin" else "Termin", onBack = { nav.back() }) {
            if (old != null) IconButton(onClick = { confirm = true }) { Icon(Icons.Default.Delete, "Löschen") }
            IconButton(onClick = { app.store.save(a); nav.back() }, enabled = a.title.isNotBlank() && a.date.isNotBlank()) {
                Icon(Icons.Default.Check, "Speichern")
            }
        }
    }) { p ->
        Form(p) {
            Field("Titel *", a.title, { a = a.copy(title = it) })
            Picker("Auftrag", jobOptions(), a.jobId, { jid ->
                a = a.copy(jobId = jid, title = a.title.ifBlank { app.store.job(jid)?.title ?: "" })
            })
            DateField("Datum", a.date, { a = a.copy(date = it) }, allowEmpty = false)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TimeField("Beginn", a.start, { a = a.copy(start = it) }, Modifier.weight(1f))
                Picker(
                    "Dauer",
                    (durations + a.durationMin).distinct().sorted().map { it to if (it < 60) "$it Min" else "${fmtNum(it / 60.0)} Std" },
                    a.durationMin,
                    { a = a.copy(durationMin = it) },
                    Modifier.weight(1f),
                )
            }
            Sub("Mitarbeiter")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (userNames() + a.assignees).distinct().forEach { n ->
                    FilterChip(
                        selected = n in a.assignees,
                        onClick = { a = a.copy(assignees = if (n in a.assignees) a.assignees - n else a.assignees + n) },
                        label = { Text(n) },
                    )
                }
            }
            Field("Notizen", a.notes, { a = a.copy(notes = it) }, singleLine = false, minLines = 3)
            app.store.job(a.jobId)?.let { j ->
                OutlinedButton(onClick = { nav.go(Screen.JobDetail(j.id)) }) { Text("Auftrag öffnen") }
            }
        }
    }
    if (confirm) ConfirmDialog("Termin löschen?", onConfirm = { app.store.delete(T.APPOINTMENT, a.id); nav.back() }, onDismiss = { confirm = false })
}

// ================================================================= Lager
@Composable
fun StockScreen() {
    val nav = LocalNav.current
    val v by app.store.version.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("ALLE") }
    val list = remember(v, query, filter) {
        val stock = app.store.stock().filter { it.itemId != null }.groupBy { it.itemId!! }.mapValues { e -> e.value.sumOf { it.qty } }
        app.store.items()
            .map { it to (stock[it.id] ?: 0.0) }
            .filter { (i, _) -> query.isBlank() || listOf(i.name, i.articleNo, i.location).any { s -> s.contains(query, true) } }
            .filter { (i, _) -> filter == "ALLE" || i.supplyEnum.name == filter }
    }
    TabScaffold(
        "Material & Lager",
        fab = { FloatingActionButton(onClick = { nav.go(Screen.ItemEdit(null)) }) { Icon(Icons.Default.Add, "Neuer Artikel") } },
    ) {
        LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
            item {
                Field("Suchen", query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp))
                FlowRow(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (listOf("ALLE" to "Alle") + SupplyStatus.entries.map { it.name to it.label }).forEach { (k, l) ->
                        FilterChip(selected = filter == k, onClick = { filter = k }, label = { Text(l) })
                    }
                }
            }
            if (list.isEmpty()) item { Empty("Keine Artikel") }
            items(list, key = { it.first.id }) { (i, q) ->
                ItemCard(onClick = { nav.go(Screen.ItemDetail(i.id)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Title(i.name)
                            Sub(listOf(i.articleNo, i.location).filter { it.isNotBlank() }.joinToString(" · "))
                            Chip(i.supplyEnum.label, supplyColor(i.supplyEnum))
                        }
                        Text(" ${fmtNum(q)} ${i.unit}", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

fun supplyColor(s: SupplyStatus) = when (s) {
    SupplyStatus.BESORGT -> Ok
    SupplyStatus.NICHT_BESORGT -> Orange
    SupplyStatus.BESTELLEN -> Danger
}

@Composable
fun ItemDetailScreen(id: String) {
    val nav = LocalNav.current
    val v by app.store.version.collectAsState()
    val item = remember(v) { app.store.item(id) }
    var confirm by remember { mutableStateOf(false) }
    var delMove by remember { mutableStateOf<String?>(null) }
    if (item == null) {
        LaunchedEffect(Unit) { nav.back() }
        return
    }
    val moves = remember(v) { app.store.stock().filter { it.itemId == id }.sortedByDescending { it.date } }
    val qty = moves.sumOf { it.qty }

    Scaffold(topBar = {
        Bar(item.name, onBack = { nav.back() }) {
            IconButton(onClick = { nav.go(Screen.ItemEdit(id)) }) { Icon(Icons.Default.Edit, "Bearbeiten") }
            IconButton(onClick = { confirm = true }) { Icon(Icons.Default.Delete, "Löschen") }
        }
    }) { p ->
        LazyColumn(Modifier.padding(p), contentPadding = PaddingValues(vertical = 8.dp)) {
            item {
                ItemCard {
                    Sub("Status")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SupplyStatus.entries.forEach { st ->
                            FilterChip(
                                selected = item.supplyEnum == st,
                                onClick = { app.store.save(item.copy(supply = st.name)) },
                                label = { Text(st.label) },
                            )
                        }
                    }
                }
            }
            item {
                ItemCard {
                    Sub("Bestand")
                    Text("${fmtNum(qty)} ${item.unit}", fontWeight = FontWeight.Bold)
                    Sub(listOf(item.articleNo.let { if (it.isNotBlank()) "Art.-Nr. $it" else "" }, item.location).filter { it.isNotBlank() }.joinToString(" · "))
                    Sub(item.notes)
                    Gap(6)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { nav.go(Screen.StockEdit(null, id, true)) }) { Text("+ Zugang") }
                        OutlinedButton(onClick = { nav.go(Screen.StockEdit(null, id, false)) }) { Text("− Entnahme") }
                    }
                }
            }
            item { Section("Buchungen") }
            if (moves.isEmpty()) item { Empty("Noch keine Buchungen") }
            items(moves, key = { it.id }) { m ->
                ItemCard(onClick = { delMove = m.id }) {
                    Row {
                        Column(Modifier.weight(1f)) {
                            Title(if (m.qty >= 0) "Zugang" else (app.store.job(m.jobId)?.title ?: "Entnahme"))
                            Sub(listOf(fmtDate(m.date), m.userName, m.note).filter { it.isNotBlank() }.joinToString(" · "))
                        }
                        Text((if (m.qty >= 0) "+" else "") + fmtNum(m.qty), fontWeight = FontWeight.Bold, color = if (m.qty >= 0) Ok else Orange)
                    }
                }
            }
        }
    }
    if (confirm) ConfirmDialog(
        "Artikel „${item.name}“ löschen?",
        onConfirm = { app.store.delete(T.ITEM, id); nav.back() },
        onDismiss = { confirm = false },
    )
    delMove?.let { d ->
        ConfirmDialog("Diese Buchung löschen?", onConfirm = { app.store.delete(T.STOCK, d) }, onDismiss = { delMove = null })
    }
}

@Composable
fun ItemEditScreen(id: String?) {
    val nav = LocalNav.current
    val old = remember { app.store.item(id) }
    var i by remember { mutableStateOf(old ?: Item(id = newId())) }
    var initial by remember { mutableStateOf("") }
    Scaffold(topBar = {
        Bar(if (old == null) "Neuer Artikel" else "Artikel bearbeiten", onBack = { nav.back() }) {
            IconButton(onClick = {
                app.store.save(i)
                val q = parseNum(initial) ?: 0.0
                if (old == null && q != 0.0) {
                    app.store.save(StockMove(id = newId(), itemId = i.id, qty = q, note = "Anfangsbestand", date = today(), userName = app.prefs.userName))
                }
                if (old == null) nav.replace(Screen.ItemDetail(i.id)) else nav.back()
            }, enabled = i.name.isNotBlank()) { Icon(Icons.Default.Check, "Speichern") }
        }
    }) { p ->
        Form(p) {
            Field("Bezeichnung *", i.name, { i = i.copy(name = it) })
            Field("Artikelnummer", i.articleNo, { i = i.copy(articleNo = it) })
            Field("Einheit", i.unit, { i = i.copy(unit = it) })
            Picker("Status", SupplyStatus.entries.map { it.name to it.label }, i.supply, { i = i.copy(supply = it) })
            if (old == null) Field("Anfangsbestand", initial, { initial = it }, keyboard = KeyboardType.Decimal)
            Field("Lagerort", i.location, { i = i.copy(location = it) })
            Field("Notizen", i.notes, { i = i.copy(notes = it) }, singleLine = false, minLines = 2)
        }
    }
}

// ================================================================= Zeiten-Übersicht
@Composable
fun TimesScreen() {
    val nav = LocalNav.current
    val v by app.store.version.collectAsState()
    var month by rememberSaveable { mutableStateOf(LocalDate.now().withDayOfMonth(1).toString()) }
    var user by rememberSaveable { mutableStateOf("") }
    val m = parseDate(month) ?: LocalDate.now().withDayOfMonth(1)
    val prefix = month.take(7)
    val all = remember(v, month) { app.store.times().filter { it.date.startsWith(prefix) } }
    val names = all.map { it.userName }.distinct().sorted()
    val list = all.filter { user.isBlank() || it.userName == user }.sortedWith(compareByDescending<de.handwerker.app.data.TimeEntry> { it.date }.thenByDescending { it.from })

    Scaffold(
        topBar = { Bar("Zeiten", onBack = { nav.back() }) },
        floatingActionButton = { FloatingActionButton(onClick = { nav.go(Screen.TimeEdit(null)) }) { Icon(Icons.Default.Add, "Zeit erfassen") } },
    ) { p ->
        LazyColumn(Modifier.padding(p), contentPadding = PaddingValues(bottom = 88.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { month = m.minusMonths(1).toString() }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Vormonat") }
                    Text(fmtMonth(m), Modifier.weight(1f), fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    IconButton(onClick = { month = m.plusMonths(1).toString() }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Nächster Monat") }
                }
                Picker("Mitarbeiter", listOf("" to "Alle") + names.map { it to it }, user, { user = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp))
            }
            item {
                ItemCard {
                    Title("Summe: ${fmtHours(list.sumOf { it.minutes })}")
                    if (user.isBlank()) all.groupBy { it.userName }.toSortedMap().forEach { (n, l) -> Sub("${n.ifBlank { "?" }}: ${fmtHours(l.sumOf { it.minutes })}") }
                }
            }
            if (list.isEmpty()) item { Empty("Keine Zeiten in diesem Monat") }
            items(list, key = { it.id }) { t -> TimeCard(t, showJob = true) { nav.go(Screen.TimeEdit(t.id)) } }
        }
    }
}
