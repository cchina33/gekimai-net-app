package com.miahina.ongekimai

import java.net.URI
import java.util.Locale

/**
 * 対応する3サイト（オンゲキ / maimai / チュウニズム）の定義とURL検証ユーティリティ。
 */
enum class NetSite(
    val modeId: Int,
    val homeUrl: String,
    val primaryHost: String,
    val allowedHostSuffixes: List<String>,
    val filePrefix: String
) {
    ONGEKI(
        modeId = 0,
        homeUrl = "https://ongeki-net.com/ongeki-mobile/",
        primaryHost = "ongeki-net.com",
        allowedHostSuffixes = listOf("ongeki-net.com"),
        filePrefix = "ongeki"
    ),
    MAIMAI(
        modeId = 1,
        homeUrl = "https://maimaidx.jp/maimai-mobile/",
        primaryHost = "maimaidx.jp",
        allowedHostSuffixes = listOf("maimaidx.jp"),
        filePrefix = "maimai"
    ),
    CHUNITHM(
        modeId = 2,
        homeUrl = "https://new.chunithm-net.com/",
        primaryHost = "new.chunithm-net.com",
        allowedHostSuffixes = listOf("chunithm-net.com"),
        filePrefix = "chunithm"
    );

    companion object {
        private val TRUSTED_SSL_SUFFIXES = entries.flatMap { it.allowedHostSuffixes } +
            listOf("sega.jp", "sega-id.com", "am-all.net")

        private val AUTO_LOGIN_SUFFIXES = entries.flatMap { it.allowedHostSuffixes } +
            listOf("sega.jp", "am-all.net")

        fun fromModeId(modeId: Int): NetSite =
            entries.firstOrNull { it.modeId == modeId } ?: ONGEKI

        fun extractHost(url: String?): String? {
            if (url.isNullOrBlank()) return null
            return try {
                val uri = URI(url.trim())
                val scheme = uri.scheme?.lowercase(Locale.ROOT)
                if (scheme != "http" && scheme != "https") return null
                uri.host?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
            } catch (_: Exception) {
                null
            }
        }

        fun isHttpsUrl(url: String?): Boolean {
            if (url.isNullOrBlank()) return false
            return try {
                val uri = URI(url.trim())
                uri.scheme?.lowercase(Locale.ROOT) == "https" && !uri.host.isNullOrBlank()
            } catch (_: Exception) {
                false
            }
        }

        fun fromUrl(url: String?): NetSite? {
            val host = extractHost(url) ?: return null
            return entries.firstOrNull { site ->
                site.allowedHostSuffixes.any { suffix -> matchesHostSuffix(host, suffix) }
            }
        }

        fun isTrustedSegaDomain(url: String?): Boolean {
            if (!isHttpsUrl(url)) return false
            val host = extractHost(url) ?: return false
            return TRUSTED_SSL_SUFFIXES.any { suffix -> matchesHostSuffix(host, suffix) }
        }

        fun isAutoLoginAllowed(url: String?): Boolean {
            if (!isHttpsUrl(url)) return false
            val host = extractHost(url) ?: return false
            return AUTO_LOGIN_SUFFIXES.any { suffix -> matchesHostSuffix(host, suffix) }
        }

        private fun matchesHostSuffix(host: String, suffix: String): Boolean =
            host == suffix || host.endsWith(".$suffix")
    }
}
