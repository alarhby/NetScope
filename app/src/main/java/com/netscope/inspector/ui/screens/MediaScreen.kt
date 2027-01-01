package com.netscope.inspector.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netscope.inspector.analysis.MediaDetector
import com.netscope.inspector.data.TrafficRecord
import com.netscope.inspector.ui.theme.NetColors
import com.netscope.inspector.ui.theme.formatBytes
import com.netscope.inspector.ui.theme.formatTime

@Composable
fun MediaScreen(
    mediaRecords: List<TrafficRecord>
) {
    var selectedType by remember { mutableStateOf("ALL") }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val types = listOf(
        "ALL" to "الكل",
        MediaDetector.HLS to "HLS (m3u8)",
        MediaDetector.DASH to "DASH (mpd)",
        MediaDetector.VIDEO to "فيديو (MP4/TS)",
        MediaDetector.AUDIO to "صوت",
        MediaDetector.IMAGE to "صور"
    )

    val filtered = remember(mediaRecords, selectedType) {
        if (selectedType == "ALL") mediaRecords
        else mediaRecords.filter { it.mediaType == selectedType }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NetColors.Bg)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(
            text = "الفيديوهات والوسائط المكتشفة (${filtered.size})",
            color = NetColors.TextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp
        )
        Text(
            text = "يكتشف تلقائيًا بثوث HLS (.m3u8) و DASH (.mpd) وملفات الفيديو والصوت",
            color = NetColors.TextSecondary,
            fontSize = 12.sp
        )
        Spacer(Modifier.height(10.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            types.forEach { (key, label) ->
                FilterChip(
                    selected = selectedType == key,
                    onClick = { selectedType = key },
                    label = { Text(label, fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = NetColors.Purple.copy(alpha = 0.22f),
                        selectedLabelColor = NetColors.Purple,
                        containerColor = NetColors.Surface,
                        labelColor = NetColors.TextSecondary
                    )
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        if (filtered.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                Text(
                    text = "لم يتم اكتشاف روابط وسائط بعد.\nلمعرفة الروابط الكاملة للفيديوهات عبر HTTPS، فعّل فك التشفير من الإعدادات وثبّت شهادة CA.",
                    color = NetColors.TextSecondary,
                    fontSize = 13.sp
                )
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filtered, key = { it.id }) { item ->
                    val color = NetColors.mediaColor(item.mediaType)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(NetColors.Surface)
                            .border(1.dp, color.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            BadgeChip(
                                text = MediaDetector.arabicLabel(item.mediaType),
                                color = color
                            )
                            Text(
                                text = "${item.appName} • ${formatTime(item.timestamp)}",
                                color = NetColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = item.fullUrl.ifBlank { item.host },
                            color = NetColors.TextPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${item.contentType.ifBlank { item.protocol }} • ${formatBytes(item.bytesReceived)}",
                                color = NetColors.TextSecondary,
                                fontSize = 11.sp
                            )
                            Row {
                                TextButton(onClick = {
                                    clipboard.setText(AnnotatedString(item.fullUrl.ifBlank { item.host }))
                                }) {
                                    Text("نسخ", color = NetColors.Primary, fontSize = 12.sp)
                                }
                                if (item.fullUrl.startsWith("http")) {
                                    TextButton(onClick = {
                                        try {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.fullUrl)))
                                        } catch (_: Exception) {
                                        }
                                    }) {
                                        Text("فتح", color = NetColors.Secondary, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
