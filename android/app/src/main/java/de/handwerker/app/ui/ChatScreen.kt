@file:OptIn(ExperimentalMaterial3Api::class)

package de.handwerker.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Email
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.handwerker.app.data.Message
import de.handwerker.app.data.T
import de.handwerker.app.data.newId
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun chatTime(ms: Long): String {
    val dt = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    return if (dt.toLocalDate() == LocalDate.now()) dt.format(DateTimeFormatter.ofPattern("HH:mm"))
    else dt.format(DateTimeFormatter.ofPattern("dd.MM. HH:mm"))
}

/** Anzahl ungelesener Nachrichten von anderen */
@Composable
fun rememberUnread(): Int {
    val v by app.store.version.collectAsState()
    return remember(v) {
        val read = app.prefs.chatRead
        val me = app.prefs.userId
        app.store.messages().count { it.createdAt > read && it.userId != me }
    }
}

/** Chat-Symbol oben in der Leiste, mit Zahl für ungelesene Nachrichten */
@Composable
fun ChatButton() {
    val nav = LocalNav.current
    val unread = rememberUnread()
    IconButton(onClick = { nav.go(Screen.Chat) }) {
        BadgedBox(badge = { if (unread > 0) Badge { Text(if (unread > 99) "99+" else unread.toString()) } }) {
            Icon(Icons.Default.Email, "Team-Chat")
        }
    }
}

@Composable
fun ChatScreen() {
    val nav = LocalNav.current
    val v by app.store.version.collectAsState()
    val messages = remember(v) { app.store.messages() }
    var text by remember { mutableStateOf("") }
    var delete by remember { mutableStateOf<Message?>(null) }
    val listState = rememberLazyListState()
    val me = app.prefs.userId

    // Solange der Chat offen ist: alle 5 Sekunden abgleichen
    LaunchedEffect(Unit) {
        while (true) {
            if (app.foreground.value) app.sync.run()
            delay(5000)
        }
    }
    // Als gelesen markieren und nach unten scrollen
    LaunchedEffect(messages.size) {
        app.prefs.chatRead = maxOf(app.prefs.chatRead, messages.maxOfOrNull { it.createdAt } ?: 0)
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    fun send() {
        val t = text.trim()
        if (t.isEmpty()) return
        val now = System.currentTimeMillis()
        app.store.save(Message(newId(), t, app.prefs.userId, app.prefs.userName, now))
        app.prefs.chatRead = now
        text = ""
        app.sync.syncNow()
    }

    Scaffold(topBar = { Bar("Team-Chat", onBack = { nav.back() }) { SyncButton() } }) { p ->
        Column(Modifier.padding(p).fillMaxSize().imePadding()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (messages.isEmpty()) item { Empty("Noch keine Nachrichten") }
                items(messages, key = { it.id }) { m ->
                    val mine = m.userId == me
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                        Column(
                            Modifier
                                .widthIn(max = 300.dp)
                                .background(
                                    if (mine) Orange.copy(alpha = 0.85f) else MaterialTheme.colorScheme.surfaceVariant,
                                    RoundedCornerShape(14.dp),
                                )
                                .clickable(enabled = mine) { delete = m }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            if (!mine) Text(m.userName.ifBlank { "?" }, color = Orange, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(m.text, color = Color.White)
                            Text(
                                chatTime(m.createdAt),
                                color = if (mine) Color.White.copy(alpha = 0.75f) else Muted,
                                fontSize = 11.sp,
                                modifier = Modifier.align(Alignment.End),
                            )
                        }
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text("Nachricht …") },
                    modifier = Modifier.weight(1f),
                    maxLines = 4,
                )
                Box(Modifier.padding(start = 4.dp)) {
                    IconButton(onClick = { send() }, enabled = text.isNotBlank()) {
                        Icon(Icons.AutoMirrored.Filled.Send, "Senden", tint = if (text.isNotBlank()) Orange else Muted)
                    }
                }
            }
        }
    }

    delete?.let { m ->
        ConfirmDialog("Diese Nachricht löschen?", onConfirm = { app.store.delete(T.MESSAGE, m.id) }, onDismiss = { delete = null })
    }
}
