package com.eb19.parteb.ui

import android.app.Activity
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.eb19.parteb.data.BookEntity
import com.eb19.parteb.data.ImportSummary
import com.eb19.parteb.data.LibraryRepository
import com.eb19.parteb.data.PartWithInstrument
import com.eb19.parteb.data.SongListItem
import com.eb19.parteb.domain.displayVoice
import com.eb19.parteb.pdf.PdfPageRenderer
import java.io.File
import kotlinx.coroutines.launch

private object Routes {
    const val Startup = "startup"
    const val Import = "import"
    const val Instrument = "instrument"
    const val Library = "library"
    const val Missing = "missing-parts"
    const val Settings = "settings"
    const val Song = "song/{songId}"
    const val Viewer = "viewer/{partId}"

    fun song(songId: String) = "song/$songId"
    fun viewer(partId: String) = "viewer/${Uri.encode(partId)}"
}

@Composable
fun PartEbApp(repository: LibraryRepository) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        NavHost(
            navController = nav,
            startDestination = Routes.Startup,
            modifier = Modifier.padding(padding),
        ) {
            composable(Routes.Startup) {
                StartupRoute(repository) { target ->
                    nav.navigate(target) {
                        popUpTo(Routes.Startup) { inclusive = true }
                    }
                }
            }
            composable(Routes.Import) {
                ImportScreen(repository, snackbar) {
                    nav.navigate(Routes.Instrument) {
                        popUpTo(Routes.Import) { inclusive = true }
                    }
                }
            }
            composable(Routes.Instrument) {
                InstrumentScreen(repository) {
                    nav.navigate(Routes.Library) {
                        popUpTo(Routes.Instrument) { inclusive = true }
                    }
                }
            }
            composable(Routes.Library) {
                LibraryScreen(
                    repository = repository,
                    openSong = { nav.navigate(Routes.song(it)) },
                    openMissing = { nav.navigate(Routes.Missing) },
                    openSettings = { nav.navigate(Routes.Settings) },
                )
            }
            composable(
                Routes.Song,
                arguments = listOf(navArgument("songId") { type = NavType.StringType }),
            ) { entry ->
                SongScreen(
                    repository = repository,
                    songId = entry.arguments?.getString("songId").orEmpty(),
                    goBack = { nav.popBackStack() },
                    openPart = { nav.navigate(Routes.viewer(it)) },
                )
            }
            composable(
                Routes.Viewer,
                arguments = listOf(navArgument("partId") { type = NavType.StringType }),
            ) { entry ->
                PdfViewerScreen(
                    repository = repository,
                    partId = Uri.decode(entry.arguments?.getString("partId").orEmpty()),
                    snackbar = snackbar,
                    goBack = { nav.popBackStack() },
                )
            }
            composable(Routes.Missing) {
                MissingPartsScreen(repository, snackbar) { nav.popBackStack() }
            }
            composable(Routes.Settings) {
                SettingsScreen(repository, snackbar) { nav.popBackStack() }
            }
        }
    }
}

@Composable
private fun StartupRoute(repository: LibraryRepository, route: (String) -> Unit) {
    val songCount by repository.songCount.collectAsStateWithLifecycle(initialValue = 0)
    val selectedInstrument by repository.selectedInstrumentId.collectAsStateWithLifecycle(initialValue = null)
    LaunchedEffect(songCount, selectedInstrument) {
        route(
            when {
                songCount == 0 -> Routes.Import
                selectedInstrument == null -> Routes.Instrument
                else -> Routes.Library
            }
        )
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportScreen(
    repository: LibraryRepository,
    snackbar: SnackbarHostState,
    onImported: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                runCatching { repository.importLibrary(uri) }
                    .onSuccess {
                        snackbar.showSnackbar(importMessage(it))
                        onImported()
                    }
                    .onFailure { snackbar.showSnackbar(it.message ?: "Import failed") }
                busy = false
            }
        }
    }
    Scaffold(topBar = { TopAppBar(title = { Text("PartEB") }) }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text("Import library", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text("Choose a ZIP containing manifest.json and pdfs/*.pdf.")
            Spacer(Modifier.height(24.dp))
            Button(
                enabled = !busy,
                onClick = { launcher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
            ) {
                Text(if (busy) "Importing..." else "Choose ZIP")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InstrumentScreen(repository: LibraryRepository, onSelected: () -> Unit) {
    val instruments by repository.instruments.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    Scaffold(topBar = { TopAppBar(title = { Text("Select instrument") }) }) { padding ->
        LazyColumn(Modifier.padding(padding)) {
            items(instruments) { instrument ->
                ListRow(
                    title = instrument.name,
                    subtitle = "Use this part by default",
                    onClick = {
                        scope.launch {
                            repository.setSelectedInstrument(instrument.id)
                            onSelected()
                        }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryScreen(
    repository: LibraryRepository,
    openSong: (String) -> Unit,
    openMissing: () -> Unit,
    openSettings: () -> Unit,
) {
    val books by repository.books.collectAsStateWithLifecycle(initialValue = emptyList())
    val selectedInstrument by repository.selectedInstrumentId.collectAsStateWithLifecycle(initialValue = null)
    var tab by remember { mutableIntStateOf(0) }
    var selectedBook by remember { mutableStateOf<BookEntity?>(null) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(books) {
        if (selectedBook == null && books.isNotEmpty()) selectedBook = books.first()
    }
    val songs by when (tab) {
        0 -> selectedBook?.let { repository.songsForBook(it.id) } ?: repository.allSongs()
        1 -> repository.allSongs()
        else -> repository.searchSongs(query)
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Library") },
                actions = {
                    TextButton(onClick = openMissing) { Text("Missing") }
                    TextButton(onClick = openSettings) { Text("Settings") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Books") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("All") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Search") })
            }
            if (tab == 0) BookPicker(books, selectedBook) { selectedBook = it }
            if (tab == 2) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    label = { Text("Song title") },
                    singleLine = true,
                )
            }
            LazyColumn {
                items(songs) { song ->
                    SongRow(repository, song, selectedInstrument, openSong)
                }
            }
        }
    }
}

@Composable
private fun BookPicker(books: List<BookEntity>, selected: BookEntity?, onSelect: (BookEntity) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.padding(12.dp)) {
        OutlinedButton(onClick = { expanded = true }) {
            Text(selected?.name ?: "Choose book")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            books.forEach { book ->
                DropdownMenuItem(
                    text = { Text(book.name) },
                    onClick = {
                        expanded = false
                        onSelect(book)
                    },
                )
            }
        }
    }
}

@Composable
private fun SongRow(
    repository: LibraryRepository,
    song: SongListItem,
    selectedInstrumentId: String?,
    openSong: (String) -> Unit,
) {
    val parts by repository.partsForSong(song.id).collectAsStateWithLifecycle(initialValue = emptyList())
    val selectedParts = parts.filter { it.instrumentId == selectedInstrumentId }
    val status = when {
        selectedInstrumentId == null -> "No instrument selected"
        selectedParts.isEmpty() -> "No part for selected instrument"
        selectedParts.any { it.isAvailable } -> "Available"
        else -> "Unavailable"
    }
    ListRow(
        title = listOfNotNull(song.bookNo?.toString(), song.title).joinToString("  "),
        subtitle = status + if (selectedParts.any { it.hasOverride }) " - Personal version" else "",
        onClick = { openSong(song.id) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SongScreen(
    repository: LibraryRepository,
    songId: String,
    goBack: () -> Unit,
    openPart: (String) -> Unit,
) {
    val song by repository.song(songId).collectAsStateWithLifecycle(initialValue = null)
    val parts by repository.partsForSong(songId).collectAsStateWithLifecycle(initialValue = emptyList())
    val selectedInstrumentId by repository.selectedInstrumentId.collectAsStateWithLifecycle(initialValue = null)
    val grouped = parts.groupBy { it.instrumentName }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(song?.title ?: "Song") },
                navigationIcon = { TextButton(onClick = goBack) { Text("Back") } },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding)) {
            val recommended = parts.filter { it.instrumentId == selectedInstrumentId }
            if (recommended.isNotEmpty()) {
                item { SectionTitle("Selected instrument") }
                items(recommended) { part -> PartRow(part, openPart) }
            }
            grouped.forEach { (instrument, itemsForInstrument) ->
                item { SectionTitle(instrument) }
                items(itemsForInstrument) { part -> PartRow(part, openPart) }
            }
        }
    }
}

@Composable
private fun PartRow(part: PartWithInstrument, openPart: (String) -> Unit) {
    val status = if (part.isAvailable) "Available" else "Unavailable"
    ListRow(
        title = "${part.instrumentName} - ${displayVoice(part.voice)}",
        subtitle = "$status${if (part.hasOverride) " - Personal version" else ""}",
        onClick = { if (part.isAvailable) openPart(part.id) },
        enabled = part.isAvailable,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MissingPartsScreen(
    repository: LibraryRepository,
    snackbar: SnackbarHostState,
    goBack: () -> Unit,
) {
    val selectedInstrumentId by repository.selectedInstrumentId.collectAsStateWithLifecycle(initialValue = null)
    val parts by repository.missingParts(selectedInstrumentId).collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching { repository.importMissingPdfs(uri) }
                    .onSuccess { snackbar.showSnackbar(importMessage(it)) }
                    .onFailure { snackbar.showSnackbar(it.message ?: "Import failed") }
            }
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Missing parts") },
                navigationIcon = { TextButton(onClick = goBack) { Text("Back") } },
                actions = {
                    TextButton(onClick = { launcher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }) {
                        Text("Import")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding)) {
            items(parts) { part ->
                ListRow(
                    title = "${part.instrumentName} - ${displayVoice(part.voice)}",
                    subtitle = part.pdfArchivePath,
                    onClick = {},
                    enabled = false,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(
    repository: LibraryRepository,
    snackbar: SnackbarHostState,
    goBack: () -> Unit,
) {
    val metadata by repository.metadata.collectAsStateWithLifecycle(initialValue = null)
    val instruments by repository.instruments.collectAsStateWithLifecycle(initialValue = emptyList())
    val selectedId by repository.selectedInstrumentId.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val importLibrary = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching { repository.importLibrary(uri) }
                .onSuccess { snackbar.showSnackbar(importMessage(it)) }
                .onFailure { snackbar.showSnackbar(it.message ?: "Import failed") }
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { TextButton(onClick = goBack) { Text("Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Library", style = MaterialTheme.typography.titleMedium)
            Text("Version ${metadata?.version ?: "-"} - ${metadata?.date ?: "-"}")
            Button(onClick = { importLibrary.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }) {
                Text("Import library ZIP")
            }
            HorizontalDivider()
            Text("Selected instrument", style = MaterialTheme.typography.titleMedium)
            instruments.forEach { instrument ->
                AssistChip(
                    onClick = { scope.launch { repository.setSelectedInstrument(instrument.id) } },
                    label = { Text(if (instrument.id == selectedId) "${instrument.name} selected" else instrument.name) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PdfViewerScreen(
    repository: LibraryRepository,
    partId: String,
    snackbar: SnackbarHostState,
    goBack: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    var resolvedPath by remember(partId) { mutableStateOf<String?>(null) }
    var officialPath by remember(partId) { mutableStateOf<String?>(null) }
    var title by remember(partId) { mutableStateOf("PDF") }
    var unavailable by remember(partId) { mutableStateOf(false) }
    var viewingOriginal by remember(partId) { mutableStateOf(false) }
    var page by remember(partId) { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    fun load(useOriginal: Boolean = false) {
        scope.launch {
            val resolved = repository.resolvePart(partId)
            if (resolved == null || !resolved.part.isAvailable) {
                unavailable = true
                return@launch
            }
            title = "${resolved.part.instrumentName} - ${displayVoice(resolved.part.voice)}"
            officialPath = resolved.officialPdf?.localPath
            val chosen = if (useOriginal) resolved.officialPdf else resolved.overridePdf ?: resolved.officialPdf
            resolvedPath = chosen?.localPath
            viewingOriginal = useOriginal
            unavailable = chosen == null
        }
    }
    LaunchedEffect(partId) { load() }
    DisposableEffect(Unit) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    val replaceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching { repository.replaceOverride(partId, uri) }
                .onSuccess {
                    snackbar.showSnackbar(it.message)
                    load()
                }
                .onFailure { snackbar.showSnackbar(it.message ?: "Could not save personal version") }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = { TextButton(onClick = goBack) { Text("Back") } },
                actions = {
                    TextButton(onClick = { replaceLauncher.launch(arrayOf("application/pdf")) }) { Text("Replace") }
                    if (officialPath != null && !viewingOriginal) {
                        TextButton(onClick = { load(useOriginal = true) }) { Text("Original") }
                    }
                    if (viewingOriginal) {
                        TextButton(onClick = { load(useOriginal = false) }) { Text("Mine") }
                    }
                    TextButton(onClick = {
                        scope.launch {
                            repository.removeOverride(partId)
                            load()
                        }
                    }) { Text("Remove") }
                },
            )
        },
    ) { padding ->
        when {
            unavailable -> UnavailablePart(Modifier.padding(padding))
            resolvedPath == null -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            else -> PdfPage(
                path = resolvedPath!!,
                page = page,
                setPage = { page = it },
                modifier = Modifier.padding(padding),
            )
        }
    }
}

@Composable
private fun PdfPage(path: String, page: Int, setPage: (Int) -> Unit, modifier: Modifier = Modifier) {
    var renderer by remember(path) { mutableStateOf<PdfPageRenderer?>(null) }
    var bitmap by remember(path, page) { mutableStateOf<android.graphics.Bitmap?>(null) }
    DisposableEffect(path) {
        val created = PdfPageRenderer(File(path))
        renderer = created
        onDispose { created.close() }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.roundToPx() }.coerceAtLeast(600)
        LaunchedEffect(renderer, page, widthPx) {
            bitmap = renderer?.render(page, widthPx)
        }
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            bitmap?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = "PDF page",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            } ?: Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = { setPage((page - 1).coerceAtLeast(0)) }, enabled = page > 0) {
                    Text("Previous")
                }
                Text("${page + 1} / ${renderer?.pageCount ?: "-"}")
                OutlinedButton(
                    onClick = { setPage((page + 1).coerceAtMost((renderer?.pageCount ?: 1) - 1)) },
                    enabled = page < ((renderer?.pageCount ?: 1) - 1),
                ) {
                    Text("Next")
                }
            }
        }
    }
}

@Composable
private fun UnavailablePart(modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Part unavailable", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text("This catalog entry exists, but its PDF is not installed locally yet.")
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(start = 16.dp, top = 18.dp, end = 16.dp, bottom = 6.dp),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun ListRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clickable(enabled = enabled, onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (enabled) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
        ),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.width(8.dp))
            Text("Open")
        }
    }
}

private fun importMessage(summary: ImportSummary): String =
    summary.message.ifBlank {
        "${summary.songs} song(s), ${summary.pdfsImported} PDF(s), ${summary.unavailableParts} missing"
    }
