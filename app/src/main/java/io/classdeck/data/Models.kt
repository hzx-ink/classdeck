package io.classdeck.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

/* ------------------------------------------------------------------
 * 课程数据模型
 *
 * 借的是 OpenMAIC 的"两段式生成"结构：先出大纲（OutlineItem），
 * 再把每个大纲项展开成场景（Scene）。但类型是我们自己的，只保留
 * 手机端真正会渲染、会念、会考的东西，不做它那 21 种动作的兼容。
 * ------------------------------------------------------------------ */

@Serializable
enum class SceneKind {
    @SerialName("slide") SLIDE,      // 讲解页：标题 + 要点 + 讲稿
    @SerialName("quiz") QUIZ,        // 测验：单/多选 + 解析
    @SerialName("cards") CARDS,      // 记忆卡：正反面，适合背概念
    @SerialName("code") CODE,        // 代码页：带注释的片段
    @SerialName("summary") SUMMARY   // 收束页：回顾 + 待办
}

@Serializable
data class OutlineItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val goal: String = "",
    val kind: SceneKind = SceneKind.SLIDE
)

@Serializable
data class QuizOption(
    val text: String,
    val correct: Boolean = false
)

@Serializable
data class Scene(
    val id: String = UUID.randomUUID().toString(),
    val kind: SceneKind = SceneKind.SLIDE,
    val title: String = "",
    /** 讲解要点 / 代码行 / 卡片正面等，按 kind 解释 */
    val bullets: List<String> = emptyList(),
    /** 讲稿：TTS 念这段，也是"这节课讲了什么"的正文 */
    val narration: String = "",
    /** 代码页用 */
    val code: String = "",
    val codeLang: String = "",
    /** 测验用 */
    val question: String = "",
    val options: List<QuizOption> = emptyList(),
    /** 记忆卡用：与 bullets 一一对应的背面 */
    val answers: List<String> = emptyList(),
    /** 生成时的备注/提示，不上屏 */
    val note: String = ""
)

@Serializable
data class Course(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val topic: String = "",
    val summary: String = "",
    val scenes: List<Scene> = emptyList(),
    val outline: List<OutlineItem> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** 生成这课用的知识库条目 id */
    val sourceIds: List<String> = emptyList()
) {
    val sceneCount: Int get() = scenes.size
}

/* ------------------------------------------------------------------
 * 知识库
 *
 * 对应 OpenMAIC 的 material pipeline，但只做手机能做的：
 * 拍照/选文件/贴文本 → 抽文本 → 切块 → 生成时按相关度塞进 prompt。
 * ------------------------------------------------------------------ */

@Serializable
enum class SourceKind {
    @SerialName("text") TEXT,
    @SerialName("image") IMAGE,
    @SerialName("file") FILE
}

@Serializable
data class KnowledgeChunk(
    val id: String = UUID.randomUUID().toString(),
    val text: String
)

@Serializable
data class KnowledgeSource(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val kind: SourceKind = SourceKind.TEXT,
    /** 原始文本；图片条目这里是 OCR 结果，空表示还没转写 */
    val text: String = "",
    /** 本地图片/文件路径，相对于 filesDir */
    val localPath: String = "",
    val mime: String = "",
    val chars: Int = text.length,
    val chunks: List<KnowledgeChunk> = emptyList(),
    val createdAt: Long = System.currentTimeMillis()
)

/* ------------------------------------------------------------------
 * API 配置：完全用户自填，不内置任何服务
 * ------------------------------------------------------------------ */

@Serializable
data class ApiConfig(
    /** 例如 https://api.deepseek.com/v1 或自建网关 */
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = "",
    val temperature: Double = 0.7
) {
    /**
     * 归一化 baseUrl。
     *
     * 用户经常只抄域名（api.deepseek.com/v1）。若不加 scheme 就交给 OkHttp，
     * 它不会报错，而是默默补成 http://——Key 会走明文，而且服务端 301 到 https
     * 时 OkHttp 会把 POST 降级为 GET，请求体丢失，用户看到的是莫名其妙的 405。
     * 所以这里必须显式补 scheme：本机/内网用 http，其余用 https。
     */
    fun normalizedBaseUrl(): String? {
        var b = baseUrl.trim().replace(" ", "")
        if (b.isBlank()) return null
        val hasScheme = b.startsWith("http://", true) || b.startsWith("https://", true)
        if (!hasScheme) {
            val hostPart = b.substringBefore('/')
            b = (if (LOCAL_HOST.matches(hostPart)) "http://" else "https://") + b
        }
        return b.trimEnd('/')
    }

    /** 是否明文 HTTP：界面上要提示，因为 Key 会裸奔。 */
    val isCleartext: Boolean
        get() = normalizedBaseUrl()?.startsWith("http://", true) == true

    val ready: Boolean get() = normalizedBaseUrl() != null && apiKey.isNotBlank() && model.isNotBlank()

    /** 拼出 chat/completions 的完整地址，容忍用户填不填 /v1 */
    fun completionsUrl(): String {
        val base = normalizedBaseUrl() ?: return ""
        return when {
            base.endsWith("/chat/completions") -> base
            VERSION_TAIL.containsMatchIn(base) -> "$base/chat/completions"
            else -> "$base/v1/chat/completions"
        }
    }

    /**
     * 清洗 Key：用户常把 "Bearer " 前缀一起粘进来，或者复制进换行/制表符。
     * 后者会让 OkHttp 的 header 校验抛 IllegalArgumentException（在 try 之外会崩 App）。
     */
    fun sanitizedKey(): String =
        apiKey.trim()
            .removePrefix("Bearer ").removePrefix("bearer ")
            .filterNot { it == '\n' || it == '\r' || it == '\t' || it.code < 0x20 || it.code == 0x7f }

    companion object {
        /** 本机与内网地址，允许 http（Ollama、局域网网关） */
        private val LOCAL_HOST = Regex(
            "^(localhost|127\\.0\\.0\\.1|0\\.0\\.0\\.0|10\\.0\\.2\\.2|" +
                "192\\.168\\.\\d+\\.\\d+|10\\.\\d+\\.\\d+\\.\\d+|" +
                "172\\.(1[6-9]|2\\d|3[01])\\.\\d+\\.\\d+)(:\\d+)?$"
        )

        /** 结尾是版本段：/v1 /v4 /v1beta 都算，不再补 /v1 */
        private val VERSION_TAIL = Regex("/v\\d+[a-z0-9]*$", RegexOption.IGNORE_CASE)
    }
}
