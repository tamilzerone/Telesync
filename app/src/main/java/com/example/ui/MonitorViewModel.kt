package com.example.ui

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.monitor.MonitorActionOutcome
import com.example.data.monitor.MonitorOfflineAction
import com.example.data.monitor.MonitorOverview
import com.example.data.monitor.MonitorPreferencesStore
import com.example.data.monitor.MonitorReportSummary
import com.example.data.monitor.MonitorRepository
import com.example.data.monitor.MonitorSettings
import com.example.worker.MonitorNotificationHelper
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

enum class MonitorSection {
    LIVE,
    INCIDENTS,
    REPORTS,
    TONES
}

enum class MonitorReportRange(val label: String, val durationMs: Long) {
    HOURS_24("24h", 24L * 3_600_000L),
    DAYS_7("7d", 7L * 86_400_000L),
    DAYS_30("30d", 30L * 86_400_000L)
}

data class MonitorUiState(
    val overview: MonitorOverview = MonitorOverview(),
    val reportSummary: MonitorReportSummary? = null,
    val baseUrl: String = MonitorPreferencesStore.DEFAULT_CLOUD_BASE_URL,
    val offlineQueue: List<MonitorOfflineAction> = emptyList(),
    val selectedSection: MonitorSection = MonitorSection.LIVE,
    val statusFilter: String = "ALL",
    val zoneFilter: String = "",
    val reportRange: MonitorReportRange = MonitorReportRange.DAYS_7,
    val isLoading: Boolean = false,
    val isCheckingNow: Boolean = false,
    val isReportLoading: Boolean = false,
    val isSavingSettings: Boolean = false,
    val isSseConnected: Boolean = false,
    val lastSyncedAtMs: Long = 0L,
    val errorMessage: String? = null
)

class MonitorViewModel(
    private val application: Application,
    private val repository: MonitorRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(MonitorUiState())
    val uiState: StateFlow<MonitorUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var sseJob: Job? = null

    init {
        viewModelScope.launch {
            repository.baseUrlFlow.collectLatest { url ->
                _uiState.update { it.copy(baseUrl = url) }
            }
        }
        viewModelScope.launch {
            repository.offlineQueueFlow.collectLatest { queue ->
                _uiState.update { it.copy(offlineQueue = queue) }
            }
        }
        viewModelScope.launch {
            val cached = repository.loadCachedOverview()
            if (cached != null) {
                _uiState.update { it.copy(overview = cached) }
            }
        }
    }

    fun startLiveSync() {
        refreshOverview(silent = false)
        if (sseJob?.isActive == true) return
        sseJob = viewModelScope.launch {
            var retryDelayMs = 2_000L
            while (isActive) {
                try {
                    val flow = repository.streamEventsFlow()
                    flow.collect { sseEvent ->
                        retryDelayMs = 2_000L
                        if (!_uiState.value.isSseConnected) {
                            _uiState.update { it.copy(isSseConnected = true, errorMessage = null) }
                            val flushed = repository.flushOfflineQueue()
                            if (flushed > 0) {
                                _events.tryEmit("Synced $flushed queued offline action(s).")
                                refreshOverview(silent = true)
                            }
                        }
                        when (sseEvent.eventName) {
                            "connected" -> {
                                _uiState.update { it.copy(isSseConnected = true, errorMessage = null) }
                            }
                            "alert" -> {
                                handleIncomingAlertEvent(sseEvent.data)
                                refreshOverview(silent = true)
                            }
                            "state_change", "acknowledged", "snooze_updated",
                            "router_status", "config_changed", "settings_updated", "tick_complete" -> {
                                refreshOverview(silent = true)
                            }
                        }
                    }
                } catch (_: Exception) {
                    _uiState.update { it.copy(isSseConnected = false) }
                }
                delay(retryDelayMs)
                retryDelayMs = (retryDelayMs * 2).coerceAtMost(30_000L)
            }
        }
    }

    fun stopLiveSync() {
        sseJob?.cancel()
        sseJob = null
        _uiState.update { it.copy(isSseConnected = false) }
    }

    fun clearForSignOut() {
        stopLiveSync()
        viewModelScope.launch {
            repository.preferences.clearCachedDataForSignOut()
            _uiState.value = MonitorUiState()
        }
    }

    fun selectSection(section: MonitorSection) {
        _uiState.update { it.copy(selectedSection = section) }
        if (section == MonitorSection.REPORTS && _uiState.value.reportSummary == null) {
            loadReportSummary()
        }
    }

    fun setStatusFilter(filter: String) {
        _uiState.update { it.copy(statusFilter = filter) }
    }

    fun setZoneFilter(zoneId: String) {
        _uiState.update { it.copy(zoneFilter = zoneId) }
        if (_uiState.value.selectedSection == MonitorSection.REPORTS) {
            loadReportSummary()
        }
    }

    fun setReportRange(range: MonitorReportRange) {
        _uiState.update { it.copy(reportRange = range) }
        loadReportSummary()
    }

    fun refreshOverview(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val flushed = repository.flushOfflineQueue()
            if (flushed > 0) {
                _events.tryEmit("Replayed $flushed queued offline action(s).")
            }
            repository.fetchLiveOverview()
                .onSuccess { overview ->
                    _uiState.update {
                        it.copy(
                            overview = overview,
                            isLoading = false,
                            lastSyncedAtMs = System.currentTimeMillis(),
                            errorMessage = null
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Unable to reach Monitor server."
                        )
                    }
                }
        }
    }

    fun runCheckNow() {
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingNow = true) }
            repository.runCheckNow()
                .onSuccess { summary ->
                    _events.tryEmit(summary)
                    refreshOverview(silent = true)
                }
                .onFailure { err ->
                    _events.tryEmit(err.message ?: "Monitor check failed.")
                }
            _uiState.update { it.copy(isCheckingNow = false) }
        }
    }

    fun acknowledgeIncident(incidentId: String) {
        viewModelScope.launch {
            when (val res = repository.acknowledgeIncident(incidentId)) {
                is MonitorActionOutcome.Synced -> {
                    _events.tryEmit(res.message)
                    refreshOverview(silent = true)
                }
                is MonitorActionOutcome.QueuedOffline -> _events.tryEmit(res.message)
                is MonitorActionOutcome.Failed -> _events.tryEmit(res.error)
            }
        }
    }

    fun snoozeEntity(entityType: String, entityId: String, durationMinutes: Int) {
        viewModelScope.launch {
            when (val res = repository.snoozeEntity(entityType, entityId, durationMinutes)) {
                is MonitorActionOutcome.Synced -> {
                    _events.tryEmit(res.message)
                    refreshOverview(silent = true)
                }
                is MonitorActionOutcome.QueuedOffline -> _events.tryEmit(res.message)
                is MonitorActionOutcome.Failed -> _events.tryEmit(res.error)
            }
        }
    }

    fun clearSnooze(snoozeId: String) {
        viewModelScope.launch {
            when (val res = repository.clearSnooze(snoozeId)) {
                is MonitorActionOutcome.Synced -> {
                    _events.tryEmit(res.message)
                    refreshOverview(silent = true)
                }
                is MonitorActionOutcome.QueuedOffline -> _events.tryEmit(res.message)
                is MonitorActionOutcome.Failed -> _events.tryEmit(res.error)
            }
        }
    }

    fun flushOfflineQueueNow() {
        viewModelScope.launch {
            val count = repository.flushOfflineQueue()
            if (count > 0) {
                _events.tryEmit("Synced $count queued action(s).")
                refreshOverview(silent = true)
            } else {
                _events.tryEmit("Still offline or no queued actions to flush.")
            }
        }
    }

    fun loadReportSummary() {
        viewModelScope.launch {
            _uiState.update { it.copy(isReportLoading = true) }
            val nowMs = System.currentTimeMillis()
            val fromMs = nowMs - _uiState.value.reportRange.durationMs
            repository.fetchReportSummary(
                fromMs = fromMs,
                toMs = nowMs,
                zoneId = _uiState.value.zoneFilter
            ).onSuccess { summary ->
                _uiState.update { it.copy(reportSummary = summary, isReportLoading = false) }
            }.onFailure { err ->
                _uiState.update { it.copy(isReportLoading = false) }
                _events.tryEmit(err.message ?: "Failed to load report summary.")
            }
        }
    }

    fun saveMonitorBaseUrl(url: String) {
        viewModelScope.launch {
            try {
                repository.preferences.saveBaseUrl(url)
                _events.tryEmit("Monitor server URL updated.")
                stopLiveSync()
                startLiveSync()
            } catch (e: Exception) {
                _events.tryEmit(e.message ?: "Invalid HTTPS URL.")
            }
        }
    }

    fun saveSettings(updated: MonitorSettings) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingSettings = true) }
            repository.saveSettings(updated)
                .onSuccess {
                    _events.tryEmit("Tone routing & escalation settings saved.")
                    refreshOverview(silent = true)
                }
                .onFailure { err ->
                    _events.tryEmit(err.message ?: "Failed to save settings.")
                }
            _uiState.update { it.copy(isSavingSettings = false) }
        }
    }

    fun triggerTestToneNotification(toneCategory: String, deliveryMode: String) {
        val label = when (toneCategory) {
            "urgent" -> "Urgent (Zone DOWN / Escalation)"
            "soft" -> "Soft (UP / Restored)"
            else -> "Standard (Node DOWN)"
        }
        MonitorNotificationHelper.showMonitorAlert(
            context = application,
            incidentId = "test_${System.currentTimeMillis()}",
            entityType = "target",
            entityId = "",
            eventType = if (toneCategory == "soft") "up" else "down",
            toneCategory = toneCategory,
            deliveryMode = deliveryMode,
            title = "Monitor Tone Test: $label",
            body = "Channel: ${MonitorNotificationHelper.resolveChannelId(toneCategory, deliveryMode)} ($deliveryMode)"
        )
        _events.tryEmit("Sent test notification on $toneCategory ($deliveryMode) channel.")
    }

    private fun handleIncomingAlertEvent(rawData: String) {
        try {
            val obj = JSONObject(rawData)
            val payload = obj.optJSONObject("payload") ?: JSONObject()
            val title = payload.optString("title").ifBlank {
                "${obj.optString("type", "ALERT").uppercase()}: ${obj.optString("entityId")}"
            }
            val body = payload.optString("text").ifBlank { title }
            MonitorNotificationHelper.showMonitorAlert(
                context = application,
                incidentId = obj.optString("incidentId"),
                entityType = obj.optString("entityType", "target"),
                entityId = obj.optString("entityId"),
                eventType = obj.optString("type", "down"),
                toneCategory = obj.optString("toneCategory", "standard"),
                deliveryMode = obj.optString("deliveryMode", "sound"),
                title = title,
                body = body
            )
        } catch (_: Exception) {
            // Ignore malformed SSE payload
        }
    }

    override fun onCleared() {
        stopLiveSync()
        super.onCleared()
    }

    class Factory(
        private val application: Application,
        private val repository: MonitorRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MonitorViewModel(application, repository) as T
        }
    }
}
