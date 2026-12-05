package com.eb19.parteb2

import android.app.Application
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.eb19.parteb2.data.Library
import com.eb19.parteb2.ui.AppRoot
import com.eb19.parteb2.ui.Keys

class PartEbApp : Application() {
    lateinit var library: Library
        private set

    override fun onCreate() {
        super.onCreate()
        library = Library(this)
        LauncherIcon.apply(this)
    }
}

class MainActivity : ComponentActivity() {
    private val lib get() = (application as PartEbApp).library

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AppRoot(lib) }
        // One check per start: cheap when nothing changed (the server answers "not modified").
        if (savedInstanceState == null && lib.state.value.source.password.isNotEmpty()) lib.sync.checkForUpdate()
    }

    // The LAN group only runs while the app is in front (no background traffic, no wake lock).
    override fun onStart() {
        super.onStart()
        lib.group.start()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) lib.group.stop()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val h = Keys.handler
        if (h != null && h(event)) return true
        return super.dispatchKeyEvent(event)
    }
}
