package com.netscope.inspector.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netscope.inspector.ui.theme.NetColors

@Composable
fun SettingsScreen(
    httpsDecryptEnabled: Boolean,
    isVpnRunning: Boolean,
    isOverlayRunning: Boolean,
    onToggleOverlay: (Boolean) -> Unit,
    onToggleHttpsDecrypt: (Boolean) -> Unit,
    onExportCaCert: () -> Unit,
    onClearLogs: () -> Unit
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
            text = "الإعدادات وفك تشفير HTTPS",
            color = NetColors.TextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp
        )

        // Floating Overlay Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(NetColors.Surface)
                .border(1.dp, NetColors.Border, RoundedCornerShape(14.dp))
                .padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "الأيقونة الطافية فوق جميع التطبيقات",
                        color = NetColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = "تظهر قائمة سريعة للوصول إلى جميع مميزات NetScope والوسائط المكتشفة مع التشغيل والحفظ والبث للتلفاز.",
                        color = NetColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
                Switch(
                    checked = isOverlayRunning,
                    onCheckedChange = onToggleOverlay,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF062016),
                        checkedTrackColor = NetColors.Primary
                    )
                )
            }
        }

        // Optional HTTPS Decryption Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(NetColors.Surface)
                .border(1.dp, NetColors.Border, RoundedCornerShape(14.dp))
                .padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "فك تشفير HTTPS الاختياري (MITM)",
                        color = NetColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = "عند التفعيل، تظهر الروابط الكاملة، الترويسات، وروابط الفيديو (.m3u8 / .mp4) داخل HTTPS.",
                        color = NetColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
                Switch(
                    checked = httpsDecryptEnabled,
                    onCheckedChange = onToggleHttpsDecrypt,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF062016),
                        checkedTrackColor = NetColors.Primary
                    )
                )
            }

            if (isVpnRunning) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "ملاحظة: لتطبيق التغيير على الجلسات الجديدة، أعد تشغيل المراقبة من تبويب التطبيقات.",
                    color = NetColors.Warning,
                    fontSize = 11.sp
                )
            }

            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onExportCaCert,
                colors = ButtonDefaults.buttonColors(
                    containerColor = NetColors.Secondary,
                    contentColor = Color(0xFF061B2E)
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("تصدير شهادة الفحص المحلية (NetScope_CA.crt)", fontWeight = FontWeight.Bold)
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = "خطوات تثبيت الشهادة على Android:\n" +
                    "1. اضغط «تصدير شهادة الفحص» واحفظ الملف في التنزيلات.\n" +
                    "2. افتح إعدادات الجهاز ← الأمان والخصوصية ← التشفير وبيانات الاعتماد ← تثبيت شهادة ← شهادة CA.\n" +
                    "3. اختر ملف NetScope_CA.crt.\n" +
                    "ملاحظة: في Android 7+ بعض التطبيقات ترفض شهادات المستخدم (Certificate Pinning)، وفي هذه الحالة يعرض التطبيق النطاق دائمًا عبر SNI/DNS.",
                color = NetColors.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
        }

        // Experimental Container Roadmap Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(NetColors.Surface)
                .border(1.dp, NetColors.Warning.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                .padding(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BadgeChip(text = "المرحلة الثانية • تجريبي", color = NetColors.Warning)
                Text(
                    text = "وضع الحاوية الافتراضية",
                    color = NetColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "النسخة الحالية تعتمد على محرك VpnService محلي ثابت ومتوافق مع Android 10 إلى 15، مع ميزة «تشغيل ومراقبة» لفتح أي تطبيق مباشرة تحت المراقبة.\n" +
                    "في المرحلة التجريبية القادمة سيتم دعم عزل التطبيقات داخل حاوية افتراضية منفصلة لحقن الثقة بالشهادة للتطبيقات التي تقبل ذلك.",
                color = NetColors.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
        }

        // Data management
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(NetColors.Surface)
                .border(1.dp, NetColors.Border, RoundedCornerShape(14.dp))
                .padding(14.dp)
        ) {
            Text(
                text = "إدارة السجل المحلي",
                color = NetColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "تُحفظ جميع الطلبات محليًا على جهازك فقط في قاعدة بيانات Room ولا تُرسل لأي خادم خارجي.",
                color = NetColors.TextSecondary,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onClearLogs,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("مسح جميع السجلات المحفوظة", color = NetColors.Danger, fontWeight = FontWeight.Bold)
            }
        }
    }
}
