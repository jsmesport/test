package com.example.qrscanner.navigation

import kotlinx.serialization.Serializable

@Serializable
data object DashboardRoute

@Serializable
data object ScannerRoute

@Serializable
data object PeopleRoute

@Serializable
data class PersonDetailRoute(val personId: Long)

@Serializable
data object ExportRoute

@Serializable
data object SettingsRoute
