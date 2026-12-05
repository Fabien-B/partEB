package com.eb19.parteb2.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eb19.parteb2.data.Library
import com.eb19.parteb2.model.Conn
import com.eb19.parteb2.model.Manifest
import com.eb19.parteb2.model.PeerView

/** Everyone on this Wi-Fi running partEB: chefs first. Becoming chef only needs a confirmation. */
@Composable
fun GroupScreen(lib: Library, nav: Nav) {
    val peers by lib.group.peers.collectAsState()
    val running by lib.group.running.collectAsState()
    val session by lib.group.session.collectAsState()
    val st by lib.state.collectAsState()
    val manifest by lib.manifest.collectAsState()
    val m = manifest ?: return
    var confirmChef by remember { mutableStateOf(false) }
    val compact = LocalCompact.current

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Btn("‹ Retour") { nav.back() }
            Spacer(Modifier.width(16.dp))
            Text("Groupe", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (st.chef) Btn("Ne plus être chef") { lib.group.setChef(false) }
            else Btn("Devenir chef", bold = true) { confirmChef = true }
        }
        Text(
            if (!running) "Groupe arrêté (application en arrière-plan)."
            else "Les appareils sur le même Wi-Fi avec PartEB ouvert apparaissent ici, sans rien faire." +
                if (st.chef) " Chef : « Envoyer à tous » dans un morceau ou un programme." else "",
            color = Grey, modifier = Modifier.padding(horizontal = 16.dp),
        )
        session?.let { s ->
            Text("Morceau de la session : ${m.song(s.song)?.title ?: s.song}" + (if (s.fromName.isNotEmpty()) " (par ${s.fromName})" else ""),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
        HorizontalDivider(Modifier.padding(top = 8.dp), color = Color.Black)
        LazyColumn(Modifier.fillMaxSize()) {
            items(peers, key = { it.id }) { p -> PeerRow(m, p, compact) }
            if (peers.size <= 1 && running) item {
                Text("Aucun autre appareil pour l’instant. Vérifier qu’ils sont sur le même Wi-Fi, avec PartEB ouvert.",
                    color = Grey, modifier = Modifier.padding(16.dp))
            }
        }
    }
    if (confirmChef) ConfirmDialog(
        "Devenir chef ?",
        "Un chef peut envoyer un morceau ou un programme à tous les appareils du groupe : ils l’ouvrent aussitôt.",
        "Devenir chef",
        onOk = { lib.group.setChef(true) }, onDismiss = { confirmChef = false },
    )
}

@Composable
private fun PeerRow(m: Manifest, p: PeerView, compact: Boolean) {
    val faded = p.conn == Conn.Lost || p.conn == Conn.Away
    val color = if (faded) Grey else Color.Black
    val doing = when {
        p.sync.isNotEmpty() -> p.sync
        p.song != null -> m.song(p.song)?.title ?: p.song
        else -> ""
    }
    val conn = when (p.conn) {
        Conn.Connected -> if (p.me) "cet appareil" else "connecté"
        Conn.Reconnecting -> "reconnexion…"
        Conn.Away -> "en veille"
        Conn.Lost -> "perdu"
    }
    val libNote = if (p.lib != 0 && p.lib != m.version) "bibliothèque v${p.lib}" else ""
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.name.ifEmpty { "Sans nom" }, color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (p.chef) Text("Chef", fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp)
                    .border(BorderStroke(1.5.dp, Color.Black), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 1.dp))
            }
            Text(listOf(p.instrument.ifEmpty { "instrument ?" }, doing, libNote).filter { it.isNotEmpty() }.joinToString(" · "),
                color = if (faded) Grey else Color.Black, maxLines = if (compact) 2 else 1, overflow = TextOverflow.Ellipsis)
        }
        Text(conn, color = if (p.conn == Conn.Connected) Color.Black else Grey, modifier = Modifier.padding(start = 12.dp),
            fontWeight = if (p.conn == Conn.Reconnecting) FontWeight.Bold else FontWeight.Normal)
    }
    HorizontalDivider(color = LightGrey)
}
