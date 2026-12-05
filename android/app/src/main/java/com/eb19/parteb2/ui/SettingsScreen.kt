package com.eb19.parteb2.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.eb19.parteb2.BuildConfig
import com.eb19.parteb2.data.Library
import com.eb19.parteb2.model.Prefs
import com.eb19.parteb2.model.voiceLabel
import com.eb19.parteb2.model.voiceOrder
import java.util.Locale

@Composable
fun SettingsScreen(lib: Library, nav: Nav, firstRunNow: Boolean) {
    // Welcome mode lasts until "Commencer", even once the instrument is chosen.
    val firstRun = remember { firstRunNow }
    val manifest by lib.manifest.collectAsState()
    val st by lib.state.collectAsState()
    val status by lib.sync.status.collectAsState()
    val downloaded by lib.downloaded.collectAsState()
    var choosingInstrument by remember { mutableStateOf(false) }
    var choosingVoice by remember { mutableStateOf(false) }
    var confirmMemory by remember { mutableStateOf(false) }
    val importZip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) lib.sync.importZip(uri) }
    val m = manifest
    val prefs = st.prefs
    val compact = LocalCompact.current
    fun setPrefs(f: (Prefs) -> Prefs) = lib.update { it.copy(prefs = f(it.prefs)) }

    // Library source: first when there is no library yet (or on first run), else at the end: it rarely changes.
    val sourceFirst = firstRun || m == null
    val sourceSection: @Composable () -> Unit = {
        // ------------------------------------------------ source
        SectionTitle("Mise à jour de la bibliothèque")
        OutlinedTextField(st.source.url, { v -> lib.update { it.copy(source = it.source.copy(url = v.trim())) } },
            label = { Text("Adresse 1, essayée d’abord (serveur Internet, ou téléphone sur le réseau local)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(st.source.url2, { v -> lib.update { it.copy(source = it.source.copy(url2 = v.trim())) } },
            label = { Text("Adresse 2, si la 1 ne répond pas (facultative)") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        OutlinedTextField(st.source.password, { v -> lib.update { it.copy(source = it.source.copy(password = v)) } },
            label = { Text("Mot de passe de la banda") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Btn("Mettre à jour", enabled = !status.busy, bold = m == null) { lib.sync.checkForUpdate() }
            Spacer(Modifier.width(8.dp))
            Btn("Importer un ZIP…", enabled = !status.busy) { importZip.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) }
            if (!compact) {
                Spacer(Modifier.width(16.dp))
                Text(status.message, fontWeight = if (status.error) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
            }
        }
        if (compact && status.message.isNotEmpty())
            Text(status.message, fontWeight = if (status.error) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.padding(top = 6.dp))
        Text(
            (if (m != null) "Bibliothèque version ${m.version} du ${m.date} · ${m.songs.size} morceaux" else "Pas encore de bibliothèque") +
                (if (st.lastCheck.isNotEmpty()) " · vérifiée le ${st.lastCheck}" else ""),
            color = Grey, modifier = Modifier.padding(top = 6.dp),
        )
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!firstRun) { Btn("‹ Retour") { nav.back() }; Spacer(Modifier.width(16.dp)) }
            Text(if (firstRun) "Bienvenue dans PartEB" else "Réglages", style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (firstRun) Btn("Commencer", enabled = m != null && prefs.instrument.isNotEmpty(), bold = true) { nav.back() }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp)) {
            if (firstRun) Text(
                if (m == null) "1. Entrer le mot de passe de la banda et « Mettre à jour » (ou importer un ZIP).\n2. Choisir son instrument."
                else "Choisir son instrument, puis « Commencer ».",
                style = MaterialTheme.typography.bodyLarge,
            )

            if (sourceFirst) sourceSection()

            if (m != null) {
                // ------------------------------------------------ profile
                SectionTitle("Moi")
                OutlinedTextField(prefs.displayName, { v -> setPrefs { it.copy(displayName = v) } }, label = { Text("Nom affiché") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Instrument", modifier = Modifier.width(120.dp))
                    Btn(prefs.instrument.ifEmpty { "Choisir…" }, bold = prefs.instrument.isEmpty()) { choosingInstrument = true }
                }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Voix", modifier = Modifier.width(120.dp))
                    Btn(when (prefs.voice) {
                        Prefs.VOICE_AUTO -> "1re voix d’abord"
                        Prefs.VOICE_ASK -> "Demander à chaque fois"
                        else -> voiceLabel(prefs.voice)
                    }) { choosingVoice = true }
                }
                if (prefs.voice != Prefs.VOICE_AUTO && prefs.voice != "1") Text(
                    "Chaque morceau a besoin d’au moins un musicien sur la 1re voix.", color = Grey, modifier = Modifier.padding(top = 4.dp))
                WrapRow(Modifier.padding(top = 8.dp)) {
                    Text("Version", modifier = Modifier.width(120.dp))
                    m.versions.forEach { v ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(prefs.version == v.id, { setPrefs { it.copy(version = v.id) } }, colors = RadioButtonDefaults.colors(selectedColor = Color.Black))
                            Text(v.name, modifier = Modifier.padding(end = 16.dp))
                        }
                    }
                }

                // ------------------------------------------------ memory
                SectionTitle("Mémoire")
                WrapRow {
                    Btn("Effacer les morceaux joués (${st.played.size})", enabled = st.played.isNotEmpty()) { lib.update { it.copy(played = emptySet()) } }
                    Spacer(Modifier.width(8.dp))
                    Btn(if (compact) "Oublier partie, rotation, zoom" else "Oublier partie, rotation et zoom de tous les morceaux", enabled = st.memory.isNotEmpty()) { confirmMemory = true }
                }

                // ------------------------------------------------ sync choices
                SectionTitle("Synchronisation")
                Text("Les parties choisies ici sont téléchargées à chaque mise à jour. Les autres restent grisées : on peut les télécharger une par une.",
                    color = Grey)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(st.sync.carnets == null, { all -> lib.update { it.copy(sync = it.sync.copy(carnets = if (all) null else m.carnets.map { c -> c.id }.toSet())) } },
                        colors = CheckboxDefaults.colors(checkedColor = Color.Black))
                    Text("Tous les carnets (aussi les futurs)")
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    m.carnets.forEach { c ->
                        val on = st.sync.carnets?.contains(c.id) ?: true
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(on, { checked ->
                                lib.update {
                                    val cur = it.sync.carnets ?: m.carnets.map { x -> x.id }.toSet()
                                    it.copy(sync = it.sync.copy(carnets = if (checked) cur + c.id else cur - c.id))
                                }
                            }, colors = CheckboxDefaults.colors(checkedColor = Color.Black))
                            Text(c.name, modifier = Modifier.padding(end = 12.dp))
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(st.sync.outsideCarnets, { on -> lib.update { it.copy(sync = it.sync.copy(outsideCarnets = on)) } },
                            colors = CheckboxDefaults.colors(checkedColor = Color.Black))
                        Text("Hors carnets", modifier = Modifier.padding(end = 12.dp))
                    }
                }
                WrapRow {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(!st.sync.allInstruments, { lib.update { it.copy(sync = it.sync.copy(allInstruments = false)) } }, colors = RadioButtonDefaults.colors(selectedColor = Color.Black))
                        Text("Mon instrument seulement", modifier = Modifier.padding(end = 16.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(st.sync.allInstruments, { lib.update { it.copy(sync = it.sync.copy(allInstruments = true)) } }, colors = RadioButtonDefaults.colors(selectedColor = Color.Black))
                        Text("Tous les instruments")
                    }
                }
                val missing = remember(m, st.sync, st.prefs, downloaded) { lib.missingForSync() }
                WrapRow(Modifier.padding(top = 8.dp)) {
                    Btn("Télécharger ce qui manque (${missing.size})", enabled = missing.isNotEmpty() && !status.busy) { lib.sync.enqueue(missing) }
                    Spacer(Modifier.width(16.dp))
                    Text("${downloaded.size} PDF sur l’appareil · ${mb(remember(downloaded) { lib.usedBytes() })}" +
                        if (missing.isNotEmpty()) " · encore ${mb(missing.sumOf { it.size ?: 0 })} à télécharger" else "", color = Grey)
                }
            }
            if (!sourceFirst) sourceSection()
            Text("PartEB ${BuildConfig.VERSION_NAME}", color = Grey, modifier = Modifier.padding(top = 32.dp, bottom = 24.dp))
        }
    }

    if (choosingInstrument && m != null) ChoiceDialog("Mon instrument", m.instruments, label = { it }, selected = prefs.instrument,
        onPick = { i -> setPrefs { it.copy(instrument = i, voice = if (i != it.instrument) Prefs.VOICE_AUTO else it.voice) }; choosingInstrument = false },
        onDismiss = { choosingInstrument = false })
    if (choosingVoice && m != null) {
        val voices = m.songs.flatMap { s -> s.parts.filter { it.instrument == prefs.instrument }.map { it.voiceName } }
            .filter { it.isNotEmpty() }.distinct().sortedWith(voiceOrder)
        ChoiceDialog("Ma voix", listOf(Prefs.VOICE_AUTO, Prefs.VOICE_ASK) + voices,
            label = { when (it) { Prefs.VOICE_AUTO -> "1re voix d’abord, puis 2e…"; Prefs.VOICE_ASK -> "Demander à chaque fois"; else -> voiceLabel(it) } },
            selected = prefs.voice, message = "Si un morceau n’a pas ma voix, la 1re voix s’ouvre.",
            onPick = { v -> setPrefs { it.copy(voice = v) }; choosingVoice = false }, onDismiss = { choosingVoice = false })
    }
    if (confirmMemory) ConfirmDialog("Tout oublier ?", "La partie choisie, la rotation et le zoom de chaque morceau seront oubliés.", "Oublier",
        onOk = { lib.update { it.copy(memory = emptyMap()) } }, onDismiss = { confirmMemory = false })
}

private fun mb(bytes: Long) = String.format(Locale.FRANCE, "%.1f Mo", bytes / 1e6)
