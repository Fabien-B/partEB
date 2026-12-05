package com.eb19.parteb2.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import com.eb19.parteb2.model.carnetOrder
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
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
import java.util.UUID
import com.eb19.parteb2.model.Song
import com.eb19.parteb2.model.normalize
import com.eb19.parteb2.model.findSetList
import com.eb19.parteb2.model.partsOfSong

@Composable
fun SetListScreen(lib: Library, nav: Nav, id: String) {
    val manifest by lib.manifest.collectAsState()
    val st by lib.state.collectAsState()
    val downloaded by lib.downloaded.collectAsState()
    val m = manifest ?: return
    val sl = findSetList(m, st, id) ?: run { nav.back(); return }
    // Published with the library: read-only here; "Copier" makes an editable copy on this device.
    val published = st.setlists.none { it.id == id }
    // Drag to reorder: the song being dragged by its handle, how far it is from its slot, and the order while dragging.
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragDy by remember { mutableFloatStateOf(0f) }
    val order = remember { mutableStateListOf<String>() }
    val listState = rememberLazyListState()
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var menuSong by remember { mutableStateOf<Song?>(null) }
    val songs = sl.songs.mapNotNull { m.song(it) }
    val compact = LocalCompact.current
    val sending by lib.group.sending.collectAsState()

    fun save(f: (SetList) -> SetList) = lib.update { s -> s.copy(setlists = s.setlists.map { if (it.id == id) f(it) else it }) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Btn("‹ Retour") { nav.back() }
            Spacer(Modifier.width(16.dp))
            Text(sl.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${songs.size} morceau" + if (songs.size > 1) "x" else "", color = Grey)
        }
        if (published) Text("Programme de la banda, mis à jour avec la bibliothèque. Pour le modifier : « Copier ».",
            color = Grey, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp))
        if (published) WrapRow(Modifier.padding(horizontal = 16.dp)) {
            Btn(if (compact) "Télécharger" else "Télécharger ma partie") { lib.sync.enqueue(songs.flatMap { partsOfSong(m, it, st.prefs, false) }) }
            Spacer(Modifier.width(8.dp))
            Btn(if (compact) "Copier" else "Copier dans mes programmes") {
                val copy = SetList(UUID.randomUUID().toString(), sl.name, sl.songs)
                lib.update { s -> s.copy(setlists = s.setlists + copy) }
                nav.replace(Screen.SetListDetail(copy.id))
            }
        } else WrapRow(Modifier.padding(horizontal = 16.dp)) {
            Btn(if (compact) "Ajouter…" else "Ajouter des morceaux") { adding = true }
            Spacer(Modifier.width(8.dp))
            Btn(if (compact) "Télécharger" else "Télécharger ma partie") { lib.sync.enqueue(songs.flatMap { partsOfSong(m, it, st.prefs, false) }) }
            Spacer(Modifier.width(8.dp))
            Btn("Renommer") { renaming = true }
            Spacer(Modifier.width(8.dp))
            Btn("Supprimer") { deleting = true }
            if (st.chef) {
                Spacer(Modifier.width(8.dp))
                Btn(if (compact) "Envoyer" else "Envoyer à tous", bold = true) { lib.group.sendSetList(sl) }
                sending?.takeIf { it.what == "setlist" }?.let { x ->
                    Text(" reçu ${x.acked.size}/${x.targets.size}", color = if (x.complete) Color.Black else Grey)
                }
            }
        }
        HorizontalDivider(Modifier.padding(top = 8.dp), color = Color.Black)
        if (songs.isEmpty()) Centered { Text("Programme vide : « Ajouter des morceaux », ou appui long sur un morceau dans les carnets.", color = Grey) }
        val ids = songs.map { it.id }
        LaunchedEffect(ids, dragId) { if (dragId == null && order.toList() != ids) { order.clear(); order.addAll(ids) } }

        /** When the dragged row's centre is over another row, they swap places; the dragged row stays under the finger. */
        fun swapIfNeeded() {
            val d = dragId ?: return
            val items = listState.layoutInfo.visibleItemsInfo
            val me = items.firstOrNull { it.key == d } ?: return
            val centre = me.offset + dragDy + me.size / 2f
            val target = items.firstOrNull { it.key != d && it.key is String && centre > it.offset && centre < it.offset + it.size } ?: return
            val from = order.indexOf(d)
            val to = order.indexOf(target.key as String)
            if (from < 0 || to < 0) return
            order.removeAt(from); order.add(to, d)
            val newTop = if (to > from) target.offset + target.size - me.size else target.offset
            dragDy += me.offset - newTop
        }
        fun endDrag() {
            if (dragId != null) save { l -> l.copy(songs = order.toList() + l.songs.filter { it !in order }) }
            dragId = null; dragDy = 0f
        }
        // Near the top or bottom edge while dragging: scroll, keeping the row under the finger.
        LaunchedEffect(dragId) {
            while (dragId != null) {
                val info = listState.layoutInfo
                val me = info.visibleItemsInfo.firstOrNull { it.key == dragId }
                if (me != null) {
                    val top = me.offset + dragDy
                    val edge = 60f
                    val step = when {
                        top + me.size > info.viewportEndOffset - edge -> 24f
                        top < info.viewportStartOffset + edge -> -24f
                        else -> 0f
                    }
                    if (step != 0f) { val done = listState.scrollBy(step); dragDy += done; swapIfNeeded() }
                }
                delay(40)
            }
        }
        val byId = songs.associateBy { it.id }
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            items(order.toList().filter { it in byId }, key = { it }) { sid ->
                val s = byId.getValue(sid)
                val dragged = sid == dragId
                Box(
                    if (dragged) Modifier.zIndex(1f).graphicsLayer { translationY = dragDy }
                        .background(Color.White).border(BorderStroke(3.dp, Color.Black))
                    else Modifier,
                ) {
                    SongRow(m, s, st, playable(s, st, downloaded), showCarnet = true,
                        onClick = { nav.go(Screen.Viewer(s.id, sl.id)) }, onLong = { menuSong = s }) {
                        if (!published) Text("≡", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                            modifier = Modifier.pointerInput(sid) {
                                detectDragGestures(
                                    onDragStart = { dragId = sid; dragDy = 0f },
                                    onDragEnd = { endDrag() }, onDragCancel = { endDrag() },
                                ) { change, amount -> change.consume(); dragDy += amount.y; swapIfNeeded() }
                            }.padding(horizontal = 20.dp, vertical = 6.dp))
                    }
                }
            }
        }
    }
    if (renaming) NameDialog("Renommer le programme", sl.name, onDismiss = { renaming = false }) { n -> save { it.copy(name = n) } }
    if (deleting) ConfirmDialog("Supprimer « ${sl.name} »", "Le programme est supprimé de cet appareil. Les morceaux restent.", "Supprimer",
        onOk = { lib.update { s -> s.copy(setlists = s.setlists.filter { it.id != id }) }; nav.back() }, onDismiss = { deleting = false })
    if (adding) AddSongsDialog(m, sl, onToggle = { songId ->
        save { if (songId in it.songs) it.copy(songs = it.songs - songId) else it.copy(songs = it.songs + songId) }
    }, onDismiss = { adding = false })
    menuSong?.let { s ->
        SongMenu(lib, m, s, onOpen = { nav.go(Screen.Viewer(s.id, sl.id)) }, onDismiss = { menuSong = null }, extra = buildList {
            if (!published) add("Retirer du programme" to { save { it.copy(songs = it.songs - s.id) } })
        }, songSettings = false)
    }
}

/** Songs by carnet tab, or a search over all songs; tap a badge to add it to the set list or take it out. */
@Composable
private fun AddSongsDialog(m: Manifest, sl: SetList, onToggle: (String) -> Unit, onDismiss: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val nq = normalize(q)
    val groups = remember(m) { carnetGroups(m) }
    val compact = LocalCompact.current
    var carnet by remember { mutableStateOf(groups.firstOrNull()?.first ?: "") }
    val songs = if (nq.isNotEmpty()) m.songs.filter { s ->
        normalize(s.title).contains(nq) || s.no?.toString() == nq || normalize("${m.carnet(s.carnet)?.name ?: ""} ${s.no ?: ""}").contains(nq)
    }.sortedWith(carnetOrder(m)) else groups.firstOrNull { it.first == carnet }?.third ?: emptyList()
    androidx.compose.ui.window.Dialog(onDismiss, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxWidth(if (LocalCompact.current) 0.98f else 0.94f).fillMaxHeight(0.92f)
                .border(BorderStroke(2.dp, Color.Black), RoundedCornerShape(16.dp))
                .background(Color.White, RoundedCornerShape(16.dp)).padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Ajouter à « ${sl.name} »" + if (compact) "" else " · ${sl.songs.size} morceau" + if (sl.songs.size > 1) "x" else "", style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Btn("Terminé", bold = true) { onDismiss() }
            }
            OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text(if (compact) "Rechercher : titre ou numéro" else "Rechercher dans tous les morceaux : titre ou numéro") },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                trailingIcon = { if (q.isNotEmpty()) TextButton(onClick = { q = "" }) { Text("✕") } })
            CarnetTabRow(groups, if (nq.isEmpty()) carnet else null) { carnet = it; q = "" }
            if (songs.isEmpty()) Text("Aucun morceau pour « $q »", color = Grey, modifier = Modifier.padding(16.dp))
            val half = (songs.size + 1) / 2
            androidx.compose.runtime.key(if (nq.isEmpty()) carnet else "?search") {
                if (compact) LazyColumn(Modifier.fillMaxWidth()) {
                    items(songs, key = { it.id }) { s ->
                        PickBadge(m, s, s.id in sl.songs, showCarnet = nq.isNotEmpty(), Modifier.fillMaxWidth().padding(vertical = 4.dp)) { onToggle(s.id) }
                    }
                } else LazyColumn(Modifier.fillMaxWidth()) {
                    items(half) { i ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            PickBadge(m, songs[i], songs[i].id in sl.songs, showCarnet = nq.isNotEmpty(), Modifier.weight(1f)) { onToggle(songs[i].id) }
                            val r = songs.getOrNull(i + half)
                            if (r != null) PickBadge(m, r, r.id in sl.songs, showCarnet = nq.isNotEmpty(), Modifier.weight(1f)) { onToggle(r.id) }
                            else Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickBadge(m: Manifest, s: Song, inList: Boolean, showCarnet: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.heightIn(min = 60.dp)
            .border(BorderStroke(if (inList) 3.dp else 1.dp, Color.Black), RoundedCornerShape(8.dp))
            .background(if (inList) LightGrey else Color.White, RoundedCornerShape(8.dp))
            .combinedClickableCompat(onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (inList) "☑" else "☐", style = MaterialTheme.typography.titleLarge, modifier = Modifier.width(36.dp))
        Text(s.no?.toString() ?: "–", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge, modifier = Modifier.width(44.dp))
        Column(Modifier.weight(1f)) {
            Text(s.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                fontWeight = if (inList) FontWeight.Bold else FontWeight.Normal)
            val sub = listOfNotNull(if (showCarnet) m.carnet(s.carnet)?.name else null, if (!s.inCarnets) "hors carnets" else null).joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, color = Grey, style = MaterialTheme.typography.bodySmall)
        }
    }
}
