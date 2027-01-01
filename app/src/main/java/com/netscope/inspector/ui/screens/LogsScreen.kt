package com.netscope.inspector.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netscope.inspector.analysis.DomainClassifier
import com.netscope.inspector.analysis.MediaDetector
import com.netscope.inspector.data.TrafficRecord
import com.netscope.inspector.ui.theme.NetColors
import com.netscope.inspector.ui.theme.formatBytes
import com.netscope.inspector.ui.theme.formatTime

@Composable
fun LogsScreen(
    records: List<TrafficRecord>
) {
    var query by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf("ALL") }
    var selectedRecord by remember { mutableStateOf<TrafficRecord?>(null) }

    val filters = listOf(
        "ALL" to "الكل",
        "HTTP_HTTPS" to "HTTP/HTTPS",
        "DNS" to "DNS",
        DomainClassifier.AD to "إعلانات",
        DomainClassifier.TRACKER to "تتبع",
        DomainClassifier.MEDIA to "وسائط",
        DomainClassifier.CDN to "CDN"
    )

    val filtered = remember(records, query, selectedFilter) {
        val q = query.trim().lowercase()
        records.filter { r ->
            val matchesFilter = when (selectedFilter) {
                "ALL" -> true
                "HTTP_HTTPS" -> r.protocol == "HTTP" || r.protocol == "HTTPS"
                "DNS" -> r.protocol == "DNS"
                else -> r.category == selectedFilter
            }
            val matchesQuery = q.isEmpty() ||
                r.host.lowercase().contains(q) ||
                r.fullUrl.lowercase().contains(q) ||
                r.appName.lowercase().contains(q) ||
                r.protocol.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NetColors.Bg)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("ابحث بالنطاق، الرابط، أو اسم التطبيق...", color = NetColors.TextSecondary) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = NetColors.TextSecondary) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = NetColors.Primary,
                unfocusedBorderColor = NetColors.Border,
                focusedContainerColor = NetColors.Surface,
                unfocusedContainerColor = NetColors.Surface,
                focusedTextColor = NetColors.TextPrimary,
                unfocusedTextColor = NetColors.TextPrimary
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(8.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            filters.forEach { (key, label) ->
                FilterChip(
                    selected = selectedFilter == key,
                    onClick = { selectedFilter = key },
                    label = { Text(label, fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = NetColors.Primary.copy(alpha = 0.22f),
                        selectedLabelColor = NetColors.Primary,
                        containerColor = NetColors.Surface,
                        labelColor = NetColors.TextSecondary
                    )
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        if (filtered.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                Text(
                    text = "لا توجد طلبات مسجلة بعد.\nشغّل المراقبة من تبويب التطبيقات ثم افتح أي تطبيق.",
                    color = NetColors.TextSecondary,
                    fontSize = 14.sp
                )
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filtered, key = { it.id }) { record ->
                    TrafficRecordCard(record = record, onClick = { selectedRecord = record })
                }
            }
        }
    }

    selectedRecord?.let { rec ->
        RecordDetailDialog(record = rec, onDismiss = { selectedRecord = null })
    }
}

@Composable
private fun TrafficRecordCard(
    record: TrafficRecord,
    onClick: () -> Unit
) {
    val catColor = NetColors.categoryColor(record.category)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(NetColors.Surface)
            .border(1.dp, NetColors.Border, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BadgeChip(
                    text = if (record.method.isNotBlank()) "${record.protocol} ${record.method}" else record.protocol,
                    color = if (record.isDecrypted) NetColors.Primary else NetColors.Secondary
                )
                BadgeChip(
                    text = DomainClassifier.arabicLabel(record.category),
                    color = catColor
                )
                if (record.statusCode > 0) {
                    val codeColor = if (record.statusCode < 400) NetColors.Primary else NetColors.Danger
                    BadgeChip(text = record.statusCode.toString(), color = codeColor)
                }
            }
            Text(
                text = formatTime(record.timestamp),
                color = NetColors.TextSecondary,
                fontSize = 11.sp
            )
        }

        Spacer(Modifier.height(6.dp))
        Text(
            text = record.host.ifBlank { record.destIp },
            color = NetColors.TextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (record.path.isNotBlank()) {
            Text(
                text = record.path,
                color = NetColors.TextSecondary,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.height(6.dp))
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = record.appName,
                color = NetColors.Secondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "↑ ${formatBytes(record.bytesSent)}  ↓ ${formatBytes(record.bytesReceived)}",
                color = NetColors.TextSecondary,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
fun BadgeChip(text: String, color: androidx.compose.ui.graphics.Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun RecordDetailDialog(
    record: TrafficRecord,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NetColors.Surface,
        title = {
            Text(
                text = "${record.protocol} • ${record.host.ifBlank { record.destIp }}",
                color = NetColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                DetailRow("التطبيق", "${record.appName} (${record.packageName})")
                DetailRow("الرابط الكامل", record.fullUrl.ifBlank { record.host })
                DetailRow("الوجهة", "${record.destIp}:${record.destPort}")
                DetailRow("التصنيف", DomainClassifier.arabicLabel(record.category))
                if (record.mediaType != MediaDetector.NONE) {
                    DetailRow("نوع الوسائط", MediaDetector.arabicLabel(record.mediaType))
                }
                if (record.statusCode > 0) {
                    DetailRow("رمز الحالة", "${record.statusCode} (${record.contentType})")
                }
                DetailRow(
                    "البيانات",
                    "مرسلة: ${formatBytes(record.bytesSent)} | مستقبلة: ${formatBytes(record.bytesReceived)} | المدة: ${record.durationMs} ms"
                )
                DetailRow("حالة التشفير", if (record.isDecrypted) "مفكوك التشفير (MITM)" else "مشفّر / مباشر")
                if (record.note.isNotBlank()) {
                    DetailRow("ملاحظة", record.note)
                }
                if (record.requestHeaders.isNotBlank()) {
                    CodeBlock("ترويسات الطلب (Request Headers)", record.requestHeaders)
                }
                if (record.responseHeaders.isNotBlank()) {
                    CodeBlock("ترويسات الاستجابة (Response Headers)", record.responseHeaders)
                }
                if (record.requestBodyPreview.isNotBlank()) {
                    CodeBlock("معاينة الطلب", record.requestBodyPreview)
                }
                if (record.responseBodyPreview.isNotBlank()) {
                    CodeBlock("معاينة الاستجابة", record.responseBodyPreview)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(record.fullUrl.ifBlank { record.host }))
                onDismiss()
            }) {
                Text("نسخ الرابط", color = NetColors.Primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("إغلاق", color = NetColors.TextSecondary)
            }
        }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column {
        Text(label, color = NetColors.TextSecondary, fontSize = 11.sp)
        Text(value, color = NetColors.TextPrimary, fontSize = 13.sp)
    }
}

@Composable
private fun CodeBlock(title: String, content: String) {
    Column {
        Text(title, color = NetColors.Secondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(NetColors.Bg)
                .padding(8.dp)
        ) {
            Text(
                text = content,
                color = NetColors.TextPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )
        }
    }
}
