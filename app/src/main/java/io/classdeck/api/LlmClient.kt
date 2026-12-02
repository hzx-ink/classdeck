package io.classdeck.api

import io.classdeck.data.ApiConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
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
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 一次调用的结果：要么拿到全文，要么拿到一个能读懂的错。 */
sealed interface LlmResult {
    data class Ok(val text: String) : LlmResult
    data class Fail(val message: String, val status: Int? = null) : LlmResult
}

class LlmException(message: String, val status: Int? = null) : IOException(message)

/**
 * OpenAI 兼容的 chat/completions 客户端。
 *
 * 刻意只依赖这一个协议：DeepSeek、通义、Kimi、Ollama、自建网关
 * 全都兼容，用户填 baseUrl + key + model 就能用，App 不绑定任何服务商。
 */
class LlmClient(private val http: OkHttpClient = defaultClient()) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * 流式生成，逐段吐字。
     * 上层用它做"边生成边显示"，同时把内容累加进文本框。
     */
    fun stream(
        cfg: ApiConfig,
        system: String,
        user: String,
        temperature: Double = cfg.temperature,
        maxTokens: Int = cfg.maxTokens,
        jsonMode: Boolean = false
    ): Flow<String> = callbackFlow {
        if (!cfg.ready) {
            close(LlmException("还没配置 API：先去设置里填地址、Key 和模型"))
            return@callbackFlow
        }

        val body = buildJsonObject {
            put("model", cfg.model)
            put("stream", true)
            put("temperature", temperature)
            put("max_tokens", maxTokens)
            if (jsonMode) putJsonObject("response_format") { put("type", "json_object") }
            putJsonArray("messages") {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", system)
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", user)
                })
            }
        }.toString()

        val request = Request.Builder()
            .url(cfg.completionsUrl())
            .header("Authorization", "Bearer ${cfg.apiKey}")
            .header("Accept", "text/event-stream")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()

        val call = http.newCall(request)
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val detail = runCatching { response.body?.string() }.getOrNull().orEmpty()
                    close(LlmException(friendly(response.code, detail), response.code))
                    return@use
                }
                val source = response.body?.source() ?: run {
                    close(LlmException("服务器没有返回内容"))
                    return@use
                }
                // 不用 exhausted() 判断结束：SSE 边收边解析时它会提前为真。
                // readUtf8Line 返回 null 才是真正的流末尾。
                while (true) {
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val payload = line.removePrefix("data:").trim()
                    if (payload.isEmpty()) continue
                    if (payload == "[DONE]") break
                    val piece = runCatching {
                        json.parseToJsonElement(payload)
                            .jsonObject["choices"]?.jsonArray?.firstOrNull()
                            ?.jsonObject?.get("delta")?.jsonObject
                            ?.get("content")?.jsonPrimitive?.content
                    }.getOrNull()
                    if (!piece.isNullOrEmpty()) trySend(piece)
                }
                close()
            }
        } catch (e: LlmException) {
            close(e)
        } catch (e: Exception) {
            close(LlmException(e.message ?: "网络请求失败"))
        }

        awaitClose { call.cancel() }
    }.flowOn(Dispatchers.IO)

    /** 一次性拿全文。生成大纲、解析 JSON 用这个。 */
    suspend fun complete(
        cfg: ApiConfig,
        system: String,
        user: String,
        temperature: Double = cfg.temperature,
        maxTokens: Int = cfg.maxTokens,
        jsonMode: Boolean = false
    ): LlmResult = kotlinx.coroutines.withContext(Dispatchers.IO) {
        if (!cfg.ready) {
            return@withContext LlmResult.Fail("还没配置 API：先去设置里填地址、Key 和模型")
        }

        var lastFail: LlmResult.Fail? = null
        // 网络抖动/服务端连接被复用掉了，重试两次通常就过；4xx 不重试
        repeat(3) { attempt ->
            when (val r = completeOnce(cfg, system, user, temperature, maxTokens, jsonMode)) {
                is LlmResult.Ok -> return@withContext r
                is LlmResult.Fail -> {
                    lastFail = r
                    val fatal = r.status != null && r.status in 400..499
                    if (fatal) return@withContext r
                    if (attempt < 2) Thread.sleep(600L * (attempt + 1))
                }
            }
        }
        lastFail ?: LlmResult.Fail("网络请求失败")
    }

    private fun completeOnce(
        cfg: ApiConfig,
        system: String,
        user: String,
        temperature: Double,
        maxTokens: Int,
        jsonMode: Boolean
    ): LlmResult {
        val body = buildJsonObject {
            put("model", cfg.model)
            put("temperature", temperature)
            put("max_tokens", maxTokens)
            if (jsonMode) putJsonObject("response_format") { put("type", "json_object") }
            putJsonArray("messages") {
                add(buildJsonObject { put("role", "system"); put("content", system) })
                add(buildJsonObject { put("role", "user"); put("content", user) })
            }
        }.toString()

        val request = Request.Builder()
            .url(cfg.completionsUrl())
            .header("Authorization", "Bearer ${cfg.apiKey}")
            .header("Connection", "close")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()

        return try {
            http.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return LlmResult.Fail(friendly(response.code, raw), response.code)
                }
                // 有服务端返回 stream 格式时也兼容一下
                val text = parseContent(raw)
                if (text.isNullOrBlank()) LlmResult.Fail("返回内容为空")
                else LlmResult.Ok(text)
            }
        } catch (e: Exception) {
            LlmResult.Fail(e.message ?: "网络请求失败")
        }
    }

    /** 兼容三种返回：普通 message.content、content 数组、以及被 SSE 包起来的流。 */
    private fun parseContent(raw: String): String? {
        val direct = runCatching {
            json.parseToJsonElement(raw).jsonObject["choices"]!!.jsonArray[0]
                .jsonObject["message"]!!.jsonObject["content"]!!
        }.getOrNull()
        if (direct != null) {
            direct.jsonPrimitiveOrNull()?.let { return it }
            // 多模态数组形式
            runCatching {
                direct.jsonArray.joinToString("") { part ->
                    part.jsonObject["text"]?.jsonPrimitive?.content.orEmpty()
                }
            }.getOrNull()?.let { return it }
        }
        // 整段是 SSE
        if (raw.contains("data:")) {
            val sb = StringBuilder()
            raw.lineSequence()
                .filter { it.startsWith("data:") }
                .map { it.removePrefix("data:").trim() }
                .filter { it != "[DONE]" }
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

    private fun kotlinx.serialization.json.JsonElement.jsonPrimitiveOrNull(): String? =
        runCatching { jsonPrimitive.content }.getOrNull()

    /** 用最低成本验证配置是否可用。 */
    suspend fun ping(cfg: ApiConfig): LlmResult = complete(
        cfg = cfg,
        system = "Reply with exactly: ok",
        user = "ping",
        maxTokens = 8
    )

    private fun friendly(code: Int, detail: String): String {
        val hint = runCatching {
            json.parseToJsonElement(detail).jsonObject["error"]?.jsonObject
                ?.get("message")?.jsonPrimitive?.content
        }.getOrNull()
        return when (code) {
            401, 403 -> "Key 被拒绝（$code）${hint?.let { "：$it" } ?: ""}"
            404 -> "地址不对（404），检查 baseUrl 是不是漏了 /v1"
            429 -> "限流或余额不足（429）${hint?.let { "：$it" } ?: ""}"
            in 500..599 -> "服务端出错（$code）${hint?.let { "：$it" } ?: ""}"
            else -> "请求失败（$code）${hint?.let { "：$it" } ?: detail.take(180)}"
        }
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}

@Serializable
data class ModelInfo(@SerialName("id") val id: String)
