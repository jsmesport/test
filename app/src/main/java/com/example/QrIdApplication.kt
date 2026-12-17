package com.example.qrscanner

import android.app.Application
import com.example.qrscanner.data.database.AppDatabase
import com.example.qrscanner.data.preferences.AppPreferencesRepository
import com.example.qrscanner.data.repository.PersonRepository
import com.example.qrscanner.data.storage.PhotoStorageManager
import com.example.qrscanner.scanner.DocumentProcessor
import com.example.qrscanner.scanner.PhotographExtractionService
import com.example.qrscanner.scanner.QRParser
import com.example.qrscanner.utils.ExportService

class AppContainer(application: Application) {
    val database: AppDatabase by lazy { AppDatabase.getInstance(application) }
    val photoStorageManager: PhotoStorageManager by lazy { PhotoStorageManager(application) }
    val preferencesRepository: AppPreferencesRepository by lazy { AppPreferencesRepository(application) }
    val personRepository: PersonRepository by lazy {
        PersonRepository(
            personDao = database.personDao(),
            photoStorageManager = photoStorageManager,
        )
    }
    val qrParser: QRParser by lazy { QRParser() }
    val photographExtractionService: PhotographExtractionService by lazy { PhotographExtractionService() }
    val documentProcessor: DocumentProcessor by lazy {
        DocumentProcessor(
            qrParser = qrParser,
            photographExtractionService = photographExtractionService,
        )
    }
    val exportService: ExportService by lazy { ExportService(photoStorageManager) }
}

class QrIdApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
