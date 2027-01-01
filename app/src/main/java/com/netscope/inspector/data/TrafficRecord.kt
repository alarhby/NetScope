package com.netscope.inspector.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "traffic_records",
    indices = [
        Index(value = ["timestamp"]),
        Index(value = ["packageName"]),
        Index(value = ["host"]),
        Index(value = ["category"]),
        Index(value = ["mediaType"])
    ]
)
data class TrafficRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val packageName: String = "",
    val appName: String = "غير معروف",
    val protocol: String = "TCP", // HTTP, HTTPS, TCP, UDP, DNS
    val method: String = "",      // GET, POST, CONNECT, DNS...
    val host: String = "",
    val path: String = "",
    val fullUrl: String = "",
    val statusCode: Int = 0,
    val contentType: String = "",
    val requestHeaders: String = "",
    val responseHeaders: String = "",
    val requestBodyPreview: String = "",
    val responseBodyPreview: String = "",
    val bytesSent: Long = 0,
    val bytesReceived: Long = 0,
    val durationMs: Long = 0,
    val category: String = "OTHER", // AD, TRACKER, CDN, MEDIA, API, SOCIAL, OTHER
    val mediaType: String = "NONE", // NONE, HLS, DASH, VIDEO, AUDIO, IMAGE
    val isDecrypted: Boolean = false,
    val destIp: String = "",
    val destPort: Int = 0,
    val note: String = ""
)

data class AppUsageStat(
    val packageName: String,
    val appName: String,
    val requestCount: Int,
    val totalSent: Long,
    val totalReceived: Long
)

data class DomainStat(
    val host: String,
    val category: String,
    val requestCount: Int,
    val totalBytes: Long
)

data class CategoryStat(
    val category: String,
    val requestCount: Int,
    val totalBytes: Long
)

data class OverallSummary(
    val totalRequests: Int,
    val totalSent: Long,
    val totalReceived: Long,
    val uniqueHosts: Int,
    val mediaCount: Int,
    val adTrackerCount: Int
)
