package com.eb19.parteb2.ui

import com.eb19.parteb2.R
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.eb19.parteb2.model.isLocal
import com.eb19.parteb2.model.formatDuration
import com.eb19.parteb2.model.setTime
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eb19.parteb2.data.Library
import com.eb19.parteb2.model.LocalState
import com.eb19.parteb2.model.Manifest
import com.eb19.parteb2.model.SetList
import com.eb19.parteb2.model.Song
import com.eb19.parteb2.model.findSetList
import com.eb19.parteb2.model.publishedSetLists
import com.eb19.parteb2.model.Conn
import com.eb19.parteb2.model.carnetOrder
import com.eb19.parteb2.model.normalize
import com.eb19.parteb2.model.partsOfSong
import java.util.UUID

/** A one-line notice with one action, under the header. */
@Composable
fun Banner(text: String, action: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .border(BorderStroke(1.5.dp, Color.Black), RoundedCornerShape(6.dp)).padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        Btn(action, bold = true, onClick = onClick)
    }
}

@Composable
private fun SetListBadge(m: Manifest, sl: SetList, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.heightIn(min = 64.dp)
            .border(BorderStroke(1.5.dp, Color.Black), RoundedCornerShape(8.dp))
            .combinedClickableCompat(onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(sl.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${sl.songs.size} morceau" + if (sl.songs.size > 1) "x" else "", color = Grey, style = MaterialTheme.typography.bodySmall)
        }
        // Total time: songs alone / with the time between songs; "≈" when some songs have no duration.
        if (sl.songs.isNotEmpty()) {
            val t = setTime(m, sl.songs)
            Text((if (t.estimated) "≈ " else "") + "${formatDuration(t.music)} / ${formatDuration(t.withGaps)}",
                style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

private enum class Tab(val label: String) { Carnets("Carnets"), Az("A – Z"), Lists("Programmes") }

@Composable
fun HomeScreen(lib: Library, nav: Nav) {
    val manifest = shownManifest(lib)
    val state by lib.state.collectAsState()
    val downloaded by lib.downloaded.collectAsState()
    val status by lib.sync.status.collectAsState()
    val peers by lib.group.peers.collectAsState()
    val session by lib.group.session.collectAsState()
    var tab by rememberSaveable { mutableStateOf(Tab.Carnets) }
    var query by rememberSaveable { mutableStateOf("") }
    var menuSong by remember { mutableStateOf<Song?>(null) }
    // Adding a local song: the title to start from (null: not adding).
    var addingLocal by remember { mutableStateOf<String?>(null) }
    val m = manifest ?: return

    val compact = LocalCompact.current
    // Always laid out (hidden on Programmes) so the header keeps its height when switching tabs.
    val SearchField: @Composable (Modifier) -> Unit = { modifier ->
        val hidden = tab == Tab.Lists
        OutlinedTextField(
            query, { query = it }, singleLine = true, enabled = !hidden,
            modifier = modifier.alpha(if (hidden) 0f else 1f),
            placeholder = { Text("Rechercher : titre ou numéro") },
            trailingIcon = { if (query.isNotEmpty()) TextButton(onClick = { query = "" }) { Text("✕") } },
        )
    }

    // The song the session is on (sent by a chef), if this device has it.
    val sessionSong = session?.let { m.song(it.song) }
    Column(Modifier.fillMaxSize()) {
        // Header: library, sync status, actions
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                // On a phone the status line goes below the buttons; the title fits beside the icons, but not with "↩ Session" too.
                if (!compact || sessionSong == null) Text("PartEB", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                if (!compact) Text(
                    "Bibliothèque v${m.version} du ${m.date} · ${state.prefs.instrument}" +
                        (if (status.message.isNotEmpty()) " · ${status.message}" else ""),
                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (status.error) FontWeight.Bold else FontWeight.Normal,
                )
            }
            // The session song (sent by a chef), one tap away.
            sessionSong?.let { song ->
                Btn("↩ Session", bold = true) {
                    nav.go(Screen.Viewer(song.id, session?.list?.takeIf { findSetList(m, state, it) != null }))
                }
                Spacer(Modifier.width(8.dp))
            }
            val others = peers.count { !it.me && it.conn == Conn.Connected }
            // Group: icon and the number of other devices connected; bold border when this device is a chef.
            IconBtn(R.drawable.ic_group, "Groupe", bold = state.chef, text = if (others > 0) "$others" else "") { nav.go(Screen.Group) }
            Spacer(Modifier.width(8.dp))
            IconBtn(R.drawable.ic_refresh, "Mettre à jour", enabled = !status.busy) { lib.sync.checkForUpdate() }
            Spacer(Modifier.width(8.dp))
            IconBtn(R.drawable.ic_settings, "Réglages") { nav.go(Screen.Settings) }
        }
        if (compact) Text(
            "v${m.version} · ${state.prefs.instrument}" + (if (status.message.isNotEmpty()) " · ${status.message}" else ""),
            style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
            fontWeight = if (status.error) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        // Another device updates from a phone on this Wi-Fi: offer to do the same.
        val relay = peers.firstNotNullOfOrNull { p -> p.relay?.takeIf { !p.me && it !in state.source.urls } }
        if (relay != null) Banner("Bibliothèque disponible sur le réseau local (${java.net.URI(relay).host})", "Utiliser") {
            lib.update { st ->
                val first = st.source.url.trim()
                st.copy(source = st.source.copy(url = relay, url2 = if (first.isNotEmpty() && first != relay) first else st.source.url2))
            }
            lib.sync.checkForUpdate()
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Tab.entries.forEach { t ->
                // The bold label, invisible, reserves the width: tabs do not shift when the selection changes.
                Box(
                    Modifier.heightIn(min = 44.dp)
                        .then(if (t == tab) Modifier.background(LightGrey) else Modifier)
                        .combinedClickable(onClick = { if (t != tab) query = ""; tab = t })
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(t.label, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, modifier = Modifier.alpha(0f))
                    Text(t.label, fontWeight = if (t == tab) FontWeight.Bold else FontWeight.Normal, style = MaterialTheme.typography.titleMedium)
                }
            }
            if (!compact) {
                Spacer(Modifier.width(16.dp))
                SearchField(Modifier.weight(1f))
            }
        }
        if (compact) SearchField(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        HorizontalDivider(Modifier.padding(top = 8.dp), color = Color.Black)

        when (tab) {
            Tab.Lists -> SetListsTab(lib, nav, state, m)
            else -> SongList(lib, m, state, downloaded, tab == Tab.Carnets, query,
                onOpen = { nav.go(Screen.Viewer(it.id)) }, onMenu = { menuSong = it }, onAddLocal = { addingLocal = it })
        }
    }
    menuSong?.let { s -> SongMenu(lib, m, s, onOpen = { nav.go(Screen.Viewer(s.id)) }, onDismiss = { menuSong = null }) }
    addingLocal?.let { title ->
        AddLocalSong(lib, m, title, onDismiss = { addingLocal = null }) { id -> addingLocal = null; query = ""; nav.go(Screen.Viewer(id)) }
    }
}

/** "hors carnets" or "morceau local" under a song's title, or null. */
fun songNote(s: Song): String? = when {
    s.isLocal -> "morceau local"
    !s.inCarnets -> "hors carnets"
    else -> null
}

/** A song can be played here if a part for my instrument (or a local voice) is on the tablet. */
fun playable(s: Song, st: LocalState, downloaded: Set<String>): Boolean {
    val mine = s.parts.filter { it.instrument == st.prefs.instrument }
    val pool = mine.ifEmpty { s.parts }
    return pool.any { it.sha256 in downloaded } || st.localParts.any { it.songId == s.id }
}

@Composable
private fun SongList(
    lib: Library, m: Manifest, st: LocalState, downloaded: Set<String>, byCarnet: Boolean, query: String,
    onOpen: (Song) -> Unit, onMenu: (Song) -> Unit, onAddLocal: (String) -> Unit,
) {
    val q = normalize(query)
    val avail: (Song) -> Boolean = { playable(it, st, downloaded) }
    when {
        // Search: matches from every carnet, as badges.
        q.isNotEmpty() -> {
            val found = remember(m, q) {
                m.songs.filter { s ->
                    normalize(s.title).contains(q) || s.no?.toString() == q ||
                        normalize("${m.carnet(s.carnet)?.name ?: ""} ${s.no ?: ""}").contains(q)
                }.sortedWith(carnetOrder(m))
            }
            if (found.isEmpty()) Centered {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Aucun morceau pour « $query »", color = Grey)
                    Btn("Ajouter un morceau local…") { onAddLocal(query.trim()) }
                }
            }
            else BadgeColumns(m, found, st, avail, showCarnet = true, onOpen, onMenu)
        }
        byCarnet -> CarnetTabs(lib, m, st, avail, onOpen, onMenu, onAddLocal)
        else -> {
            val songs = remember(m) { m.songs.sortedBy { normalize(it.title) } }
            BadgeColumns(m, songs, st, avail, showCarnet = true, onOpen, onMenu, rowFirst = true)
        }
    }
}

/** One carnet at a time: a tab per carnet, its songs as badges. */
@Composable
private fun CarnetTabs(
    lib: Library, m: Manifest, st: LocalState, avail: (Song) -> Boolean,
    onOpen: (Song) -> Unit, onMenu: (Song) -> Unit, onAddLocal: (String) -> Unit,
) {
    val groups = remember(m) { carnetGroups(m) }
    var selected by rememberSaveable { mutableStateOf(groups.firstOrNull()?.first ?: "") }
    val current = groups.firstOrNull { it.first == selected } ?: groups.firstOrNull() ?: return
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = 12.dp)) { CarnetTabRow(groups, current.first) { selected = it } }
        val songs = current.third
        val have = songs.count(avail)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (LocalCompact.current) "$have/${songs.size} disponibles" else "$have/${songs.size} disponibles pour ${st.prefs.instrument}",
                color = Grey, modifier = Modifier.weight(1f))
            if (have < songs.size && current.first != LOCAL) Btn("Télécharger le carnet") { lib.sync.enqueue(songs.flatMap { partsOfSong(m, it, st.prefs, false) }) }
        }
        // A new carnet starts at the top.
        androidx.compose.runtime.key(current.first) {
            // Rare: a song the library does not have, on this device only; offered at the end of these two lists.
            val footer: (@Composable () -> Unit)? = if (current.first == OTHER || current.first == LOCAL) {
                { Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) { Btn("Ajouter un morceau local…") { onAddLocal("") } } }
            } else null
            BadgeColumns(m, songs, st, avail, showCarnet = current.first == OTHER, onOpen, onMenu, footer = footer)
        }
    }
}

private const val OTHER = "?other"
private const val LOCAL = "?local"

/** (id, name, songs in number order) per carnet, then "Hors carnets", then this device's own songs. Empty groups are left out. */
fun carnetGroups(m: Manifest): List<Triple<String, String, List<Song>>> {
    val g = m.carnets.map { c -> Triple(c.id, c.name, m.songs.filter { it.carnet == c.id && it.inCarnets }.sortedWith(carnetOrder(m))) }
        .filter { it.third.isNotEmpty() }
    val other = m.songs.filter { !it.isLocal && (!it.inCarnets || m.carnet(it.carnet) == null) }.sortedWith(carnetOrder(m))
    val local = m.songs.filter { it.isLocal }.sortedBy { normalize(it.title) }
    return g + listOfNotNull(
        Triple(OTHER, "Hors carnets", other).takeIf { other.isNotEmpty() },
        Triple(LOCAL, "Morceaux locaux", local).takeIf { local.isNotEmpty() },
    )
}

/** A row of carnet tabs, as on the home screen. [selected] null: none highlighted (e.g. while searching). */
@Composable
fun CarnetTabRow(groups: List<Triple<String, String, List<Song>>>, selected: String?, onSelect: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        groups.forEach { (id, name, _) ->
            val on = id == selected
            Box(
                Modifier.heightIn(min = 48.dp)
                    .border(BorderStroke(if (on) 2.dp else 1.dp, if (on) Color.Black else Grey), RoundedCornerShape(6.dp))
                    .background(if (on) LightGrey else Color.White, RoundedCornerShape(6.dp))
                    .combinedClickableCompat { onSelect(id) }
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, modifier = Modifier.alpha(0f))
                Text(name, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/** Songs as badges on two columns, read down the first column then the second, or row by row ([rowFirst]). */
@Composable
private fun BadgeColumns(
    m: Manifest, songs: List<Song>, st: LocalState, avail: (Song) -> Boolean, showCarnet: Boolean,
    onOpen: (Song) -> Unit, onMenu: (Song) -> Unit, rowFirst: Boolean = false,
    footer: (@Composable () -> Unit)? = null,
) {
    val half = (songs.size + 1) / 2
    val listState = rememberSaveable(saver = androidx.compose.foundation.lazy.LazyListState.Saver) { androidx.compose.foundation.lazy.LazyListState() }
    if (LocalCompact.current) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), state = listState, contentPadding = PaddingValues(vertical = 8.dp)) {
            items(songs, key = { it.id }) { s ->
                SongBadge(m, s, st, avail(s), showCarnet, Modifier.fillMaxWidth().padding(vertical = 4.dp), { onOpen(s) }, { onMenu(s) })
            }
            if (footer != null) item { footer() }
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), state = listState, contentPadding = PaddingValues(vertical = 8.dp)) {
        items(half) { i ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val left = songs[if (rowFirst) 2 * i else i]
                SongBadge(m, left, st, avail(left), showCarnet, Modifier.weight(1f), { onOpen(left) }, { onMenu(left) })
                val right = songs.getOrNull(if (rowFirst) 2 * i + 1 else i + half)
                if (right != null) SongBadge(m, right, st, avail(right), showCarnet, Modifier.weight(1f), { onOpen(right) }, { onMenu(right) })
                else Spacer(Modifier.weight(1f))
            }
        }
        if (footer != null) item { footer() }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongBadge(
    m: Manifest, s: Song, st: LocalState, available: Boolean, showCarnet: Boolean, modifier: Modifier,
    onClick: () -> Unit, onLong: () -> Unit, handle: (@Composable () -> Unit)? = null,
) {
    val color = if (available) Color.Black else Grey
    Row(
        modifier.heightIn(min = 64.dp)
            .border(BorderStroke(if (available) 1.5.dp else 1.dp, color), RoundedCornerShape(8.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLong)
            .padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(s.no?.toString() ?: "–", color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.width(44.dp))
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(s.title, color = color, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val sub = listOfNotNull(
                if (showCarnet) m.carnet(s.carnet)?.name else null,
                songNote(s),
            ).joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, color = Grey, style = MaterialTheme.typography.bodySmall)
        }
        if (s.id in st.played) Text("✓", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
        handle?.invoke()
        Text("⋮", fontWeight = FontWeight.Bold, color = color,
            modifier = Modifier.combinedClickable(onClick = onLong).padding(horizontal = 14.dp, vertical = 18.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongRow(
    m: Manifest, s: Song, st: LocalState, available: Boolean, showCarnet: Boolean,
    onClick: () -> Unit, onLong: () -> Unit, trailing: @Composable () -> Unit = {},
) {
    val color = if (available) Color.Black else Grey
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).combinedClickable(onClick = onClick, onLongClick = onLong)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(s.no?.toString() ?: "", color = color, modifier = Modifier.width(36.dp), fontWeight = FontWeight.Bold)
        Text(s.title, color = color, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        val compact = LocalCompact.current
        if (showCarnet && !compact) Text(m.carnet(s.carnet)?.name ?: "", color = Grey, modifier = Modifier.padding(horizontal = 8.dp))
        songNote(s)?.let { n -> Text(n, color = Grey, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 8.dp)) }
        if (s.id in st.played) Text(if (compact) "✓" else "✓ joué", fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp))
        trailing()
        Text("⋮", modifier = Modifier.combinedClickable(onClick = onLong).padding(horizontal = 12.dp, vertical = 12.dp),
            fontWeight = FontWeight.Bold)
    }
    HorizontalDivider(color = LightGrey)
}

@Composable
private fun SetListsTab(lib: Library, nav: Nav, st: LocalState, m: Manifest) {
    var naming by remember { mutableStateOf(false) }
    val published = publishedSetLists(m)
    val perRow = if (LocalCompact.current) 1 else 2
    var heightPx by remember { mutableIntStateOf(0) }
    val fit = with(LocalDensity.current) { ((heightPx - 100.dp.toPx()) / BADGE_ROW_DP.toPx()).toInt() }
    /** Set lists as badges, like the songs, on two columns filled column first (one column on a phone). */
    fun LazyListScope.badges(lists: List<SetList>, prefix: String) {
        val rows = columnFirstRows(lists.size, perRow, fit)
        items(rows, key = { prefix + lists[it].id }) { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (c in 0 until perRow) {
                    val sl = lists.getOrNull(c * rows + r)
                    if (sl != null) SetListBadge(m, sl, Modifier.weight(1f)) { nav.go(Screen.SetListDetail(sl.id)) }
                    else Spacer(Modifier.weight(1f))
                }
            }
        }
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp).onSizeChanged { heightPx = it.height },
        contentPadding = PaddingValues(vertical = 16.dp)) {
        // Published with the library (same on every device, updated with it), then this device's own.
        if (published.isNotEmpty()) {
            item { Text("Programmes de la banda", style = MaterialTheme.typography.titleMedium, modifier = Modifier.heightIn(min = 44.dp)) }
            badges(published, "pub:")
            item { Spacer(Modifier.height(24.dp)) }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Programmes de cet appareil", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Btn("Nouveau programme") { naming = true }
            }
        }
        if (st.setlists.isEmpty()) item {
            Text("Aucun programme. Un programme est une liste ordonnée de morceaux.", color = Grey, modifier = Modifier.padding(top = 16.dp))
        }
        item { Spacer(Modifier.height(8.dp)) }
        badges(st.setlists, "")
    }
    if (naming) NameDialog("Nouveau programme", "", onDismiss = { naming = false }) { name ->
        val sl = SetList(UUID.randomUUID().toString(), name)
        lib.update { it.copy(setlists = it.setlists + sl) }
        nav.go(Screen.SetListDetail(sl.id))
    }
}

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.combinedClickableCompat(onClick: () -> Unit): Modifier = this.combinedClickable(onClick = onClick)

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = DialogBorder,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = { onOk(text.trim()); onDismiss() }) { Text("OK", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/** Long press on a song: everything that is not "open it". */
@Composable
fun SongMenu(lib: Library, m: Manifest, s: Song, onOpen: () -> Unit, onDismiss: () -> Unit,
             extra: List<Pair<String, () -> Unit>> = emptyList(), songSettings: Boolean = true) {
    val st by lib.state.collectAsState()
    var pickList by remember { mutableStateOf(false) }
    var newList by remember { mutableStateOf(false) }
    var localUri by remember { mutableStateOf<Uri?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) localUri = uri }

    val actions = buildList<Pair<String, () -> Unit>> {
        add("Ouvrir" to { onOpen(); onDismiss() })
        extra.forEach { (label, f) -> add(label to { f(); onDismiss() }) }
        if (!s.isLocal) {
            add("Télécharger ma partie" to { lib.sync.enqueue(partsOfSong(m, s, st.prefs, false)); onDismiss() })
            add("Télécharger toutes les parties" to { lib.sync.enqueue(partsOfSong(m, s, st.prefs, true)); onDismiss() })
        }
        add("Ajouter à un programme…" to { pickList = true })
        if (songSettings) {
            add("Ajouter une voix locale (mon PDF)…" to { pickPdf.launch(arrayOf("application/pdf")) })
            add("Réinitialiser partie, rotation et zoom" to { confirmReset = true })
        }
        if (s.id in st.played) add("Retirer des morceaux joués" to { lib.update { it.copy(played = it.played - s.id) }; onDismiss() })
        if (s.isLocal && songSettings) {
            add("Renommer…" to { renaming = true })
            add("Supprimer le morceau" to { deleting = true })
        }
    }
    if (!pickList && !newList && localUri == null && !confirmReset && !renaming && !deleting) {
        ChoiceDialog(s.title, actions, label = { it.first }, onPick = { it.second() }, onDismiss = onDismiss,
            message = listOfNotNull(m.carnet(s.carnet)?.name?.let { "$it ${s.no ?: ""}" }, songNote(s)).joinToString(" · "))
    }
    if (renaming) NameDialog("Renommer « ${s.title} »", s.title, onDismiss = onDismiss) { lib.renameLocalSong(s.id, it) }
    if (deleting) ConfirmDialog("Supprimer « ${s.title} » ?",
        "Ce morceau local et ses PDF seront supprimés de cet appareil, et retirés de vos programmes.", "Supprimer",
        onOk = { lib.removeLocalSong(s.id) }, onDismiss = onDismiss)
    if (pickList) {
        val options = st.setlists + SetList("", "＋ Nouveau programme")
        ChoiceDialog("Ajouter « ${s.title} » à", options, label = { it.name + if (s.id in it.songs) "  (déjà dedans)" else "" },
            onPick = { sl ->
                if (sl.id.isEmpty()) { pickList = false; newList = true }
                else {
                    lib.update { st2 -> st2.copy(setlists = st2.setlists.map { if (it.id == sl.id && s.id !in it.songs) it.copy(songs = it.songs + s.id) else it }) }
                    onDismiss()
                }
            }, onDismiss = onDismiss)
    }
    if (newList) NameDialog("Nouveau programme", "", onDismiss = onDismiss) { name ->
        lib.update { it.copy(setlists = it.setlists + SetList(UUID.randomUUID().toString(), name, listOf(s.id))) }
    }
    localUri?.let { uri -> LocalVoiceDialog(lib, m, s, uri, onDismiss = onDismiss) }
    if (confirmReset) ConfirmDialog("Réinitialiser « ${s.title} »",
        "La partie choisie, la rotation et le zoom de ce morceau seront oubliés.", "Réinitialiser",
        onOk = { lib.forgetSong(s.id) }, onDismiss = onDismiss)
}

/** After picking a PDF: which instrument and which voice name it is. */
@Composable
fun LocalVoiceDialog(lib: Library, m: Manifest, s: Song?, uri: Uri, onDismiss: () -> Unit,
                     initialTitle: String = "", onAdded: (String) -> Unit = {}) {
    // s == null: a new local song, with its title; its voice name is optional.
    val st by lib.state.collectAsState()
    var instrument by remember { mutableStateOf(st.prefs.instrument) }
    var voice by remember { mutableStateOf("") }
    var title by remember { mutableStateOf(initialTitle) }
    var choosing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    if (choosing) {
        ChoiceDialog("Instrument", m.instruments, label = { it }, selected = instrument,
            onPick = { instrument = it; choosing = false }, onDismiss = { choosing = false })
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = DialogBorder,
        title = { Text(if (s == null) "Morceau local" else "Voix locale pour « ${s.title} »") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s == null) {
                    Text("Un morceau qui n’est pas dans la bibliothèque, sur cet appareil seulement.")
                    OutlinedTextField(title, { title = it }, singleLine = true, label = { Text("Titre") }, modifier = Modifier.fillMaxWidth())
                } else Text("Ce PDF reste sur cet appareil, à côté des parties officielles, sans les remplacer.")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Instrument : ", modifier = Modifier.width(110.dp))
                    Btn(instrument.ifEmpty { "Choisir…" }) { choosing = true }
                }
                OutlinedTextField(voice, { voice = it }, singleLine = true,
                    label = { Text(if (s == null) "Voix (facultatif, ex. « 2e »)" else "Nom de la voix (ex. « 2e, mon arrangement »)") },
                    modifier = Modifier.fillMaxWidth())
                if (error.isNotEmpty()) Text(error, fontWeight = FontWeight.Bold)
            }
        },
        confirmButton = {
            TextButton(enabled = instrument.isNotEmpty() && (if (s == null) title.isNotBlank() else voice.isNotBlank()), onClick = {
                runCatching { if (s == null) lib.addLocalSong(uri, title, instrument, voice) else { lib.addLocalPart(uri, s.id, instrument, voice); s.id } }
                    .onSuccess { onDismiss(); if (s == null) onAdded(it) }.onFailure { error = "Lecture du PDF impossible : ${it.message}" }
            }) { Text("Ajouter", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/** Adding a song the library does not have: pick its PDF, then give its title and what part it is. */
@Composable
fun AddLocalSong(lib: Library, m: Manifest, title: String, onDismiss: () -> Unit, onAdded: (String) -> Unit) {
    var uri by remember { mutableStateOf<Uri?>(null) }
    val ctx = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u == null) onDismiss() else uri = u }
    LaunchedEffect(Unit) { pick.launch(arrayOf("application/pdf")) }
    uri?.let { u ->
        // Title: what was searched, else the file name.
        val initial = title.ifEmpty {
            runCatching {
                ctx.contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()?.removeSuffix(".pdf")?.removeSuffix(".PDF")?.replace('_', ' ') ?: ""
        }
        LocalVoiceDialog(lib, m, null, u, onDismiss = onDismiss, initialTitle = initial, onAdded = onAdded)
    }
}
