package com.eb19.parteb2.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.eb19.parteb2.model.Manifest
import com.eb19.parteb2.model.SetList
import com.eb19.parteb2.model.Song
import com.eb19.parteb2.model.normalize
import com.eb19.parteb2.model.partsOfSong

@Composable
fun SetListScreen(lib: Library, nav: Nav, id: String) {
    val manifest by lib.manifest.collectAsState()
    val st by lib.state.collectAsState()
    val downloaded by lib.downloaded.collectAsState()
    val m = manifest ?: return
    val sl = st.setlists.firstOrNull { it.id == id } ?: run { nav.back(); return }
    var editing by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var menuSong by remember { mutableStateOf<Song?>(null) }
    val songs = sl.songs.mapNotNull { m.song(it) }

    fun save(f: (SetList) -> SetList) = lib.update { s -> s.copy(setlists = s.setlists.map { if (it.id == id) f(it) else it }) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Btn("‹ Retour") { nav.back() }
            Spacer(Modifier.width(16.dp))
            Text(sl.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${songs.size} morceaux", color = Grey)
        }
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Btn("Ajouter des morceaux") { adding = true }
            Spacer(Modifier.width(8.dp))
            Btn(if (editing) "Terminer" else "Modifier l’ordre", bold = editing) { editing = !editing }
            Spacer(Modifier.width(8.dp))
            Btn("Télécharger ma partie") { lib.sync.enqueue(songs.flatMap { partsOfSong(m, it, st.prefs, false) }) }
            Spacer(Modifier.width(8.dp))
            Btn("Renommer") { renaming = true }
            Spacer(Modifier.width(8.dp))
            Btn("Supprimer") { deleting = true }
        }
        HorizontalDivider(Modifier.padding(top = 8.dp), color = Color.Black)
        if (songs.isEmpty()) Centered { Text("Programme vide : « Ajouter des morceaux », ou appui long sur un morceau dans les carnets.", color = Grey) }
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(songs, key = { _, s -> s.id }) { i, s ->
                SongRow(m, s, st, playable(s, st, downloaded), showCarnet = true,
                    onClick = { nav.go(Screen.Viewer(s.id, sl.id)) }, onLong = { menuSong = s }) {
                    if (editing) {
                        TextButton(enabled = i > 0, onClick = { save { it.copy(songs = it.songs.toMutableList().apply { add(i - 1, removeAt(i)) }) } }) { Text("▲") }
                        TextButton(enabled = i < songs.lastIndex, onClick = { save { it.copy(songs = it.songs.toMutableList().apply { add(i + 1, removeAt(i)) }) } }) { Text("▼") }
                        TextButton(onClick = { save { it.copy(songs = it.songs - s.id) } }) { Text("Retirer") }
                    }
                }
            }
        }
    }
    if (renaming) NameDialog("Renommer le programme", sl.name, onDismiss = { renaming = false }) { n -> save { it.copy(name = n) } }
    if (deleting) ConfirmDialog("Supprimer « ${sl.name} »", "Le programme est supprimé de cette tablette. Les morceaux restent.", "Supprimer",
        onOk = { lib.update { s -> s.copy(setlists = s.setlists.filter { it.id != id }) }; nav.back() }, onDismiss = { deleting = false })
    if (adding) AddSongsDialog(m, sl, onToggle = { songId ->
        save { if (songId in it.songs) it.copy(songs = it.songs - songId) else it.copy(songs = it.songs + songId) }
    }, onDismiss = { adding = false })
    menuSong?.let { s -> SongMenu(lib, m, s, onOpen = { nav.go(Screen.Viewer(s.id, sl.id)) }, onDismiss = { menuSong = null }) }
}

@Composable
private fun AddSongsDialog(m: Manifest, sl: SetList, onToggle: (String) -> Unit, onDismiss: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val nq = normalize(q)
    val list = m.songs.filter { nq.isEmpty() || normalize(it.title).contains(nq) || it.no?.toString() == nq }.sortedBy { normalize(it.title) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = DialogBorder,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Terminé", fontWeight = FontWeight.Bold) } },
        title = { Text("Ajouter à « ${sl.name} »") },
        text = {
            Column {
                OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text("Rechercher") }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                LazyColumn {
                    items(list, key = { it.id }) { s ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).combinedClickableCompat { onToggle(s.id) }, verticalAlignment = Alignment.CenterVertically) {
                            Text(if (s.id in sl.songs) "☑" else "☐", modifier = Modifier.width(32.dp))
                            Text(s.title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${m.carnet(s.carnet)?.name ?: ""} ${s.no ?: ""}", color = Grey)
                        }
                        HorizontalDivider(color = LightGrey)
                    }
                }
            }
        },
    )
}
