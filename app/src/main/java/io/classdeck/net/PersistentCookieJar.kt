package io.classdeck.net

import android.content.Context
import kotlinx.serialization.json.Json
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.io.File

/**
 * 持久化 CookieJar。
 *
 * OpenMAIC 的身份完全由 cookie 承载：`anonymous_id` 认这个"匿名设备"，
 * `openmaic_access` 认访问码换来的会话。这两者一旦丢失，服务端就会把你
 * 当成一个新用户——课程列表变空、上传的材料不可见、轮询 job 返回 404。
 * 所以 cookie 必须落盘，并且进程重启后原样复用。
 *
 * 用文本文件而不是 SharedPreferences：cookie 是同域的小集合，
 * 一个文件读写最简单，也不会因为一次 flush 失败而整体丢失。
 */
class PersistentCookieJar(context: Context) : CookieJar {

    private val file = File(context.filesDir, "cookies.txt")
    private val lock = Any()

    /** host -> cookie 列表 */
    private val store = linkedMapOf<String, MutableList<Cookie>>()

    init {
        load()
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        synchronized(lock) {
            val host = url.host
            val bucket = store.getOrPut(host) { mutableListOf() }
            for (c in cookies) {
                // 同名同 path 的新值覆盖旧值（服务端续期 anonymous_id 时会这样）
                bucket.removeAll { it.name == c.name && it.path == c.path }
                if (c.expiresAt > System.currentTimeMillis()) bucket.add(c)
            }
            persist()
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val all = store.values.flatten().filter { it.expiresAt > now }
            // 只发 domain 匹配的 cookie，避免把 A 站的会话发给 B 站
            return all.filter { cookie ->
                val d = cookie.domain.trimStart('.')
                url.host == d || url.host.endsWith(".$d")
            }
        }
    }

    /** 退出登录 / 换服务器时用。 */
    fun clear() {
        synchronized(lock) {
            store.clear()
            file.delete()
        }
    }

    fun hasSession(): Boolean = synchronized(lock) {
        val now = System.currentTimeMillis()
        store.values.flatten().any { it.expiresAt > now }
    }

    private fun persist() {
        runCatching {
            val lines = store.values.flatten().joinToString("\n") { c ->
                // Cookie.toString() 的格式正好可以被 Cookie.parse 读回
                c.toString()
            }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(lines)
            if (file.exists()) file.delete()
            tmp.renameTo(file)
        }
    }

    private fun load() {
        runCatching {
            if (!file.exists()) return
            file.readLines().forEach { line ->
                if (line.isBlank()) return@forEach
                val c = Cookie.parse(HttpUrl.Builder().scheme("https").host("placeholder").build(), line)
                    ?: return@forEach
                store.getOrPut(c.domain) { mutableListOf() }.add(c)
            }
        }
    }
}
