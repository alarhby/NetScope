package com.netscope.inspector

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.netscope.inspector.ui.MainViewModel
import com.netscope.inspector.ui.screens.AnalyticsScreen
import com.netscope.inspector.ui.screens.AppsScreen
import com.netscope.inspector.ui.screens.LogsScreen
import com.netscope.inspector.ui.screens.MediaScreen
import com.netscope.inspector.ui.screens.SettingsScreen
import com.netscope.inspector.ui.theme.NetColors
import com.netscope.inspector.ui.theme.NetScopeTheme
import com.netscope.inspector.vpn.CaptureVpnService

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private var pendingLaunchPackage: String? = null

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            startCaptureService()
            launchPendingAppIfAny()
        } else {
            pendingLaunchPackage = null
            Toast.makeText(this, "يلزم منح إذن VPN المحلي لبدء المراقبة", Toast.LENGTH_LONG).show()
        }
    }

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    private val exportCaLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/x-x509-ca-cert")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        val pem = viewModel.certAuthority.getCaCertificatePem()
        if (pem == null) {
            Toast.makeText(this, "تعذّر إنشاء شهادة CA المحلية", Toast.LENGTH_SHORT).show()
            return@registerForActivityResult
        }
        try {
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(pem.toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(this, "تم حفظ الشهادة بنجاح — ثبّتها من إعدادات الأمان", Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            Toast.makeText(this, "فشل حفظ ملف الشهادة", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            NetScopeTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

                    val apps by viewModel.installedApps.collectAsState()
                    val selectedPackages by viewModel.selectedPackages.collectAsState()
                    val isVpnRunning by viewModel.isVpnRunning.collectAsState()
                    val livePacketCount by viewModel.livePacketCount.collectAsState()
                    val recentTraffic by viewModel.recentTraffic.collectAsState()
                    val mediaTraffic by viewModel.mediaTraffic.collectAsState()
                    val appStats by viewModel.appStats.collectAsState()
                    val domainStats by viewModel.domainStats.collectAsState()
                    val categoryStats by viewModel.categoryStats.collectAsState()
                    val summary by viewModel.overallSummary.collectAsState()
                    val httpsDecrypt by viewModel.httpsDecryptEnabled.collectAsState()

                    val navItems = listOf(
                        "التطبيقات" to Icons.Default.Home,
                        "السجل" to Icons.Default.List,
                        "الوسائط" to Icons.Default.PlayArrow,
                        "التحليل" to Icons.Default.Info,
                        "الإعدادات" to Icons.Default.Settings
                    )

                    Scaffold(
                        containerColor = NetColors.Bg,
                        bottomBar = {
                            NavigationBar(containerColor = NetColors.Surface) {
                                navItems.forEachIndexed { index, (label, icon) ->
                                    NavigationBarItem(
                                        selected = selectedTab == index,
                                        onClick = { selectedTab = index },
                                        icon = { Icon(icon, contentDescription = label) },
                                        label = { Text(label, fontSize = 11.sp) },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = NetColors.Primary,
                                            selectedTextColor = NetColors.Primary,
                                            indicatorColor = NetColors.Primary.copy(alpha = 0.16f),
                                            unselectedIconColor = NetColors.TextSecondary,
                                            unselectedTextColor = NetColors.TextSecondary
                                        )
                                    )
                                }
                            }
                        }
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            when (selectedTab) {
                                0 -> AppsScreen(
                                    apps = apps,
                                    selectedPackages = selectedPackages,
                                    isVpnRunning = isVpnRunning,
                                    livePacketCount = livePacketCount,
                                    onToggleApp = { viewModel.toggleAppSelection(it) },
                                    onClearSelection = { viewModel.clearSelection() },
                                    onStartVpn = { prepareAndStartVpn(null) },
                                    onStopVpn = { stopCaptureService() },
                                    onLaunchAndMonitor = { pkg ->
                                        viewModel.selectSingleApp(pkg)
                                        if (isVpnRunning) {
                                            stopCaptureService()
                                        }
                                        prepareAndStartVpn(pkg)
                                    }
                                )
                                1 -> LogsScreen(records = recentTraffic)
                                2 -> MediaScreen(mediaRecords = mediaTraffic)
                                3 -> AnalyticsScreen(
                                    summary = summary,
                                    appStats = appStats,
                                    categoryStats = categoryStats,
                                    domainStats = domainStats
                                )
                                4 -> SettingsScreen(
                                    httpsDecryptEnabled = httpsDecrypt,
                                    isVpnRunning = isVpnRunning,
                                    onToggleHttpsDecrypt = { viewModel.setHttpsDecrypt(it) },
                                    onExportCaCert = { exportCaLauncher.launch("NetScope_CA.crt") },
                                    onClearLogs = {
                                        viewModel.clearLogs()
                                        Toast.makeText(this@MainActivity, "تم مسح السجل", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun prepareAndStartVpn(launchPkg: String?) {
        pendingLaunchPackage = launchPkg
        val prepIntent = VpnService.prepare(this)
        if (prepIntent != null) {
            vpnPermissionLauncher.launch(prepIntent)
        } else {
            startCaptureService()
            launchPendingAppIfAny()
        }
    }

    private fun startCaptureService() {
        val intent = Intent(this, CaptureVpnService::class.java).apply {
            action = CaptureVpnService.ACTION_START
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun stopCaptureService() {
        val intent = Intent(this, CaptureVpnService::class.java).apply {
            action = CaptureVpnService.ACTION_STOP
        }
        startService(intent)
    }

    private fun launchPendingAppIfAny() {
        val pkg = pendingLaunchPackage ?: return
        pendingLaunchPackage = null
        val launchIntent = viewModel.getLaunchIntent(pkg)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launchIntent)
        } else {
            Toast.makeText(this, "تعذّر تشغيل التطبيق المختار", Toast.LENGTH_SHORT).show()
        }
    }
}
