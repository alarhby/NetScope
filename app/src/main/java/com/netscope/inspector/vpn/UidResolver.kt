package com.netscope.inspector.vpn

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Process
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap

data class AppIdentity(
    val packageName: String,
    val appName: String
)

class UidResolver(private val context: Context) {
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val pm = context.packageManager
    private val uidCache = ConcurrentHashMap<Int, AppIdentity>()
    private val pkgLabelCache = ConcurrentHashMap<String, String>()

    fun resolve(
        protocol: Int,
        srcIp: ByteArray,
        srcPort: Int,
        dstIp: ByteArray,
        dstPort: Int,
        selectedPackages: Set<String>
    ): AppIdentity {
        // Fast path if the user selected exactly one app to monitor
        if (selectedPackages.size == 1) {
            val pkg = selectedPackages.first()
            return AppIdentity(pkg, getAppLabel(pkg))
        }

        try {
            val local = InetSocketAddress(InetAddress.getByAddress(srcIp), srcPort)
            val remote = InetSocketAddress(InetAddress.getByAddress(dstIp), dstPort)
            val uid = cm.getConnectionOwnerUid(protocol, local, remote)
            if (uid != Process.INVALID_UID && uid >= 0) {
                return uidCache.getOrPut(uid) {
                    val pkgs = pm.getPackagesForUid(uid)
                    val pkg = pkgs?.firstOrNull() ?: "uid.$uid"
                    AppIdentity(pkg, getAppLabel(pkg))
                }
            }
        } catch (_: Exception) {
            // Fallback below
        }

        return AppIdentity("system", "النظام / تطبيق آخر")
    }

    fun getAppLabel(packageName: String): String {
        return pkgLabelCache.getOrPut(packageName) {
            try {
                val info = pm.getApplicationInfo(packageName, 0)
                pm.getApplicationLabel(info).toString()
            } catch (_: PackageManager.NameNotFoundException) {
                packageName
            }
        }
    }
}
