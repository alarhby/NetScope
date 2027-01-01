package com.netscope.inspector.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.netscope.inspector.MainActivity
import com.netscope.inspector.NetScopeApp
import com.netscope.inspector.R
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class CaptureVpnService : VpnService() {
    private var tunInterface: ParcelFileDescriptor? = null
    private var tunOutput: FileOutputStream? = null
    private val tunWriteLock = Any()
    private val isRunning = AtomicBoolean(false)

    private var workerPool: ExecutorService? = null
    private var tunThread: Thread? = null
    private val tcpSessions = ConcurrentHashMap<String, TcpProxySession>()
    private val dnsCache = DnsCache()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopVpn()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                if (!isRunning.get()) {
                    startVpn()
                }
            }
        }
        return START_STICKY
    }

    private fun startVpn() {
        val app = application as NetScopeApp
        val repo = app.repository
        val selected = repo.selectedPackages.value
        val decryptHttps = repo.httpsDecryptEnabled.value

        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification(selected.size, decryptHttps))

        val builder = Builder()
            .setSession("NetScope Local Inspector")
            .setMtu(1500)
            .addAddress("10.0.0.2", 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("8.8.8.8")
            .addDnsServer("1.1.1.1")

        if (selected.isNotEmpty()) {
            selected.forEach { pkg ->
                if (pkg != packageName) {
                    try {
                        builder.addAllowedApplication(pkg)
                    } catch (_: Exception) {
                    }
                }
            }
        } else {
            try {
                builder.addDisallowedApplication(packageName)
            } catch (_: Exception) {
            }
        }

        val pfd = builder.establish() ?: run {
            stopSelf()
            return
        }

        tunInterface = pfd
        tunOutput = FileOutputStream(pfd.fileDescriptor)
        isRunning.set(true)
        repo.setVpnRunning(true)

        val pool = Executors.newCachedThreadPool()
        workerPool = pool
        val uidResolver = UidResolver(this)
        val udpForwarder = UdpForwarder(
            vpnService = this,
            writeToTun = ::writePacketToTun,
            repository = repo,
            dnsCache = dnsCache,
            uidResolver = uidResolver,
            executor = pool
        )

        tunThread = Thread({
            val input = FileInputStream(pfd.fileDescriptor)
            val buffer = ByteArray(32767)
            try {
                while (isRunning.get()) {
                    val len = input.read(buffer)
                    if (len <= 0) continue
                    repo.incrementPacketCount()

                    val ip = PacketUtils.parseIpHeader(buffer, len) ?: continue
                    val transportOffset = ip.headerLength

                    when (ip.protocol) {
                        PacketUtils.PROTO_UDP -> {
                            val udp = PacketUtils.parseUdpHeader(buffer, transportOffset, ip.totalLength) ?: continue
                            val payloadOffset = transportOffset + 8
                            val payloadLen = ip.totalLength - payloadOffset
                            udpForwarder.handlePacket(ip, udp, buffer, payloadOffset, payloadLen, selected)
                        }
                        PacketUtils.PROTO_TCP -> {
                            val tcp = PacketUtils.parseTcpHeader(buffer, transportOffset, ip.totalLength) ?: continue
                            val payloadOffset = transportOffset + tcp.headerLength
                            val payloadLen = ip.totalLength - payloadOffset
                            val key = "${ip.srcIpStr}:${tcp.srcPort}->${ip.dstIpStr}:${tcp.dstPort}"

                            val existing = tcpSessions[key]
                            if ((tcp.flags and PacketUtils.TCP_SYN) != 0 && (tcp.flags and PacketUtils.TCP_ACK) == 0) {
                                existing?.close(sendRst = false)
                                val identity = uidResolver.resolve(
                                    PacketUtils.PROTO_TCP,
                                    ip.srcIp,
                                    tcp.srcPort,
                                    ip.dstIp,
                                    tcp.dstPort,
                                    selected
                                )
                                val session = TcpProxySession(
                                    key = key,
                                    clientIp = ip.srcIp,
                                    clientPort = tcp.srcPort,
                                    serverIp = ip.dstIp,
                                    serverPort = tcp.dstPort,
                                    clientIsn = tcp.seqNum,
                                    app = identity,
                                    vpnService = this,
                                    writeToTun = ::writePacketToTun,
                                    repository = repo,
                                    dnsCache = dnsCache,
                                    certAuthority = app.certAuthority,
                                    decryptHttps = repo.httpsDecryptEnabled.value,
                                    executor = pool,
                                    onClosed = { k -> tcpSessions.remove(k) }
                                )
                                tcpSessions[key] = session
                                session.start()
                            } else if (existing != null) {
                                existing.onClientPacket(tcp, buffer, payloadOffset, payloadLen)
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // TUN closed
            } finally {
                stopVpn()
            }
        }, "NetScope-TUN-Loop").also { it.start() }
    }

    private fun writePacketToTun(packet: ByteArray) {
        if (!isRunning.get()) return
        synchronized(tunWriteLock) {
            try {
                tunOutput?.write(packet)
            } catch (_: Exception) {
            }
        }
    }

    private fun stopVpn() {
        if (!isRunning.compareAndSet(true, false)) {
            stopSelf()
            return
        }
        (application as? NetScopeApp)?.repository?.setVpnRunning(false)
        tcpSessions.values.forEach { it.close(sendRst = false) }
        tcpSessions.clear()
        try { tunInterface?.close() } catch (_: Exception) {}
        tunInterface = null
        tunOutput = null
        workerPool?.shutdownNow()
        workerPool = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel),
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(appCount: Int, decryptHttps: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, CaptureVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val scopeText = if (appCount > 0) "مراقبة $appCount تطبيق محدد" else "مراقبة جميع التطبيقات"
        val tlsText = if (decryptHttps) " • فك تشفير HTTPS مفعّل" else " • عرض النطاقات (SNI/DNS)"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("NetScope يعمل محليًا")
            .setContentText(scopeText + tlsText)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "إيقاف", stopIntent)
            .build()
    }

    companion object {
        const val ACTION_START = "com.netscope.inspector.START_VPN"
        const val ACTION_STOP = "com.netscope.inspector.STOP_VPN"
        private const val CHANNEL_ID = "netscope_vpn_channel"
        private const val NOTIF_ID = 1001
    }
}
