package com.netscope.inspector.media

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.provider.Settings
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

data class DlnaDevice(
    val friendlyName: String,
    val locationUrl: String,
    val avTransportControlUrl: String
)

/**
 * Discovers DLNA / UPnP Smart TVs on the local Wi-Fi network via SSDP
 * and casts media URLs directly via UPnP AVTransport SOAP requests.
 * Also provides fallbacks to Android System Cast settings and external Cast apps.
 */
object TvCastManager {

    private const val SSDP_ADDR = "239.255.255.250"
    private const val SSDP_PORT = 1900

    suspend fun discoverTvDevices(context: Context, timeoutMs: Int = 2500): List<DlnaDevice> =
        withContext(Dispatchers.IO) {
            val foundLocations = LinkedHashSet<String>()
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lock = wifi?.createMulticastLock("netscope_ssdp")?.apply {
                setReferenceCounted(true)
                try { acquire() } catch (_: Exception) {}
            }

            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket()
                socket.soTimeout = 700
                socket.broadcast = true

                val searchMsg = buildString {
                    append("M-SEARCH * HTTP/1.1\r\n")
                    append("HOST: $SSDP_ADDR:$SSDP_PORT\r\n")
                    append("MAN: \"ssdp:discover\"\r\n")
                    append("MX: 2\r\n")
                    append("ST: urn:schemas-upnp-org:service:AVTransport:1\r\n\r\n")
                }.toByteArray(Charsets.UTF_8)

                val packet = DatagramPacket(
                    searchMsg,
                    searchMsg.size,
                    InetAddress.getByName(SSDP_ADDR),
                    SSDP_PORT
                )
                socket.send(packet)

                val deadline = System.currentTimeMillis() + timeoutMs
                val buf = ByteArray(2048)
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val resp = DatagramPacket(buf, buf.size)
                        socket.receive(resp)
                        val text = String(resp.data, 0, resp.length, Charsets.UTF_8)
                        val locLine = text.lines().firstOrNull {
                            it.startsWith("LOCATION:", ignoreCase = true)
                        }
                        val loc = locLine?.substringAfter(":")?.trim()
                        if (!loc.isNullOrBlank()) {
                            foundLocations.add(loc)
                        }
                    } catch (_: Exception) {
                        // Read timeout slice; continue until deadline
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { socket?.close() } catch (_: Exception) {}
                try {
                    if (lock?.isHeld == true) lock.release()
                } catch (_: Exception) {}
            }

            foundLocations.mapNotNull { loc -> fetchDeviceInfo(loc) }
        }

    private fun fetchDeviceInfo(locationUrl: String): DlnaDevice? {
        return try {
            val conn = (URL(locationUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 2000
                readTimeout = 2000
                requestMethod = "GET"
            }
            val xml = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val name = extractXmlTag(xml, "friendlyName") ?: URL(locationUrl).host
            val controlPath = findAvTransportControlUrl(xml) ?: return null
            val base = URL(locationUrl)
            val fullControlUrl = URL(base, controlPath).toString()

            DlnaDevice(
                friendlyName = name.trim(),
                locationUrl = locationUrl,
                avTransportControlUrl = fullControlUrl
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun findAvTransportControlUrl(xml: String): String? {
        val serviceRegex = Regex("<service>([\\s\\S]*?)</service>", RegexOption.IGNORE_CASE)
        for (match in serviceRegex.findAll(xml)) {
            val block = match.groupValues[1]
            if (block.contains("AVTransport", ignoreCase = true)) {
                val ctrl = extractXmlTag(block, "controlURL")
                if (!ctrl.isNullOrBlank()) return ctrl.trim()
            }
        }
        return null
    }

    private fun extractXmlTag(xml: String, tag: String): String? {
        val regex = Regex("<$tag[^>]*>([^<]+)</$tag>", RegexOption.IGNORE_CASE)
        return regex.find(xml)?.groupValues?.getOrNull(1)
    }

    suspend fun castToDevice(device: DlnaDevice, mediaUrl: String, title: String = "NetScope Video"): Boolean =
        withContext(Dispatchers.IO) {
            val escapedUrl = escapeXml(mediaUrl)
            val escapedTitle = escapeXml(title)

            val setUriBody = """
                <?xml version="1.0" encoding="utf-8"?>
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
                  <s:Body>
                    <u:SetAVTransportURI xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
                      <InstanceID>0</InstanceID>
                      <CurrentURI>$escapedUrl</CurrentURI>
                      <CurrentURIMetaData>&lt;DIDL-Lite xmlns=&quot;urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/&quot; xmlns:dc=&quot;http://purl.org/dc/elements/1.1/&quot;&gt;&lt;item id=&quot;0&quot; parentID=&quot;-1&quot; restricted=&quot;1&quot;&gt;&lt;dc:title&gt;$escapedTitle&lt;/dc:title&gt;&lt;res&gt;$escapedUrl&lt;/res&gt;&lt;/item&gt;&lt;/DIDL-Lite&gt;</CurrentURIMetaData>
                    </u:SetAVTransportURI>
                  </s:Body>
                </s:Envelope>
            """.trimIndent()

            val setOk = sendSoapAction(
                device.avTransportControlUrl,
                "urn:schemas-upnp-org:service:AVTransport:1#SetAVTransportURI",
                setUriBody
            )
            if (!setOk) return@withContext false

            val playBody = """
                <?xml version="1.0" encoding="utf-8"?>
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
                  <s:Body>
                    <u:Play xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
                      <InstanceID>0</InstanceID>
                      <Speed>1</Speed>
                    </u:Play>
                  </s:Body>
                </s:Envelope>
            """.trimIndent()

            sendSoapAction(
                device.avTransportControlUrl,
                "urn:schemas-upnp-org:service:AVTransport:1#Play",
                playBody
            )
        }

    private fun sendSoapAction(controlUrl: String, soapAction: String, body: String): Boolean {
        return try {
            val conn = (URL(controlUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3000
                readTimeout = 3000
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
                setRequestProperty("SOAPAction", "\"$soapAction\"")
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body) }
            val code = conn.responseCode
            conn.disconnect()
            code in 200..299
        } catch (_: Exception) {
            false
        }
    }

    private fun escapeXml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    fun openSystemCastSettings(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_CAST_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(context, "افتح إعدادات البث (Cast) من شريط الإشعارات", Toast.LENGTH_SHORT).show()
        }
    }

    fun shareToCastApp(context: Context, mediaUrl: String, mimeType: String) {
        try {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(mediaUrl), mimeType)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(viewIntent, "اختر تطبيق البث أو المشغّل للتلفاز").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        } catch (_: Exception) {
            Toast.makeText(context, "لا يوجد تطبيق بث مناسب مثبّت", Toast.LENGTH_SHORT).show()
        }
    }
}
