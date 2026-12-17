package com.example.qrscanner.navigation

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.qrscanner.AppContainer
import com.example.qrscanner.ui.dashboard.DashboardScreen
import com.example.qrscanner.ui.details.PersonDetailScreen
import com.example.qrscanner.ui.export.ExportScreen
import com.example.qrscanner.ui.people.PeopleListScreen
import com.example.qrscanner.ui.scanner.ScannerScreen
import com.example.qrscanner.ui.settings.SettingsScreen
import com.example.qrscanner.viewmodel.DashboardViewModel
import com.example.qrscanner.viewmodel.ExportViewModel
import com.example.qrscanner.viewmodel.PeopleViewModel
import com.example.qrscanner.viewmodel.PersonDetailViewModel
import com.example.qrscanner.viewmodel.ScannerViewModel
import com.example.qrscanner.viewmodel.SettingsViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue

@Composable
fun QrIdNavHost(
    container: AppContainer,
    languageCode: String,
) {
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = DashboardRoute,
    ) {
        composable<DashboardRoute> {
            val vm: DashboardViewModel = viewModel(
                factory = DashboardViewModel.Factory(
                    personRepository = container.personRepository,
                    preferencesRepository = container.preferencesRepository,
                ),
            )
            val count by vm.registeredCount.collectAsStateWithLifecycle()
            DashboardScreen(
                registeredCount = count,
                currentLanguage = languageCode,
                onSelectLanguage = vm::setLanguage,
                onScanClick = { navController.navigate(ScannerRoute) },
                onPeopleClick = { navController.navigate(PeopleRoute) },
                onExportClick = { navController.navigate(ExportRoute) },
                onSettingsClick = { navController.navigate(SettingsRoute) },
            )
        }

        composable<ScannerRoute> {
            val vm: ScannerViewModel = viewModel(
                factory = ScannerViewModel.Factory(
                    personRepository = container.personRepository,
                    preferencesRepository = container.preferencesRepository,
                    qrParser = container.qrParser,
                    documentProcessor = container.documentProcessor,
                    photographExtractionService = container.photographExtractionService,
                ),
            )
            ScannerScreen(
                viewModel = vm,
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<PeopleRoute> {
            val vm: PeopleViewModel = viewModel(
                factory = PeopleViewModel.Factory(container.personRepository),
            )
            PeopleListScreen(
                viewModel = vm,
                languageCode = languageCode,
                onNavigateBack = { navController.popBackStack() },
                onOpenPerson = { personId ->
                    navController.navigate(PersonDetailRoute(personId))
                },
                onNavigateToScan = {
                    navController.navigate(ScannerRoute)
                },
            )
        }

        composable<PersonDetailRoute> { backStackEntry ->
            val route: PersonDetailRoute = backStackEntry.toRoute()
            val vm: PersonDetailViewModel = viewModel(
                factory = PersonDetailViewModel.Factory(
                    personId = route.personId,
                    personRepository = container.personRepository,
                ),
            )
            PersonDetailScreen(
                viewModel = vm,
                languageCode = languageCode,
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<ExportRoute> {
            val vm: ExportViewModel = viewModel(
                factory = ExportViewModel.Factory(
                    personRepository = container.personRepository,
                    exportService = container.exportService,
                ),
            )
            ExportScreen(
                viewModel = vm,
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<SettingsRoute> {
            val vm: SettingsViewModel = viewModel(
                factory = SettingsViewModel.Factory(container.preferencesRepository),
            )
            SettingsScreen(
                viewModel = vm,
                onNavigateBack = { navController.popBackStack() },
            )
        }
    }
}
