package com.example.qrscanner.utils

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private class LocalizedContextWrapper(
    base: Context,
    private val localizedResources: Resources,
) : ContextWrapper(base) {
    override fun getResources(): Resources = localizedResources
}

private tailrec fun Context.findActivityResultRegistryOwner(): ActivityResultRegistryOwner? = when (this) {
    is ActivityResultRegistryOwner -> this
    is ContextWrapper -> baseContext?.findActivityResultRegistryOwner()
    else -> null
}

private tailrec fun Context.findOnBackPressedDispatcherOwner(): OnBackPressedDispatcherOwner? = when (this) {
    is OnBackPressedDispatcherOwner -> this
    is ContextWrapper -> baseContext?.findOnBackPressedDispatcherOwner()
    else -> null
}

@Composable
fun ProvideAppLocale(
    languageCode: String,
    content: @Composable () -> Unit,
) {
    val baseContext = LocalContext.current
    val baseConfig = LocalConfiguration.current

    val locale = remember(languageCode) {
        Locale(languageCode)
    }

    val localizedConfig = remember(baseConfig, locale) {
        Configuration(baseConfig).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
    }

    val localizedContext: Context = remember(baseContext, localizedConfig) {
        val configResources = baseContext.createConfigurationContext(localizedConfig).resources
        LocalizedContextWrapper(baseContext, configResources)
    }

    val layoutDirection = if (languageCode == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr

    val registryOwner = LocalActivityResultRegistryOwner.current
        ?: remember(baseContext) { baseContext.findActivityResultRegistryOwner() }
    val backPressedOwner = LocalOnBackPressedDispatcherOwner.current
        ?: remember(baseContext) { baseContext.findOnBackPressedDispatcherOwner() }

    val providedValues = buildList<ProvidedValue<*>> {
        add(LocalContext provides localizedContext)
        add(LocalConfiguration provides localizedConfig)
        add(LocalLayoutDirection provides layoutDirection)
        if (registryOwner != null) {
            add(LocalActivityResultRegistryOwner provides registryOwner)
        }
        if (backPressedOwner != null) {
            add(LocalOnBackPressedDispatcherOwner provides backPressedOwner)
        }
    }

    CompositionLocalProvider(
        values = providedValues.toTypedArray(),
        content = content,
    )
}

fun formatRegistrationDate(timestampMillis: Long, languageCode: String): String {
    val locale = Locale(languageCode)
    val formatter = SimpleDateFormat("dd MMM yyyy · HH:mm", locale)
    return formatter.format(Date(timestampMillis))
}
