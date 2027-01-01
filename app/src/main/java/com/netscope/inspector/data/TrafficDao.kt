package com.netscope.inspector.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TrafficDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: TrafficRecord): Long

    @Update
    suspend fun update(record: TrafficRecord)

    @Query("UPDATE traffic_records SET bytesSent = :sent, bytesReceived = :received, durationMs = :durationMs, statusCode = CASE WHEN :statusCode > 0 THEN :statusCode ELSE statusCode END, note = CASE WHEN :note != '' THEN :note ELSE note END WHERE id = :id")
    suspend fun updateMetrics(
        id: Long,
        sent: Long,
        received: Long,
        durationMs: Long,
        statusCode: Int = 0,
        note: String = ""
    )

    @Query("SELECT * FROM traffic_records ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecent(limit: Int = 500): Flow<List<TrafficRecord>>

    @Query("SELECT * FROM traffic_records WHERE mediaType != 'NONE' ORDER BY timestamp DESC LIMIT :limit")
    fun observeMedia(limit: Int = 300): Flow<List<TrafficRecord>>

    @Query(
        """
        SELECT packageName, appName,
               COUNT(*) AS requestCount,
               COALESCE(SUM(bytesSent), 0) AS totalSent,
               COALESCE(SUM(bytesReceived), 0) AS totalReceived
        FROM traffic_records
        GROUP BY packageName, appName
        ORDER BY (totalSent + totalReceived) DESC
        LIMIT 20
        """
    )
    fun observeAppStats(): Flow<List<AppUsageStat>>

    @Query(
        """
        SELECT host, category,
               COUNT(*) AS requestCount,
               COALESCE(SUM(bytesSent + bytesReceived), 0) AS totalBytes
        FROM traffic_records
        WHERE host != ''
        GROUP BY host
        ORDER BY requestCount DESC
        LIMIT 30
        """
    )
    fun observeDomainStats(): Flow<List<DomainStat>>

    @Query(
        """
        SELECT category,
               COUNT(*) AS requestCount,
               COALESCE(SUM(bytesSent + bytesReceived), 0) AS totalBytes
        FROM traffic_records
        GROUP BY category
        ORDER BY requestCount DESC
        """
    )
    fun observeCategoryStats(): Flow<List<CategoryStat>>

    @Query(
        """
        SELECT
            COUNT(*) AS totalRequests,
            COALESCE(SUM(bytesSent), 0) AS totalSent,
            COALESCE(SUM(bytesReceived), 0) AS totalReceived,
            COUNT(DISTINCT CASE WHEN host != '' THEN host END) AS uniqueHosts,
            SUM(CASE WHEN mediaType != 'NONE' THEN 1 ELSE 0 END) AS mediaCount,
            SUM(CASE WHEN category IN ('AD', 'TRACKER') THEN 1 ELSE 0 END) AS adTrackerCount
        FROM traffic_records
        """
    )
    fun observeSummary(): Flow<OverallSummary>

    @Query("DELETE FROM traffic_records")
    suspend fun clearAll()
}
