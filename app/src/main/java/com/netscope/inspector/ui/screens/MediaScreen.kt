package com.netscope.inspector.ui.screens

import android.widget.Toast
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netscope.inspector.analysis.MediaDetector
import com.netscope.inspector.data.TrafficRecord
import com.netscope.inspector.media.DlnaDevice
import com.netscope.inspector.media.MediaActionsHelper
import com.netscope.inspector.media.TvCastManager
import com.netscope.inspector.ui.theme.NetColors
import com.netscope.inspector.ui.theme.formatBytes
import com.netscope.inspector.ui.theme.formatTime
import kotlinx.coroutines.launch

@Composable
fun MediaScreen(
    mediaRecords: List<TrafficRecord>
) {
    var selectedType by remember { mutableStateOf("ALL") }
    var castTargetRecord by remember { mutableStateOf<TrafficRecord?>(null) }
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
            text = "تشغيل، حفظ على الجهاز، أو بث مباشر إلى التلفاز (Smart TV / DLNA / Cast)",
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
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "${item.contentType.ifBlank { item.protocol }} • ${formatBytes(item.bytesReceived)}",
                            color = NetColors.TextSecondary,
                            fontSize = 11.sp
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = { MediaActionsHelper.playMedia(context, item) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = NetColors.Primary,
                                    contentColor = Color(0xFF062016)
                                ),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("▶ تشغيل", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = { MediaActionsHelper.saveMedia(context, item) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = NetColors.Secondary,
                                    contentColor = Color(0xFF061B2E)
                                ),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("⬇ حفظ", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = { castTargetRecord = item },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = NetColors.Warning,
                                    contentColor = Color(0xFF231700)
                                ),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("📺 تلفاز", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.End,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            TextButton(onClick = { MediaActionsHelper.copyUrl(context, item) }) {
                                Text("نسخ الرابط", color = NetColors.TextSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    castTargetRecord?.let { target ->
        TvCastDialog(
            record = target,
            onDismiss = { castTargetRecord = null }
        )
    }
}

@Composable
private fun TvCastDialog(
    record: TrafficRecord,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(true) }
    var devices by remember { mutableStateOf<List<DlnaDevice>>(emptyList()) }
    var scanTrigger by remember { mutableStateOf(0) }

    LaunchedEffect(scanTrigger) {
        scanning = true
        devices = TvCastManager.discoverTvDevices(context)
        scanning = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NetColors.Surface,
        title = {
            Text(
                text = "البث إلى جهاز تلفاز (Smart TV)",
                color = NetColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = record.fullUrl.ifBlank { record.host },
                    color = NetColors.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (scanning) {
                    Text(
                        text = "جاري البحث عن أجهزة التلفاز (DLNA / UPnP) على شبكة Wi-Fi...",
                        color = NetColors.Warning,
                        fontSize = 13.sp
                    )
                } else if (devices.isEmpty()) {
                    Text(
                        text = "لم يتم العثور على تلفاز DLNA على نفس شبكة Wi-Fi.\nيمكنك البث عبر تطبيق بث خارجي أو إعدادات بث الشاشة.",
                        color = NetColors.TextSecondary,
                        fontSize = 12.sp
                    )
                } else {
                    Text("اختر الشاشة لبدء البث:", color = NetColors.Primary, fontSize = 13.sp)
                    devices.forEach { tv ->
                        Button(
                            onClick = {
                                scope.launch {
                                    val ok = TvCastManager.castToDevice(tv, record.fullUrl, record.appName)
                                    Toast.makeText(
                                        context,
                                        if (ok) "تم بدء البث على ${tv.friendlyName}" else "تعذّر البث إلى ${tv.friendlyName}",
                                        Toast.LENGTH_LONG
                                    ).show()
                                    if (ok) onDismiss()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NetColors.Primary,
                                contentColor = Color(0xFF062016)
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("📺  ${tv.friendlyName}", fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = {
                        TvCastManager.shareToCastApp(
                            context,
                            record.fullUrl,
                            MediaActionsHelper.guessMimeType(record)
                        )
                        onDismiss()
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("فتح في تطبيق بث (Web Video Caster / VLC)", color = NetColors.Secondary, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        TvCastManager.openSystemCastSettings(context)
                        onDismiss()
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("إعدادات بث الشاشة (Android Cast)", color = NetColors.Purple, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { scanTrigger++ }) {
                Text("إعادة البحث", color = NetColors.Primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("إغلاق", color = NetColors.TextSecondary)
            }
        }
    )
}
