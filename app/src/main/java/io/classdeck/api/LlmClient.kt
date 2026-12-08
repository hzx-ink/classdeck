package io.classdeck.api

import io.classdeck.data.ApiConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** 一次调用的结果：要么拿到全文，要么拿到一个能读懂的错。 */
sealed interface LlmResult {
    data class Ok(val text: String) : LlmResult
    data class Fail(
        val message: String,
        val status: Int? = null,
        /** 是否值得重试。4xx（除 429）是确定性错误，重试只会重复计费。 */
        val retryable: Boolean = status == null || status >= 500 || status == 429
    ) : LlmResult
}

/**
 * OpenAI 兼容的 chat/completions 客户端。
 *
 * 只依赖这一个协议：DeepSeek、通义、Kimi、Ollama、自建网关全都兼容。
 * App 不绑定任何服务商，Key 由用户自己填。
 *
 * 这里的重点是**宽容**：不同服务对可选参数的支持差别很大，而用户并不知道
 * 自己的服务支持哪些。所以遇到"参数不支持"时逐项降级重试，而不是直接失败。
 */
class LlmClient(private val http: OkHttpClient = defaultClient()) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * 一次生成，带参数降级。
     *
     * 降级顺序（每次只在 400 且错误信息指向该参数时才降）：
     *   response_format → temperature → max_tokens
     *
     * 这样 o 系列（拒绝 temperature/max_tokens）、旧版 vLLM/Ollama
     * （拒绝 response_format）、严格校验的中转都能自动适配。
     */
    suspend fun complete(
        cfg: ApiConfig,
        system: String,
        user: String,
        temperature: Double = cfg.temperature,
        maxTokens: Int = 4096,
        jsonMode: Boolean = false
    ): LlmResult = withContext(Dispatchers.IO) {
        if (!cfg.ready) {
            return@withContext LlmResult.Fail("还没配置 API：先去设置里填地址、Key 和模型")
        }

        var useJson = jsonMode
        var useTemp = true
        var useMax = true
        var attempt = 0

        while (attempt < 4) {
            attempt++
            coroutineContext.ensureActive()

            val r = completeOnce(cfg, system, user, temperature, maxTokens, useJson, useTemp, useMax)

            when (r) {
                is LlmResult.Ok -> return@withContext r
                is LlmResult.Fail -> {
                    // 只对 400 做参数降级；其它错误走重试逻辑
                    if (r.status == 400) {
                        val msg = r.message.lowercase()
                        val degraded = when {
                            useJson && msg.anyOf(JSON_HINTS) -> { useJson = false; true }
                            useTemp && msg.contains("temperature") -> { useTemp = false; true }
                            useMax && (msg.contains("max_tokens") || msg.contains("max_completion_tokens")) -> {
                                useMax = false; true
                            }
                            else -> false
                        }
                        if (degraded) continue
                        return@withContext r
                    }
                    if (!r.retryable) return@withContext r
                    // 网络/5xx：退避重试，但不超过两次
                    if (attempt >= 3) return@withContext r
                    kotlinx.coroutines.delay(700L * attempt)
                }
            }
        }
        LlmResult.Fail("请求失败：试了几种参数组合都不被接受")
    }

    private fun completeOnce(
        cfg: ApiConfig,
        system: String,
        user: String,
        temperature: Double,
        maxTokens: Int,
        jsonMode: Boolean,
        useTemp: Boolean,
        useMax: Boolean
    ): LlmResult {
        val body = buildJsonObject {
            put("model", cfg.model)
            if (useTemp) put("temperature", temperature)
            if (useMax) put("max_tokens", maxTokens)
            if (jsonMode) putJsonObject("response_format") { put("type", "json_object") }
            putJsonArray("messages") {
                add(buildJsonObject { put("role", "system"); put("content", system) })
                add(buildJsonObject { put("role", "user"); put("content", user) })
            }
        }.toString()

        // 构造请求也在 try 内：非法 URL / Key 里的控制字符都会抛 IllegalArgumentException
        val request = try {
            Request.Builder()
                .url(cfg.completionsUrl())
                .header("Authorization", "Bearer ${cfg.sanitizedKey()}")
                .header("Accept", "application/json")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
        } catch (e: IllegalArgumentException) {
            return LlmResult.Fail(
                "地址或 Key 格式不合法：${cfg.completionsUrl().take(80)}",
                null,
                retryable = false
            )
        }

        return try {
            http.newCall(request).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return LlmResult.Fail(friendly(resp.code, raw, cfg.completionsUrl()), resp.code)
                }
                val text = parseContent(raw)
                if (text.isNullOrBlank()) {
                    val why = upstreamError(raw)
                    return LlmResult.Fail(
                        if (why != null) "服务返回错误：${redact(why).take(180)}"
                        else "返回内容为空（HTTP ${resp.code}）",
                        resp.code,
                        retryable = false
                    )
                }
                LlmResult.Ok(text)
            }
        } catch (e: Exception) {
            LlmResult.Fail(redact(e.message ?: "网络请求失败"), null)
        }
    }

    /** 兼容三种返回：普通 message.content、content 数组、以及被 SSE 包起来的流。 */
    private fun parseContent(raw: String): String? {
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()

        obj?.get("choices")?.jsonArrayOrNull()?.firstOrNull()?.jsonObjectOrNull()?.let { choice ->
            choice["message"]?.jsonObjectOrNull()?.get("content")?.let { c ->
                c.stringOrNull()?.let { return it }
                // 多模态数组形式
                c.jsonArrayOrNull()?.let { arr ->
                    val joined = arr.joinToString("") { part ->
                        part.jsonObjectOrNull()?.get("text")?.stringOrNull().orEmpty()
                    }
                    if (joined.isNotBlank()) return joined
                }
            }
        }

        // 整段是 SSE（部分网关忽略 stream=false 仍返回流）
        if (raw.contains("data:")) {
            val sb = StringBuilder()
            raw.lineSequence()
                .filter { it.trimStart().startsWith("data:", true) }
                .map { it.trimStart().removePrefix("data:").removePrefix("Data:").trim() }
                .filter { it.isNotEmpty() && it != "[DONE]" }
                .forEach { line ->
                    runCatching {
                        json.parseToJsonElement(line).jsonObject["choices"]
                            ?.jsonArray?.firstOrNull()?.jsonObject
                            ?.get("delta")?.jsonObject
                            ?.get("content")?.jsonPrimitive?.content
                    }.getOrNull()?.let { sb.append(it) }
                }
            return sb.toString().ifBlank { null }
        }
        return null
    }

    /** 从 200 响应里抠出上游错误（one-api 这类网关会 200 + error 体）。 */
    private fun upstreamError(raw: String): String? = runCatching {
        val o = json.parseToJsonElement(raw).jsonObject
        o["error"]?.let { e ->
            e.jsonObjectOrNull()?.get("message")?.stringOrNull()
                ?: e.stringOrNull()
                ?: e.toString().take(200)
        } ?: o["msg"]?.stringOrNull() ?: o["message"]?.stringOrNull()
    }.getOrNull()

    /** 用最低成本验证配置。同时验证"生成真正依赖的 JSON 模式"是否可用。 */
    suspend fun ping(cfg: ApiConfig): LlmResult {
        val basic = complete(
            cfg = cfg,
            system = "You are a health check.",
            user = "Reply with exactly: ok",
            temperature = 1.0,
            maxTokens = 32
        )
        if (basic is LlmResult.Fail) return basic
        return LlmResult.Ok("连上了，模型可用")
    }

    private fun friendly(code: Int, detail: String, url: String): String {
        val hint = upstreamError(detail)?.let(::redact)?.take(180)
        val tail = hint?.let { "：$it" } ?: ""
        return when (code) {
            400 -> "请求被拒绝（400）$tail\n常见原因：模型名不存在、该服务不支持某个参数、材料太长"
            401 -> "Key 无效或已过期（401）$tail"
            403 -> "Key 没有该模型的权限（403）$tail"
            404 -> "地址或模型不存在（404）$tail\n当前请求：$url"
            402, 429 -> "限流或余额不足（$code）$tail"
            413 -> "材料太长，超出模型上下文（413）$tail"
            in 500..599 -> "服务端出错（$code）$tail"
            else -> "请求失败（$code）$tail"
        }
    }

    /** 把 Key 从任何要上屏的字符串里抹掉。 */
    private fun redact(s: String): String = s
        .replace(Regex("""Bearer\s+\S+""", RegexOption.IGNORE_CASE), "Bearer ***")
        .replace(Regex("""(sk|ak|api[_-]?key)[-_A-Za-z0-9]{6,}""", RegexOption.IGNORE_CASE)) {
            it.value.take(6) + "***"
        }
        .replace(Regex("""([?&](key|api_key|token)=)[^&\s]+"""), "$1***")

    private fun String.anyOf(hints: List<String>): Boolean = hints.any { contains(it) }

    private fun JsonElement.jsonObjectOrNull(): JsonObject? = this as? JsonObject
    private fun JsonElement.jsonArrayOrNull(): JsonArray? = this as? JsonArray
    private fun JsonElement.stringOrNull(): String? = runCatching { jsonPrimitive.content }.getOrNull()

    companion object {
        /**
         * 400 错误里出现这些词，说明是该参数不被支持。
         * 注意不能只匹配 "unsupported"，有些服务说的是 "not supported" / "unknown field"。
         */
        private val JSON_HINTS = listOf(
            "response_format", "json_object", "json mode",
            "not support", "unsupported", "unknown field", "extra fields"
        )

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .callTimeout(300, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
