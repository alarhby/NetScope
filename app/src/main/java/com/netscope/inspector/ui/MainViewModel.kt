package com.netscope.inspector.ui

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.netscope.inspector.NetScopeApp
import com.netscope.inspector.data.AppUsageStat
import com.netscope.inspector.data.CategoryStat
import com.netscope.inspector.data.DomainStat
import com.netscope.inspector.data.OverallSummary
import com.netscope.inspector.data.TrafficRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val icon: Drawable?
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as NetScopeApp
    val repository = app.repository
    val certAuthority = app.certAuthority

    val isVpnRunning: StateFlow<Boolean> = repository.isVpnRunning
    val isOverlayRunning: StateFlow<Boolean> = repository.isOverlayRunning
    val selectedPackages: StateFlow<Set<String>> = repository.selectedPackages
    val httpsDecryptEnabled: StateFlow<Boolean> = repository.httpsDecryptEnabled
    val livePacketCount: StateFlow<Long> = repository.livePacketCount

    val recentTraffic: StateFlow<List<TrafficRecord>> = repository.recentTraffic.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )
    val mediaTraffic: StateFlow<List<TrafficRecord>> = repository.mediaTraffic.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )
    val appStats: StateFlow<List<AppUsageStat>> = repository.appStats.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )
    val domainStats: StateFlow<List<DomainStat>> = repository.domainStats.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )
    val categoryStats: StateFlow<List<CategoryStat>> = repository.categoryStats.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )
    val overallSummary: StateFlow<OverallSummary> = repository.overallSummary.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        OverallSummary(0, 0, 0, 0, 0, 0)
    )

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    init {
        loadInstalledApps()
    }

    fun loadInstalledApps() {
        viewModelScope.launch(Dispatchers.IO) {
            val pm = app.packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val activities = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
            val myPkg = app.packageName
            val list = activities
                .mapNotNull { ri ->
                    val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
                    if (pkg == myPkg) return@mapNotNull null
                    val label = ri.loadLabel(pm)?.toString() ?: pkg
                    val icon = try { ri.loadIcon(pm) } catch (_: Exception) { null }
                    InstalledAppInfo(pkg, label, icon)
                }
                .distinctBy { it.packageName }
                .sortedBy { it.appName.lowercase() }
            _installedApps.value = list
        }
    }

    fun toggleAppSelection(packageName: String) {
        repository.togglePackage(packageName)
    }

    fun selectSingleApp(packageName: String) {
        repository.selectSinglePackage(packageName)
    }

    fun clearSelection() {
        repository.clearSelectedPackages()
    }

    fun setHttpsDecrypt(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            if (enabled) {
                certAuthority.ensureCaReady()
            }
            repository.setHttpsDecryptEnabled(enabled)
        }
    }

    fun clearLogs() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.clearAllRecords()
        }
    }

    fun getLaunchIntent(packageName: String): Intent? {
        return app.packageManager.getLaunchIntentForPackage(packageName)
    }
}
