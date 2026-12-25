package com.korebit.roxy

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.korebit.roxy.data.ThemeMode
import com.korebit.roxy.ui.RoxyNavigation
import com.korebit.roxy.ui.theme.RoxyTheme

class MainActivity : ComponentActivity() {
    private val container get() = (application as RoxyApp).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val themeMode by container.preferences.themeMode.collectAsStateWithLifecycle(null)
            // Wait for the chosen theme to avoid flashing from light to dark.
            val dark = when (themeMode ?: return@setContent) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            LaunchedEffect(dark) {
                val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(bars, bars)
            }
            RoxyTheme(dark) { RoxyNavigation() }
        }
    }

    override fun onStart() {
        super.onStart()
        container.syncNow()
    }
}
