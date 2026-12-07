package io.classdeck.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/* ------------------------------------------------------------------
 * 与 OpenMAIC 服务端的契约。
 *
 * 字段名严格对齐服务端 DTO，不做本地重命名——转发层不该有自己的第二套
 * 词汇表，否则服务端一改字段这里就要跟着改。可选的都给了默认值，
 * 这样服务端少发字段时仍能解析。
 * ------------------------------------------------------------------ */

/** GET /api/stages 与 POST /api/stages 的课程壳。 */
@Serializable
data class StageSummary(
    val id: String,
    val name: String = "",
    val description: String? = null,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val sceneCount: Int = 0
)

@Serializable
data class StagesResponse(
    val stages: List<StageSummary> = emptyList()
)

@Serializable
data class CreateStageRequest(
    val name: String,
    val description: String? = null
)

@Serializable
data class CreateStageResponse(
    val stage: StageSummary
)

/* ---------------- 课程正文（渲染用，只取播放需要的字段） ---------------- */

@Serializable
data class StageDocument(
    val stage: StageSummary = StageSummary(id = ""),
    val scenes: List<SceneDto> = emptyList()
)

/**
 * 场景。
 *
 * 这里刻意只声明我们真正会读的字段：`type` 与 `title` 用来做原生列表预览，
 * 正文交给 WebView。真正的渲染在 WebView 里由服务端自己的播放器完成，
 * 所以不需要在 Kotlin 侧复刻 SlideContent 的 canvas 结构。
 */
@Serializable
data class SceneDto(
    val id: String = "",
    val title: String = "",
    @SerialName("type") val type: String = "",
    val order: Int = 0
)

/* ---------------- 生成任务 ---------------- */

@Serializable
data class GenerateRequest(
    val requirement: String,
    /** 已上传材料的 id，最多 5 个（服务端限制） */
    val materialIds: List<String> = emptyList()
)

@Serializable
data class GenerateJobResponse(
    val success: Boolean = false,
    val jobId: String? = null,
    val runId: String? = null,
    val status: String = "",
    val step: String = "",
    val pollUrl: String? = null,
    val pollIntervalMs: Long = 0
)

@Serializable
data class JobStatusResponse(
    val status: String = "",
    val step: String = "",
    val scenesGenerated: Int = 0,
    val totalScenes: Int = 0,
    val error: String? = null,
    val result: JobResult? = null
)

@Serializable
data class JobResult(
    val classroomId: String? = null,
    val url: String? = null,
    val warning: String? = null
)

/* ---------------- 材料 ---------------- */

@Serializable
data class MaterialDto(
    val materialId: String = "",
    val id: String = "",
    val originalName: String = "",
    val bytes: Long = 0,
    val mime: String = "",
    val mediaKind: String = "",
    val extraction: Extraction? = null
) {
    val key: String get() = materialId.ifBlank { id }
    val name: String get() = originalName.ifBlank { "材料" }
    val ready: Boolean get() = extraction?.status == "ready"
}

@Serializable
data class Extraction(val status: String = "")

@Serializable
data class MaterialsResponse(
    val materials: List<MaterialDto> = emptyList()
)

/* ---------------- 访问码 ---------------- */

@Serializable
data class AccessCodeStatus(
    val enabled: Boolean = false,
    val authenticated: Boolean = false
)

@Serializable
data class AccessCodeVerifyRequest(val code: String)

@Serializable
data class AccessCodeVerifyResponse(val valid: Boolean = false)

/* ---------------- 服务端能力 ---------------- */

@Serializable
data class HealthResponse(
    val status: String = "",
    val version: String? = null,
    val accessCodeConfigured: Boolean = false
)
