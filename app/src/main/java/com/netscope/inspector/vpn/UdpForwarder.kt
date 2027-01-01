package com.netscope.inspector.vpn

import android.net.VpnService
import com.netscope.inspector.analysis.DomainClassifier
import com.netscope.inspector.data.TrafficRecord
import com.netscope.inspector.data.TrafficRepository
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.util.concurrent.ExecutorService

class UdpForwarder(
    private val vpnService: VpnService,
    private val writeToTun: (ByteArray) -> Unit,
    private val repository: TrafficRepository,
    private val dnsCache: DnsCache,
    private val uidResolver: UidResolver,
    private val executor: ExecutorService
) {
    fun handlePacket(
        ip: PacketUtils.IpHeader,
        udp: PacketUtils.UdpHeader,
        rawPacket: ByteArray,
        payloadOffset: Int,
        payloadLength: Int,
        selectedPackages: Set<String>
    ) {
        if (payloadLength <= 0) return
        val payload = rawPacket.copyOfRange(payloadOffset, payloadOffset + payloadLength)
        val app = uidResolver.resolve(
            PacketUtils.PROTO_UDP,
            ip.srcIp,
            udp.srcPort,
            ip.dstIp,
            udp.dstPort,
            selectedPackages
        )

        val isDns = udp.dstPort == 53
        val queriedDomain = if (isDns) PacketUtils.parseDnsQueryDomain(payload, 0, payload.size) else null

        executor.execute {
            val start = System.currentTimeMillis()
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket()
                vpnService.protect(socket)
                socket.soTimeout = if (isDns) 4000 else 2500

                val dstAddr = PacketUtils.toInetAddress(ip.dstIp)
                val outPkt = DatagramPacket(payload, payload.size, dstAddr, udp.dstPort)
                socket.send(outPkt)

                val recvBuf = ByteArray(4096)
                val inPkt = DatagramPacket(recvBuf, recvBuf.size)
                var receivedBytes = 0L
                var resolvedNote = ""

                try {
                    socket.receive(inPkt)
                    receivedBytes = inPkt.length.toLong()
                    val responsePacket = PacketUtils.buildUdpPacket(
                        srcIp = ip.dstIp,
                        dstIp = ip.srcIp,
                        srcPort = udp.dstPort,
                        dstPort = udp.srcPort,
                        payload = recvBuf,
                        payloadLength = inPkt.length
                    )
                    writeToTun(responsePacket)

                    if (isDns) {
                        val parsed = PacketUtils.parseDnsResponse(recvBuf, 0, inPkt.length)
                        if (parsed != null) {
                            val (domain, ips) = parsed
                            ips.forEach { resolvedIp -> dnsCache.put(resolvedIp, domain) }
                            if (ips.isNotEmpty()) {
                                resolvedNote = "IPs: ${ips.joinToString(", ")}"
                            }
                        }
                    }
                } catch (_: Exception) {
                    // Timeout or one-way UDP datagram
                }

                val host = queriedDomain ?: dnsCache.get(ip.dstIpStr) ?: ip.dstIpStr
                val category = DomainClassifier.classify(host)
                val protocol = when {
                    isDns -> "DNS"
                    udp.dstPort == 443 -> "QUIC"
                    else -> "UDP"
                }

                repository.insertRecordAsync(
                    TrafficRecord(
                        packageName = app.packageName,
                        appName = app.appName,
                        protocol = protocol,
                        method = if (isDns) "QUERY" else "UDP",
                        host = host,
                        fullUrl = if (isDns) "dns://$host" else "udp://$host:${udp.dstPort}",
                        bytesSent = payload.size.toLong(),
                        bytesReceived = receivedBytes,
                        durationMs = System.currentTimeMillis() - start,
                        category = category,
                        destIp = ip.dstIpStr,
                        destPort = udp.dstPort,
                        note = resolvedNote
                    )
                )
            } catch (_: Exception) {
                // Ignore transient socket failures
            } finally {
                try {
                    socket?.close()
                } catch (_: Exception) {
                }
            }
        }
    }
}
