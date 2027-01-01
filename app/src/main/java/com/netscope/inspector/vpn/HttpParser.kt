package com.netscope.inspector.vpn

/**
 * Lightweight HTTP/1.x request & response header/preview parser used for both
 * plaintext HTTP and decrypted HTTPS streams.
 */
object HttpParser {
    private val httpMethods = listOf(
        "GET ", "POST ", "PUT ", "DELETE ", "HEAD ", "OPTIONS ", "PATCH "
    )

    data class ParsedRequest(
        val method: String,
        val path: String,
        val host: String,
        val headersText: String,
        val bodyPreview: String
    )

    data class ParsedResponse(
        val statusCode: Int,
        val contentType: String,
        val headersText: String,
        val bodyPreview: String
    )

    fun looksLikeHttpRequest(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Boolean {
        if (length < 8) return false
        val prefix = String(data, offset, minOf(10, length), Charsets.US_ASCII)
        return httpMethods.any { prefix.startsWith(it) }
    }

    fun parseRequest(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): ParsedRequest? {
        if (!looksLikeHttpRequest(data, offset, length)) return null
        val text = String(data, offset, minOf(length, 8192), Charsets.ISO_8859_1)
        val headerEnd = text.indexOf("\r\n\r\n")
        val headerBlock = if (headerEnd >= 0) text.substring(0, headerEnd) else text
        val lines = headerBlock.split("\r\n")
        if (lines.isEmpty()) return null

        val parts = lines[0].split(" ")
        if (parts.size < 2) return null
        val method = parts[0].trim()
        val path = parts[1].trim()

        var host = ""
        for (i in 1 until lines.size) {
            val line = lines[i]
            if (line.startsWith("Host:", ignoreCase = true)) {
                host = line.substringAfter(":").trim()
                break
            }
        }

        val bodyPreview = if (headerEnd >= 0 && headerEnd + 4 < text.length) {
            sanitizePreview(text.substring(headerEnd + 4).take(1024))
        } else ""

        return ParsedRequest(
            method = method,
            path = path,
            host = host,
            headersText = headerBlock.take(3000),
            bodyPreview = bodyPreview
        )
    }

    fun parseResponse(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): ParsedResponse? {
        if (length < 12) return null
        val text = String(data, offset, minOf(length, 8192), Charsets.ISO_8859_1)
        if (!text.startsWith("HTTP/")) return null

        val headerEnd = text.indexOf("\r\n\r\n")
        val headerBlock = if (headerEnd >= 0) text.substring(0, headerEnd) else text
        val lines = headerBlock.split("\r\n")
        if (lines.isEmpty()) return null

        val statusParts = lines[0].split(" ")
        val statusCode = statusParts.getOrNull(1)?.toIntOrNull() ?: 0

        var contentType = ""
        for (i in 1 until lines.size) {
            val line = lines[i]
            if (line.startsWith("Content-Type:", ignoreCase = true)) {
                contentType = line.substringAfter(":").trim()
                break
            }
        }

        val isTextual = contentType.contains("json", true) ||
            contentType.contains("text", true) ||
            contentType.contains("xml", true) ||
            contentType.contains("mpegurl", true) ||
            contentType.contains("javascript", true) ||
            contentType.contains("form", true)

        val bodyPreview = if (isTextual && headerEnd >= 0 && headerEnd + 4 < text.length) {
            sanitizePreview(text.substring(headerEnd + 4).take(1024))
        } else ""

        return ParsedResponse(
            statusCode = statusCode,
            contentType = contentType,
            headersText = headerBlock.take(3000),
            bodyPreview = bodyPreview
        )
    }

    private fun sanitizePreview(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (c in raw) {
            if (c == '\n' || c == '\r' || c == '\t' || (c.code in 32..126)) {
                sb.append(c)
            }
        }
        return sb.toString().trim()
    }
}
