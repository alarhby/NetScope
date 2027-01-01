package com.netscope.inspector.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netscope.inspector.analysis.DomainClassifier
import com.netscope.inspector.data.AppUsageStat
import com.netscope.inspector.data.CategoryStat
import com.netscope.inspector.data.DomainStat
import com.netscope.inspector.data.OverallSummary
import com.netscope.inspector.ui.theme.NetColors
import com.netscope.inspector.ui.theme.formatBytes

@Composable
fun AnalyticsScreen(
    summary: OverallSummary,
    appStats: List<AppUsageStat>,
    categoryStats: List<CategoryStat>,
    domainStats: List<DomainStat>
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(NetColors.Bg)
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(
            text = "لوحة التحليل واستهلاك البيانات",
            color = NetColors.TextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp
        )

        // KPI Row 1
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            KpiCard("إجمالي الطلبات", summary.totalRequests.toString(), NetColors.Primary, Modifier.weight(1f))
            KpiCard("النطاقات الفريدة", summary.uniqueHosts.toString(), NetColors.Secondary, Modifier.weight(1f))
        }
        // KPI Row 2
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            KpiCard("البيانات المستقبلة", formatBytes(summary.totalReceived), NetColors.Purple, Modifier.weight(1f))
            KpiCard("البيانات المرسلة", formatBytes(summary.totalSent), NetColors.Warning, Modifier.weight(1f))
        }
        // KPI Row 3
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            KpiCard("إعلانات وتتبع", summary.adTrackerCount.toString(), NetColors.Danger, Modifier.weight(1f))
            KpiCard("وسائط وفيديو", summary.mediaCount.toString(), NetColors.Purple, Modifier.weight(1f))
        }

        // Chart 1: Data usage per app (Horizontal bar chart)
        SectionCard(title = "استهلاك البيانات حسب التطبيق") {
            if (appStats.isEmpty()) {
                Text("لا توجد بيانات بعد", color = NetColors.TextSecondary, fontSize = 13.sp)
            } else {
                val maxBytes = appStats.maxOf { (it.totalSent + it.totalReceived).coerceAtLeast(1L) }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    appStats.take(8).forEach { stat ->
                        val total = stat.totalSent + stat.totalReceived
                        val ratio = (total.toFloat() / maxBytes.toFloat()).coerceIn(0.04f, 1f)
                        Column {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "${stat.appName} (${stat.requestCount})",
                                    color = NetColors.TextPrimary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = formatBytes(total),
                                    color = NetColors.Primary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                            ) {
                                drawRoundRect(
                                    color = NetColors.Bg,
                                    size = size,
                                    cornerRadius = CornerRadius(8f, 8f)
                                )
                                drawRoundRect(
                                    color = NetColors.Primary,
                                    size = Size(size.width * ratio, size.height),
                                    cornerRadius = CornerRadius(8f, 8f)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Chart 2: Category Donut Breakdown
        SectionCard(title = "تصنيف الاتصالات (إعلانات، تتبع، CDN، وسائط)") {
            if (categoryStats.isEmpty()) {
                Text("لا توجد بيانات بعد", color = NetColors.TextSecondary, fontSize = 13.sp)
            } else {
                val totalCount = categoryStats.sumOf { it.requestCount }.coerceAtLeast(1)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Canvas(modifier = Modifier.size(120.dp)) {
                        var startAngle = -90f
                        val stroke = Stroke(width = 24f)
                        val inset = 14f
                        val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                        categoryStats.forEach { cs ->
                            val sweep = (cs.requestCount.toFloat() / totalCount.toFloat()) * 360f
                            drawArc(
                                color = NetColors.categoryColor(cs.category),
                                startAngle = startAngle,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = Offset(inset, inset),
                                size = arcSize,
                                style = stroke
                            )
                            startAngle += sweep
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                        categoryStats.forEach { cs ->
                            val pct = (cs.requestCount * 100) / totalCount
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(NetColors.categoryColor(cs.category))
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = DomainClassifier.arabicLabel(cs.category),
                                        color = NetColors.TextPrimary,
                                        fontSize = 12.sp
                                    )
                                }
                                Text(
                                    text = "${cs.requestCount} ($pct%)",
                                    color = NetColors.TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        // Top Domains
        SectionCard(title = "أكثر النطاقات التي تتصل بها التطبيقات") {
            if (domainStats.isEmpty()) {
                Text("لا توجد نطاقات مسجلة بعد", color = NetColors.TextSecondary, fontSize = 13.sp)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    domainStats.take(15).forEach { ds ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ds.host,
                                    color = NetColors.TextPrimary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${DomainClassifier.arabicLabel(ds.category)} • ${formatBytes(ds.totalBytes)}",
                                    color = NetColors.categoryColor(ds.category),
                                    fontSize = 11.sp
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            BadgeChip(text = "${ds.requestCount} طلب", color = NetColors.Secondary)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun KpiCard(title: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(NetColors.Surface)
            .border(1.dp, NetColors.Border, RoundedCornerShape(14.dp))
            .padding(12.dp)
    ) {
        Text(title, color = NetColors.TextSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        Text(value, color = accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(NetColors.Surface)
            .border(1.dp, NetColors.Border, RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        Text(title, color = NetColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Spacer(Modifier.height(12.dp))
        content()
    }
}
