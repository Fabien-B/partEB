package com.eb19.parteb2.ui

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
    val manifest by lib.manifest.collectAsState()
    val st by lib.state.collectAsState()
    val downloaded by lib.downloaded.collectAsState()
    val status by lib.sync.status.collectAsState()
    val m = manifest ?: return
    val song = m.song(screen.songId) ?: run { nav.back(); return }

    var choice by remember(song.id) { mutableStateOf<PartChoice?>(null) }
    var asking by remember(song.id) { mutableStateOf<Resolution?>(null) }
    var picking by remember(song.id) { mutableStateOf(false) }
    var hint by remember(song.id) { mutableStateOf("") }
    var bars by remember { mutableStateOf(false) }
    var dim by remember { mutableStateOf(false) }
    var resolveTick by remember { mutableIntStateOf(0) }

    // Which part to open (spec resolution order). Reads the live state, not the last composed one.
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
    val highContrast = st.prefs.highContrast

    // Render once at the shown size; the next page is prepared in advance.
    LaunchedEffect(doc, page, box, rotation, renderZoom, highContrast) {
        val d = doc ?: return@LaunchedEffect
        if (box.width == 0) return@LaunchedEffect
        fun req(p: Int) = PdfDoc.Request(p, box.width, box.height, rotation, renderZoom.coerceIn(1f, 2f), highContrast)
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
    // Screen stays on while a score is shown (cheap on e-ink); optional dimming of the front light.
    val window = (LocalContext.current as Activity).window
    DisposableEffect(Unit) {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        }
    }
    LaunchedEffect(dim) {
        window.attributes = window.attributes.apply {
            screenBrightness = if (dim) 0.02f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }

    val choices = remember(m, song, st.prefs, st.localParts) { choicesOf(m, song, st.prefs, st.localParts) }
    fun available(x: PartChoice) = x.local != null || (x.sha != null && x.sha in downloaded)
    fun select(x: PartChoice) {
        if (x.part != null && !available(x)) lib.sync.enqueue(listOf(x.part))
        choice = x
        hint = ""
    }
    val setList = screen.setListId?.let { id -> st.setlists.firstOrNull { it.id == id } }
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
                                when {
                                    p.x < size.width / 3f -> ps.turn(-1)
                                    p.x > size.width * 2f / 3f -> ps.turn(1)
                                    else -> bars = !bars
                                }
                            }
                        },
                )
            }
            c != null && file == null -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(song.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("${partLabel(c)} n’est pas sur la tablette.", modifier = Modifier.padding(vertical = 12.dp))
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
            // Top bar: song, part, actions
            Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color.White).border(BorderStroke(1.dp, Color.Black))) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Btn("‹ Retour") { nav.back() }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(listOfNotNull(m.carnet(song.carnet)?.let { "${it.name} ${song.no ?: ""}".trim() }, song.title).joinToString(" · "),
                            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(c?.let { partLabel(it) }, doc?.let { "page ${page + 1}/${it.pageCount}" }).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Btn("↻ Tourner") { saveMemory((rotation + 1) % 4, zoom) }
                        Btn("Contraste", bold = highContrast) { lib.update { it.copy(prefs = it.prefs.copy(highContrast = !highContrast)) } }
                        Btn("Atténuer", bold = dim) { dim = !dim }
                        Btn("Réinit.") { lib.forgetSong(song.id); ps.attach(doc, 1f); resolveTick++ }
                        if (c?.local != null) Btn("Suppr. voix locale") { lib.removeLocalPart(c.local); resolveTick++ }
                    }
                }
            }
            // Bottom bar: every part of the song, one tap away; set list navigation
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.White).border(BorderStroke(1.dp, Color.Black)).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (setList != null) Btn("◀ Précédent", enabled = pos > 0) { nav.replace(Screen.Viewer(setList.songs[pos - 1], setList.id)) }
                val instrument = c?.instrument ?: st.prefs.instrument
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                Btn("Toutes les parties…") { picking = true }
                if (setList != null) {
                    Text("${pos + 1}/${setList.songs.size}", modifier = Modifier.padding(horizontal = 8.dp))
                    Btn("Suivant ▶", enabled = pos in 0 until setList.songs.lastIndex) { nav.replace(Screen.Viewer(setList.songs[pos + 1], setList.id)) }
                }
            }
        }
    }

    // Questions: which voice, or which part when my instrument has none.
    when (val a = asking) {
        is Resolution.AskVoice -> ChoiceDialog("Quelle voix pour « ${song.title} » ?", a.voices, label = { voiceLabel(it).ifEmpty { st.prefs.instrument } },
            onPick = { v -> choice = officialChoice(m, song, st.prefs.instrument, v, st.prefs.version); asking = null },
            onDismiss = { nav.back() },
            note = { v -> if (officialChoice(m, song, st.prefs.instrument, v, st.prefs.version)?.let { available(it) } == true) "" else "à télécharger" })
        Resolution.AskInstrument -> ChoiceDialog("« ${song.title} »", choices, label = { partLabel(it) },
            message = "Pas de partie « ${st.prefs.instrument} » dans ce morceau. Quelle partie ouvrir ?",
            onPick = { select(it); asking = null }, onDismiss = { nav.back() },
            greyed = { !available(it) }, note = { if (available(it)) "" else "à télécharger" })
        else -> {}
    }
    if (picking) ChoiceDialog("Parties de « ${song.title} »", choices, label = { partLabel(it) }, selected = c,
        onPick = { select(it); picking = false }, onDismiss = { picking = false },
        greyed = { !available(it) }, note = { if (available(it)) "" else "à télécharger" })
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
