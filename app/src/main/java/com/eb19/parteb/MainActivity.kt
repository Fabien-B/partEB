package com.eb19.parteb

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.eb19.parteb.ui.theme.PartEBTheme
import com.eb19.parteb.ui.PageTurnKeyHandler
import com.eb19.parteb.ui.PartEbApp

class MainActivity : ComponentActivity() {
    private val container by lazy { AppContainer.get(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES), 19)
        } else {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 19)
        }
        enableEdgeToEdge()
        setContent {
            PartEBTheme {
                PartEbApp(container.repository)
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && PageTurnKeyHandler.onPageTurnKey?.invoke(event.keyCode) == true) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
