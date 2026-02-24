package com.netradio.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.netradio.app.ui.NetRadioApp
import com.netradio.app.ui.theme.NetRadioTheme
import com.netradio.app.store.SettingsStore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val dark by SettingsStore.isDark(this).collectAsState(initial = true)
            NetRadioTheme(darkTheme = dark) { NetRadioApp() }
        }
    }
}
