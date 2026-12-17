package com.example.qrscanner.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.qrscanner.data.preferences.AppPreferencesRepository
import com.example.qrscanner.data.repository.PersonRepository
import com.example.qrscanner.domain.model.DocumentLayoutMode
import com.example.qrscanner.domain.model.Person
import com.example.qrscanner.domain.model.SortOrder
import com.example.qrscanner.utils.ExportService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.OutputStream

class DashboardViewModel(
    personRepository: PersonRepository,
    private val preferencesRepository: AppPreferencesRepository,
) : ViewModel() {

    val registeredCount: StateFlow<Int> = personRepository.registeredCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val languageCode: StateFlow<String> = preferencesRepository.languageCode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppPreferencesRepository.DEFAULT_LANGUAGE)

    fun setLanguage(code: String) {
        viewModelScope.launch {
            preferencesRepository.setLanguageCode(code)
        }
    }

    class Factory(
        private val personRepository: PersonRepository,
        private val preferencesRepository: AppPreferencesRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DashboardViewModel(personRepository, preferencesRepository) as T
        }
    }
}

data class PeopleListUiState(
    val people: List<Person> = emptyList(),
    val totalCount: Int = 0,
    val searchQuery: String = "",
    val sortOrder: SortOrder = SortOrder.DATE_DESC,
)

class PeopleViewModel(
    private val personRepository: PersonRepository,
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    private val _sortOrder = MutableStateFlow(SortOrder.DATE_DESC)

    val uiState: StateFlow<PeopleListUiState> = combine(
        personRepository.allPeople,
        _searchQuery,
        _sortOrder,
    ) { all, query, sort ->
        val trimmed = query.trim()
        val filtered = if (trimmed.isEmpty()) {
            all
        } else {
            all.filter { person ->
                person.firstName.contains(trimmed, ignoreCase = true) ||
                    person.lastName.contains(trimmed, ignoreCase = true) ||
                    person.uniqueIdentifier.contains(trimmed, ignoreCase = true) ||
                    person.dateOfBirth.contains(trimmed, ignoreCase = true)
            }
        }
        val sorted = when (sort) {
            SortOrder.DATE_DESC -> filtered.sortedByDescending { it.registrationDate }
            SortOrder.DATE_ASC -> filtered.sortedBy { it.registrationDate }
            SortOrder.LAST_NAME_ASC -> filtered.sortedWith(
                compareBy(String.CASE_INSENSITIVE_ORDER) { it.lastName },
            )
            SortOrder.FIRST_NAME_ASC -> filtered.sortedWith(
                compareBy(String.CASE_INSENSITIVE_ORDER) { it.firstName },
            )
        }
        PeopleListUiState(
            people = sorted,
            totalCount = all.size,
            searchQuery = query,
            sortOrder = sort,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PeopleListUiState())

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun updateSortOrder(order: SortOrder) {
        _sortOrder.value = order
    }

    fun deletePerson(person: Person) {
        viewModelScope.launch {
            personRepository.deletePerson(person)
        }
    }

    class Factory(
        private val personRepository: PersonRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PeopleViewModel(personRepository) as T
        }
    }
}

class PersonDetailViewModel(
    personId: Long,
    private val personRepository: PersonRepository,
) : ViewModel() {

    val person: StateFlow<Person?> = personRepository.observePersonById(personId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun updatePerson(
        current: Person,
        firstName: String,
        lastName: String,
        dateOfBirth: String,
        onComplete: () -> Unit,
    ) {
        if (firstName.isBlank() || lastName.isBlank()) return
        viewModelScope.launch {
            personRepository.updatePerson(
                current.copy(
                    firstName = firstName.trim(),
                    lastName = lastName.trim(),
                    dateOfBirth = dateOfBirth.trim(),
                ),
            )
            onComplete()
        }
    }

    fun deletePerson(current: Person, onComplete: () -> Unit) {
        viewModelScope.launch {
            personRepository.deletePerson(current)
            onComplete()
        }
    }

    class Factory(
        private val personId: Long,
        private val personRepository: PersonRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PersonDetailViewModel(personId, personRepository) as T
        }
    }
}

sealed interface ExportStatus {
    data object Idle : ExportStatus
    data object Exporting : ExportStatus
    data class Success(val count: Int) : ExportStatus
    data class Error(val message: String) : ExportStatus
}

class ExportViewModel(
    private val personRepository: PersonRepository,
    private val exportService: ExportService,
) : ViewModel() {

    val registeredCount: StateFlow<Int> = personRepository.registeredCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _status = MutableStateFlow<ExportStatus>(ExportStatus.Idle)
    val status: StateFlow<ExportStatus> = _status.asStateFlow()

    fun exportCsvToStream(outputStream: OutputStream) {
        viewModelScope.launch {
            _status.value = ExportStatus.Exporting
            val people = personRepository.getAllPeopleOnce()
            val res = exportService.exportCsv(people, outputStream)
            _status.value = res.fold(
                onSuccess = { ExportStatus.Success(it) },
                onFailure = { ExportStatus.Error(it.localizedMessage ?: "Export error") },
            )
        }
    }

    fun exportZipToStream(outputStream: OutputStream) {
        viewModelScope.launch {
            _status.value = ExportStatus.Exporting
            val people = personRepository.getAllPeopleOnce()
            val res = exportService.exportZip(people, outputStream)
            _status.value = res.fold(
                onSuccess = { ExportStatus.Success(it) },
                onFailure = { ExportStatus.Error(it.localizedMessage ?: "Export error") },
            )
        }
    }

    fun resetStatus() {
        _status.value = ExportStatus.Idle
    }

    class Factory(
        private val personRepository: PersonRepository,
        private val exportService: ExportService,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ExportViewModel(personRepository, exportService) as T
        }
    }
}

class SettingsViewModel(
    private val preferencesRepository: AppPreferencesRepository,
) : ViewModel() {

    val languageCode: StateFlow<String> = preferencesRepository.languageCode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppPreferencesRepository.DEFAULT_LANGUAGE)

    val layoutMode: StateFlow<DocumentLayoutMode> = preferencesRepository.documentLayoutMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DocumentLayoutMode.AUTO)

    fun setLanguage(code: String) {
        viewModelScope.launch {
            preferencesRepository.setLanguageCode(code)
        }
    }

    fun setLayoutMode(mode: DocumentLayoutMode) {
        viewModelScope.launch {
            preferencesRepository.setDocumentLayoutMode(mode)
        }
    }

    class Factory(
        private val preferencesRepository: AppPreferencesRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(preferencesRepository) as T
        }
    }
}
