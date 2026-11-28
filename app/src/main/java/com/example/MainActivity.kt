package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.remote.configureAppCheck
import com.example.di.AppContainer
import com.example.domain.model.ThemePreference
import com.example.navigation.LifePathRootApp
import com.example.ui.theme.LifePathTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // CRITICAL: Initialize Firebase App Check BEFORE enableEdgeToEdge, setContent, or any Firebase call
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        val preferences = AppContainer.getInstance(applicationContext).preferences

        setContent {
            val themePref by remember { preferences.themePreference }
                .collectAsStateWithLifecycle(initialValue = ThemePreference.SYSTEM)
            val isDark = when (themePref) {
                ThemePreference.SYSTEM -> isSystemInDarkTheme()
                ThemePreference.LIGHT -> false
                ThemePreference.DARK -> true
            }

            LifePathTheme(darkTheme = isDark) {
                LifePathRootApp()
            }
        }
    }
}
