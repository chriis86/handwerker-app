@file:OptIn(ExperimentalMaterial3Api::class)

package de.handwerker.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.handwerker.app.data.Measure
import de.handwerker.app.data.StockMove
import de.handwerker.app.data.T
import de.handwerker.app.data.TimeEntry
import de.handwerker.app.data.newId
import de.handwerker.app.util.fmtHours
import de.handwerker.app.util.fmtNum
import de.handwerker.app.util.hmToMin
import de.handwerker.app.util.parseNum
import de.handwerker.app.util.today

fun jobOptions(): List<Pair<String?, String>> =
    listOf<Pair<String?, String>>(null to "— kein Auftrag —") +
        app.store.jobs().sortedByDescending { it.number }.map { it.id to listOf(it.number, it.title).filter { s -> s.isNotBlank() }.joinToString(" · ") }

fun userNames(): List<String> =
    (app.prefs.users.filter { it.active }.map { it.displayName } + app.prefs.userName).filter { it.isNotBlank() }.distinct().sorted()

// ---------------------------------------------------------------- Zeiteintrag
@Composable
fun TimeEditScreen(id: String?, jobId: String?) {
    val nav = LocalNav.current
    val old = remember { app.store.get(T.TIME, id, TimeEntry.serializer()) }
    var t by remember {
        mutableStateOf(
            old ?: TimeEntry(
                id = newId(), jobId = jobId, userId = app.prefs.userId, userName = app.prefs.userName,
                date = today(), from = "07:00", to = "", pauseMin = 0,
            )
        )
    }
    var pause by remember { mutableStateOf(if (t.pauseMin > 0) t.pauseMin.toString() else "") }
    var hours by remember { mutableStateOf(if (old != null && old.from.isBlank()) fmtNum(old.minutes / 60.0) else "") }
    var confirm by remember { mutableStateOf(false) }

    val fromMin = hmToMin(t.from)
    val toMin = hmToMin(t.to)
    val pauseMin = pause.toIntOrNull() ?: 0
    val minutes = if (fromMin != null && toMin != null) {
        var d = toMin - fromMin
        if (d < 0) d += 24 * 60
        (d - pauseMin).coerceAtLeast(0)
    } else ((parseNum(hours) ?: 0.0) * 60).toInt()

    Scaffold(topBar = {
        Bar(if (old == null) "Zeit erfassen" else "Zeit bearbeiten", onBack = { nav.back() }) {
            if (old != null) IconButton(onClick = { confirm = true }) { Icon(Icons.Default.Delete, "Löschen") }
            IconButton(onClick = {
                val uid = app.prefs.users.firstOrNull { it.displayName == t.userName }?.id ?: t.userId
                app.store.save(t.copy(pauseMin = pauseMin, minutes = minutes, userId = uid))
                nav.back()
            }, enabled = minutes > 0) { Icon(Icons.Default.Check, "Speichern") }
        }
    }) { p ->
        Form(p) {
            Picker("Auftrag", jobOptions(), t.jobId, { t = t.copy(jobId = it) })
            Picker("Mitarbeiter", userNames().map { it to it }, t.userName, { t = t.copy(userName = it) })
            DateField("Datum", t.date, { t = t.copy(date = it) }, allowEmpty = false)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TimeField("Von", t.from, { t = t.copy(from = it) }, Modifier.weight(1f))
                TimeField("Bis", t.to, { t = t.copy(to = it) }, Modifier.weight(1f))
            }
            Field("Pause (Minuten)", pause, { pause = it.filter(Char::isDigit) }, keyboard = KeyboardType.Number)
            if (fromMin == null || toMin == null) {
                Field("oder Dauer in Stunden (z. B. 2,5)", hours, { hours = it }, keyboard = KeyboardType.Decimal)
            }
            Field("Tätigkeit", t.activity, { t = t.copy(activity = it) }, singleLine = false, minLines = 2)
            Text("Arbeitszeit: ${fmtHours(minutes)}", color = Orange, fontWeight = FontWeight.Bold)
        }
    }
    if (confirm) ConfirmDialog("Zeiteintrag löschen?", onConfirm = { app.store.delete(T.TIME, t.id); nav.back() }, onDismiss = { confirm = false })
}

// ---------------------------------------------------------------- Aufmaß
private val units = listOf("m", "m²", "m³", "lfm", "Stk", "kg", "t", "psch")

@Composable
fun MeasureEditScreen(id: String?, jobId: String) {
    val nav = LocalNav.current
    val old = remember { app.store.get(T.MEASURE, id, Measure.serializer()) }
    val base = old ?: Measure(id = newId(), jobId = jobId, createdAt = System.currentTimeMillis())
    var title by remember { mutableStateOf(base.title) }
    var a by remember { mutableStateOf(base.a?.let { fmtNum(it) } ?: "") }
    var b by remember { mutableStateOf(base.b?.let { fmtNum(it) } ?: "") }
    var c by remember { mutableStateOf(base.c?.let { fmtNum(it) } ?: "") }
    var count by remember { mutableStateOf(fmtNum(base.count)) }
    var unit by remember { mutableStateOf(base.unit) }
    var note by remember { mutableStateOf(base.note) }
    var confirm by remember { mutableStateOf(false) }

    val m = base.copy(
        title = title, a = parseNum(a), b = parseNum(b), c = parseNum(c),
        count = parseNum(count) ?: 1.0, unit = unit, note = note,
    )

    Scaffold(topBar = {
        Bar(if (old == null) "Aufmaß-Position" else "Position bearbeiten", onBack = { nav.back() }) {
            if (old != null) IconButton(onClick = { confirm = true }) { Icon(Icons.Default.Delete, "Löschen") }
            IconButton(onClick = { app.store.save(m); nav.back() }) { Icon(Icons.Default.Check, "Speichern") }
        }
    }) { p ->
        Form(p) {
            Field("Bezeichnung (z. B. Geländer Treppe EG)", title, { title = it })
            Picker("Einheit", units.map { it to it }, unit, { unit = it })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("Länge", a, { a = it }, Modifier.weight(1f), keyboard = KeyboardType.Decimal)
                Field("Breite", b, { b = it }, Modifier.weight(1f), keyboard = KeyboardType.Decimal)
                Field("Höhe", c, { c = it }, Modifier.weight(1f), keyboard = KeyboardType.Decimal)
            }
            Field("Anzahl", count, { count = it }, keyboard = KeyboardType.Decimal)
            Field("Notiz", note, { note = it }, singleLine = false, minLines = 2)
            Sub("Leere Felder werden nicht mitgerechnet. Ergebnis = Länge × Breite × Höhe × Anzahl")
            Text("Ergebnis: ${fmtNum(m.result)} $unit", color = Orange, fontWeight = FontWeight.Bold)
        }
    }
    if (confirm) ConfirmDialog("Position löschen?", onConfirm = { app.store.delete(T.MEASURE, base.id); nav.back() }, onDismiss = { confirm = false })
}

// ---------------------------------------------------------------- Lagerbuchung
@Composable
fun StockEditScreen(jobId: String?, itemId: String?, incoming: Boolean) {
    val nav = LocalNav.current
    val items = remember { app.store.items() }
    var selItem by remember { mutableStateOf(itemId ?: if (incoming) null else items.firstOrNull()?.id) }
    var job by remember { mutableStateOf(jobId) }
    var freeName by remember { mutableStateOf("") }
    var freeUnit by remember { mutableStateOf("Stk") }
    var qty by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(today()) }
    val item = app.store.item(selItem)
    val q = parseNum(qty) ?: 0.0
    val valid = q > 0 && (item != null || freeName.isNotBlank())

    Scaffold(topBar = {
        Bar(if (incoming) "Zugang buchen" else "Material entnehmen", onBack = { nav.back() }) {
            IconButton(onClick = {
                app.store.save(
                    StockMove(
                        id = newId(),
                        itemId = item?.id,
                        name = if (item == null) freeName.trim() else "",
                        unit = if (item == null) freeUnit.trim() else "",
                        qty = if (incoming) q else -q,
                        jobId = if (incoming) null else job,
                        note = note.trim(),
                        date = date,
                        userName = app.prefs.userName,
                    )
                )
                nav.back()
            }, enabled = valid) { Icon(Icons.Default.Check, "Speichern") }
        }
    }) { p ->
        Form(p) {
            if (incoming) {
                Title(item?.name ?: "")
            } else {
                Picker(
                    "Material",
                    items.map<_, Pair<String?, String>> { it.id to "${it.name} (Bestand ${fmtNum(app.store.stockOf(it.id))} ${it.unit})" } +
                        listOf<Pair<String?, String>>(null to "Freies Material (nicht im Lager)"),
                    selItem,
                    { selItem = it },
                )
                if (item == null) {
                    Field("Bezeichnung", freeName, { freeName = it })
                    Field("Einheit", freeUnit, { freeUnit = it })
                }
                Picker("Für Auftrag", jobOptions(), job, { job = it })
            }
            Field("Menge" + (item?.let { " (${it.unit})" } ?: ""), qty, { qty = it }, keyboard = KeyboardType.Decimal)
            DateField("Datum", date, { date = it }, allowEmpty = false)
            Field("Notiz", note, { note = it })
            item?.let {
                val now = app.store.stockOf(it.id)
                Sub("Bestand jetzt: ${fmtNum(now)} ${it.unit} → danach: ${fmtNum(if (incoming) now + q else now - q)} ${it.unit}")
            }
        }
    }
}
