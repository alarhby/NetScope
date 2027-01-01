package com.netscope.inspector.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netscope.inspector.ui.InstalledAppInfo
import com.netscope.inspector.ui.theme.NetColors

@Composable
fun AppsScreen(
    apps: List<InstalledAppInfo>,
    selectedPackages: Set<String>,
    isVpnRunning: Boolean,
    isOverlayRunning: Boolean,
    livePacketCount: Long,
    onToggleApp: (String) -> Unit,
    onClearSelection: () -> Unit,
    onStartVpn: () -> Unit,
    onStopVpn: () -> Unit,
    onToggleOverlay: () -> Unit,
    onLaunchAndMonitor: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }

    val filtered = remember(apps, query, selectedPackages) {
        val q = query.trim().lowercase()
        apps.filter {
            q.isEmpty() || it.appName.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }.sortedByDescending { selectedPackages.contains(it.packageName) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NetColors.Bg)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Status & Control Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(NetColors.Surface)
                .border(
                    1.dp,
                    if (isVpnRunning) NetColors.Primary.copy(alpha = 0.6f) else NetColors.Border,
                    RoundedCornerShape(16.dp)
                )
                .padding(16.dp)
        ) {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(if (isVpnRunning) NetColors.Primary else NetColors.TextSecondary)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isVpnRunning) "المراقبة نشطة (VPN محلي)" else "المراقبة متوقفة",
                            color = NetColors.TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                    }
                    if (isVpnRunning) {
                        Text(
                            text = "$livePacketCount حزمة",
                            color = NetColors.Primary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (selectedPackages.isEmpty()) {
                        "لم يتم تحديد تطبيق معيّن — سيتم مراقبة جميع تطبيقات الجهاز عند التشغيل"
                    } else {
                        "التطبيقات المحددة للمراقبة: ${selectedPackages.size} تطبيق"
                    },
                    color = NetColors.TextSecondary,
                    fontSize = 12.sp
                )

                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { if (isVpnRunning) onStopVpn() else onStartVpn() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isVpnRunning) NetColors.Danger else NetColors.Primary,
                            contentColor = if (isVpnRunning) Color.White else Color(0xFF062016)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = if (isVpnRunning) "إيقاف المراقبة" else "بدء المراقبة",
                            fontWeight = FontWeight.Bold
                        )
                    }
                    OutlinedButton(
                        onClick = onToggleOverlay,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = if (isOverlayRunning) "إخفاء الطافية" else "الأيقونة الطافية",
                            color = if (isOverlayRunning) NetColors.Warning else NetColors.Secondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (selectedPackages.isNotEmpty() && !isVpnRunning) {
                        OutlinedButton(
                            onClick = onClearSelection,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("الكل", color = NetColors.TextPrimary)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("ابحث عن تطبيق لمراقبته...", color = NetColors.TextSecondary) },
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

        Spacer(Modifier.height(10.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(filtered, key = { it.packageName }) { appInfo ->
                val isSelected = selectedPackages.contains(appInfo.packageName)
                AppRow(
                    app = appInfo,
                    selected = isSelected,
                    onToggle = { onToggleApp(appInfo.packageName) },
                    onLaunchAndMonitor = { onLaunchAndMonitor(appInfo.packageName) }
                )
            }
        }
    }
}

@Composable
private fun AppRow(
    app: InstalledAppInfo,
    selected: Boolean,
    onToggle: () -> Unit,
    onLaunchAndMonitor: () -> Unit
) {
    val bitmap = remember(app.packageName) {
        app.icon?.let { drawableToBitmap(it) }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) NetColors.SurfaceElevated else NetColors.Surface)
            .border(
                1.dp,
                if (selected) NetColors.Primary.copy(alpha = 0.5f) else NetColors.Border,
                RoundedCornerShape(12.dp)
            )
            .clickable { onToggle() }
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Checkbox(
            checked = selected,
            onCheckedChange = { onToggle() },
            colors = CheckboxDefaults.colors(
                checkedColor = NetColors.Primary,
                uncheckedColor = NetColors.TextSecondary
            )
        )
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = app.appName,
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(8.dp))
            )
        } else {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(NetColors.Border)
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.appName,
                color = NetColors.TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = app.packageName,
                color = NetColors.TextSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(6.dp))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(NetColors.Secondary.copy(alpha = 0.16f))
                .clickable { onLaunchAndMonitor() }
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = "تشغيل ومراقبة",
                    tint = NetColors.Secondary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(2.dp))
                Text(
                    text = "تشغيل",
                    color = NetColors.Secondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

private fun drawableToBitmap(drawable: Drawable): Bitmap {
    val w = drawable.intrinsicWidth.takeIf { it > 0 }?.coerceAtMost(96) ?: 96
    val h = drawable.intrinsicHeight.takeIf { it > 0 }?.coerceAtMost(96) ?: 96
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    drawable.setBounds(0, 0, canvas.width, canvas.height)
    drawable.draw(canvas)
    return bmp
}
