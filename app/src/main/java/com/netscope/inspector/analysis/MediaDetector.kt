package com.netscope.inspector.analysis

object MediaDetector {
    const val NONE = "NONE"
    const val HLS = "HLS"
    const val DASH = "DASH"
    const val VIDEO = "VIDEO"
    const val AUDIO = "AUDIO"
    const val IMAGE = "IMAGE"

    fun detect(url: String, contentType: String = "", host: String = ""): String {
        val u = url.lowercase()
        val ct = contentType.lowercase()
        val cleanPath = u.substringBefore("?").substringBefore("#")

        // HLS playlists and segments
        if (cleanPath.endsWith(".m3u8") ||
            ct.contains("application/vnd.apple.mpegurl") ||
            ct.contains("application/x-mpegurl") ||
            u.contains("m3u8")
        ) {
            return HLS
        }

        // MPEG-DASH manifests
        if (cleanPath.endsWith(".mpd") ||
            ct.contains("application/dash+xml") ||
            u.contains(".mpd?")
        ) {
            return DASH
        }

        // Video files & streams
        if (ct.startsWith("video/") ||
            cleanPath.endsWith(".mp4") ||
            cleanPath.endsWith(".m4v") ||
            cleanPath.endsWith(".webm") ||
            cleanPath.endsWith(".mkv") ||
            cleanPath.endsWith(".mov") ||
            cleanPath.endsWith(".flv") ||
            cleanPath.endsWith(".ts") ||
            cleanPath.endsWith(".m4s") ||
            host.lowercase().contains("googlevideo.com")
        ) {
            return VIDEO
        }

        // Audio files & streams
        if (ct.startsWith("audio/") ||
            cleanPath.endsWith(".mp3") ||
            cleanPath.endsWith(".aac") ||
            cleanPath.endsWith(".m4a") ||
            cleanPath.endsWith(".ogg") ||
            cleanPath.endsWith(".opus") ||
            cleanPath.endsWith(".wav")
        ) {
            return AUDIO
        }

        // Images
        if (ct.startsWith("image/") ||
            cleanPath.endsWith(".jpg") ||
            cleanPath.endsWith(".jpeg") ||
            cleanPath.endsWith(".png") ||
            cleanPath.endsWith(".webp") ||
            cleanPath.endsWith(".gif") ||
            cleanPath.endsWith(".avif")
        ) {
            return IMAGE
        }

        return NONE
    }

    fun arabicLabel(mediaType: String): String = when (mediaType) {
        HLS -> "بث HLS (m3u8)"
        DASH -> "بث DASH (mpd)"
        VIDEO -> "فيديو"
        AUDIO -> "صوت"
        IMAGE -> "صورة"
        else -> "غير وسائط"
    }
}
