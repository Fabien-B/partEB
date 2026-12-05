package com.eb19.parteb2.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import com.eb19.parteb2.data.GroupEvent
import com.eb19.parteb2.data.Library
import com.eb19.parteb2.model.findSetList
import android.widget.Toast
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext

sealed interface Screen {
    data object Home : Screen
    data object Settings : Screen
    data class Viewer(val songId: String, val setListId: String? = null) : Screen
    data class SetListDetail(val id: String) : Screen
    data object Group : Screen
}

/** Simple screen stack; Back pops. */
class Nav(start: Screen) {
    val stack = mutableStateListOf(start)
    val current get() = stack.last()
    fun go(s: Screen) { stack.add(s) }
    fun replace(s: Screen) { stack[stack.lastIndex] = s }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
}

/** Physical keys (page-turn pedals, the tablet's page buttons) go to the screen that wants them. */
object Keys {
    var handler: ((android.view.KeyEvent) -> Boolean)? = null
}

@Composable
fun AppRoot(lib: Library) {
    val manifest by lib.manifest.collectAsState()
    val state by lib.state.collectAsState()
    val nav = remember {
        Nav(Screen.Home).apply {
            // First start: nothing to show until there is a library and an instrument.
            if (lib.manifest.value == null || lib.state.value.prefs.instrument.isEmpty()) go(Screen.Settings)
        }
    }
    // Back is ignored on the welcome screen until there is a library and an instrument.
    BackHandler(enabled = nav.stack.size > 1) { if (manifest != null && state.prefs.instrument.isNotEmpty()) nav.back() }
    // A chef sent a song: open it (in place of the song on screen, if any). A set list: say so.
    val ctx = LocalContext.current
    LaunchedEffect(Unit) {
        lib.group.events.collect { e ->
            when (e) {
                is GroupEvent.Open -> {
                    val ready = lib.manifest.value?.song(e.song) != null && lib.state.value.prefs.instrument.isNotEmpty()
                    if (ready) {
                        val list = e.list?.takeIf { findSetList(lib.manifest.value, lib.state.value, it) != null }
                        val target = Screen.Viewer(e.song, list)
                        if (nav.current is Screen.Viewer) nav.replace(target) else nav.go(target)
                    }
                }
                is GroupEvent.SetListReceived -> Toast.makeText(ctx,
                    "Programme « ${e.name} » reçu" + (if (e.fromName.isNotEmpty()) " de ${e.fromName}" else ""), Toast.LENGTH_LONG).show()
            }
        }
    }
    // The song list keeps its tab, search and scroll while a song is open.
    val saved = rememberSaveableStateHolder()
    EinkTheme {
        Surface(Modifier.fillMaxSize()) {
            when (val s = nav.current) {
                Screen.Home -> saved.SaveableStateProvider("home") { HomeScreen(lib, nav) }
                Screen.Settings -> SettingsScreen(lib, nav, firstRunNow = manifest == null || state.prefs.instrument.isEmpty())
                is Screen.Viewer -> ViewerScreen(lib, nav, s)
                Screen.Group -> GroupScreen(lib, nav)
                is Screen.SetListDetail -> saved.SaveableStateProvider("list:${s.id}") { SetListScreen(lib, nav, s.id) }
            }
        }
    }
}
