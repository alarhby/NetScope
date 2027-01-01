package com.netscope.inspector.analysis

object DomainClassifier {
    const val AD = "AD"
    const val TRACKER = "TRACKER"
    const val CDN = "CDN"
    const val MEDIA = "MEDIA"
    const val SOCIAL = "SOCIAL"
    const val API = "API"
    const val OTHER = "OTHER"

    private val adKeywords = listOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "admob.com", "adservice.google", "ads.google", "unityads",
        "applovin.com", "ironsrc.com", "vungle.com", "chartboost.com",
        "inmobi.com", "mopub.com", "adcolony.com", "pangle", "taboola.com",
        "outbrain.com", "criteo.com", "pubmatic.com", "rubiconproject.com",
        "openx.net", "adnxs.com", "amazon-adsystem.com", "ads.tiktok",
        "ads.twitter", "ads.facebook", "pagead", "adclick", "adserver"
    )

    private val trackerKeywords = listOf(
        "google-analytics.com", "analytics.google", "app-measurement.com",
        "firebase-settings", "firebaselogging", "crashlytics.com",
        "appsflyer.com", "adjust.com", "branch.io", "mixpanel.com",
        "amplitude.com", "segment.io", "segment.com", "sentry.io",
        "bugsnag.com", "flurry.com", "onesignal.com", "clevertap.com",
        "kochava.com", "singular.net", "datadoghq.com", "newrelic.com",
        "hotjar.com", "scorecardresearch.com", "quantserve.com",
        "telemetry", "metrics.", "stats.", "tracking.", "log-va.", "mon-va."
    )

    private val cdnKeywords = listOf(
        "cloudfront.net", "akamaihd.net", "akamaized.net", "fastly.net",
        "cloudflare.com", "cdnjs.", "jsdelivr.net", "unpkg.com",
        "gstatic.com", "googleusercontent.com", "fbcdn.net", "cdninstagram.com",
        "twimg.com", "tiktokcdn.com", "byteoversea.com", "ibytedtos.com",
        "edgecastcdn.net", "lldns.net", "azureedge.net", "stackpathdns.com",
        "cdn.", ".cdn.", "static.", "assets."
    )

    private val mediaKeywords = listOf(
        "googlevideo.com", "youtube.com", "youtu.be", "ytimg.com",
        "vimeo.com", "vimeocdn.com", "nflxvideo.net", "netflix.com",
        "twitch.tv", "ttvnw.net", "spotify.com", "scdn.co",
        "soundcloud.com", "dailymotion.com", "shahid.net", "mbc.net",
        "hls", "stream", "video", "vod.", "live."
    )

    private val socialKeywords = listOf(
        "facebook.com", "instagram.com", "whatsapp.net", "whatsapp.com",
        "tiktok.com", "tiktokv.com", "snapchat.com", "sc-cdn.net",
        "twitter.com", "x.com", "t.me", "telegram.org", "reddit.com",
        "linkedin.com", "pinterest.com", "discord.com", "discordapp.com"
    )

    fun classify(host: String, path: String = "", mediaType: String = MediaDetector.NONE): String {
        if (mediaType in setOf(MediaDetector.HLS, MediaDetector.DASH, MediaDetector.VIDEO, MediaDetector.AUDIO)) {
            return MEDIA
        }
        val h = host.lowercase().trim()
        val p = path.lowercase()
        if (h.isEmpty()) return OTHER

        if (adKeywords.any { h.contains(it) } || p.contains("/ads/") || p.contains("ad_unit")) return AD
        if (trackerKeywords.any { h.contains(it) } || p.contains("/telemetry") || p.contains("/analytics")) return TRACKER
        if (mediaKeywords.any { h.contains(it) }) return MEDIA
        if (cdnKeywords.any { h.contains(it) }) return CDN
        if (socialKeywords.any { h.contains(it) }) return SOCIAL
        if (h.startsWith("api.") || h.contains(".api.") || h.startsWith("graph.") || p.startsWith("/api/") || p.contains("/v1/") || p.contains("/v2/") || p.contains("/graphql")) {
            return API
        }
        return OTHER
    }

    fun arabicLabel(category: String): String = when (category) {
        AD -> "إعلانات"
        TRACKER -> "تتبع وتحليلات"
        CDN -> "شبكة توزيع (CDN)"
        MEDIA -> "وسائط وفيديو"
        SOCIAL -> "تواصل اجتماعي"
        API -> "واجهات API"
        else -> "أخرى"
    }
}
