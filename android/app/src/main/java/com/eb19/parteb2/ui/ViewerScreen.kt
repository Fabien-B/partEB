package com.eb19.parteb2.ui

import com.eb19.parteb2.model.isLocal
import androidx.compose.foundation.layout.FlowRow
import com.eb19.parteb2.model.LocalPart
import android.app.Activity
import android.graphics.Bitmap
import android.view.KeyEvent
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.eb19.parteb2.data.Library
import com.eb19.parteb2.model.findSetList
import com.eb19.parteb2.model.PartChoice
import com.eb19.parteb2.model.Resolution
import com.eb19.parteb2.model.SongMemory
import com.eb19.parteb2.model.choicesOf
import com.eb19.parteb2.model.officialChoice
import com.eb19.parteb2.model.partLabel
import com.eb19.parteb2.model.resolvePart
import com.eb19.parteb2.model.voiceLabel
import com.eb19.parteb2.pdf.PdfDoc
import kotlinx.coroutines.delay

private val NEXT_KEYS = setOf(KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN,
    KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT)
private val PREV_KEYS = setOf(KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP,
    KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_MEDIA_PREVIOUS)

@Composable
fun ViewerScreen(lib: Library, nav: Nav, screen: Screen.Viewer) {
    val manifest = shownManifest(lib)
    val st by lib.state.collectAsState()
    val downloaded by lib.downloaded.collectAsState()
    val status by lib.sync.status.collectAsState()
    val m = manifest ?: return
    val song = m.song(screen.songId) ?: run { nav.back(); return }

    var choice by remember(song.id) { mutableStateOf<PartChoice?>(null) }
    var asking by remember(song.id) { mutableStateOf<Resolution?>(null) }
    var picking by remember(song.id) { mutableStateOf(false) }
    // Local voice waiting for the confirmation of its removal.
    var deleting by remember(song.id) { mutableStateOf<LocalPart?>(null) }
    var hint by remember(song.id) { mutableStateOf("") }
    var bars by remember { mutableStateOf(false) }
    var resolveTick by remember { mutableIntStateOf(0) }

    // Which part to open (spec resolution order). Reads the live state, not the last composed one.
    // The others see which song is on screen.
    DisposableEffect(song.id) {
        lib.group.setCurrentSong(song.id)
        onDispose { lib.group.setCurrentSong(null) }
    }
    val session by lib.group.session.collectAsState()
    val sending by lib.group.sending.collectAsState()

    LaunchedEffect(song.id, resolveTick) {
        val now = lib.state.value
        lib.markPlayed(song.id)
        when (val r = resolvePart(m, song, now.prefs, now.memory[song.id], now.localParts)) {
            is Resolution.Open -> {
                choice = r.choice
                asking = null
                val others = r.voices.filter { it != r.choice.voice }
                if (!r.fromMemory && others.isNotEmpty() && r.choice.local == null) {
                    hint = "${voiceLabel(r.choice.voice).ifEmpty { r.choice.instrument }} · ce morceau a aussi : " +
                        others.joinToString(", ") { voiceLabel(it) }
                }
            }
            else -> { choice = null; asking = r }
        }
    }
    LaunchedEffect(hint) { if (hint.isNotEmpty()) { delay(6000); hint = "" } }

    val c = choice
    val mem = st.memory[song.id]
    val memOk = c != null && mem != null && mem.part == c.key && mem.sha == (c.sha ?: "")
    val rotation = if (memOk) mem!!.rotation else 0
    fun saveMemory(rot: Int, zoom: Float) {
        val cc = choice ?: return
        lib.update { it.copy(memory = it.memory + (song.id to SongMemory(cc.key, cc.sha ?: "", rot, zoom))) }
    }
    // The part played is remembered for this song (a new part starts unrotated, unzoomed).
    LaunchedEffect(c?.key) { if (c != null && !memOk) saveMemory(0, 1f) }

    val file = remember(c, downloaded) { c?.let { lib.fileOf(it) } }
    val doc = remember(file) { file?.let { runCatching { PdfDoc(it) }.getOrNull() } }
    DisposableEffect(doc) { onDispose { doc?.close() } }
    // Page, zoom and pan live in one object created once: gesture and key handlers set up on the first frame
    // always see the current document and page.
    val ps = remember { PageState() }
    remember(doc) { ps.attach(doc, if (memOk) mem!!.zoom else 1f); 0 }
    val page = ps.page
    val zoom = ps.zoom
    val renderZoom = ps.renderZoom
    val offset = ps.offset
    val box = ps.box
    var bmp by remember(doc) { mutableStateOf<Bitmap?>(null) }

    // Render once at the shown size; the next page is prepared in advance.
    LaunchedEffect(doc, page, box, rotation, renderZoom) {
        val d = doc ?: return@LaunchedEffect
        if (box.width == 0) return@LaunchedEffect
        fun req(p: Int) = PdfDoc.Request(p, box.width, box.height, rotation, renderZoom.coerceIn(1f, 2f))
        bmp = d.render(req(page))
        if (page + 1 < d.pageCount) d.render(req(page + 1))
    }
    // Zoom settles: render sharper and remember it for this song.
    LaunchedEffect(zoom) {
        delay(400)
        if (ps.renderZoom != zoom) { ps.renderZoom = zoom; saveMemory(rotation, zoom) }
    }

    // Keys: pedals and the tablet's page buttons.
    DisposableEffect(Unit) {
        Keys.handler = { e ->
            when (e.keyCode) {
                in NEXT_KEYS -> { if (e.action == KeyEvent.ACTION_DOWN) ps.turn(1); true }
                in PREV_KEYS -> { if (e.action == KeyEvent.ACTION_DOWN) ps.turn(-1); true }
                else -> false
            }
        }
        onDispose { Keys.handler = null }
    }
    // Screen stays on while a score is shown (cheap on e-ink).
    val window = (LocalContext.current as Activity).window
    DisposableEffect(Unit) {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    val choices = remember(m, song, st.prefs, st.localParts) { choicesOf(m, song, st.prefs, st.localParts) }
    fun available(x: PartChoice) = x.local != null || (x.sha != null && x.sha in downloaded)
    fun select(x: PartChoice) {
        if (x.part != null && !available(x)) lib.sync.enqueue(listOf(x.part))
        choice = x
        hint = ""
    }
    val setList = findSetList(m, st, screen.setListId)
    val pos = setList?.songs?.indexOf(song.id) ?: -1

    Box(Modifier.fillMaxSize().background(Color.White).onSizeChanged { ps.box = it }) {
        when {
            doc != null -> {
                bmp?.let { b ->
                    Image(
                        b.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            scaleX = zoom; scaleY = zoom; translationX = offset.x; translationY = offset.y
                        },
                    )
                }
                Box(
                    Modifier.fillMaxSize()
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, gz, _ -> ps.transform(pan, gz) }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures { p ->
                                // Page-turn zones: a third of the width on each side; with a single page there is
                                // nothing to turn, so only the outer eighth stays out of the show/hide zone.
                                val edge = size.width * (if ((ps.doc?.pageCount ?: 1) > 1) 1f / 3f else 1f / 8f)
                                when {
                                    p.x < edge -> ps.turn(-1)
                                    p.x > size.width - edge -> ps.turn(1)
                                    else -> bars = !bars
                                }
                            }
                        },
                )
            }
            c != null && file == null -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(song.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("${partLabel(c)} n’est pas sur l’appareil.", modifier = Modifier.padding(vertical = 12.dp))
                if (c.part != null) {
                    if (status.busy) Text(status.message) else Btn("Télécharger", bold = true) { lib.sync.enqueue(listOf(c.part)) }
                    if (status.error && !status.busy) Text(status.message, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                }
                Spacer(Modifier.padding(8.dp))
                Row { Btn("Autre partie…") { picking = true }; Spacer(Modifier.width(8.dp)); Btn("‹ Retour") { nav.back() } }
            }
            file != null && doc == null -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Ce PDF ne s’ouvre pas.", fontWeight = FontWeight.Bold)
                Row(Modifier.padding(top = 12.dp)) { Btn("Autre partie…") { picking = true }; Spacer(Modifier.width(8.dp)); Btn("‹ Retour") { nav.back() } }
            }
        }

        if (hint.isNotEmpty() && !bars) {
            Text(hint, modifier = Modifier.align(Alignment.TopCenter).padding(12.dp)
                .border(BorderStroke(2.dp, Color.Black), RoundedCornerShape(6.dp)).background(Color.White, RoundedCornerShape(6.dp))
                .clickable { hint = ""; picking = true }.padding(horizontal = 16.dp, vertical = 10.dp))
        }

        if (bars || (doc == null && c != null && file != null)) {
            val compact = LocalCompact.current
            val pageText: @Composable () -> Unit = {
                doc?.takeIf { it.pageCount > 1 }?.let { Text("page ${page + 1}/${it.pageCount}", modifier = Modifier.padding(end = 10.dp)) }
            }
            val actions: @Composable () -> Unit = {
                // A local song is on this device only: nothing to send.
                if (st.chef && !song.isLocal) {
                    // Who has received the song this chef sent last (if it is this one).
                    sending?.takeIf { it.what == "song" && session?.mid == it.mid && session?.song == song.id }?.let { x ->
                        Text("reçu ${x.acked.size}/${x.targets.size}", color = if (x.complete) Color.Black else Grey)
                    }
                    Btn(if (compact) "Envoyer" else "Envoyer à tous", bold = true) { lib.group.sendSong(song.id, setList?.id) }
                }
                // Back to the song the session is on (sent by a chef, possibly this one).
                session?.takeIf { it.song != song.id && m.song(it.song) != null }?.let { x ->
                    Btn("↩ Session") { nav.replace(Screen.Viewer(x.song, x.list?.takeIf { findSetList(m, st, it) != null })) }
                }
                Btn("↻ Tourner") { saveMemory((rotation + 1) % 4, zoom) }
                Btn("Réinit.") { lib.forgetSong(song.id); ps.attach(doc, 1f); resolveTick++ }
                if (c?.local != null) Btn(if (compact) "Suppr. locale" else "Suppr. voix locale") { deleting = c.local }
            }
            // Top bar: song, part, actions (on a narrow screen the actions go on a second line)
            Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color.White).border(BorderStroke(1.dp, Color.Black))) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Btn("‹ Retour") { nav.back() }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(listOfNotNull(song.title, listOfNotNull(song.no?.toString(), m.carnet(song.carnet)?.name).joinToString(" ").ifEmpty { null }).joinToString(" · "),
                            fontWeight = FontWeight.Bold, maxLines = if (compact) 2 else 1, overflow = TextOverflow.Ellipsis)
                        Text(c?.let { partLabel(it) } ?: "", style = MaterialTheme.typography.bodySmall)
                    }
                    // The actions wrap to a second line rather than going off the screen (the title keeps a third).
                    if (!compact) FlowRow(Modifier.weight(2f, fill = false),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically) {
                        pageText(); actions()
                    }
                }
                if (compact) FlowRow(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically) {
                    pageText(); actions()
                }
            }
            // Bottom bar: the parts of my instrument, all parts, set list navigation
            val instrument = c?.instrument ?: st.prefs.instrument
            val chips: @Composable (Modifier) -> Unit = { modifier ->
                Row(modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(instrument, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 4.dp))
                    choices.filter { it.instrument == instrument }.forEach { x ->
                        val label = (voiceLabel(x.voice).ifEmpty { "partie unique" }) + if (x.local != null) " (locale)" else ""
                        Text(
                            label,
                            color = if (available(x)) Color.Black else Grey,
                            fontWeight = if (x.key == c?.key) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.heightIn(min = 44.dp)
                                .border(BorderStroke(if (x.key == c?.key) 2.dp else 1.dp, if (available(x)) Color.Black else Grey), RoundedCornerShape(6.dp))
                                .clickable { select(x) }.padding(horizontal = 12.dp, vertical = 12.dp),
                        )
                    }
                }
            }
            val prev: @Composable () -> Unit = {
                if (setList != null) Btn(if (compact) "◀" else "◀ Précédent", enabled = pos > 0) { nav.replace(Screen.Viewer(setList.songs[pos - 1], setList.id)) }
            }
            val next: @Composable () -> Unit = {
                if (setList != null) {
                    Text("${pos + 1}/${setList.songs.size}", modifier = Modifier.padding(horizontal = 8.dp))
                    Btn(if (compact) "▶" else "Suivant ▶", enabled = pos in 0 until setList.songs.lastIndex) { nav.replace(Screen.Viewer(setList.songs[pos + 1], setList.id)) }
                }
            }
            if (compact) {
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.White).border(BorderStroke(1.dp, Color.Black)).padding(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        chips(Modifier.weight(1f))
                        Btn("Parties…") { picking = true }
                    }
                    if (setList != null) Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        prev(); Spacer(Modifier.weight(1f)); next()
                    }
                }
            } else Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.White).border(BorderStroke(1.dp, Color.Black)).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                prev()
                chips(Modifier.weight(1f))
                Btn("Toutes les parties…") { picking = true }
                next()
            }
        }
    }

    // Questions: which voice, or which part when my instrument has none.
    when (val a = asking) {
        is Resolution.AskVoice -> ChoiceDialog("Quelle voix pour « ${song.title} » ?", a.voices, label = { voiceLabel(it).ifEmpty { st.prefs.instrument } },
            onPick = { v -> choice = officialChoice(m, song, st.prefs.instrument, v, st.prefs.version); asking = null },
            onDismiss = { nav.back() },
            note = { v -> if (officialChoice(m, song, st.prefs.instrument, v, st.prefs.version)?.let { available(it) } == true) "" else "à télécharger" })
        Resolution.AskInstrument -> PartsDialog("« ${song.title} »", choices, null, ::available,
            message = "Pas de partie « ${st.prefs.instrument} » dans ce morceau. Quelle partie ouvrir ?",
            onPick = { select(it); asking = null }, onDismiss = { nav.back() })
        else -> {}
    }
    if (picking) PartsDialog("Parties de « ${song.title} »", choices, c, ::available,
        onPick = { select(it); picking = false }, onDismiss = { picking = false }, onDelete = { deleting = it })
    deleting?.let { l ->
        ConfirmDialog("Supprimer la voix locale ?",
            "« ${l.instrument}${if (l.voice.isNotEmpty()) " · ${voiceLabel(l.voice)}" else ""} » de « ${song.title} » sera supprimée de cet appareil.",
            "Supprimer",
            onOk = { lib.removeLocalPart(l); if (choice?.local?.id == l.id) resolveTick++ },
            onDismiss = { deleting = null })
    }
}

/** Every part of a song as badges on two columns, read down the first column, then the second. */
@Composable
private fun PartsDialog(
    title: String, choices: List<PartChoice>, current: PartChoice?, available: (PartChoice) -> Boolean,
    onPick: (PartChoice) -> Unit, onDismiss: () -> Unit, message: String = "",
    /** Removes a local voice (it gets a "Supprimer" button); null: no removal here. */
    onDelete: ((LocalPart) -> Unit)? = null,
) {
    androidx.compose.ui.window.Dialog(onDismiss, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxWidth(if (LocalCompact.current) 0.98f else 0.92f).fillMaxHeight(0.9f)
                .border(BorderStroke(2.dp, Color.Black), RoundedCornerShape(16.dp))
                .background(Color.White, RoundedCornerShape(16.dp)).padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Btn("Fermer") { onDismiss() }
            }
            if (message.isNotEmpty()) Text(message, modifier = Modifier.padding(top = 8.dp))
            val half = (choices.size + 1) / 2
            if (LocalCompact.current) androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                items(choices) { x ->
                    PartBadge(x, x.key == current?.key, available(x), Modifier.fillMaxWidth().padding(vertical = 4.dp), onDelete) { onPick(x) }
                }
            } else androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                items(half) { i ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        // Row first: an instrument's voices read left to right, then the next line.
                        val l = choices[2 * i]
                        PartBadge(l, l.key == current?.key, available(l), Modifier.weight(1f), onDelete) { onPick(l) }
                        val r = choices.getOrNull(2 * i + 1)
                        if (r != null) PartBadge(r, r.key == current?.key, available(r), Modifier.weight(1f), onDelete) { onPick(r) }
                        else Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun PartBadge(x: PartChoice, current: Boolean, available: Boolean, modifier: Modifier,
                      onDelete: ((LocalPart) -> Unit)?, onClick: () -> Unit) {
    val color = if (available) Color.Black else Grey
    Row(
        modifier.heightIn(min = 60.dp)
            .border(BorderStroke(if (current) 3.dp else if (available) 1.5.dp else 1.dp, color), RoundedCornerShape(8.dp))
            .background(if (current) LightGrey else Color.White, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(x.instrument, color = color, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val v = voiceLabel(x.voice).ifEmpty { "partie unique" } + if (x.local != null) " (locale)" else ""
            Text(v, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (!available) Text("à télécharger", color = Grey, style = MaterialTheme.typography.bodySmall)
        if (x.local != null && onDelete != null) Btn("Supprimer") { onDelete(x.local) }
    }
}

/** Page, zoom and pan of the score on screen. Created once per viewer; attach() when the PDF changes. */
private class PageState {
    var doc: PdfDoc? = null
    var page by mutableIntStateOf(0)
    var zoom by mutableFloatStateOf(1f)
    /** Zoom the page is rendered at: follows [zoom] once a pinch has settled. */
    var renderZoom by mutableFloatStateOf(1f)
    var offset by mutableStateOf(Offset.Zero)
    var box by mutableStateOf(IntSize.Zero)

    fun attach(d: PdfDoc?, initialZoom: Float) {
        doc = d
        page = 0
        zoom = initialZoom
        renderZoom = initialZoom
        offset = if (initialZoom > 1f) Offset(0f, maxOffset().y) else Offset.Zero
    }

    private fun maxOffset() = Offset((zoom - 1f) * box.width / 2f, (zoom - 1f) * box.height / 2f)
    private fun clamp(o: Offset): Offset {
        val mx = maxOffset()
        return Offset(o.x.coerceIn(-mx.x, mx.x), o.y.coerceIn(-mx.y, mx.y))
    }

    fun turn(d: Int) {
        val n = doc?.pageCount ?: return
        val p = (page + d).coerceIn(0, n - 1)
        if (p != page) {
            page = p
            if (zoom > 1f) offset = Offset(offset.x, maxOffset().y)   // zoomed: show the top of the new page
        }
    }

    fun transform(pan: Offset, gestureZoom: Float) {
        if (gestureZoom == 1f && zoom == 1f) return   // one finger, not zoomed: nothing to pan
        zoom = (zoom * gestureZoom).coerceIn(1f, 4f)
        offset = if (zoom == 1f) Offset.Zero else clamp(offset + pan)
    }
}
