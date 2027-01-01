package com.netscope.inspector.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class TrafficRepository(context: Context) {
    private val db = AppDatabase.getInstance(context)
    private val dao = db.trafficDao()
    private val prefs: SharedPreferences =
        context.getSharedPreferences("netscope_prefs", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _isVpnRunning = MutableStateFlow(false)
    val isVpnRunning: StateFlow<Boolean> = _isVpnRunning.asStateFlow()

    private val _isOverlayRunning = MutableStateFlow(false)
    val isOverlayRunning: StateFlow<Boolean> = _isOverlayRunning.asStateFlow()

    private val _selectedPackages = MutableStateFlow<Set<String>>(
        prefs.getStringSet(KEY_SELECTED_APPS, emptySet())?.toSet() ?: emptySet()
    )
    val selectedPackages: StateFlow<Set<String>> = _selectedPackages.asStateFlow()

    private val _httpsDecryptEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_HTTPS_DECRYPT, false)
    )
    val httpsDecryptEnabled: StateFlow<Boolean> = _httpsDecryptEnabled.asStateFlow()

    private val _livePacketCount = MutableStateFlow(0L)
    val livePacketCount: StateFlow<Long> = _livePacketCount.asStateFlow()

    val recentTraffic: Flow<List<TrafficRecord>> = dao.observeRecent(500)
    val mediaTraffic: Flow<List<TrafficRecord>> = dao.observeMedia(300)
    val appStats: Flow<List<AppUsageStat>> = dao.observeAppStats()
    val domainStats: Flow<List<DomainStat>> = dao.observeDomainStats()
    val categoryStats: Flow<List<CategoryStat>> = dao.observeCategoryStats()
    val overallSummary: Flow<OverallSummary> = dao.observeSummary()

    fun setVpnRunning(running: Boolean) {
        _isVpnRunning.value = running
        if (!running) {
            _livePacketCount.value = 0
        }
    }

    fun setOverlayRunning(running: Boolean) {
        _isOverlayRunning.value = running
    }

    fun incrementPacketCount() {
        _livePacketCount.value = _livePacketCount.value + 1
    }

    fun togglePackage(packageName: String) {
        val updated = _selectedPackages.value.toMutableSet()
        if (!updated.add(packageName)) {
            updated.remove(packageName)
        }
        _selectedPackages.value = updated
        prefs.edit().putStringSet(KEY_SELECTED_APPS, updated).apply()
    }

    fun selectSinglePackage(packageName: String) {
        val updated = setOf(packageName)
        _selectedPackages.value = updated
        prefs.edit().putStringSet(KEY_SELECTED_APPS, updated).apply()
    }

    fun clearSelectedPackages() {
        _selectedPackages.value = emptySet()
        prefs.edit().putStringSet(KEY_SELECTED_APPS, emptySet()).apply()
    }

    fun setHttpsDecryptEnabled(enabled: Boolean) {
        _httpsDecryptEnabled.value = enabled
        prefs.edit().putBoolean(KEY_HTTPS_DECRYPT, enabled).apply()
    }

    suspend fun insertRecord(record: TrafficRecord): Long = dao.insert(record)

    fun insertRecordAsync(record: TrafficRecord) {
        scope.launch {
            dao.insert(record)
        }
    }

    fun updateMetricsAsync(
        id: Long,
        sent: Long,
        received: Long,
        durationMs: Long,
        statusCode: Int = 0,
        note: String = ""
    ) {
        if (id <= 0) return
        scope.launch {
            dao.updateMetrics(id, sent, received, durationMs, statusCode, note)
        }
    }

    suspend fun clearAllRecords() {
        dao.clearAll()
    }

    companion object {
        private const val KEY_SELECTED_APPS = "selected_packages"
        private const val KEY_HTTPS_DECRYPT = "https_decrypt_enabled"
    }
}
