package io.classdeck.net

import io.classdeck.data.AccessCodeStatus
import io.classdeck.data.AccessCodeVerifyRequest
import io.classdeck.data.AccessCodeVerifyResponse
import io.classdeck.data.CreateStageRequest
import io.classdeck.data.CreateStageResponse
import io.classdeck.data.GenerateJobResponse
import io.classdeck.data.GenerateRequest
import io.classdeck.data.HealthResponse
import io.classdeck.data.JobStatusResponse
import io.classdeck.data.MaterialDto
import io.classdeck.data.MaterialsResponse
import io.classdeck.data.StageDocument
import io.classdeck.data.StagesResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 服务端返回的可读错误。 */
class OpenMaicException(message: String, val status: Int? = null) : IOException(message)

/**
 * OpenMAIC 服务端的瘦客户端。
 *
 * 只做转发：所有业务逻辑（大纲、场景生成、agent 编排、知识库切块与检索、
 * 模型调用）都在服务端。这个类只负责把 HTTP 契约包装成 Kotlin 方法，
 * 并保证 cookie 会话在各次请求之间一致。
 */
class OpenMaicClient(private val cookies: PersistentCookieJar) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        // 上传大材料 + 服务端抽取，给足时间
        .callTimeout(300, TimeUnit.SECONDS)
        .cookieJar(cookies)
        .retryOnConnectionFailure(true)
        .build()

    private var baseUrl: String = ""

    fun setBase(url: String) {
        baseUrl = url.trim().trimEnd('/')
    }

    fun base(): String = baseUrl

    fun hasSession(): Boolean = cookies.hasSession()

    fun logout() = cookies.clear()

    /* ---------------- 连通性与鉴权 ---------------- */

    /**
     * 健康检查。`/api/health` 是唯一免鉴权的接口，
     * 用它同时确认"是不是 OpenMAIC 服务端"和"有没有访问码"。
     */
    suspend fun health(url: String): HealthResponse = withContext(Dispatchers.IO) {
        setBase(url)
        val raw = get("/api/health")
        json.decodeFromString(HealthResponse.serializer(), raw)
    }

    suspend fun accessCodeStatus(): AccessCodeStatus = withContext(Dispatchers.IO) {
        val raw = get("/api/access-code/status")
        json.decodeFromString(AccessCodeStatus.serializer(), raw)
    }

    /** 用访问码换取 openmaic_access cookie。 */
    suspend fun verifyAccessCode(code: String): Boolean = withContext(Dispatchers.IO) {
        val body = json.encodeToString(AccessCodeVerifyRequest.serializer(), AccessCodeVerifyRequest(code))
        val raw = post("/api/access-code/verify", body)
        val r = runCatching {
            json.decodeFromString(AccessCodeVerifyResponse.serializer(), raw)
        }.getOrNull()
        r?.valid ?: true // 有些版本成功时返回 200 空体
    }

    /* ---------------- 课程 ---------------- */

    suspend fun listStages(): List<io.classdeck.data.StageSummary> = withContext(Dispatchers.IO) {
        val raw = get("/api/stages")
        json.decodeFromString(StagesResponse.serializer(), raw).stages
    }

    suspend fun createStage(name: String, description: String? = null): io.classdeck.data.StageSummary =
        withContext(Dispatchers.IO) {
            val body = json.encodeToString(
                CreateStageRequest.serializer(),
                CreateStageRequest(name = name, description = description)
            )
            val raw = post("/api/stages", body)
            json.decodeFromString(CreateStageResponse.serializer(), raw).stage
        }

    suspend fun getStage(id: String): StageDocument = withContext(Dispatchers.IO) {
        val raw = get("/api/stages/$id")
        json.decodeFromString(StageDocument.serializer(), raw)
    }

    suspend fun deleteStage(id: String) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/stages/$id", null)
        Unit
    }

    suspend fun renameStage(id: String, name: String) = withContext(Dispatchers.IO) {
        val quoted = buildString {
            append('"')
            name.forEach { ch ->
                when (ch) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (ch < ' ') append(" ") else append(ch)
                }
            }
            append('"')
        }
        request("PATCH", "/api/stages/$id", """{"name":$quoted}""")
        Unit
    }

    /* ---------------- 生成任务 ---------------- */

    /**
     * 提交生成任务。服务端会用自己的流水线（大纲 → 场景）跑，
     * App 只拿 jobId 去轮询。
     */
    suspend fun startGeneration(requirement: String, materialIds: List<String>): GenerateJobResponse =
        withContext(Dispatchers.IO) {
            val body = json.encodeToString(
                GenerateRequest.serializer(),
                GenerateRequest(requirement = requirement, materialIds = materialIds)
            )
            val raw = post("/api/generate-classroom", body)
            json.decodeFromString(GenerateJobResponse.serializer(), raw)
        }

    suspend fun pollJob(jobId: String): JobStatusResponse = withContext(Dispatchers.IO) {
        val raw = get("/api/generate-classroom/$jobId")
        json.decodeFromString(JobStatusResponse.serializer(), raw)
    }

    /* ---------------- 材料 ---------------- */

    suspend fun listMaterials(): List<MaterialDto> = withContext(Dispatchers.IO) {
        val raw = get("/api/materials")
        json.decodeFromString(MaterialsResponse.serializer(), raw).materials
    }

    /**
     * 上传材料。
     *
     * 服务端收的是 raw body（不是 multipart），文件名走 X-Material-Filename 头，
     * 且该头对非 ASCII 要求 percent-encode。这里按契约来，
     * 不要用 MultipartBody——那会得到 415。
     */
    suspend fun uploadMaterial(
        bytes: ByteArray,
        fileName: String,
        mime: String,
        toLibrary: Boolean = true
    ): MaterialDto = withContext(Dispatchers.IO) {
        val safeMime = mime.ifBlank { "application/octet-stream" }
        val encodedName = java.net.URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")
        val query = if (toLibrary) "?scope=library" else ""

        val body: RequestBody = bytes.toRequestBody(safeMime.toMediaType())
        val req = Request.Builder()
            .url(base() + "/api/materials" + query)
            .header("X-Material-Filename", encodedName)
            .post(body)
            .build()

        val raw = exec(req)
        json.decodeFromString(MaterialDto.serializer(), raw)
    }

    suspend fun deleteMaterial(id: String) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/materials/$id", null)
        Unit
    }

    /* ---------------- agent 会话 ---------------- */

    /** 让服务端 agent 改课/继续讲。这里只提交消息，事件流交给 WebView 或轮询。 */
    suspend fun sendAgentMessage(sessionId: String, text: String): String = withContext(Dispatchers.IO) {
        val quoted = buildString {
            append('"')
            text.forEach { ch ->
                when (ch) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (ch < ' ') append(" ") else append(ch)
                }
            }
            append('"')
        }
        post("/api/agent/sessions/$sessionId/messages", """{"text":$quoted}""")
    }

    /* ---------------- 底层 ---------------- */

    private fun get(path: String): String =
        exec(Request.Builder().url(fullUrl(path)).get().build())

    private fun post(path: String, jsonBody: String): String =
        exec(
            Request.Builder()
                .url(fullUrl(path))
                .post(jsonBody.toRequestBody("application/json".toMediaType()))
                .build()
        )

    private fun request(method: String, path: String, jsonBody: String?): String {
        val b = Request.Builder().url(fullUrl(path))
        when (method) {
            "DELETE" -> b.delete()
            "PATCH" -> b.patch(
                (jsonBody ?: "{}").toRequestBody("application/json".toMediaType())
            )
            else -> b.get()
        }
        return exec(b.build())
    }

    private fun fullUrl(path: String): String {
        if (baseUrl.isBlank()) throw OpenMaicException("还没设置服务器地址")
        return baseUrl + path
    }

    private fun exec(req: Request): String {
        // 构造阶段的异常要在 try 内，否则非法 URL / 非法 header 会直接崩到 UI
        return try {
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw OpenMaicException(friendly(resp.code, text), resp.code)
                }
                text
            }
        } catch (e: OpenMaicException) {
            throw e
        } catch (e: IllegalArgumentException) {
            throw OpenMaicException("地址或请求格式不合法：${baseUrl.take(80)}")
        } catch (e: IOException) {
            throw OpenMaicException(e.message ?: "连不上服务器")
        }
    }

    private fun friendly(code: Int, body: String): String {
        val hint = runCatching {
            val o = json.parseToJsonElement(body)
            val obj = o as? kotlinx.serialization.json.JsonObject
            (obj?.get("message") ?: obj?.get("error"))?.let {
                runCatching { it.toString().trim('"') }.getOrNull()
            }
        }.getOrNull()
        return when (code) {
            401 -> "需要访问码，或会话已过期"
            403 -> "没有权限${hint?.let { "：$it" } ?: ""}"
            404 -> "接口不存在（404），确认服务器是 OpenMAIC 且版本匹配"
            409 -> "状态冲突${hint?.let { "：$it" } ?: ""}"
            413 -> "文件太大，超出服务端上限"
            415 -> "服务端不接受这个文件类型"
            429 -> "任务太多，稍后再试"
            in 500..599 -> "服务端出错（$code）"
            else -> "请求失败（$code）${hint?.let { "：$it" } ?: ""}"
        }
    }
}
