package com.netscope.inspector.vpn

import android.net.VpnService
import com.netscope.inspector.analysis.DomainClassifier
import com.netscope.inspector.analysis.MediaDetector
import com.netscope.inspector.data.TrafficRecord
import com.netscope.inspector.data.TrafficRepository
import com.netscope.inspector.tls.CertAuthorityManager
import com.netscope.inspector.tls.TlsSniParser
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Terminates a single TCP flow from the local TUN interface and proxies it to the
 * real upstream destination via a protected socket.
 *
 * - Plaintext HTTP: parses requests & responses, detects media streams, stores full URLs.
 * - HTTPS (TLS): always extracts SNI domain; if optional HTTPS decryption is enabled,
 *   uses a local loopback SSLServerSocket with a dynamically signed leaf certificate
 *   to inspect decrypted HTTP/1.1 traffic.
 */
class TcpProxySession(
    val key: String,
    private val clientIp: ByteArray,
    private val clientPort: Int,
    private val serverIp: ByteArray,
    private val serverPort: Int,
    clientIsn: Long,
    private val app: AppIdentity,
    private val vpnService: VpnService,
    private val writeToTun: (ByteArray) -> Unit,
    private val repository: TrafficRepository,
    private val dnsCache: DnsCache,
    private val certAuthority: CertAuthorityManager,
    private val decryptHttps: Boolean,
    private val executor: ExecutorService,
    private val onClosed: (String) -> Unit
) {
    private val closed = AtomicBoolean(false)
    private val startedAt = System.currentTimeMillis()
    private val sendLock = Any()

    // TCP state for TUN <-> Proxy
    private var serverSeq: Long = (System.nanoTime() and 0x7FFFFFFFL)
    private var clientNextSeq: Long = (clientIsn + 1L) and 0xFFFFFFFFL

    private val clientToUpstreamQueue = LinkedBlockingQueue<ByteArray>()
    private val totalSent = AtomicLong(0)
    private val totalReceived = AtomicLong(0)

    @Volatile
    private var upstreamSocket: Socket? = null

    @Volatile
    private var recordId: Long = -1L

    fun start() {
        // Send SYN-ACK immediately to establish the local TCP flow
        synchronized(sendLock) {
            val synAck = PacketUtils.buildTcpPacket(
                srcIp = serverIp,
                dstIp = clientIp,
                srcPort = serverPort,
                dstPort = clientPort,
                seqNum = serverSeq,
                ackNum = clientNextSeq,
                flags = PacketUtils.TCP_SYN or PacketUtils.TCP_ACK
            )
            serverSeq = (serverSeq + 1L) and 0xFFFFFFFFL
            writeToTun(synAck)
        }

        executor.execute { runSession() }
    }

    fun onClientPacket(tcp: PacketUtils.TcpHeader, payload: ByteArray, payloadOffset: Int, payloadLength: Int) {
        if (closed.get()) return

        if ((tcp.flags and PacketUtils.TCP_RST) != 0) {
            close(sendRst = false)
            return
        }

        if (payloadLength > 0) {
            // Only accept in-order or new data (simple deduplication for retransmits)
            if (tcp.seqNum == clientNextSeq) {
                val chunk = payload.copyOfRange(payloadOffset, payloadOffset + payloadLength)
                clientNextSeq = (clientNextSeq + payloadLength) and 0xFFFFFFFFL
                totalSent.addAndGet(payloadLength.toLong())
                clientToUpstreamQueue.offer(chunk)
            }
            sendAck()
        }

        if ((tcp.flags and PacketUtils.TCP_FIN) != 0) {
            clientNextSeq = (clientNextSeq + 1L) and 0xFFFFFFFFL
            sendAck()
            clientToUpstreamQueue.offer(EOF_MARKER)
        }
    }

    private fun sendAck() {
        synchronized(sendLock) {
            if (closed.get()) return
            val ack = PacketUtils.buildTcpPacket(
                srcIp = serverIp,
                dstIp = clientIp,
                srcPort = serverPort,
                dstPort = clientPort,
                seqNum = serverSeq,
                ackNum = clientNextSeq,
                flags = PacketUtils.TCP_ACK
            )
            writeToTun(ack)
        }
    }

    private fun sendDataToClient(data: ByteArray, offset: Int, length: Int) {
        var pos = offset
        val end = offset + length
        while (pos < end && !closed.get()) {
            val chunkLen = minOf(MAX_SEGMENT_SIZE, end - pos)
            synchronized(sendLock) {
                if (closed.get()) return
                val pkt = PacketUtils.buildTcpPacket(
                    srcIp = serverIp,
                    dstIp = clientIp,
                    srcPort = serverPort,
                    dstPort = clientPort,
                    seqNum = serverSeq,
                    ackNum = clientNextSeq,
                    flags = PacketUtils.TCP_ACK or PacketUtils.TCP_PSH,
                    payload = data,
                    payloadOffset = pos,
                    payloadLength = chunkLen
                )
                serverSeq = (serverSeq + chunkLen) and 0xFFFFFFFFL
                writeToTun(pkt)
            }
            totalReceived.addAndGet(chunkLen.toLong())
            pos += chunkLen
        }
    }

    private fun runSession() {
        val dstIpStr = PacketUtils.ipToString(serverIp)
        try {
            // Wait for first payload from client (up to 15s)
            val firstChunk = clientToUpstreamQueue.poll(15, TimeUnit.SECONDS)
            if (firstChunk == null || firstChunk === EOF_MARKER) {
                close(sendRst = false)
                return
            }

            val isTls = TlsSniParser.isTlsClientHello(firstChunk)
            val sni = if (isTls) TlsSniParser.extractSni(firstChunk) else null
            val resolvedHost = sni ?: dnsCache.get(dstIpStr) ?: dstIpStr

            if (isTls && decryptHttps && !sni.isNullOrBlank()) {
                runMitmTlsSession(firstChunk, sni, dstIpStr)
            } else {
                runDirectTcpSession(firstChunk, isTls, resolvedHost, dstIpStr)
            }
        } catch (_: Exception) {
            close(sendRst = true)
        } finally {
            close(sendRst = false)
        }
    }

    private fun runDirectTcpSession(firstChunk: ByteArray, isTls: Boolean, initialHost: String, dstIpStr: String) {
        val socket = Socket()
        upstreamSocket = socket
        vpnService.protect(socket)
        socket.connect(InetSocketAddress(PacketUtils.toInetAddress(serverIp), serverPort), 10_000)
        socket.soTimeout = 30_000

        val outStream = socket.getOutputStream()
        val inStream = socket.getInputStream()

        val httpReq = if (!isTls) HttpParser.parseRequest(firstChunk) else null
        val host = httpReq?.host?.ifBlank { initialHost } ?: initialHost
        val path = httpReq?.path ?: ""
        val protocol = when {
            isTls -> "HTTPS"
            httpReq != null -> "HTTP"
            else -> "TCP"
        }
        val fullUrl = when {
            httpReq != null -> "http://$host$path"
            isTls -> "https://$host"
            else -> "tcp://$host:$serverPort"
        }
        val mediaType = MediaDetector.detect(fullUrl, "", host)
        val category = DomainClassifier.classify(host, path, mediaType)

        recordId = runBlocking {
            repository.insertRecord(
                TrafficRecord(
                    packageName = app.packageName,
                    appName = app.appName,
                    protocol = protocol,
                    method = httpReq?.method ?: if (isTls) "TLS" else "TCP",
                    host = host,
                    path = path,
                    fullUrl = fullUrl,
                    requestHeaders = httpReq?.headersText ?: "",
                    requestBodyPreview = httpReq?.bodyPreview ?: "",
                    bytesSent = firstChunk.size.toLong(),
                    category = category,
                    mediaType = mediaType,
                    isDecrypted = false,
                    destIp = dstIpStr,
                    destPort = serverPort
                )
            )
        }

        // Write initial chunk upstream
        outStream.write(firstChunk)
        outStream.flush()

        // Spawn reader from upstream -> TUN
        val upstreamReader = executor.submit {
            val buf = ByteArray(16384)
            var responseParsed = false
            try {
                while (!closed.get()) {
                    val read = inStream.read(buf)
                    if (read <= 0) break
                    sendDataToClient(buf, 0, read)

                    if (!isTls && !responseParsed) {
                        responseParsed = true
                        val resp = HttpParser.parseResponse(buf, 0, read)
                        if (resp != null && recordId > 0) {
                            val updatedMedia = MediaDetector.detect(fullUrl, resp.contentType, host)
                            val updatedCat = DomainClassifier.classify(host, path, updatedMedia)
                            repository.insertRecordAsync(
                                TrafficRecord(
                                    id = recordId,
                                    timestamp = startedAt,
                                    packageName = app.packageName,
                                    appName = app.appName,
                                    protocol = protocol,
                                    method = httpReq?.method ?: "HTTP",
                                    host = host,
                                    path = path,
                                    fullUrl = fullUrl,
                                    statusCode = resp.statusCode,
                                    contentType = resp.contentType,
                                    requestHeaders = httpReq?.headersText ?: "",
                                    responseHeaders = resp.headersText,
                                    requestBodyPreview = httpReq?.bodyPreview ?: "",
                                    responseBodyPreview = resp.bodyPreview,
                                    bytesSent = totalSent.get(),
                                    bytesReceived = totalReceived.get(),
                                    durationMs = System.currentTimeMillis() - startedAt,
                                    category = updatedCat,
                                    mediaType = updatedMedia,
                                    isDecrypted = false,
                                    destIp = dstIpStr,
                                    destPort = serverPort
                                )
                            )
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                sendFinToClient()
            }
        }

        // Pump remaining client chunks -> upstream
        try {
            while (!closed.get()) {
                val chunk = clientToUpstreamQueue.poll(30, TimeUnit.SECONDS) ?: break
                if (chunk === EOF_MARKER) {
                    try { socket.shutdownOutput() } catch (_: Exception) {}
                    break
                }
                outStream.write(chunk)
                outStream.flush()

                // Check for pipelined/keep-alive HTTP requests
                if (!isTls && HttpParser.looksLikeHttpRequest(chunk)) {
                    val req = HttpParser.parseRequest(chunk)
                    if (req != null) {
                        val reqHost = req.host.ifBlank { host }
                        val reqUrl = "http://$reqHost${req.path}"
                        val mType = MediaDetector.detect(reqUrl, "", reqHost)
                        repository.insertRecordAsync(
                            TrafficRecord(
                                packageName = app.packageName,
                                appName = app.appName,
                                protocol = "HTTP",
                                method = req.method,
                                host = reqHost,
                                path = req.path,
                                fullUrl = reqUrl,
                                requestHeaders = req.headersText,
                                requestBodyPreview = req.bodyPreview,
                                bytesSent = chunk.size.toLong(),
                                category = DomainClassifier.classify(reqHost, req.path, mType),
                                mediaType = mType,
                                isDecrypted = false,
                                destIp = dstIpStr,
                                destPort = serverPort
                            )
                        )
                    }
                }
            }
            upstreamReader.get(10, TimeUnit.SECONDS)
        } catch (_: Exception) {
        } finally {
            repository.updateMetricsAsync(
                id = recordId,
                sent = totalSent.get(),
                received = totalReceived.get(),
                durationMs = System.currentTimeMillis() - startedAt
            )
        }
    }

    /**
     * Local MITM TLS termination using a loopback SSLServerSocket bridged to TUN.
     */
    private fun runMitmTlsSession(firstChunk: ByteArray, sni: String, dstIpStr: String) {
        val sslContext = certAuthority.getSslContextForHost(sni)
        if (sslContext == null) {
            runDirectTcpSession(firstChunk, true, sni, dstIpStr)
            return
        }

        var sslServerSocket: SSLServerSocket? = null
        var loopbackClient: Socket? = null
        var clientSsl: SSLSocket? = null
        var upstreamSsl: SSLSocket? = null

        try {
            sslServerSocket = sslContext.serverSocketFactory.createServerSocket(
                0, 1, InetAddress.getByName("127.0.0.1")
            ) as SSLServerSocket
            sslServerSocket.soTimeout = 10_000
            val localPort = sslServerSocket.localPort

            // Connect plain loopback socket that bridges raw TLS bytes from TUN
            val rawLoopback = Socket("127.0.0.1", localPort)
            loopbackClient = rawLoopback

            // Pump TUN <-> rawLoopback in background threads
            val tunToLoopback = executor.submit {
                try {
                    val out = rawLoopback.getOutputStream()
                    out.write(firstChunk)
                    out.flush()
                    while (!closed.get()) {
                        val chunk = clientToUpstreamQueue.poll(30, TimeUnit.SECONDS) ?: break
                        if (chunk === EOF_MARKER) {
                            try { rawLoopback.shutdownOutput() } catch (_: Exception) {}
                            break
                        }
                        out.write(chunk)
                        out.flush()
                    }
                } catch (_: Exception) {
                }
            }

            val loopbackToTun = executor.submit {
                try {
                    val inp = rawLoopback.getInputStream()
                    val buf = ByteArray(16384)
                    while (!closed.get()) {
                        val read = inp.read(buf)
                        if (read <= 0) break
                        sendDataToClient(buf, 0, read)
                    }
                } catch (_: Exception) {
                } finally {
                    sendFinToClient()
                }
            }

            // Accept TLS handshake from client app
            clientSsl = sslServerSocket.accept() as SSLSocket
            clientSsl.soTimeout = 20_000
            try {
                clientSsl.startHandshake()
            } catch (e: Exception) {
                // Client rejected local CA (uninstalled CA or certificate pinning)
                repository.insertRecordAsync(
                    TrafficRecord(
                        packageName = app.packageName,
                        appName = app.appName,
                        protocol = "HTTPS",
                        method = "TLS-PINNED",
                        host = sni,
                        fullUrl = "https://$sni",
                        bytesSent = firstChunk.size.toLong(),
                        category = DomainClassifier.classify(sni),
                        isDecrypted = false,
                        destIp = dstIpStr,
                        destPort = serverPort,
                        note = "لم يثق التطبيق بشهادة الفحص المحلية أو يستخدم Certificate Pinning"
                    )
                )
                return
            }

            // Connect real upstream TLS server via protected socket
            val rawUpstream = Socket()
            upstreamSocket = rawUpstream
            vpnService.protect(rawUpstream)
            rawUpstream.connect(InetSocketAddress(PacketUtils.toInetAddress(serverIp), serverPort), 10_000)
            upstreamSsl = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                .createSocket(rawUpstream, sni, serverPort, true) as SSLSocket
            upstreamSsl.soTimeout = 25_000
            upstreamSsl.startHandshake()

            proxyDecryptedStreams(
                clientIn = clientSsl.inputStream,
                clientOut = clientSsl.outputStream,
                upstreamIn = upstreamSsl.inputStream,
                upstreamOut = upstreamSsl.outputStream,
                sni = sni,
                dstIpStr = dstIpStr
            )

            tunToLoopback.cancel(true)
            loopbackToTun.cancel(true)
        } finally {
            try { clientSsl?.close() } catch (_: Exception) {}
            try { upstreamSsl?.close() } catch (_: Exception) {}
            try { loopbackClient?.close() } catch (_: Exception) {}
            try { sslServerSocket?.close() } catch (_: Exception) {}
        }
    }

    private fun proxyDecryptedStreams(
        clientIn: InputStream,
        clientOut: OutputStream,
        upstreamIn: InputStream,
        upstreamOut: OutputStream,
        sni: String,
        dstIpStr: String
    ) {
        val activeRecordRef = java.util.concurrent.atomic.AtomicReference<TrafficRecord?>(null)
        val activeRecordIdRef = AtomicLong(-1L)

        val upToClient = executor.submit {
            val buf = ByteArray(16384)
            try {
                while (!closed.get()) {
                    val n = upstreamIn.read(buf)
                    if (n <= 0) break
                    clientOut.write(buf, 0, n)
                    clientOut.flush()

                    val resp = HttpParser.parseResponse(buf, 0, n)
                    val rec = activeRecordRef.get()
                    val recId = activeRecordIdRef.get()
                    if (resp != null && rec != null && recId > 0) {
                        val mType = MediaDetector.detect(rec.fullUrl, resp.contentType, rec.host)
                        val cat = DomainClassifier.classify(rec.host, rec.path, mType)
                        val updated = rec.copy(
                            id = recId,
                            statusCode = resp.statusCode,
                            contentType = resp.contentType,
                            responseHeaders = resp.headersText,
                            responseBodyPreview = resp.bodyPreview,
                            bytesReceived = n.toLong(),
                            durationMs = System.currentTimeMillis() - rec.timestamp,
                            category = cat,
                            mediaType = mType
                        )
                        activeRecordRef.set(updated)
                        repository.insertRecordAsync(updated)
                    } else if (recId > 0) {
                        repository.updateMetricsAsync(
                            id = recId,
                            sent = totalSent.get(),
                            received = totalReceived.get(),
                            durationMs = System.currentTimeMillis() - startedAt
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }

        val buf = ByteArray(16384)
        try {
            while (!closed.get()) {
                val n = clientIn.read(buf)
                if (n <= 0) break
                upstreamOut.write(buf, 0, n)
                upstreamOut.flush()

                val req = HttpParser.parseRequest(buf, 0, n)
                if (req != null) {
                    val host = req.host.ifBlank { sni }
                    val url = "https://$host${req.path}"
                    val mType = MediaDetector.detect(url, "", host)
                    val rec = TrafficRecord(
                        packageName = app.packageName,
                        appName = app.appName,
                        protocol = "HTTPS",
                        method = req.method,
                        host = host,
                        path = req.path,
                        fullUrl = url,
                        requestHeaders = req.headersText,
                        requestBodyPreview = req.bodyPreview,
                        bytesSent = n.toLong(),
                        category = DomainClassifier.classify(host, req.path, mType),
                        mediaType = mType,
                        isDecrypted = true,
                        destIp = dstIpStr,
                        destPort = serverPort
                    )
                    val id = runBlocking { repository.insertRecord(rec) }
                    activeRecordRef.set(rec.copy(id = id))
                    activeRecordIdRef.set(id)
                }
            }
            upToClient.get(10, TimeUnit.SECONDS)
        } catch (_: Exception) {
        }
    }

    private fun sendFinToClient() {
        synchronized(sendLock) {
            if (closed.get()) return
            val fin = PacketUtils.buildTcpPacket(
                srcIp = serverIp,
                dstIp = clientIp,
                srcPort = serverPort,
                dstPort = clientPort,
                seqNum = serverSeq,
                ackNum = clientNextSeq,
                flags = PacketUtils.TCP_FIN or PacketUtils.TCP_ACK
            )
            serverSeq = (serverSeq + 1L) and 0xFFFFFFFFL
            writeToTun(fin)
        }
    }

    fun close(sendRst: Boolean = false) {
        if (!closed.compareAndSet(false, true)) return
        if (sendRst) {
            synchronized(sendLock) {
                val rst = PacketUtils.buildTcpPacket(
                    srcIp = serverIp,
                    dstIp = clientIp,
                    srcPort = serverPort,
                    dstPort = clientPort,
                    seqNum = serverSeq,
                    ackNum = clientNextSeq,
                    flags = PacketUtils.TCP_RST or PacketUtils.TCP_ACK
                )
                writeToTun(rst)
            }
        }
        clientToUpstreamQueue.offer(EOF_MARKER)
        try {
            upstreamSocket?.close()
        } catch (_: Exception) {
        }
        onClosed(key)
    }

    companion object {
        private const val MAX_SEGMENT_SIZE = 1360
        private val EOF_MARKER = ByteArray(0)
    }
}
