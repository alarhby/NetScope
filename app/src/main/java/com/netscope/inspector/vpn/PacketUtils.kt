package com.netscope.inspector.vpn

import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

class DnsCache {
    private val ipToHost = ConcurrentHashMap<String, String>()

    fun put(ip: String, host: String) {
        if (ip.isNotBlank() && host.isNotBlank()) {
            if (ipToHost.size > 2000) ipToHost.clear()
            ipToHost[ip] = host.lowercase()
        }
    }

    fun get(ip: String): String? = ipToHost[ip]
}

object PacketUtils {
    const val PROTO_TCP = 6
    const val PROTO_UDP = 17

    const val TCP_FIN = 0x01
    const val TCP_SYN = 0x02
    const val TCP_RST = 0x04
    const val TCP_PSH = 0x08
    const val TCP_ACK = 0x10

    data class IpHeader(
        val version: Int,
        val headerLength: Int,
        val totalLength: Int,
        val protocol: Int,
        val srcIp: ByteArray,
        val dstIp: ByteArray
    ) {
        val srcIpStr: String get() = ipToString(srcIp)
        val dstIpStr: String get() = ipToString(dstIp)
    }

    data class TcpHeader(
        val srcPort: Int,
        val dstPort: Int,
        val seqNum: Long,
        val ackNum: Long,
        val headerLength: Int,
        val flags: Int,
        val windowSize: Int
    )

    data class UdpHeader(
        val srcPort: Int,
        val dstPort: Int,
        val length: Int
    )

    fun parseIpHeader(buf: ByteArray, length: Int): IpHeader? {
        if (length < 20) return null
        val version = (buf[0].toInt() ushr 4) and 0x0F
        if (version != 4) return null
        val ihl = (buf[0].toInt() and 0x0F) * 4
        if (ihl < 20 || length < ihl) return null
        val totalLen = ((buf[2].toInt() and 0xFF) shl 8) or (buf[3].toInt() and 0xFF)
        val proto = buf[9].toInt() and 0xFF
        val srcIp = buf.copyOfRange(12, 16)
        val dstIp = buf.copyOfRange(16, 20)
        return IpHeader(version, ihl, minOf(totalLen, length), proto, srcIp, dstIp)
    }

    fun parseTcpHeader(buf: ByteArray, offset: Int, totalLen: Int): TcpHeader? {
        if (offset + 20 > totalLen) return null
        val srcPort = readU16(buf, offset)
        val dstPort = readU16(buf, offset + 2)
        val seq = readU32(buf, offset + 4)
        val ack = readU32(buf, offset + 8)
        val dataOffset = ((buf[offset + 12].toInt() ushr 4) and 0x0F) * 4
        if (dataOffset < 20 || offset + dataOffset > totalLen) return null
        val flags = buf[offset + 13].toInt() and 0xFF
        val window = readU16(buf, offset + 14)
        return TcpHeader(srcPort, dstPort, seq, ack, dataOffset, flags, window)
    }

    fun parseUdpHeader(buf: ByteArray, offset: Int, totalLen: Int): UdpHeader? {
        if (offset + 8 > totalLen) return null
        val srcPort = readU16(buf, offset)
        val dstPort = readU16(buf, offset + 2)
        val len = readU16(buf, offset + 4)
        return UdpHeader(srcPort, dstPort, len)
    }

    fun buildTcpPacket(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        seqNum: Long,
        ackNum: Long,
        flags: Int,
        payload: ByteArray = ByteArray(0),
        payloadOffset: Int = 0,
        payloadLength: Int = payload.size
    ): ByteArray {
        val ipLen = 20
        val tcpLen = 20
        val totalLen = ipLen + tcpLen + payloadLength
        val out = ByteArray(totalLen)

        // IPv4 header
        out[0] = 0x45.toByte()
        out[1] = 0x00
        writeU16(out, 2, totalLen)
        writeU16(out, 4, (System.nanoTime() and 0xFFFF).toInt())
        writeU16(out, 6, 0x4000) // Don't Fragment
        out[8] = 64 // TTL
        out[9] = PROTO_TCP.toByte()
        System.arraycopy(srcIp, 0, out, 12, 4)
        System.arraycopy(dstIp, 0, out, 16, 4)
        writeU16(out, 10, checksum(out, 0, ipLen))

        // TCP header
        writeU16(out, ipLen, srcPort)
        writeU16(out, ipLen + 2, dstPort)
        writeU32(out, ipLen + 4, seqNum)
        writeU32(out, ipLen + 8, ackNum)
        out[ipLen + 12] = 0x50.toByte() // 20 bytes
        out[ipLen + 13] = flags.toByte()
        writeU16(out, ipLen + 14, 65535) // window size

        if (payloadLength > 0) {
            System.arraycopy(payload, payloadOffset, out, ipLen + tcpLen, payloadLength)
        }

        val tcpChecksum = transportChecksum(srcIp, dstIp, PROTO_TCP, out, ipLen, tcpLen + payloadLength)
        writeU16(out, ipLen + 16, tcpChecksum)
        return out
    }

    fun buildUdpPacket(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray,
        payloadLength: Int = payload.size
    ): ByteArray {
        val ipLen = 20
        val udpLen = 8 + payloadLength
        val totalLen = ipLen + udpLen
        val out = ByteArray(totalLen)

        out[0] = 0x45.toByte()
        writeU16(out, 2, totalLen)
        writeU16(out, 4, (System.nanoTime() and 0xFFFF).toInt())
        writeU16(out, 6, 0x4000)
        out[8] = 64
        out[9] = PROTO_UDP.toByte()
        System.arraycopy(srcIp, 0, out, 12, 4)
        System.arraycopy(dstIp, 0, out, 16, 4)
        writeU16(out, 10, checksum(out, 0, ipLen))

        writeU16(out, ipLen, srcPort)
        writeU16(out, ipLen + 2, dstPort)
        writeU16(out, ipLen + 4, udpLen)
        System.arraycopy(payload, 0, out, ipLen + 8, payloadLength)

        val udpChecksum = transportChecksum(srcIp, dstIp, PROTO_UDP, out, ipLen, udpLen)
        writeU16(out, ipLen + 6, if (udpChecksum == 0) 0xFFFF else udpChecksum)
        return out
    }

    /**
     * Parses a DNS query packet and returns the first queried domain name.
     */
    fun parseDnsQueryDomain(data: ByteArray, offset: Int, length: Int): String? {
        if (length < 13) return null
        val qdCount = readU16(data, offset + 4)
        if (qdCount < 1) return null
        val (name, _) = readDnsName(data, offset, offset + length, offset + 12) ?: return null
        return name.ifBlank { null }
    }

    /**
     * Parses a DNS response packet, returning queried domain and all resolved IPv4 addresses.
     */
    fun parseDnsResponse(data: ByteArray, offset: Int, length: Int): Pair<String, List<String>>? {
        if (length < 12) return null
        val end = offset + length
        val qdCount = readU16(data, offset + 4)
        val anCount = readU16(data, offset + 6)
        var pos = offset + 12

        var queryDomain = ""
        for (i in 0 until qdCount) {
            val (name, nextPos) = readDnsName(data, offset, end, pos) ?: return null
            if (i == 0) queryDomain = name
            pos = nextPos + 4 // QTYPE + QCLASS
            if (pos > end) return null
        }

        val resolvedIps = mutableListOf<String>()
        for (i in 0 until anCount) {
            val (_, nextPos) = readDnsName(data, offset, end, pos) ?: break
            pos = nextPos
            if (pos + 10 > end) break
            val type = readU16(data, pos)
            val rdLength = readU16(data, pos + 8)
            pos += 10
            if (pos + rdLength > end) break
            if (type == 1 && rdLength == 4) { // A record (IPv4)
                val ip = "${data[pos].toInt() and 0xFF}.${data[pos + 1].toInt() and 0xFF}.${data[pos + 2].toInt() and 0xFF}.${data[pos + 3].toInt() and 0xFF}"
                resolvedIps.add(ip)
            }
            pos += rdLength
        }
        return if (queryDomain.isNotBlank()) queryDomain to resolvedIps else null
    }

    private fun readDnsName(buf: ByteArray, baseOffset: Int, end: Int, startPos: Int): Pair<String, Int>? {
        val sb = StringBuilder()
        var pos = startPos
        var jumped = false
        var endPos = startPos
        var safety = 0

        while (pos < end && safety++ < 64) {
            val len = buf[pos].toInt() and 0xFF
            if (len == 0) {
                if (!jumped) endPos = pos + 1
                break
            }
            if ((len and 0xC0) == 0xC0) {
                if (pos + 1 >= end) return null
                val ptr = ((len and 0x3F) shl 8) or (buf[pos + 1].toInt() and 0xFF)
                if (!jumped) endPos = pos + 2
                pos = baseOffset + ptr
                jumped = true
            } else {
                pos++
                if (pos + len > end) return null
                if (sb.isNotEmpty()) sb.append('.')
                sb.append(String(buf, pos, len, Charsets.US_ASCII))
                pos += len
                if (!jumped) endPos = pos
            }
        }
        return sb.toString() to endPos
    }

    fun ipToString(ip: ByteArray): String =
        "${ip[0].toInt() and 0xFF}.${ip[1].toInt() and 0xFF}.${ip[2].toInt() and 0xFF}.${ip[3].toInt() and 0xFF}"

    fun readU16(buf: ByteArray, offset: Int): Int =
        ((buf[offset].toInt() and 0xFF) shl 8) or (buf[offset + 1].toInt() and 0xFF)

    fun readU32(buf: ByteArray, offset: Int): Long =
        (((buf[offset].toInt() and 0xFF).toLong() shl 24) or
            ((buf[offset + 1].toInt() and 0xFF).toLong() shl 16) or
            ((buf[offset + 2].toInt() and 0xFF).toLong() shl 8) or
            (buf[offset + 3].toInt() and 0xFF).toLong()) and 0xFFFFFFFFL

    fun writeU16(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 1] = (value and 0xFF).toByte()
    }

    fun writeU32(buf: ByteArray, offset: Int, value: Long) {
        buf[offset] = ((value ushr 24) and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 3] = (value and 0xFF).toByte()
    }

    private fun checksum(buf: ByteArray, offset: Int, length: Int): Int {
        var sum = 0L
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            sum += readU16(buf, i)
            i += 2
        }
        if (i < end) {
            sum += (buf[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFF).toInt()
    }

    private fun transportChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        protocol: Int,
        buf: ByteArray,
        offset: Int,
        length: Int
    ): Int {
        var sum = 0L
        sum += readU16(srcIp, 0)
        sum += readU16(srcIp, 2)
        sum += readU16(dstIp, 0)
        sum += readU16(dstIp, 2)
        sum += protocol
        sum += length

        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            sum += readU16(buf, i)
            i += 2
        }
        if (i < end) {
            sum += (buf[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFF).toInt()
    }

    fun toInetAddress(ip: ByteArray): InetAddress = InetAddress.getByAddress(ip)
}
