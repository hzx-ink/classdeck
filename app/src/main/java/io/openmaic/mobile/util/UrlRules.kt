package io.openmaic.mobile.util

import android.net.Uri
import java.net.URI

/** 判断一个链接该留在 App 内、丢给系统，还是直接下载。 */
object UrlRules {

    private val systemSchemes = setOf(
        "mailto", "tel", "sms", "smsto", "mms", "geo", "market",
        "weixin", "alipays", "intent", "whatsapp", "tg"
    )

    fun normalize(input: String): String? {
        val raw = input.trim()
        if (raw.isEmpty()) return null
        val withScheme = when {
            raw.startsWith("http://", true) || raw.startsWith("https://", true) -> raw
            raw.startsWith("//") -> "https:$raw"
            else -> "http://$raw"
        }
        return try {
            val u = URI(withScheme)
            val host = u.host ?: return null
            if (host.isBlank()) return null
            // 去掉末尾斜杠，方便拼接
            withScheme.trimEnd('/')
        } catch (e: Exception) {
            null
        }
    }

    fun isHttp(url: String?): Boolean {
        if (url == null) return false
        return url.startsWith("http://", true) || url.startsWith("https://", true)
    }

    fun shouldHandToSystem(url: String): Boolean {
        val scheme = Uri.parse(url).scheme?.lowercase() ?: return true
        if (scheme == "http" || scheme == "https") return false
        return scheme in systemSchemes || scheme != "about"
    }

    fun isDownload(url: String): Boolean {
        val path = Uri.parse(url).path?.lowercase() ?: return false
        return DOWNLOAD_EXT.any { path.endsWith(it) }
    }

    /** 同源（含端口）即认为是应用内导航。 */
    fun sameOrigin(a: String, b: String): Boolean = runCatching {
        val ua = URI(a)
        val ub = URI(b)
        ua.host.equals(ub.host, true) && effectivePort(ua) == effectivePort(ub)
    }.getOrDefault(false)

    private fun effectivePort(u: URI): Int =
        if (u.port > 0) u.port else if (u.scheme.equals("https", true)) 443 else 80

    private val DOWNLOAD_EXT = listOf(
        ".pptx", ".ppt", ".pdf", ".zip", ".docx", ".doc", ".xlsx", ".csv",
        ".mp4", ".mp3", ".wav", ".m4a", ".png", ".jpg", ".jpeg", ".webp", ".html"
    )
}
