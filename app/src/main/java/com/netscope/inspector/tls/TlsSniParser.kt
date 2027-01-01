package com.netscope.inspector.tls

/**
 * Extracts Server Name Indication (SNI) from a raw TLS ClientHello record
 * without decrypting the connection.
 */
object TlsSniParser {
    fun isTlsClientHello(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Boolean {
        if (length < 6) return false
        // ContentType = Handshake (0x16), LegacyVersion = 0x03 0x00..0x04, HandshakeType = ClientHello (0x01)
        return (data[offset].toInt() and 0xFF) == 0x16 &&
            (data[offset + 1].toInt() and 0xFF) == 0x03 &&
            (data[offset + 5].toInt() and 0xFF) == 0x01
    }

    fun extractSni(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): String? {
        if (!isTlsClientHello(data, offset, length)) return null
        val end = offset + length
        try {
            var pos = offset + 5 // skip TLS record header (5 bytes)
            if (pos + 4 > end) return null
            // Handshake header: 1 byte type + 3 bytes length
            pos += 4
            // ClientHello: 2 bytes version + 32 bytes random
            pos += 34
            if (pos >= end) return null

            // Session ID
            val sessionIdLen = data[pos].toInt() and 0xFF
            pos += 1 + sessionIdLen
            if (pos + 2 > end) return null

            // Cipher suites
            val cipherSuitesLen = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
            pos += 2 + cipherSuitesLen
            if (pos >= end) return null

            // Compression methods
            val compLen = data[pos].toInt() and 0xFF
            pos += 1 + compLen
            if (pos + 2 > end) return null

            // Extensions total length
            val extTotalLen = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
            pos += 2
            val extEnd = minOf(pos + extTotalLen, end)

            while (pos + 4 <= extEnd) {
                val extType = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
                val extLen = ((data[pos + 2].toInt() and 0xFF) shl 8) or (data[pos + 3].toInt() and 0xFF)
                pos += 4
                if (pos + extLen > extEnd) break

                if (extType == 0x0000 && extLen >= 5) { // server_name extension
                    var sniPos = pos + 2 // skip server_name_list length
                    val sniEnd = pos + extLen
                    while (sniPos + 3 <= sniEnd) {
                        val nameType = data[sniPos].toInt() and 0xFF
                        val nameLen = ((data[sniPos + 1].toInt() and 0xFF) shl 8) or (data[sniPos + 2].toInt() and 0xFF)
                        sniPos += 3
                        if (nameType == 0 && sniPos + nameLen <= sniEnd) {
                            return String(data, sniPos, nameLen, Charsets.US_ASCII)
                        }
                        sniPos += nameLen
                    }
                }
                pos += extLen
            }
        } catch (_: Exception) {
            return null
        }
        return null
    }
}
