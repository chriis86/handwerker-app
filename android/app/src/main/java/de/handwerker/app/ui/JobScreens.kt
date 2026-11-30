@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package de.handwerker.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import de.handwerker.app.data.Appointment
import de.handwerker.app.data.Job
import de.handwerker.app.data.JobStatus
import de.handwerker.app.data.Photo
import de.handwerker.app.data.T
import de.handwerker.app.data.TimeEntry
import de.handwerker.app.data.newId
import de.handwerker.app.util.Photos
import de.handwerker.app.util.fmtDate
import de.handwerker.app.util.fmtDay
import de.handwerker.app.util.fmtHours
import de.handwerker.app.util.fmtNum
import de.handwerker.app.util.today
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

fun statusColor(s: JobStatus): Color = when (s) {
    JobStatus.ANFRAGE -> Color(0xFF38BDF8)
    JobStatus.GEPLANT -> Color(0xFFA78BFA)
    JobStatus.IN_ARBEIT -> Orange
    JobStatus.ERLEDIGT -> Ok
    JobStatus.ABGERECHNET -> Muted
}

fun nextJobNumber(): String {
    val year = LocalDate.now().year
    val max = app.store.jobs().mapNotNull {
        val p = it.number.split("-")
        if (p.size == 2 && p[0] == year.toString()) p[1].toIntOrNull() else null
    }.maxOrNull() ?: 0
    return "%d-%03d".format(year, max + 1)
}

// ---------------------------------------------------------------- Liste
@Composable
fun JobsScreen() {
    val nav = LocalNav.current
    val v by app.store.version.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("OFFEN") }

    val jobs = remember(v, query, filter) {
        app.store.jobs()
            .filter {
                when (filter) {
                    "OFFEN" -> it.statusEnum !in setOf(JobStatus.ERLEDIGT, JobStatus.ABGERECHNET)
                    "ALLE" -> true
                    else -> it.status == filter
                }
            }
            .filter {
                query.isBlank() || listOf(it.title, it.number, it.address, app.store.customer(it.customerId)?.displayName ?: "")
                    .any { s -> s.contains(query, ignoreCase = true) }
            }
            .sortedWith(compareBy<Job> { it.statusEnum.ordinal }.thenByDescending { it.number })
    }

    TabScaffold(
        "Aufträge",
        fab = { FloatingActionButton(onClick = { nav.go(Screen.JobEdit(null)) }) { Icon(Icons.Default.Add, "Neuer Auftrag") } },
    ) {
        LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
            item { TimerBanner() }
            item {
                Field("Suchen", query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp))
                FlowRow(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (listOf("OFFEN" to "Offen", "ALLE" to "Alle") + JobStatus.entries.map { it.name to it.label }).forEach { (k, l) ->
                        FilterChip(selected = filter == k, onClick = { filter = k }, label = { Text(l) })
                    }
                }
            }
            if (jobs.isEmpty()) item { Empty("Keine Aufträge") }
            items(jobs, key = { it.id }) { j -> JobCard(j) { nav.go(Screen.JobDetail(j.id)) } }
        }
    }
}

@Composable
fun JobCard(j: Job, onClick: () -> Unit) {
    ItemCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Title(j.title.ifBlank { "(ohne Titel)" })
                Sub(listOf(j.number, app.store.customer(j.customerId)?.displayName ?: "").filter { it.isNotBlank() }.joinToString(" · "))
                Sub(j.address)
            }
            Chip(j.statusEnum.label, statusColor(j.statusEnum))
        }
    }
}

/** Zeigt die laufende Stoppuhr an */
@Composable
fun TimerBanner() {
    val nav = LocalNav.current
    val running = rememberTimer()
    if (running.jobId.isBlank()) return
    val job = app.store.job(running.jobId)
    ItemCard(onClick = { nav.go(Screen.JobDetail(running.jobId)) }) {
        Text("⏱ Stoppuhr läuft: ${fmtHours(running.minutes)}", color = Orange, fontWeight = FontWeight.Bold)
        Sub(job?.title ?: "")
    }
}

data class TimerState(val jobId: String, val start: Long, val minutes: Int)

@Composable
fun rememberTimer(): TimerState {
    var tick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val v by app.store.version.collectAsState()
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            tick = System.currentTimeMillis()
        }
    }
    val id = if (v >= 0) app.prefs.timerJobId else ""
    val start = app.prefs.timerStart
    return TimerState(id, start, if (id.isBlank()) 0 else ((tick - start) / 60000).toInt().coerceAtLeast(0))
}

// ---------------------------------------------------------------- Bearbeiten
@Composable
fun JobEditScreen(id: String?, presetCustomer: String?) {
    val nav = LocalNav.current
    val old = remember { app.store.job(id) }
    var j by remember {
        mutableStateOf(
            old ?: Job(
                id = newId(),
                number = nextJobNumber(),
                customerId = presetCustomer,
                address = app.store.customer(presetCustomer)?.address ?: "",
                createdBy = app.prefs.userName,
            )
        )
    }
    val customers = remember { app.store.customers() }

    Scaffold(topBar = {
        Bar(if (old == null) "Neuer Auftrag" else "Auftrag bearbeiten", onBack = { nav.back() }) {
            IconButton(onClick = {
                app.store.save(j)
                if (old == null) nav.replace(Screen.JobDetail(j.id)) else nav.back()
            }, enabled = j.title.isNotBlank()) { Icon(Icons.Default.Check, "Speichern") }
        }
    }) { p ->
        Form(p) {
            Field("Titel *", j.title, { j = j.copy(title = it) })
            Field("Auftragsnummer", j.number, { j = j.copy(number = it) })
            Picker(
                "Kunde",
                listOf<Pair<String?, String>>(null to "— kein Kunde —") + customers.map { it.id to it.displayName },
                j.customerId,
                { cid ->
                    val c = app.store.customer(cid)
                    j = j.copy(customerId = cid, address = if (j.address.isBlank()) c?.address ?: "" else j.address)
                },
            )
            Field("Einsatzort / Adresse", j.address, { j = j.copy(address = it) })
            Picker("Status", JobStatus.entries.map { it.name to it.label }, j.status, { j = j.copy(status = it) })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField("Beginn", j.startDate, { j = j.copy(startDate = it) }, Modifier.weight(1f))
                DateField("Ende", j.endDate, { j = j.copy(endDate = it) }, Modifier.weight(1f))
            }
            Field("Beschreibung / Leistungen", j.description, { j = j.copy(description = it) }, singleLine = false, minLines = 4)
        }
    }
}

// ---------------------------------------------------------------- Detail
private val jobTabs = listOf("Info", "Zeiten", "Material", "Fotos", "Aufmaß", "Termine")

@Composable
fun JobDetailScreen(id: String) {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val v by app.store.version.collectAsState()
    val job = remember(v) { app.store.job(id) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var confirmDelete by remember { mutableStateOf(false) }
    var cameraPath by rememberSaveable { mutableStateOf<String?>(null) }

    if (job == null) {
        LaunchedEffect(Unit) { nav.back() }
        return
    }

    fun addPhoto(src: Uri) {
        scope.launch {
            val pid = newId()
            val ok = withContext(Dispatchers.IO) { Photos.importImage(ctx, src, app.store.photoFile(pid)) }
            if (ok) {
                app.store.setUploaded(pid, false)
                app.store.save(Photo(pid, jobId = id, date = today(), userName = app.prefs.userName))
            }
        }
    }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val path = cameraPath
        if (ok && path != null) addPhoto(Uri.fromFile(File(path)))
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        uris.forEach { addPhoto(it) }
    }

    Scaffold(
        topBar = {
            Bar(job.title.ifBlank { "Auftrag" }, onBack = { nav.back() }) {
                IconButton(onClick = { nav.go(Screen.JobEdit(id)) }) { Icon(Icons.Default.Edit, "Bearbeiten") }
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Löschen") }
            }
        },
        floatingActionButton = {
            if (tab in 1..5 && tab != 3) FloatingActionButton(onClick = {
                when (tab) {
                    1 -> nav.go(Screen.TimeEdit(null, id))
                    2 -> nav.go(Screen.StockEdit(id, null, false))
                    4 -> nav.go(Screen.MeasureEdit(null, id))
                    5 -> nav.go(Screen.AppointmentEdit(null, id))
                }
            }) { Icon(Icons.Default.Add, "Hinzufügen") }
        },
    ) { p ->
        Column(Modifier.padding(p).fillMaxSize()) {
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp, containerColor = MaterialTheme.colorScheme.surfaceVariant) {
                jobTabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
            }
            when (tab) {
                0 -> JobInfo(job)
                1 -> JobTimes(id)
                2 -> JobMaterial(id)
                3 -> JobPhotos(
                    id,
                    onCamera = {
                        val (f, uri) = Photos.cameraTarget(ctx)
                        cameraPath = f.absolutePath
                        camera.launch(uri)
                    },
                    onGallery = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                )
                4 -> JobMeasures(id)
                5 -> JobAppointments(id)
            }
        }
    }

    if (confirmDelete) ConfirmDialog(
        "Auftrag „${job.title}“ löschen? Zeiten, Fotos und Aufmaß bleiben gespeichert, sind dann aber keinem Auftrag mehr zugeordnet.",
        onConfirm = { app.store.delete(T.JOB, id); nav.back() },
        onDismiss = { confirmDelete = false },
    )
}

@Composable
private fun JobInfo(job: Job) {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val customer = app.store.customer(job.customerId)
    val timer = rememberTimer()

    LazyColumn(contentPadding = PaddingValues(vertical = 8.dp, horizontal = 0.dp)) {
        item {
            ItemCard {
                Sub("Status")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    JobStatus.entries.forEach { s ->
                        FilterChip(
                            selected = job.statusEnum == s,
                            onClick = { app.store.save(job.copy(status = s.name)) },
                            label = { Text(s.label) },
                        )
                    }
                }
            }
        }
        item {
            ItemCard {
                Title("Stoppuhr")
                when {
                    timer.jobId == job.id -> {
                        Text("Läuft seit ${fmtHours(timer.minutes)}", color = Orange, fontWeight = FontWeight.Bold)
                        Gap(4)
                        Button(
                            onClick = {
                                val start = Instant.ofEpochMilli(timer.start).atZone(ZoneId.systemDefault())
                                val end = java.time.ZonedDateTime.now()
                                val e = TimeEntry(
                                    id = newId(),
                                    jobId = job.id,
                                    userId = app.prefs.userId,
                                    userName = app.prefs.userName,
                                    date = start.toLocalDate().toString(),
                                    from = "%02d:%02d".format(start.hour, start.minute),
                                    to = "%02d:%02d".format(end.hour, end.minute),
                                    minutes = timer.minutes,
                                )
                                app.prefs.timerJobId = ""
                                app.prefs.timerStart = 0
                                app.store.save(e)
                                nav.go(Screen.TimeEdit(e.id))
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Danger),
                        ) { Text("■  Stopp & Zeit speichern") }
                    }
                    timer.jobId.isNotBlank() -> Sub("Läuft gerade bei einem anderen Auftrag: ${app.store.job(timer.jobId)?.title ?: ""}")
                    else -> Button(onClick = {
                        app.prefs.timerJobId = job.id
                        app.prefs.timerStart = System.currentTimeMillis()
                        app.store.notifyChanged()
                    }) {
                        Icon(Icons.Default.PlayArrow, null); Text(" Start")
                    }
                }
            }
        }
        item {
            ItemCard(onClick = customer?.let { c -> { nav.go(Screen.CustomerDetail(c.id)) } }) {
                Sub("Kunde")
                Title(customer?.displayName ?: "—")
                customer?.let { c ->
                    Sub(c.phone)
                    if (c.phone.isNotBlank()) {
                        Gap(4)
                        OutlinedButton(onClick = {
                            ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${c.phone}")))
                        }) { Text("Anrufen") }
                    }
                }
            }
        }
        if (job.address.isNotBlank()) item {
            ItemCard(onClick = {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(job.address))))
            }) {
                Sub("Einsatzort (antippen für Navigation)")
                Title(job.address)
            }
        }
        item {
            ItemCard {
                Sub("Auftragsnummer"); Text(job.number.ifBlank { "—" })
                Gap(4)
                Sub("Zeitraum")
                Text(listOf(fmtDate(job.startDate), fmtDate(job.endDate)).filter { it.isNotBlank() }.joinToString(" – ").ifBlank { "—" })
                if (job.createdBy.isNotBlank()) { Gap(4); Sub("Angelegt von ${job.createdBy}") }
            }
        }
        if (job.description.isNotBlank()) item {
            ItemCard {
                Sub("Beschreibung")
                Text(job.description)
            }
        }
        item {
            val mins = app.store.times().filter { it.jobId == job.id }.sumOf { it.minutes }
            val photos = app.store.photos().count { it.jobId == job.id }
            ItemCard {
                Sub("Übersicht")
                Text("Arbeitszeit: ${fmtHours(mins)} · Fotos: $photos")
            }
        }
    }
}

@Composable
private fun JobTimes(jobId: String) {
    val nav = LocalNav.current
    val v by app.store.version.collectAsState()
    val list = remember(v) { app.store.times().filter { it.jobId == jobId }.sortedWith(compareByDescending<TimeEntry> { it.date }.thenByDescending { it.from }) }
    LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
        item {
            val byUser = list.groupBy { it.userName }.mapValues { e -> e.value.sumOf { it.minutes } }
            ItemCard {
                Title("Gesamt: ${fmtHours(list.sumOf { it.minutes })}")
                byUser.forEach { (u, m) -> Sub("${u.ifBlank { "?" }}: ${fmtHours(m)}") }
            }
        }
        if (list.isEmpty()) item { Empty("Noch keine Zeiten erfasst") }
        items(list, key = { it.id }) { t -> TimeCard(t, showJob = false) { nav.go(Screen.TimeEdit(t.id)) } }
    }
}

@Composable
fun TimeCard(t: TimeEntry, showJob: Boolean, onClick: () -> Unit) {
    ItemCard(onClick = onClick) {
        Row {
            Column(Modifier.weight(1f)) {
                Title("${fmtDay(t.date)}  ${t.from}–${t.to}")
                Sub(listOf(t.userName, t.activity).filter { it.isNotBlank() }.joinToString(" · "))
                if (showJob) Sub(app.store.job(t.jobId)?.title ?: "ohne Auftrag")
            }
            Text(fmtHours(t.minutes), fontWeight = FontWeight.Bold, color = Orange)
        }
    }
}

@Composable
private fun JobMaterial(jobId: String) {
    val v by app.store.version.collectAsState()
    val list = remember(v) { app.store.stock().filter { it.jobId == jobId }.sortedByDescending { it.date } }
    var del by remember { mutableStateOf<String?>(null) }
    LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
        if (list.isEmpty()) item { Empty("Noch kein Material verbraucht") }
        else item {
            val sum = list.groupBy { (app.store.item(it.itemId)?.name ?: it.name) to (app.store.item(it.itemId)?.unit ?: it.unit) }
                .mapValues { e -> -e.value.sumOf { it.qty } }
            ItemCard {
                Title("Summe")
                sum.forEach { (k, q) -> Sub("${k.first}: ${fmtNum(q)} ${k.second}") }
            }
        }
        items(list, key = { it.id }) { s ->
            val item = app.store.item(s.itemId)
            ItemCard(onClick = { del = s.id }) {
                Row {
                    Column(Modifier.weight(1f)) {
                        Title(item?.name ?: s.name)
                        Sub(listOf(fmtDate(s.date), s.userName, s.note).filter { it.isNotBlank() }.joinToString(" · "))
                    }
                    Text("${fmtNum(-s.qty)} ${item?.unit ?: s.unit}", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
    del?.let { d ->
        ConfirmDialog("Diese Materialbuchung löschen? Der Lagerbestand wird wieder gutgeschrieben.",
            onConfirm = { app.store.delete(T.STOCK, d) }, onDismiss = { del = null })
    }
}

@Composable
private fun JobPhotos(jobId: String, onCamera: () -> Unit, onGallery: () -> Unit) {
    val nav = LocalNav.current
    val v by app.store.version.collectAsState()
    val list = remember(v) { app.store.photos().filter { it.jobId == jobId }.sortedByDescending { it.date } }
    Column {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onCamera) { Text("📷  Foto aufnehmen") }
            OutlinedButton(onClick = onGallery) { Text("Aus Galerie") }
        }
        if (list.isEmpty()) Empty("Noch keine Fotos")
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(list, key = { it.id }) { ph -> PhotoThumb(ph) { nav.go(Screen.PhotoView(ph.id)) } }
        }
    }
}

@Composable
fun PhotoThumb(ph: Photo, onClick: () -> Unit) {
    val f = app.store.photoFile(ph.id)
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (f.exists()) {
            AsyncImage(model = f, contentDescription = ph.note, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text("wird geladen …", color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
fun PhotoViewScreen(id: String) {
    val nav = LocalNav.current
    val ph = remember { app.store.get(T.PHOTO, id, Photo.serializer()) }
    if (ph == null) {
        LaunchedEffect(Unit) { nav.back() }
        return
    }
    var note by remember { mutableStateOf(ph.note) }
    var confirm by remember { mutableStateOf(false) }
    Scaffold(topBar = {
        Bar("Foto", onBack = { if (note != ph.note) app.store.save(ph.copy(note = note)); nav.back() }) {
            IconButton(onClick = { confirm = true }) { Icon(Icons.Default.Delete, "Löschen") }
        }
    }) { p ->
        Form(p) {
            val f = app.store.photoFile(id)
            if (f.exists()) AsyncImage(model = f, contentDescription = null, modifier = Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
            else Empty("Foto wird beim nächsten Abgleich geladen")
            Sub("${fmtDate(ph.date)} · ${ph.userName}")
            Field("Notiz", note, { note = it }, singleLine = false, minLines = 2)
            Button(onClick = { app.store.save(ph.copy(note = note)); nav.back() }) { Text("Notiz speichern") }
        }
    }
    if (confirm) ConfirmDialog("Foto löschen?", onConfirm = { app.store.delete(T.PHOTO, id); nav.back() }, onDismiss = { confirm = false })
}

@Composable
private fun JobMeasures(jobId: String) {
    val nav = LocalNav.current
    val v by app.store.version.collectAsState()
    val list = remember(v) { app.store.measures().filter { it.jobId == jobId }.sortedBy { it.createdAt } }
    LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
        if (list.isEmpty()) item { Empty("Noch kein Aufmaß") }
        else item {
            ItemCard {
                Title("Summe")
                list.groupBy { it.unit }.forEach { (u, l) -> Sub("${fmtNum(l.sumOf { it.result })} $u") }
            }
        }
        items(list, key = { it.id }) { m ->
            ItemCard(onClick = { nav.go(Screen.MeasureEdit(m.id, jobId)) }) {
                Row {
                    Column(Modifier.weight(1f)) {
                        Title(m.title.ifBlank { "Position" })
                        val dims = listOfNotNull(m.a, m.b, m.c).joinToString(" × ") { fmtNum(it) }
                        Sub(listOf(dims, if (m.count != 1.0) "× ${fmtNum(m.count)} Stk" else "").filter { it.isNotBlank() }.joinToString(" "))
                        Sub(m.note)
                    }
                    Text("${fmtNum(m.result)} ${m.unit}", fontWeight = FontWeight.Bold, color = Orange)
                }
            }
        }
    }
}

@Composable
private fun JobAppointments(jobId: String) {
    val nav = LocalNav.current
    val v by app.store.version.collectAsState()
    val list = remember(v) { app.store.appointments().filter { it.jobId == jobId }.sortedWith(compareBy<Appointment> { it.date }.thenBy { it.start }) }
    LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
        if (list.isEmpty()) item { Empty("Keine Termine") }
        items(list, key = { it.id }) { a -> AppointmentCard(a, showJob = false) { nav.go(Screen.AppointmentEdit(a.id)) } }
    }
}
