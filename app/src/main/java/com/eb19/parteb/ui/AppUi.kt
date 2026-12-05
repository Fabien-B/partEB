package com.eb19.parteb.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.eb19.parteb.data.BookEntity
import com.eb19.parteb.data.ImportSummary
import com.eb19.parteb.data.InstrumentEntity
import com.eb19.parteb.data.LibraryRepository
import com.eb19.parteb.data.PartWithInstrument
import com.eb19.parteb.data.SessionConnectionState
import com.eb19.parteb.data.SessionRole
import com.eb19.parteb.data.SongListItem
import com.eb19.parteb.domain.displayVoice
import com.eb19.parteb.pdf.PdfPageRenderer
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private object Routes {
    const val Startup = "startup"
    const val Import = "import"
    const val Instrument = "instrument"
    const val Library = "library"
    const val Missing = "missing-parts"
    const val Session = "session"
    const val Settings = "settings"
    const val About = "about"
    const val Song = "song/{songId}"
    const val Viewer = "viewer/{partId}"

    fun song(songId: String) = "song/${Uri.encode(songId)}"
    fun viewer(partId: String) = "viewer/${Uri.encode(partId)}"
}

@Composable
fun PartEbApp(repository: LibraryRepository) {
    val nav = rememberNavController()
    val appScope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val importProgress by repository.importProgress.collectAsStateWithLifecycle(initialValue = null)
    val session by repository.session.collectAsStateWithLifecycle()
    val displayName by repository.displayName.collectAsStateWithLifecycle(initialValue = "Musicien")
    val selectedInstrumentId by repository.selectedInstrumentId.collectAsStateWithLifecycle(initialValue = null)
    var libraryTab by rememberSaveable { mutableIntStateOf(0) }
    var librarySelectedBookId by rememberSaveable { mutableStateOf<String?>(null) }
    var librarySearchQuery by rememberSaveable { mutableStateOf("") }
    var libraryBookScrollOffset by rememberSaveable { mutableIntStateOf(0) }
    var lastAutoOpenedSessionSongId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(session, displayName, selectedInstrumentId) {
        repository.syncLocalSessionParticipant(displayName, selectedInstrumentId)
    }
    fun openSong(songId: String) {
        repository.setLocalSong(songId)
        nav.navigate(Routes.song(songId))
    }
    fun openPart(partId: String) {
        nav.navigate(Routes.viewer(partId)) {
            if (nav.currentBackStackEntry?.destination?.route == Routes.Viewer) {
                popUpTo(Routes.Viewer) { inclusive = true }
            }
        }
    }
    fun openDefaultPartOrSong(songId: String) {
        val instrumentId = selectedInstrumentId
        appScope.launch {
            val partId = repository.defaultPartForSong(songId, instrumentId)
            if (partId != null) {
                openPart(partId)
            } else {
                repository.setLocalSong(songId)
                nav.navigate(Routes.song(songId))
            }
        }
    }
    fun syncToSessionSong() {
        val songId = repository.returnToSessionSong() ?: return
        openDefaultPartOrSong(songId)
    }
    fun openChangedSessionSong(songId: String) {
        if (lastAutoOpenedSessionSongId == songId) return
        lastAutoOpenedSessionSongId = songId
        openDefaultPartOrSong(songId)
    }
    LaunchedEffect(repository) {
        repository.remoteOpenSong.collect { songId ->
            openChangedSessionSong(songId)
        }
    }
    LaunchedEffect(session?.currentSongId) {
        session?.currentSongId?.let { openChangedSessionSong(it) }
    }
    Scaffold(
        snackbarHost = {
            SnackbarHost(
                hostState = snackbar,
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp),
            )
        },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        Box(Modifier.padding(padding)) {
            NavHost(
                navController = nav,
                startDestination = Routes.Startup,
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
                    ProfileSetupScreen(repository) {
                        nav.navigate(Routes.Library) {
                            popUpTo(Routes.Instrument) { inclusive = true }
                        }
                    }
                }
                composable(Routes.Library) {
                    LibraryScreen(
                        repository = repository,
                        tab = libraryTab,
                        onTabChange = { libraryTab = it },
                        selectedBookId = librarySelectedBookId,
                        onSelectedBookIdChange = { librarySelectedBookId = it },
                        query = librarySearchQuery,
                        onQueryChange = { librarySearchQuery = it },
                        bookScrollOffset = libraryBookScrollOffset,
                        onBookScrollOffsetChange = { libraryBookScrollOffset = it },
                        openSongDetail = ::openSong,
                        openPart = ::openPart,
                        openMissing = { nav.navigate(Routes.Missing) },
                        syncToSessionSong = ::syncToSessionSong,
                        snackbar = snackbar,
                        openSettings = { nav.navigate(Routes.Settings) },
                        openAbout = { nav.navigate(Routes.About) },
                    )
                }
                composable(Routes.Session) {
                    SessionScreen(
                        repository = repository,
                        goBack = { nav.popBackStack() },
                    )
                }
                composable(
                    Routes.Song,
                    arguments = listOf(navArgument("songId") { type = NavType.StringType }),
                ) { entry ->
                    SongScreen(
                        repository = repository,
                        songId = Uri.decode(entry.arguments?.getString("songId").orEmpty()),
                        goBack = { nav.popBackStack() },
                        syncToSessionSong = ::syncToSessionSong,
                        openPart = ::openPart,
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
                        syncToSessionSong = ::syncToSessionSong,
                        openPart = ::openPart,
                    )
                }
                composable(Routes.Missing) {
                    MissingPartsScreen(repository, snackbar) { nav.popBackStack() }
                }
                composable(Routes.Settings) {
                    SettingsScreen(repository, snackbar) { nav.popBackStack() }
                }
                composable(Routes.About) {
                    AboutScreen { nav.popBackStack() }
                }
            }
            importProgress?.let {
                ImportProgressOverlay(
                    label = it.label,
                    fraction = it.fraction,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
        }
    }
}

@Composable
private fun StartupRoute(repository: LibraryRepository, route: (String) -> Unit) {
    val loadingInstrument = "__loading__"
    val songCount by repository.songCount.collectAsStateWithLifecycle(initialValue = -1)
    val selectedInstrument by repository.selectedInstrumentId.collectAsStateWithLifecycle(initialValue = loadingInstrument)
    LaunchedEffect(songCount, selectedInstrument) {
        if (songCount < 0 || selectedInstrument == loadingInstrument) return@LaunchedEffect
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

@Composable
private fun ImportProgressOverlay(label: String, fraction: Float?, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(12.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            if (fraction == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(
                    progress = { fraction.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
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
                    .onFailure { snackbar.showSnackbar(it.message ?: "Échec de l’import") }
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
            Text("Importer la bibliothèque", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text("Choisissez un ZIP contenant manifest.json et pdfs/*.pdf.")
            Spacer(Modifier.height(24.dp))
            Button(
                enabled = !busy,
                onClick = { launcher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
            ) {
                Text(if (busy) "Import en cours..." else "Choisir un ZIP")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileSetupScreen(repository: LibraryRepository, onComplete: () -> Unit) {
    val instruments by repository.instruments.collectAsStateWithLifecycle(initialValue = emptyList())
    val displayName by repository.displayName.collectAsStateWithLifecycle(initialValue = "Musicien")
    val selectedInstrumentId by repository.selectedInstrumentId.collectAsStateWithLifecycle(initialValue = null)
    var name by rememberSaveable(displayName) { mutableStateOf(displayName) }
    var instrumentId by rememberSaveable(selectedInstrumentId) { mutableStateOf(selectedInstrumentId) }
    val scope = rememberCoroutineScope()
    Scaffold(topBar = { TopAppBar(title = { Text("Profil musicien") }) }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Nom du musicien",
                modifier = Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                label = { Text("Nom affiché") },
                singleLine = true,
            )
            Text(
                "Instrument",
                modifier = Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            instruments.forEach { instrument ->
                val selected = instrument.id == instrumentId
                ListRow(
                    title = instrument.name,
                    subtitle = "Utiliser cette partie par défaut",
                    selected = selected,
                    onClick = { instrumentId = instrument.id },
                    trailing = {
                        if (selected) {
                            Icon(Icons.Filled.Check, contentDescription = null)
                        }
                    },
                )
            }
            Button(
                enabled = name.isNotBlank() && instrumentId != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                onClick = {
                    val selectedId = instrumentId ?: return@Button
                    scope.launch {
                        repository.setDisplayName(name)
                        repository.setSelectedInstrument(selectedId)
                        onComplete()
                    }
                },
            ) {
                Text("Continuer")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryScreen(
    repository: LibraryRepository,
    tab: Int,
    onTabChange: (Int) -> Unit,
    selectedBookId: String?,
    onSelectedBookIdChange: (String?) -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    bookScrollOffset: Int,
    onBookScrollOffsetChange: (Int) -> Unit,
    openSongDetail: (String) -> Unit,
    openPart: (String) -> Unit,
    openMissing: () -> Unit,
    syncToSessionSong: () -> Unit,
    snackbar: SnackbarHostState,
    openSettings: () -> Unit,
    openAbout: () -> Unit,
) {
    val books by repository.books.collectAsStateWithLifecycle(initialValue = emptyList())
    val session by repository.session.collectAsStateWithLifecycle()
    val metadata by repository.metadata.collectAsStateWithLifecycle(initialValue = null)
    val localSongId by repository.localSongId.collectAsStateWithLifecycle()
    val allSongs by repository.allSongs().collectAsStateWithLifecycle(initialValue = emptyList())
    val selectedInstrument by repository.selectedInstrumentId.collectAsStateWithLifecycle(initialValue = null)
    val bookScrollState = remember { ScrollState(bookScrollOffset) }
    var bookScrollRestored by remember { mutableStateOf(bookScrollOffset == 0) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val appIcon = remember(context) {
        context.packageManager
            .getApplicationIcon(context.applicationInfo)
            .toBitmap(width = 96, height = 96, config = Bitmap.Config.ARGB_8888)
            .asImageBitmap()
    }
    val selectedBook = books.firstOrNull { it.id == selectedBookId }
    var viewOriginalBook by rememberSaveable(selectedBookId) { mutableStateOf(false) }
    var createBookOpen by remember { mutableStateOf(false) }
    var addSongOpen by remember { mutableStateOf(false) }
    var confirmProtectedAdd by remember { mutableStateOf(false) }
    var confirmRevertBook by remember { mutableStateOf(false) }
    var confirmRemoveBook by remember { mutableStateOf(false) }
    var bookFabMenuOpen by remember { mutableStateOf(false) }
    var bookEditMode by rememberSaveable(selectedBookId) { mutableStateOf(false) }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var catalogUpgradeSource by remember { mutableStateOf<com.eb19.parteb.data.SessionParticipant?>(null) }
    fun requestEditBook() {
        if (selectedBook?.isProtected == true) {
            confirmProtectedAdd = true
        } else {
            bookEditMode = true
        }
    }
    LaunchedEffect(books) {
        if (books.isEmpty()) return@LaunchedEffect
        if (selectedBookId == null) onSelectedBookIdChange(books.first().id)
        if (selectedBookId != null && books.none { it.id == selectedBookId }) onSelectedBookIdChange(books.first().id)
    }
    LaunchedEffect(bookScrollState, bookScrollRestored) {
        snapshotFlow { bookScrollState.value }.collect {
            if (bookScrollRestored) onBookScrollOffsetChange(it)
        }
    }
    LaunchedEffect(books.size, bookScrollState.maxValue, bookScrollOffset) {
        if (books.isEmpty()) return@LaunchedEffect
        val maxOffset = bookScrollState.maxValue
        if (bookScrollOffset == 0 || maxOffset > 0) {
            bookScrollState.scrollTo(bookScrollOffset.coerceIn(0, maxOffset))
            bookScrollRestored = true
        }
    }
    val songs by when (tab) {
        0 -> selectedBook?.let {
            if (viewOriginalBook && it.isProtected) {
                repository.originalSongsForBook(it.id)
            } else {
                repository.songsForBook(it.id)
            }
        } ?: repository.allSongs()
        else -> if (query.isBlank()) repository.allSongs() else repository.searchSongs(query)
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val editedBookSongs by selectedBook?.let { repository.songsForBook(it.id) }
        ?.collectAsStateWithLifecycle(initialValue = emptyList())
        ?: remember { mutableStateOf(emptyList()) }
    val originalBookSongs by selectedBook?.takeIf { it.isProtected }?.let { repository.originalSongsForBook(it.id) }
        ?.collectAsStateWithLifecycle(initialValue = emptyList())
        ?: remember { mutableStateOf(emptyList()) }
    val bookHasChanges = selectedBook?.isProtected == true &&
        editedBookSongs.map { it.id } != originalBookSongs.map { it.id }
    val showingOriginalBook = selectedBook?.isProtected == true && (viewOriginalBook || !bookHasChanges)
    LaunchedEffect(bookHasChanges, viewOriginalBook) {
        if (viewOriginalBook && !bookHasChanges) {
            viewOriginalBook = false
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(5_000)
        }
    }
    LaunchedEffect(repository) {
        repository.catalogUpgradeEvents.collect { event ->
            when (event) {
                is com.eb19.parteb.data.CatalogUpgradeEvent.Imported -> {
                    snackbar.showSnackbar(importMessage(event.summary))
                }
                is com.eb19.parteb.data.CatalogUpgradeEvent.Failed -> {
                    snackbar.showSnackbar(event.message)
                }
            }
        }
    }
    catalogUpgradeSource?.let { participant ->
        AlertDialog(
            onDismissRequest = { catalogUpgradeSource = null },
            title = { Text("Mettre a jour le catalogue") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Source: ${participant.displayName}")
                    Text("Version locale: ${formatCatalogVersion(metadata?.version, metadata?.date)}")
                    Text("Version distante: ${formatCatalogVersion(participant.catalogVersion, participant.catalogDate)}")
                    Text("Les PDF deja installes resteront utilisables. Les parties modifiees seront marquees a synchroniser.")
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        repository.requestCatalogUpgrade(participant.id)
                        catalogUpgradeSource = null
                        scope.launch { snackbar.showSnackbar("Catalogue demande a ${participant.displayName}") }
                    },
                ) {
                    Text("Mettre a jour")
                }
            },
            dismissButton = {
                TextButton(onClick = { catalogUpgradeSource = null }) { Text("Annuler") }
            },
        )
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        bitmap = appIcon,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp),
                        contentScale = ContentScale.Crop,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "PartEB",
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                NavigationDrawerItem(
                    label = { Text("Parties manquantes") },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        openMissing()
                    },
                )
                NavigationDrawerItem(
                    label = { Text("Réglages") },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        openSettings()
                    },
                )
                NavigationDrawerItem(
                    label = { Text("À propos") },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        openAbout()
                    },
                )
                Spacer(Modifier.weight(1f))
                session?.let { activeSession ->
                    HorizontalDivider()
                    Text(
                        "Utilisateurs connectés",
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (activeSession.role == SessionRole.Master) {
                        OutlinedButton(
                            onClick = { repository.resetPlayedSongs() },
                            enabled = activeSession.playedSongIds.isNotEmpty(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 28.dp, vertical = 8.dp),
                        ) {
                            Text("Réinitialiser les morceaux joués")
                        }
                    }
                    val sortedParticipants = activeSession.participants.sortedWith(
                        compareBy<com.eb19.parteb.data.SessionParticipant> { it.id != activeSession.localUserId }
                            .thenByDescending { lastSeenSortBucket(it.lastSeenMs) }
                            .thenBy { it.displayName.lowercase() }
                            .thenBy { it.id },
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp),
                    ) {
                        items(sortedParticipants, key = { it.id }) { participant ->
                            val isMe = participant.id == activeSession.localUserId
                            val hasSessionSong = activeSession.currentSongId != null
                            val receivedSessionSong = hasSessionSong && participant.localSongId == activeSession.currentSongId
                            val unseenMs = (nowMs - participant.lastSeenMs).coerceAtLeast(0L)
                            val veryStale = unseenMs > 60_000
                            val textDecoration = if (veryStale) TextDecoration.LineThrough else TextDecoration.None
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 28.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        if (isMe) "${participant.displayName} (moi)" else participant.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        textDecoration = textDecoration,
                                    )
                                    Text(
                                        listOfNotNull(
                                            if (participant.isMaster) "Chef" else "Musicien",
                                            participant.catalogVersion?.let { "catalogue ${formatCatalogVersion(it, participant.catalogDate)}" },
                                            "vu il y a ${formatElapsed(unseenMs)}",
                                        ).joinToString(" - "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textDecoration = textDecoration,
                                    )
                                }
                                if (receivedSessionSong) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = "Morceau de session reçu",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                if (!isMe && participant.isMaster && participant.catalogVersion != null) {
                                    IconButton(onClick = { catalogUpgradeSource = participant }) {
                                        Icon(Icons.Filled.FileDownload, contentDescription = "Mettre a jour depuis cet utilisateur")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
    ) {
        Scaffold(
            floatingActionButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
                    if (session?.currentSongId != null) {
                        SessionSongFab(
                            currentSongId = session?.currentSongId,
                            viewedSongId = localSongId,
                            canReturnWhenCurrent = true,
                            showCheckWhenCurrent = false,
                            onReturnToSessionSong = syncToSessionSong,
                        )
                    }
                    if (tab == 0 && selectedBook != null && !viewOriginalBook && bookEditMode) {
                        FloatingActionButton(onClick = { bookEditMode = false }) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "Valider les modifications",
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Column(Modifier.padding(padding)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Card(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .size(40.dp)
                            .clickable { scope.launch { drawerState.open() } },
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Image(
                                bitmap = appIcon,
                                contentDescription = "Menu",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                        }
                    }
                    TabRow(
                        selectedTabIndex = tab,
                        modifier = Modifier.weight(1f),
                    ) {
                        Tab(selected = tab == 0, onClick = { onTabChange(0) }, text = { Text("Carnets") })
                        Tab(selected = tab == 1, onClick = { onTabChange(1) }, text = { Text("Morceaux") })
                    }
                }
                if (tab == 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BookPicker(
                            books = books,
                            selectedBook = selectedBook,
                            scrollState = bookScrollState,
                            modifier = Modifier.weight(1f),
                            onSelect = {
                                viewOriginalBook = false
                                onSelectedBookIdChange(it.id)
                            },
                        )
                        if (selectedBook != null) {
                            Box {
                                IconButton(onClick = { bookFabMenuOpen = true }) {
                                    Icon(Icons.Filled.MoreVert, contentDescription = "Actions du carnet")
                                }
                                DropdownMenu(
                                    expanded = bookFabMenuOpen,
                                    onDismissRequest = { bookFabMenuOpen = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Créer un carnet") },
                                        leadingIcon = {
                                            Icon(Icons.AutoMirrored.Filled.LibraryBooks, contentDescription = null)
                                        },
                                        onClick = {
                                            bookFabMenuOpen = false
                                            createBookOpen = true
                                        },
                                    )
                                    if (!viewOriginalBook && !bookEditMode) {
                                        DropdownMenuItem(
                                            text = { Text("Modifier le carnet") },
                                            leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                                            onClick = {
                                                bookFabMenuOpen = false
                                                requestEditBook()
                                            },
                                        )
                                    }
                                    if (selectedBook.isProtected) {
                                        DropdownMenuItem(
                                            text = { Text(if (viewOriginalBook) "Voir la version modifiée" else "Voir l’original") },
                                            leadingIcon = { Icon(Icons.Filled.Restore, contentDescription = null) },
                                            enabled = bookHasChanges,
                                            onClick = {
                                                bookFabMenuOpen = false
                                                viewOriginalBook = !viewOriginalBook
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Rétablir") },
                                            leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                                            enabled = !viewOriginalBook && bookHasChanges,
                                            onClick = {
                                                bookFabMenuOpen = false
                                                confirmRevertBook = true
                                            },
                                        )
                                    }
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Supprimer le carnet") },
                                        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                                        onClick = {
                                            bookFabMenuOpen = false
                                            confirmRemoveBook = true
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                if (tab == 1) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        label = { Text("Titre du morceau") },
                        singleLine = true,
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { onQueryChange("") }) {
                                    Icon(Icons.Filled.Clear, contentDescription = "Effacer la recherche")
                                }
                            }
                        },
                    )
                }
                if (tab == 0 && bookEditMode && selectedBook != null && !viewOriginalBook) {
                    Column(Modifier.fillMaxSize()) {
                        Button(
                            onClick = { addSongOpen = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Ajouter des morceaux")
                        }
                        LazyColumn(Modifier.fillMaxSize()) {
                            itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
                                EditableSongRow(
                                    song = song,
                                    title = songBookTitle(song, includeOriginalBook = !showingOriginalBook),
                                    isSessionSong = song.id == session?.currentSongId,
                                    canMoveUp = index > 0,
                                    canMoveDown = index < songs.lastIndex,
                                    onRemove = {
                                        scope.launch {
                                            repository.removeSongFromBook(selectedBook.id, song.id)
                                        }
                                    },
                                    onMoveUp = {
                                        scope.launch {
                                            repository.moveBookSong(selectedBook.id, song.id, -1)
                                        }
                                    },
                                    onMoveDown = {
                                        scope.launch {
                                            repository.moveBookSong(selectedBook.id, song.id, 1)
                                        }
                                    },
                                )
                            }
                        }
                    }
                } else {
                    val currentSessionSongId = session?.currentSongId
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 300.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(songs) { song ->
                            val isPlayed = song.id in (session?.playedSongIds ?: emptySet())
                            SongRow(
                                repository = repository,
                                song = song,
                                title = if (tab == 0) {
                                    songBookTitle(song, includeOriginalBook = !showingOriginalBook)
                                } else {
                                    songListTitle(song)
                                },
                                selectedInstrumentId = selectedInstrument,
                                openSongDetail = openSongDetail,
                                openPart = openPart,
                                isSessionSong = song.id == currentSessionSongId,
                                isPlayed = isPlayed,
                            )
                        }
                    }
                }
            }
        }
    }
    if (createBookOpen) {
        CreateBookDialog(
            onDismiss = { createBookOpen = false },
            onCreate = { name ->
                scope.launch {
                    val id = repository.createBook(name)
                    createBookOpen = false
                    onSelectedBookIdChange(id)
                    onTabChange(0)
                }
            },
        )
    }
    if (addSongOpen && selectedBook != null) {
        AddSongToBookDialog(
            songs = allSongs,
            excludedSongIds = songs.map { it.id }.toSet(),
            onDismiss = { addSongOpen = false },
            onAdd = { songIds ->
                scope.launch {
                    repository.addSongsToBook(selectedBook.id, songIds)
                    addSongOpen = false
                    viewOriginalBook = false
                    bookEditMode = true
                }
            },
        )
    }
    if (confirmProtectedAdd && selectedBook != null) {
        ConfirmDialog(
            title = "Modifier un carnet protégé ?",
            text = "Ce carnet vient d’un ZIP importé. Vos modifications seront conservées séparément et vous pourrez revenir à l’original plus tard.",
            confirmText = "Modifier",
            onDismiss = { confirmProtectedAdd = false },
            onConfirm = {
                confirmProtectedAdd = false
                viewOriginalBook = false
                bookEditMode = true
            },
        )
    }
    if (confirmRevertBook && selectedBook != null) {
        ConfirmDialog(
            title = "Rétablir le carnet ?",
            text = "Cela remplacera vos modifications de ${selectedBook.name} par la liste de morceaux importée à l’origine.",
            confirmText = "Rétablir",
            onDismiss = { confirmRevertBook = false },
            onConfirm = {
                scope.launch {
                    repository.revertBookToOriginal(selectedBook.id)
                    confirmRevertBook = false
                    viewOriginalBook = false
                }
            },
        )
    }
    if (confirmRemoveBook && selectedBook != null) {
        ConfirmDialog(
            title = "Supprimer le carnet ?",
            text = "Cela supprimera ${selectedBook.name} de votre bibliothèque. Les morceaux et les parties resteront installés.",
            confirmText = "Supprimer",
            onDismiss = { confirmRemoveBook = false },
            onConfirm = {
                scope.launch {
                    repository.deleteBook(selectedBook.id)
                    confirmRemoveBook = false
                    viewOriginalBook = false
                    onSelectedBookIdChange(null)
                }
            },
        )
    }
}

@Composable
private fun BookPicker(
    books: List<BookEntity>,
    selectedBook: BookEntity?,
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
    onSelect: (BookEntity) -> Unit,
) {
    val originalBooks = books.filter { it.isProtected }
    val customBooks = books.filterNot { it.isProtected }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        originalBooks.forEach { book ->
            FilterChip(
                selected = book.id == selectedBook?.id,
                onClick = { onSelect(book) },
                label = { Text(book.name) },
            )
        }
        if (originalBooks.isNotEmpty() && customBooks.isNotEmpty()) {
            Text(
                text = "|",
                modifier = Modifier.align(Alignment.CenterVertically),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        customBooks.forEach { book ->
            FilterChip(
                selected = book.id == selectedBook?.id,
                onClick = { onSelect(book) },
                label = { Text(book.name) },
            )
        }
    }
}

@Composable
private fun CreateBookDialog(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Créer un carnet") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nom du carnet") },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onCreate(name) },
            ) {
                Text("Créer")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annuler") }
        },
    )
}

@Composable
private fun AddSongToBookDialog(
    songs: List<SongListItem>,
    excludedSongIds: Set<String>,
    onDismiss: () -> Unit,
    onAdd: (List<String>) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedSongIds by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val visibleSongs = remember(songs, excludedSongIds, query) {
        val availableSongs = songs.filterNot { it.id in excludedSongIds }
        if (query.isBlank()) {
            availableSongs
        } else {
            availableSongs.filter { it.title.contains(query, ignoreCase = true) }
        }
    }
    fun setSongChecked(songId: String, checked: Boolean) {
        selectedSongIds = if (checked) {
            (selectedSongIds + songId).distinct()
        } else {
            selectedSongIds - songId
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ajouter des morceaux") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Titre du morceau") },
                    singleLine = true,
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Filled.Clear, contentDescription = "Effacer la recherche")
                            }
                        }
                    },
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(visibleSongs) { song ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedSongIds = if (song.id in selectedSongIds) {
                                        selectedSongIds - song.id
                                    } else {
                                        selectedSongIds + song.id
                                    }
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = song.id in selectedSongIds,
                                onCheckedChange = { checked -> setSongChecked(song.id, checked) },
                            )
                            Text(
                                text = song.title,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selectedSongIds.isNotEmpty(),
                onClick = { onAdd(selectedSongIds) },
            ) {
                Text("Ajouter")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annuler") }
        },
    )
}

@Composable
private fun ConfirmDialog(
    title: String,
    text: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirmText) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annuler") }
        },
    )
}

@Composable
private fun SessionSongFab(
    currentSongId: String?,
    viewedSongId: String?,
    onReturnToSessionSong: () -> Unit,
    modifier: Modifier = Modifier,
    canReturnWhenCurrent: Boolean = false,
    showCheckWhenCurrent: Boolean = true,
) {
    if (currentSongId == null || viewedSongId == null) return
    val isCurrentSong = currentSongId == viewedSongId
    if (isCurrentSong && !canReturnWhenCurrent) {
        Surface(
            modifier = modifier.size(56.dp),
            shape = FloatingActionButtonDefaults.shape,
            color = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            shadowElevation = 6.dp,
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Check, contentDescription = "Morceau de session affiché")
            }
        }
        return
    }
    if (canReturnWhenCurrent && !showCheckWhenCurrent) {
        FloatingActionButton(
            onClick = onReturnToSessionSong,
            modifier = modifier,
        ) {
            Icon(
                imageVector = Icons.Filled.Sync,
                contentDescription = "Synchroniser avec le morceau de session",
            )
        }
        return
    }
    FloatingActionButton(
        onClick = onReturnToSessionSong,
        modifier = modifier,
        containerColor = if (isCurrentSong) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
        contentColor = if (isCurrentSong) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Icon(
            imageVector = if (isCurrentSong && showCheckWhenCurrent) Icons.Filled.Check else Icons.Filled.Sync,
            contentDescription = if (isCurrentSong) "Ouvrir la partie du morceau de session" else "Synchroniser avec le morceau de session",
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionScreen(
    repository: LibraryRepository,
    goBack: () -> Unit,
) {
    val session by repository.session.collectAsStateWithLifecycle()
    val songs by repository.allSongs().collectAsStateWithLifecycle(initialValue = emptyList())
    val instruments by repository.instruments.collectAsStateWithLifecycle(initialValue = emptyList())
    var password by rememberSaveable { mutableStateOf("") }
    var passwordError by rememberSaveable { mutableStateOf(false) }
    var nameDialogOpen by remember { mutableStateOf(false) }
    var passwordDialogOpen by remember { mutableStateOf(false) }
    val currentSongTitle = songTitle(songs, session?.currentSongId)
    val activeSession = session

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Session") },
                navigationIcon = {
                    IconButton(onClick = goBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                    }
                },
            )
        },
    ) { padding ->
        if (activeSession == null) {
            Box(
                Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text("Non connecté à une session")
            }
        } else {
            LazyColumn(
                modifier = Modifier.padding(padding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                activeSession.name,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            if (activeSession.role == SessionRole.Master) {
                                IconButton(onClick = { nameDialogOpen = true }) {
                                    Icon(Icons.Filled.Edit, contentDescription = "Modifier le nom de la session")
                                }
                            }
                        }
                        Text("Rôle : ${if (activeSession.role == SessionRole.Master) "Chef" else "Musicien"}")
                        Text(
                            "Connexion : ${when (activeSession.connection) {
                                SessionConnectionState.Coordinator -> "Connecté comme coordinateur"
                                SessionConnectionState.Connected -> "Connecté"
                                SessionConnectionState.Reconnecting -> "Reconnexion"
                                SessionConnectionState.Offline -> "Hors ligne"
                                SessionConnectionState.Ended -> "Terminée"
                            }}",
                        )
                        Text("Morceau de session : ${currentSongTitle ?: "-"}")
                        val isLive = activeSession.connection == SessionConnectionState.Connected ||
                            activeSession.connection == SessionConnectionState.Coordinator
                        if (activeSession.role == SessionRole.Master) {
                            OutlinedButton(
                                onClick = { passwordDialogOpen = true },
                                enabled = isLive,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Changer le mot de passe chef")
                            }
                            OutlinedButton(
                                onClick = { repository.resetPlayedSongs() },
                                enabled = isLive && activeSession.playedSongIds.isNotEmpty(),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Réinitialiser les morceaux joués")
                            }
                            OutlinedButton(
                                onClick = {
                                    repository.endSession()
                                    goBack()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Terminer la session")
                            }
                        } else {
                            PasswordField(
                                value = password,
                                onValueChange = {
                                    password = it
                                    passwordError = false
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Mot de passe chef") },
                                isError = passwordError,
                            )
                            Button(
                                enabled = password.isNotBlank() && isLive,
                                onClick = {
                                    passwordError = !repository.becomeMaster(password)
                                    if (!passwordError) password = ""
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Devenir chef")
                            }
                            if (passwordError) {
                                Text("Mot de passe incorrect", color = MaterialTheme.colorScheme.error)
                            }
                        }
                        if (activeSession.role != SessionRole.Master) {
                            OutlinedButton(
                                onClick = {
                                    repository.leaveSession()
                                    goBack()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Quitter la session")
                            }
                        }
                    }
                }
                item { SectionTitle("Utilisateurs connectés") }
                items(activeSession.participants) { participant ->
                    val status = when {
                        activeSession.currentSongId == null -> "Aucun morceau de session"
                        participant.localSongId == activeSession.currentSongId -> "Synchronisé"
                        else -> "Non synchronisé"
                    }
                    ListRow(
                        title = "${participant.displayName}${if (participant.isMaster) " - Master" else ""}",
                        subtitle = listOf(
                            instrumentName(instruments, participant.instrumentId) ?: "Aucun instrument",
                            songTitle(songs, participant.localSongId) ?: "Aucun morceau local",
                            status,
                        ).joinToString(" - "),
                        onClick = {},
                        enabled = false,
                    )
                }
            }
        }
    }
    if (nameDialogOpen && activeSession != null) {
        EditSessionNameDialog(
            initialName = activeSession.name,
            onDismiss = { nameDialogOpen = false },
            onSave = {
                repository.setSessionName(it)
                nameDialogOpen = false
            },
        )
    }
    if (passwordDialogOpen) {
        ChangeSessionPasswordDialog(
            onDismiss = { passwordDialogOpen = false },
            onSave = {
                repository.setSessionPassword(it)
                passwordDialogOpen = false
            },
        )
    }
}

@Composable
private fun EditSessionNameDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var name by rememberSaveable(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nom de la session") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nom de la session") },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onSave(name) },
            ) {
                Text("Enregistrer")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annuler") }
        },
    )
}

@Composable
private fun ChangeSessionPasswordDialog(
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var password by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Mot de passe chef") },
        text = {
            PasswordField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Nouveau mot de passe") },
            )
        },
        confirmButton = {
            TextButton(
                enabled = password.isNotBlank(),
                onClick = { onSave(password) },
            ) {
                Text("Enregistrer")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annuler") }
        },
    )
}

@Composable
private fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
) {
    var visible by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = label,
        singleLine = true,
        isError = isError,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    imageVector = if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = if (visible) "Hide password" else "Show password",
                )
            }
        },
    )
}

@Composable
private fun SongRow(
    repository: LibraryRepository,
    song: SongListItem,
    title: String,
    selectedInstrumentId: String?,
    openSongDetail: (String) -> Unit,
    openPart: (String) -> Unit,
    isSessionSong: Boolean = false,
    isPlayed: Boolean = false,
) {
    val parts by repository.partsForSong(song.id).collectAsStateWithLifecycle(initialValue = emptyList())
    val selectedParts = parts.filter { it.instrumentId == selectedInstrumentId }
    val defaultPart = selectedParts.firstOrNull { it.isAvailable && !it.isOutdated }
        ?: selectedParts.firstOrNull { it.isAvailable }
    val status = when {
        selectedInstrumentId == null -> "No instrument selected"
        selectedParts.isEmpty() -> "No part for selected instrument"
        selectedParts.any { it.isAvailable && it.isOutdated } -> "A synchroniser"
        selectedParts.any { it.isAvailable } -> null
        else -> "Indisponible"
    }
    val subtitle = listOfNotNull(
        status,
        if (selectedParts.any { it.hasOverride }) "Version personnelle" else null,
    ).joinToString(" - ")
    ListRow(
        title = title,
        subtitle = subtitle,
        selected = isSessionSong,
        onClick = {
            if (defaultPart != null) openPart(defaultPart.id) else openSongDetail(song.id)
        },
        trailing = {
            if (isPlayed) {
                Icon(Icons.Filled.Check, contentDescription = "Joué")
            }
        },
    )
}

@Composable
private fun EditableSongRow(
    song: SongListItem,
    title: String,
    isSessionSong: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onRemove: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSessionSong) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            contentColor = if (isSessionSong) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        ),
        border = CardDefaults.outlinedCardBorder(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 8.dp, end = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            IconButton(enabled = canMoveUp, onClick = onMoveUp) {
                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Monter")
            }
            IconButton(enabled = canMoveDown, onClick = onMoveDown) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Descendre")
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Filled.Delete, contentDescription = "Retirer le morceau")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SongScreen(
    repository: LibraryRepository,
    songId: String,
    goBack: () -> Unit,
    syncToSessionSong: () -> Unit,
    openPart: (String) -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val session by repository.session.collectAsStateWithLifecycle()
    val song by repository.song(songId).collectAsStateWithLifecycle(initialValue = null)
    val parts by repository.partsForSong(songId).collectAsStateWithLifecycle(initialValue = emptyList())
    val selectedInstrumentId by repository.selectedInstrumentId.collectAsStateWithLifecycle(initialValue = null)
    val grouped = parts.groupBy { it.instrumentName }
    LaunchedEffect(songId) {
        repository.setLocalSong(songId)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(song?.title ?: "Morceau") },
                navigationIcon = { TextButton(onClick = goBack) { Text("Retour") } },
                actions = {
                    TextButton(
                        enabled = song != null,
                        onClick = { song?.let { reportSongIssue(context, it.title) } },
                    ) {
                        Text("Signaler")
                    }
                },
            )
        },
        floatingActionButton = {
            SessionSongFab(
                currentSongId = session?.currentSongId,
                viewedSongId = songId,
                onReturnToSessionSong = syncToSessionSong,
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding)) {
            val recommended = parts.filter { it.instrumentId == selectedInstrumentId }
            if (recommended.isNotEmpty()) {
                item { SectionTitle("Instrument sélectionné") }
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
private fun PartRow(
    part: PartWithInstrument,
    openPart: (String) -> Unit,
    selected: Boolean = false,
) {
    val subtitle = listOfNotNull(
        if (part.isAvailable) null else "Indisponible",
        if (part.isOutdated) "A synchroniser" else null,
        if (part.hasOverride) "Version personnelle" else null,
    ).joinToString(" - ")
    ListRow(
        title = "${part.instrumentName} - ${displayVoice(part.voice)}",
        subtitle = subtitle,
        onClick = { if (part.isAvailable) openPart(part.id) },
        enabled = part.isAvailable,
        selected = selected,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MissingPartsScreen(
    repository: LibraryRepository,
    snackbar: SnackbarHostState,
    goBack: () -> Unit,
) {
    val selectedInstrumentId by repository.selectedInstrumentId.collectAsStateWithLifecycle(initialValue = null)
    val instruments by repository.instruments.collectAsStateWithLifecycle(initialValue = emptyList())
    var filterInstrumentId by remember(selectedInstrumentId) { mutableStateOf(selectedInstrumentId) }
    var filterDialogOpen by remember { mutableStateOf(false) }
    val selectedFilterInstrument = instruments.firstOrNull { it.id == filterInstrumentId }
    val parts by repository.missingParts(filterInstrumentId).collectAsStateWithLifecycle(initialValue = emptyList())
    val activeSession by repository.session.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    fun requestMissingPdf(part: PartWithInstrument) {
        repository.requestMissingPdf(part)
        scope.launch { snackbar.showSnackbar("PDF demandé") }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching { repository.importMissingPdfs(uri) }
                    .onSuccess { snackbar.showSnackbar(importMessage(it)) }
                    .onFailure { snackbar.showSnackbar(it.message ?: "Échec de l’import") }
            }
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Parties a synchroniser") },
                navigationIcon = {
                    IconButton(onClick = goBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                    }
                },
                actions = {
                    if (activeSession != null && parts.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                parts.forEach { repository.requestMissingPdf(it) }
                                scope.launch { snackbar.showSnackbar("PDF demandés") }
                            },
                        ) {
                            Icon(Icons.Filled.Sync, contentDescription = "Demander à la session")
                        }
                    }
                    IconButton(onClick = { launcher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }) {
                        Icon(Icons.Filled.FileDownload, contentDescription = "Importer")
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Instrument", style = MaterialTheme.typography.titleMedium)
                    Text(
                        selectedFilterInstrument?.name ?: "Tous les instruments",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                OutlinedButton(onClick = { filterDialogOpen = true }) {
                    Icon(Icons.Filled.FilterList, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Filtrer")
                }
            }
            if (parts.isEmpty()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Aucune partie a synchroniser", style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (selectedFilterInstrument == null) {
                                "Every installed instrument has current PDFs."
                            } else {
                                "${selectedFilterInstrument.name} has current PDFs."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            } else {
                LazyColumn {
                    items(parts) { part ->
                        ListRow(
                            title = "${part.instrumentName} - ${displayVoice(part.voice)}",
                            subtitle = listOfNotNull(
                                if (part.isOutdated) "Ancienne version disponible" else "PDF manquant",
                                part.pdfArchivePath,
                            ).joinToString(" - "),
                            onClick = { requestMissingPdf(part) },
                            enabled = activeSession != null,
                            trailing = {
                                IconButton(
                                    onClick = { requestMissingPdf(part) },
                                    enabled = activeSession != null,
                                ) {
                                    Icon(Icons.Filled.Sync, contentDescription = "Demander à la session")
                                }
                            },
                        )
                    }
                }
            }
        }
    }
    if (filterDialogOpen) {
        InstrumentFilterDialog(
            instruments = instruments,
            selectedInstrumentId = filterInstrumentId,
            onDismiss = { filterDialogOpen = false },
            onSelect = {
                filterInstrumentId = it
                filterDialogOpen = false
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InstrumentFilterDialog(
    instruments: List<InstrumentEntity>,
    selectedInstrumentId: String?,
    onDismiss: () -> Unit,
    onSelect: (String?) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.fillMaxWidth(0.92f),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text("Filtrer par instrument") },
        text = {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = selectedInstrumentId == null,
                    onClick = { onSelect(null) },
                    label = { Text("Tous les instruments") },
                )
                instruments.forEach { instrument ->
                    FilterChip(
                        selected = instrument.id == selectedInstrumentId,
                        onClick = { onSelect(instrument.id) },
                        label = { Text(instrument.name) },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annuler") }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SettingsScreen(
    repository: LibraryRepository,
    snackbar: SnackbarHostState,
    goBack: () -> Unit,
) {
    val metadata by repository.metadata.collectAsStateWithLifecycle(initialValue = null)
    val displayName by repository.displayName.collectAsStateWithLifecycle(initialValue = "Musicien")
    val sessionRole by repository.sessionRole.collectAsStateWithLifecycle(initialValue = SessionRole.Musician)
    val instruments by repository.instruments.collectAsStateWithLifecycle(initialValue = emptyList())
    val selectedId by repository.selectedInstrumentId.collectAsStateWithLifecycle(initialValue = null)
    val selectedInstrument = instruments.firstOrNull { it.id == selectedId }
    var editableDisplayName by rememberSaveable(displayName) { mutableStateOf(displayName) }
    var confirmMasterRole by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val importLibrary = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching { repository.importLibrary(uri) }
                .onSuccess { snackbar.showSnackbar(importMessage(it)) }
                .onFailure { snackbar.showSnackbar(it.message ?: "Échec de l’import") }
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Réglages") },
                navigationIcon = {
                    IconButton(onClick = goBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                    }
                },
                actions = {
                    IconButton(onClick = { importLibrary.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }) {
                        Icon(Icons.Filled.FileDownload, contentDescription = "Importer un ZIP de bibliothèque")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Bibliothèque", style = MaterialTheme.typography.titleMedium)
            Text("Version ${metadata?.version ?: "-"} - ${metadata?.date ?: "-"}")
            OutlinedButton(onClick = { importLibrary.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }) {
                Icon(Icons.Filled.FileDownload, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Importer un ZIP de bibliothèque")
            }
            HorizontalDivider()
            Text("Utilisateur", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = editableDisplayName,
                onValueChange = { editableDisplayName = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Nom affiché") },
                singleLine = true,
            )
            Button(
                enabled = editableDisplayName.isNotBlank() && editableDisplayName.trim() != displayName,
                onClick = { scope.launch { repository.setDisplayName(editableDisplayName) } },
            ) {
                Text("Enregistrer le nom")
            }
            HorizontalDivider()
            Text("Instrument sélectionné", style = MaterialTheme.typography.titleMedium)
            Text(
                selectedInstrument?.name ?: "Choisissez la partie à ouvrir par défaut depuis les listes de morceaux.",
                style = MaterialTheme.typography.bodyMedium,
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                instruments.forEach { instrument ->
                    FilterChip(
                        selected = instrument.id == selectedId,
                        onClick = {
                            scope.launch { repository.setSelectedInstrument(instrument.id) }
                        },
                        label = { Text(instrument.name) },
                    )
                }
            }
            HorizontalDivider()
            Text("Rôle", style = MaterialTheme.typography.titleMedium)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = sessionRole == SessionRole.Musician,
                    onClick = { scope.launch { repository.setSessionRole(SessionRole.Musician) } },
                    label = { Text("Musicien") },
                )
                FilterChip(
                    selected = sessionRole == SessionRole.Master,
                    onClick = {
                        if (sessionRole != SessionRole.Master) {
                            confirmMasterRole = true
                        }
                    },
                    label = { Text("Chef") },
                )
            }
        }
    }
    if (confirmMasterRole) {
        AlertDialog(
            onDismissRequest = { confirmMasterRole = false },
            title = { Text("Passer chef ?") },
            text = { Text("Le rôle chef peut contrôler le morceau de session pour tout le monde.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmMasterRole = false
                        scope.launch { repository.setSessionRole(SessionRole.Master) }
                    },
                ) {
                    Text("Oui")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmMasterRole = false }) {
                    Text("Non")
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AboutScreen(goBack: () -> Unit) {
    val context = LocalContext.current
    val versionName = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "-"
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("À propos") },
                navigationIcon = {
                    IconButton(onClick = goBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("PartEB", style = MaterialTheme.typography.headlineSmall)
            Text("Version $versionName")
            HorizontalDivider()
            Text("Cette application a été développée par Fabien Bonneval pour l'Étincelle Branceillaise.")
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
    syncToSessionSong: () -> Unit,
    openPart: (String) -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val session by repository.session.collectAsStateWithLifecycle()
    val selectedInstrumentId by repository.selectedInstrumentId.collectAsStateWithLifecycle(initialValue = null)
    var resolvedPath by remember(partId) { mutableStateOf<String?>(null) }
    var officialPath by remember(partId) { mutableStateOf<String?>(null) }
    var overridePath by remember(partId) { mutableStateOf<String?>(null) }
    var songId by remember(partId) { mutableStateOf<String?>(null) }
    var currentPart by remember(partId) { mutableStateOf<PartWithInstrument?>(null) }
    var title by remember(partId) { mutableStateOf("PDF") }
    var hasOverride by remember(partId) { mutableStateOf(false) }
    var unavailable by remember(partId) { mutableStateOf(false) }
    var preferOriginal by remember(partId) { mutableStateOf(false) }
    var reloadToken by remember(partId) { mutableIntStateOf(0) }
    var page by remember(partId) { mutableIntStateOf(0) }
    var pageCount by remember(partId) { mutableIntStateOf(0) }
    var rotationDegrees by remember(partId) { mutableIntStateOf(0) }
    var controlsVisible by remember(partId) { mutableStateOf(true) }
    var overflowOpen by remember(partId) { mutableStateOf(false) }
    var partSelectorOpen by remember(partId) { mutableStateOf(false) }
    var showOtherParts by remember(partId) { mutableStateOf(false) }
    val parts by songId?.let { repository.partsForSong(it) }
        ?.collectAsStateWithLifecycle(initialValue = emptyList())
        ?: remember { mutableStateOf(emptyList()) }
    val viewerSong by songId?.let { repository.songListItem(it) }
        ?.collectAsStateWithLifecycle(initialValue = null)
        ?: remember { mutableStateOf(null) }
    val viewerTitle = viewerSong?.let { song -> partViewerSongTitle(song) }
        ?.let { "$title - $it" }
        ?: title
    LaunchedEffect(parts, partId) {
        currentPart = parts.firstOrNull { it.id == partId }
    }
    val scope = rememberCoroutineScope()

    LaunchedEffect(partId) {
        rotationDegrees = repository.getPartRotation(partId)
    }
    DisposableEffect(pageCount) {
        PageTurnKeyHandler.onPageTurnKey = { keyCode ->
            if (pageCount <= 1) {
                false
            } else {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT,
                    KeyEvent.KEYCODE_PAGE_UP,
                    KeyEvent.KEYCODE_NAVIGATE_PREVIOUS,
                    -> {
                        page = (page - 1).coerceAtLeast(0)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT,
                    KeyEvent.KEYCODE_PAGE_DOWN,
                    KeyEvent.KEYCODE_NAVIGATE_NEXT,
                    -> {
                        page = (page + 1).coerceAtMost(pageCount - 1)
                        true
                    }
                    else -> false
                }
            }
        }
        onDispose {
            PageTurnKeyHandler.onPageTurnKey = null
        }
    }

    LaunchedEffect(partId, preferOriginal, reloadToken) {
        unavailable = false
        val resolved = repository.resolvePart(partId)
        if (resolved == null || !resolved.part.isAvailable) {
            resolvedPath = null
            unavailable = true
            return@LaunchedEffect
        }
        songId = resolved.part.songId
        repository.setLocalSong(resolved.part.songId)
        title = "${resolved.part.instrumentName} - ${displayVoice(resolved.part.voice)}"
        val nextOfficialPath = resolved.officialPdf?.localPath
        val nextOverridePath = resolved.overridePdf?.localPath
        officialPath = nextOfficialPath
        overridePath = nextOverridePath
        hasOverride = nextOverridePath != null
        if (preferOriginal && nextOfficialPath == null) {
            preferOriginal = false
        }
        val nextPath = if (preferOriginal) nextOfficialPath else nextOverridePath ?: nextOfficialPath
        if (resolvedPath != nextPath) {
            page = 0
        }
        resolvedPath = nextPath
        unavailable = nextPath == null
    }
    DisposableEffect(Unit) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    val replaceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching { repository.replaceOverride(partId, uri) }
                .onSuccess {
                    preferOriginal = false
                    reloadToken += 1
                    snackbar.showSnackbar(it.message)
                }
                .onFailure { snackbar.showSnackbar(it.message ?: "Impossible d’enregistrer la version personnelle") }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(page, pageCount) {
                detectTapGestures { offset ->
                    if (pageCount > 1) {
                        val sideWidth = size.width * 0.25f
                        when {
                            offset.x < sideWidth -> page = (page - 1).coerceAtLeast(0)
                            offset.x > size.width - sideWidth -> page = (page + 1).coerceAtMost(pageCount - 1)
                            else -> controlsVisible = !controlsVisible
                        }
                    } else {
                        controlsVisible = !controlsVisible
                    }
                }
            },
    ) {
        when {
            unavailable -> UnavailablePart()
            resolvedPath == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            else -> key(resolvedPath) {
                PdfPage(
                    path = resolvedPath!!,
                    page = page,
                    setPage = { page = it },
                    onPageCountChanged = { pageCount = it },
                    controlsVisible = controlsVisible,
                    rotationDegrees = rotationDegrees,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        if (controlsVisible) {
            TopAppBar(
                title = { Text(viewerTitle) },
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter),
                navigationIcon = {
                    IconButton(onClick = goBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                    }
                },
                actions = {
                    IconButton(onClick = { partSelectorOpen = true }) {
                        Icon(Icons.AutoMirrored.Filled.LibraryBooks, contentDescription = "Parties")
                    }
                    IconButton(
                        onClick = {
                            val nextRotation = (rotationDegrees + 90) % 360
                            rotationDegrees = nextRotation
                            scope.launch { repository.setPartRotation(partId, nextRotation) }
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = "Tourner")
                    }
                    Box {
                        IconButton(onClick = { overflowOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Plus")
                        }
                        DropdownMenu(
                            expanded = overflowOpen,
                            onDismissRequest = { overflowOpen = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Remplacer la partie") },
                                leadingIcon = {
                                    Icon(Icons.Filled.UploadFile, contentDescription = null)
                                },
                                onClick = {
                                    overflowOpen = false
                                    replaceLauncher.launch(arrayOf("application/pdf"))
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Signaler un problème") },
                                leadingIcon = {
                                    Icon(Icons.Filled.ReportProblem, contentDescription = null)
                                },
                                onClick = {
                                    overflowOpen = false
                                    reportPartIssue(
                                        context = context,
                                        songTitle = viewerSong?.title ?: "Morceau inconnu",
                                        part = currentPart,
                                    )
                                },
                            )
                            if (overridePath != null && officialPath != null && !preferOriginal) {
                                DropdownMenuItem(
                                    text = { Text("Voir l’original") },
                                    leadingIcon = {
                                        Icon(Icons.Filled.Restore, contentDescription = null)
                                    },
                                    onClick = {
                                        overflowOpen = false
                                        preferOriginal = true
                                    },
                                )
                            }
                            if (overridePath != null && preferOriginal) {
                                DropdownMenuItem(
                                    text = { Text("Revenir à ma version") },
                                    leadingIcon = {
                                        Icon(Icons.Filled.SwapHoriz, contentDescription = null)
                                    },
                                    onClick = {
                                        overflowOpen = false
                                        preferOriginal = false
                                    },
                                )
                            }
                            if (overridePath != null) {
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Supprimer ma version") },
                                    leadingIcon = {
                                        Icon(Icons.Filled.Delete, contentDescription = null)
                                    },
                                    onClick = {
                                        overflowOpen = false
                                        scope.launch {
                                            repository.removeOverride(partId)
                                            preferOriginal = false
                                            reloadToken += 1
                                        }
                                    },
                                )
                            }
                        }
                    }
                },
            )
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 80.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (
                    session?.role == SessionRole.Master &&
                    (session?.connection == SessionConnectionState.Connected ||
                        session?.connection == SessionConnectionState.Coordinator) &&
                    songId != null &&
                    songId != session?.currentSongId
                ) {
                    FloatingActionButton(onClick = { songId?.let(repository::setSessionSong) }) {
                        Icon(Icons.Filled.UploadFile, contentDescription = "Définir comme morceau de session")
                    }
                }
                SessionSongFab(
                    currentSongId = session?.currentSongId,
                    viewedSongId = songId,
                    onReturnToSessionSong = syncToSessionSong,
                )
            }
        }
    }
    if (partSelectorOpen) {
        PartSelectorDialog(
            parts = parts,
            selectedPartId = partId,
            selectedInstrumentId = selectedInstrumentId,
            showOtherParts = showOtherParts,
            onToggleOtherParts = { showOtherParts = !showOtherParts },
            onDismiss = { partSelectorOpen = false },
            onPartSelected = {
                partSelectorOpen = false
                openPart(it)
            },
        )
    }
}

@Composable
private fun PartSelectorDialog(
    parts: List<PartWithInstrument>,
    selectedPartId: String,
    selectedInstrumentId: String?,
    showOtherParts: Boolean,
    onToggleOtherParts: () -> Unit,
    onDismiss: () -> Unit,
    onPartSelected: (String) -> Unit,
) {
    val visibleParts = (if (showOtherParts || selectedInstrumentId == null) {
        parts
    } else {
        parts.filter { it.instrumentId == selectedInstrumentId }
    }).sortedBy { !it.isAvailable }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.fillMaxWidth(0.92f),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text("Choisir une partie") },
        text = {
            Column {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 220.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                ) {
                    items(visibleParts) { part ->
                        PartRow(
                            part = part,
                            openPart = onPartSelected,
                            selected = part.id == selectedPartId,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onToggleOtherParts) {
                Text(if (showOtherParts) "Instrument sélectionné" else "Afficher les autres parties")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Fermer") }
        },
    )
}

@Composable
private fun PdfPage(
    path: String,
    page: Int,
    setPage: (Int) -> Unit,
    onPageCountChanged: (Int) -> Unit,
    controlsVisible: Boolean,
    rotationDegrees: Int,
    modifier: Modifier = Modifier,
) {
    var renderer by remember(path) { mutableStateOf<PdfPageRenderer?>(null) }
    var bitmap by remember(path, page) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var loadFailed by remember(path) { mutableStateOf(false) }
    var scale by remember(path, page) { mutableStateOf(1f) }
    var offset by remember(path, page) { mutableStateOf(Offset.Zero) }
    DisposableEffect(path) {
        val created = runCatching { PdfPageRenderer(File(path)) }.getOrNull()
        renderer = created
        onPageCountChanged(created?.pageCount ?: 0)
        loadFailed = created == null
        onDispose { created?.close() }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.roundToPx() }.coerceAtLeast(600)
        LaunchedEffect(renderer, page, widthPx) {
            val currentRenderer = renderer
            if (currentRenderer != null) {
                runCatching { currentRenderer.render(page, widthPx) }
                    .onSuccess {
                        bitmap = it
                        loadFailed = false
                    }
                    .onFailure {
                        bitmap = null
                        loadFailed = true
                    }
            }
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (loadFailed) {
                UnavailablePart()
            } else bitmap?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = "Page PDF",
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(path, page) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 5f)
                                scale = nextScale
                                offset = if (nextScale == 1f) {
                                    Offset.Zero
                                } else {
                                    offset + pan
                                }
                            }
                        }
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                            rotationZ = rotationDegrees.toFloat()
                        },
                    contentScale = ContentScale.Fit,
                )
            } ?: Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            if (controlsVisible && (renderer?.pageCount ?: 0) > 1) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(onClick = { setPage((page - 1).coerceAtLeast(0)) }, enabled = page > 0) {
                        Text("Précédent")
                    }
                    Card {
                        Text(
                            text = "${page + 1} / ${renderer?.pageCount ?: "-"}",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                    Button(
                        onClick = { setPage((page + 1).coerceAtMost((renderer?.pageCount ?: 1) - 1)) },
                        enabled = page < ((renderer?.pageCount ?: 1) - 1),
                    ) {
                        Text("Suivant")
                    }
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
        Text("Partie indisponible", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text("Cette entrée existe dans le catalogue, mais son PDF n’est pas encore installé localement.")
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
    selected: Boolean = false,
    trailing: @Composable () -> Unit = {},
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clickable(enabled = enabled, onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = when {
                selected -> MaterialTheme.colorScheme.primaryContainer
                enabled -> MaterialTheme.colorScheme.surfaceVariant
                else -> MaterialTheme.colorScheme.surface
            },
            contentColor = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        ),
        border = CardDefaults.outlinedCardBorder(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (subtitle.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium)
                }
            }
            trailing()
        }
    }
}

private fun importMessage(summary: ImportSummary): String =
    summary.message.ifBlank {
        "${summary.songs} song(s), ${summary.pdfsImported} PDF(s), ${summary.unavailableParts} missing"
    }

private fun formatCatalogVersion(version: Int?, date: String?): String =
    if (version == null) {
        "inconnue"
    } else {
        listOfNotNull("v$version", date?.takeIf { it.isNotBlank() }).joinToString(" - ")
    }

private fun songTitle(songs: List<SongListItem>, songId: String?): String? =
    songId?.let { id -> songs.firstOrNull { it.id == id }?.title ?: id }

private fun partViewerSongTitle(song: SongListItem): String {
    val originalLabel = song.originalBookName
        ?.let { bookName -> song.originalBookNo?.let { "$it $bookName" } ?: bookName }
        ?: return song.title
    return "${song.title} ($originalLabel)"
}

private fun songListTitle(song: SongListItem): String =
    song.bookName
        ?.let { bookName -> song.bookNo?.let { "$it $bookName" } ?: bookName }
        ?.let { "${song.title} - $it" }
        ?: song.title

private fun songBookTitle(song: SongListItem, includeOriginalBook: Boolean): String {
    val indexedTitle = song.bookNo
        ?.let { no ->
            "$no. ${song.title}"
        }
        ?: song.title
    if (!includeOriginalBook) return indexedTitle
    val originalLabel = song.originalBookName
        ?.let { bookName -> song.originalBookNo?.let { "$it $bookName" } ?: bookName }
        ?: return indexedTitle
    return "$indexedTitle - $originalLabel"
}

private fun instrumentName(instruments: List<InstrumentEntity>, instrumentId: String?): String? =
    instrumentId?.let { id -> instruments.firstOrNull { it.id == id }?.name ?: id }

private fun formatElapsed(ms: Long): String {
    val seconds = ((ms / 1_000).coerceAtLeast(0) / 5) * 5
    if (seconds < 10) return "<10s"
    if (seconds < 60) return "${seconds}s"
    val minutes = seconds / 60
    if (minutes < 60) return "${minutes}m"
    val hours = minutes / 60
    return "${hours}h"
}

private fun lastSeenSortBucket(lastSeenMs: Long): Long =
    lastSeenMs / 10_000

private fun reportSongIssue(context: Context, songTitle: String) {
    val body = """
        Signalement
        Morceau : $songTitle

        Détails :
    """.trimIndent()
    openIssueMessage(context, "Problème avec le morceau : $songTitle", body)
}

private fun reportPartIssue(context: Context, songTitle: String, part: PartWithInstrument?) {
    val partLabel = part?.let { "${it.instrumentName} - ${displayVoice(it.voice)}" } ?: "Partie inconnue"
    val body = buildString {
        appendLine("Signalement")
        appendLine("Morceau : $songTitle")
        appendLine("Partie : $partLabel")
        part?.let {
            appendLine("PDF: ${it.pdfArchivePath}")
            appendLine("ID de partie : ${it.id}")
        }
        appendLine()
        appendLine("Détails :")
    }
    openIssueMessage(context, "Problème avec la partie : $songTitle - $partLabel", body)
}

private fun openIssueMessage(context: Context, subject: String, body: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, body)
    }
    context.startActivity(Intent.createChooser(intent, "Signaler un problème"))
}
