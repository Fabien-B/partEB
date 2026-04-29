package com.eb19.parteb

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.eb19.parteb.ui.theme.PartEBTheme
import com.eb19.parteb.ui.PartEbApp

class MainActivity : ComponentActivity() {
    private val container by lazy { AppContainer.get(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PartEBTheme {
                PartEbApp(container.repository)
            }
        }
    }
}
