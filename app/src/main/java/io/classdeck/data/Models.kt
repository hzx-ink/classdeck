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
    /** 写讲稿用的模型；留空复用 model */
    val scriptModel: String = "",
    val temperature: Double = 0.7,
    /** 单次生成最多 token */
    val maxTokens: Int = 4096
) {
    val ready: Boolean get() = baseUrl.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank()
    val chatModel: String get() = model
    val narrationModel: String get() = scriptModel.ifBlank { model }

    /** 拼出 chat/completions 的完整地址，容忍用户填不填 /v1 */
    fun completionsUrl(): String {
        val base = baseUrl.trim().trimEnd('/')
        if (base.isBlank()) return ""
        return when {
            base.endsWith("/chat/completions") -> base
            base.endsWith("/v1") -> "$base/chat/completions"
            // 自建网关常见 /openai/v1 这种后缀，已含 v1 就不再插
            Regex("/v\\d+$").containsMatchIn(base) -> "$base/chat/completions"
            else -> "$base/v1/chat/completions"
        }
    }
}
