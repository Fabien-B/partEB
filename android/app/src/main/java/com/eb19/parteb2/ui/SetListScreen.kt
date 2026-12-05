package com.eb19.parteb2.ui

import com.eb19.parteb2.model.formatDuration
import com.eb19.parteb2.model.setTime
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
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
    val manifest = shownManifest(lib)
    val st by lib.state.collectAsState()
    val downloaded by lib.downloaded.collectAsState()
    val m = manifest ?: return
    val sl = findSetList(m, st, id) ?: run { nav.back(); return }
    // Published with the library: read-only here; "Copier" makes an editable copy on this device.
    val published = st.setlists.none { it.id == id }
    // Drag to reorder: the song being dragged by its handle, how far it is from its slot, and the order while dragging.
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragDy by remember { mutableFloatStateOf(0f) }
    var dragDx by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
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
            // Songs this device does not have (another device's local songs, in a set list it sent) are left out.
            val absent = sl.songs.size - songs.size
            Text("${songs.size} morceau" + (if (songs.size > 1) "x" else "") + (if (absent > 0) " (+$absent absent${if (absent > 1) "s" else ""})" else ""), color = Grey)
            // Total time, as on the set list badges: songs alone / with the time between songs.
            if (songs.isNotEmpty()) {
                val t = setTime(m, sl.songs)
                Text((if (t.estimated) "≈ " else "") + "${formatDuration(t.music)} / ${formatDuration(t.withGaps)}",
                    style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp))
            }
        }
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

        // Songs as bordered badges, one column (the grid code also handles more columns, filled column first:
        // song k is in column k / rows, row k % rows).
        val cols = 1
        val n = order.count { id -> songs.any { it.id == id } }
        var heightPx by remember { mutableIntStateOf(0) }
        val fit = with(density) { ((heightPx - 16.dp.toPx()) / BADGE_ROW_DP.toPx()).toInt() }
        val rows = columnFirstRows(n, cols, fit)
        val gapPx = with(LocalDensity.current) { 12.dp.toPx() }
        var widthPx by remember { mutableIntStateOf(0) }
        val colStep = (widthPx - gapPx * (cols - 1)) / cols + gapPx   // from one column to the next

        fun rowInfo(r: Int) = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "row$r" }

        /** When the dragged badge's centre is over another slot, it takes that slot; it stays under the finger. */
        fun moveIfNeeded() {
            val d = dragId ?: return
            val from = order.indexOf(d)
            if (from < 0 || rows == 0) return
            val c = from / rows; val r = from % rows
            val me = rowInfo(r) ?: return
            val cx = c * colStep + (colStep - gapPx) / 2 + dragDx
            val cy = me.offset + me.size / 2f + dragDy
            val over = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key is String && (it.key as String).startsWith("row") && cy >= it.offset && cy < it.offset + it.size } ?: return
            val r2 = (over.key as String).removePrefix("row").toInt()
            val c2 = (cx / colStep).toInt().coerceIn(0, cols - 1)
            val to = (c2 * rows + r2).coerceAtMost(n - 1)
            if (to == from) return
            order.removeAt(from); order.add(to, d)
            val c3 = to / rows; val r3 = to % rows
            dragDx -= (c3 - c) * colStep
            dragDy -= (rowInfo(r3)?.offset ?: over.offset) - me.offset
        }
        fun endDrag() {
            if (dragId != null) save { l -> l.copy(songs = order.toList() + l.songs.filter { it !in order }) }
            dragId = null; dragDx = 0f; dragDy = 0f
        }
        // Near the top or bottom edge while dragging: scroll, keeping the badge under the finger.
        LaunchedEffect(dragId) {
            while (dragId != null) {
                val info = listState.layoutInfo
                val k = order.indexOf(dragId)
                val me = if (k >= 0 && rows > 0) rowInfo(k % rows) else null
                if (me != null) {
                    val top = me.offset + dragDy
                    val edge = 60f
                    val step = when {
                        top + me.size > info.viewportEndOffset - edge -> 24f
                        top < info.viewportStartOffset + edge -> -24f
                        else -> 0f
                    }
                    if (step != 0f) { val done = listState.scrollBy(step); dragDy += done; moveIfNeeded() }
                }
                delay(40)
            }
        }
        val byId = songs.associateBy { it.id }
        val shown = order.toList().filter { it in byId }
        // The drag is followed by the grid itself, not by the handle: a badge moving to another row is a new
        // composable there, which would end a gesture attached to its handle. The handles only say where a drag starts.
        val handles = remember { mutableStateMapOf<String, Rect>() }
        var gridOrigin by remember { mutableStateOf(Offset.Zero) }
        LazyColumn(Modifier.fillMaxSize()
            .onSizeChanged { widthPx = it.width - with(density) { 24.dp.roundToPx() }; heightPx = it.height }
            .onGloballyPositioned { gridOrigin = it.positionInRoot() }
            .pointerInput(published) {
                if (published) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val at = down.position + gridOrigin
                    val sid = handles.entries.firstOrNull { it.value.contains(at) }?.key ?: return@awaitEachGesture
                    down.consume()
                    dragId = sid; dragDx = 0f; dragDy = 0f
                    while (true) {
                        val ch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) { ch.consume(); break }
                        val d = ch.positionChange()
                        ch.consume()
                        if (d != Offset.Zero) { dragDx += d.x; dragDy += d.y; moveIfNeeded() }
                    }
                    endDrag()
                }
            },
            state = listState, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
            items(rows, key = { "row$it" }) { r ->
                val inRow = (0 until cols).map { c -> shown.getOrNull(c * rows + r) }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).then(if (dragId != null && dragId in inRow) Modifier.zIndex(1f) else Modifier),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    inRow.forEach { sid ->
                        if (sid == null) { Spacer(Modifier.weight(1f)); return@forEach }
                        val s = byId.getValue(sid)
                        val dragged = sid == dragId
                        SongBadge(m, s, st, playable(s, st, downloaded), showCarnet = true,
                            modifier = Modifier.weight(1f).then(
                                if (dragged) Modifier.graphicsLayer { translationX = dragDx; translationY = dragDy }.background(Color.White)
                                    .border(BorderStroke(3.dp, Color.Black), RoundedCornerShape(8.dp))
                                else Modifier),
                            onClick = { nav.go(Screen.Viewer(s.id, sl.id)) }, onLong = { menuSong = s },
                            handle = if (published) null else ({
                                DisposableEffect(sid) { onDispose { handles.remove(sid) } }
                                Text("≡", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.onGloballyPositioned { if (!dragged) handles[sid] = it.boundsInRoot() }
                                        .padding(horizontal = 12.dp, vertical = 6.dp))
                            }))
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
            val sub = listOfNotNull(if (showCarnet) m.carnet(s.carnet)?.name else null, songNote(s)).joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, color = Grey, style = MaterialTheme.typography.bodySmall)
        }
    }
}
