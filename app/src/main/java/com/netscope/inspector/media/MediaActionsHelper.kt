package com.netscope.inspector.media

import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.webkit.URLUtil
import android.widget.Toast
import com.netscope.inspector.analysis.MediaDetector
import com.netscope.inspector.data.TrafficRecord

object MediaActionsHelper {

    fun guessMimeType(record: TrafficRecord): String {
        val ct = record.contentType.substringBefore(";").trim()
        if (ct.isNotBlank() && ct.contains("/")) return ct
        return when (record.mediaType) {
            MediaDetector.HLS -> "application/x-mpegURL"
            MediaDetector.DASH -> "application/dash+xml"
            MediaDetector.VIDEO -> "video/*"
            MediaDetector.AUDIO -> "audio/*"
            MediaDetector.IMAGE -> "image/*"
            else -> "*/*"
        }
    }

    fun playMedia(context: Context, record: TrafficRecord) {
        val url = record.fullUrl.ifBlank { return }
        if (!url.startsWith("http")) {
            Toast.makeText(context, "الرابط غير قابل للتشغيل المباشر", Toast.LENGTH_SHORT).show()
            return
        }
        val mime = guessMimeType(record)
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(url), mime)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(intent, "تشغيل الوسائط عبر").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        } catch (_: Exception) {
            try {
                val fallback = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
            } catch (_: Exception) {
                Toast.makeText(context, "تعذّر تشغيل الرابط", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun saveMedia(context: Context, record: TrafficRecord) {
        val url = record.fullUrl.ifBlank { return }
        if (!url.startsWith("http")) {
            Toast.makeText(context, "الرابط غير قابل للحفظ المباشر", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val mime = guessMimeType(record)
            var fileName = URLUtil.guessFileName(url, null, mime)
            if (fileName.isBlank() || fileName == "downloadfile.bin") {
                val ext = when (record.mediaType) {
                    MediaDetector.HLS -> "m3u8"
                    MediaDetector.DASH -> "mpd"
                    MediaDetector.VIDEO -> "mp4"
                    MediaDetector.AUDIO -> "mp3"
                    MediaDetector.IMAGE -> "jpg"
                    else -> "bin"
                }
                fileName = "netscope_${System.currentTimeMillis()}.$ext"
            }

            val req = DownloadManager.Request(Uri.parse(url))
                .setTitle("NetScope: $fileName")
                .setDescription(record.host.ifBlank { url })
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "NetScope/$fileName")
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)

            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(req)
            Toast.makeText(context, "بدأ الحفظ في التنزيلات/NetScope ($fileName)", Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            Toast.makeText(context, "تعذّر بدء التحميل — جرب فتح الرابط أو نسخه", Toast.LENGTH_SHORT).show()
        }
    }

    fun copyUrl(context: Context, record: TrafficRecord) {
        val text = record.fullUrl.ifBlank { record.host }
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("NetScope URL", text))
        Toast.makeText(context, "تم نسخ الرابط", Toast.LENGTH_SHORT).show()
    }
}
