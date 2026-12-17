package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.qrscanner.QrIdApplication
import com.example.qrscanner.data.preferences.AppPreferencesRepository
import com.example.qrscanner.navigation.QrIdNavHost
import com.example.qrscanner.utils.ProvideAppLocale
import com.example.ui.theme.QrIdManagerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as QrIdApplication
        setContent {
            val languageCode by app.container.preferencesRepository.languageCode
                .collectAsStateWithLifecycle(initialValue = AppPreferencesRepository.DEFAULT_LANGUAGE)

            ProvideAppLocale(languageCode = languageCode) {
                QrIdManagerTheme(isArabic = languageCode == "ar") {
                    QrIdNavHost(
                        container = app.container,
                        languageCode = languageCode,
                    )
                }
            }
        }
    }
}
