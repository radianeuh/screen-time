package com.screentime.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.screentime.app.data.db.AppUsageSummary
import com.screentime.app.data.repository.DailyDisplayRow
import com.screentime.app.data.repository.UsageRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MainUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val summaries: List<AppUsageSummary> = emptyList(),
    val trackingStartedMs: Long? = null,
    val lastSyncMs: Long? = null,
    val hasUsageAccess: Boolean = false,
    val error: String? = null,
    val message: String? = null
)

data class DetailUiState(
    val packageName: String = "",
    val label: String = "",
    val iconPath: String? = null,
    val isInstalled: Boolean = true,
    val totalMs: Long = 0L,
    val dailyRows: List<DailyDisplayRow> = emptyList(),
    val isLoading: Boolean = true
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = UsageRepository(application)

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _detailState = MutableStateFlow(DetailUiState())
    val detailState: StateFlow<DetailUiState> = _detailState.asStateFlow()

    private var refreshJob: kotlinx.coroutines.Job? = null

    fun refresh(requestedByUser: Boolean = false) {
        if (refreshJob?.isActive == true && !requestedByUser) return
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val current = _uiState.value
            _uiState.value = current.copy(
                isLoading = current.summaries.isEmpty(),
                isRefreshing = requestedByUser,
                error = null,
                message = null,
                hasUsageAccess = repo.hasUsageAccess()
            )

            val cachedSummaries = withContext(Dispatchers.IO) { repo.getSummaries() }
            val cachedTrackingStarted = withContext(Dispatchers.IO) { repo.getTrackingStartedMs() }
            val cachedLastSync = withContext(Dispatchers.IO) { repo.getLastSyncMs() }
            if (cachedSummaries.isNotEmpty() || current.summaries.isNotEmpty()) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    summaries = cachedSummaries,
                    trackingStartedMs = cachedTrackingStarted,
                    lastSyncMs = cachedLastSync,
                    hasUsageAccess = repo.hasUsageAccess()
                )
            }

            val result = withContext(Dispatchers.IO) { repo.sync() }
            val summaries = withContext(Dispatchers.IO) { repo.getSummaries() }
            val trackingStarted = withContext(Dispatchers.IO) { repo.getTrackingStartedMs() }
            val lastSync = withContext(Dispatchers.IO) { repo.getLastSyncMs() }
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                isRefreshing = false,
                summaries = summaries,
                trackingStartedMs = trackingStarted,
                lastSyncMs = lastSync,
                hasUsageAccess = repo.hasUsageAccess(),
                error = result.error,
                message = if (result.ok && requestedByUser) "Updated" else null
            )
        }
    }

    fun loadDetail(packageName: String) {
        val current = _detailState.value
        val summaryFromList = _uiState.value.summaries.find { it.packageName == packageName }
        _detailState.value = DetailUiState(
            packageName = packageName,
            label = summaryFromList?.label ?: if (current.packageName == packageName) current.label else packageName,
            iconPath = summaryFromList?.iconPath ?: if (current.packageName == packageName) current.iconPath else null,
            isInstalled = summaryFromList?.isInstalled
                ?: if (current.packageName == packageName) current.isInstalled else true,
            totalMs = summaryFromList?.totalMs ?: if (current.packageName == packageName) current.totalMs else 0L,
            dailyRows = if (current.packageName == packageName) current.dailyRows else emptyList(),
            isLoading = true
        )
        viewModelScope.launch {
            val total = withContext(Dispatchers.IO) { repo.getPackageTotal(packageName) }
            val daily = withContext(Dispatchers.IO) { repo.getDailyTotals(packageName) }
            val summaries = withContext(Dispatchers.IO) { repo.getSummaries() }
            val summary = summaries.find { it.packageName == packageName }
            _detailState.value = DetailUiState(
                packageName = packageName,
                label = summary?.label ?: summaryFromList?.label ?: packageName,
                iconPath = summary?.iconPath ?: summaryFromList?.iconPath,
                isInstalled = summary?.isInstalled ?: summaryFromList?.isInstalled ?: true,
                totalMs = total,
                dailyRows = daily,
                isLoading = false
            )
        }
    }

    fun exportBackup(uri: Uri, onDone: (Result<Unit>) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { repo.exportBackup(uri) }
            onDone(result)
        }
    }

    fun importBackup(uri: Uri, onDone: (Result<Int>) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { repo.importBackup(uri) }
            onDone(result)
            if (result.isSuccess) {
                refresh(requestedByUser = false)
            }
        }
    }

    fun consumeMessage() {
        _uiState.value = _uiState.value.copy(message = null, error = null)
    }

    fun hasUsageAccess(): Boolean = repo.hasUsageAccess()
}
