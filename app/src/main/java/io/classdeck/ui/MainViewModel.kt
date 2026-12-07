package io.classdeck.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.classdeck.ClassDeckApp
import io.classdeck.data.MaterialDto
import io.classdeck.data.StageSummary
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 连接状态：决定进配置页还是课程列表。 */
enum class LinkState { UNKNOWN, NEED_SETUP, CHECKING, NEED_CODE, READY, FAILED }

/** 生成任务进度（服务端 job）。 */
data class JobState(
    val running: Boolean = false,
    val step: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val error: String? = null,
    val finishedStageId: String? = null
) {
    val fraction: Float get() = if (total <= 0) 0f else done.toFloat() / total
}

data class AppState(
    val link: LinkState = LinkState.UNKNOWN,
    val serverUrl: String = "",
    val linkError: String? = null,
    val accessCodeRequired: Boolean = false,
    val stages: List<StageSummary> = emptyList(),
    val materials: List<MaterialDto> = emptyList(),
    val loadingStages: Boolean = false,
    val job: JobState = JobState(),
    val lastError: String? = null
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val deps = app as ClassDeckApp
    private val client = deps.client
    private val settings = deps.settings
    private val staging = io.classdeck.data.UploadStaging(app)

    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val saved = settings.serverUrlOnce()
            if (saved.isNullOrBlank()) {
                _state.update { it.copy(link = LinkState.NEED_SETUP) }
            } else {
                _state.update { it.copy(serverUrl = saved) }
                probe(saved)
            }
        }
    }

    /* ---------------- 连接 ---------------- */

    /**
     * 探测服务器。顺序很重要：先 health 确认是 OpenMAIC，
     * 再看是否需要访问码，最后才去拉课程（否则 401 会被误报成"服务器坏了"）。
     */
    fun probe(url: String) {
        _state.update { it.copy(link = LinkState.CHECKING, serverUrl = url, linkError = null) }
        viewModelScope.launch {
            try {
                val health = client.health(url)
                if (health.status != "ok" && health.status.isNotBlank()) {
                    _state.update {
                        it.copy(link = LinkState.FAILED, linkError = "这台服务器响应异常：${health.status}")
                    }
                    return@launch
                }
                settings.saveServer(url)

                if (health.accessCodeConfigured) {
                    val st = runCatching { client.accessCodeStatus() }.getOrNull()
                    if (st != null && !st.authenticated) {
                        _state.update {
                            it.copy(link = LinkState.NEED_CODE, accessCodeRequired = true)
                        }
                        return@launch
                    }
                }
                _state.update { it.copy(link = LinkState.READY, accessCodeRequired = false) }
                refreshStages()
            } catch (e: Exception) {
                _state.update {
                    it.copy(link = LinkState.FAILED, linkError = e.message ?: "连不上")
                }
            }
        }
    }

    fun submitAccessCode(code: String) {
        viewModelScope.launch {
            try {
                val ok = client.verifyAccessCode(code)
                if (ok) {
                    _state.update { it.copy(link = LinkState.READY, linkError = null) }
                    refreshStages()
                } else {
                    _state.update { it.copy(linkError = "访问码不对") }
                }
            } catch (e: Exception) {
                _state.update { it.copy(linkError = e.message ?: "验证失败") }
            }
        }
    }

    fun changeServer() {
        viewModelScope.launch {
            client.logout()
            settings.clearServer()
            _state.update {
                AppState(link = LinkState.NEED_SETUP)
            }
        }
    }

    /* ---------------- 课程 ---------------- */

    fun refreshStages() {
        _state.update { it.copy(loadingStages = true) }
        viewModelScope.launch {
            try {
                val list = client.listStages()
                _state.update { it.copy(stages = list, loadingStages = false, lastError = null) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(loadingStages = false, lastError = e.message ?: "拉不到课程列表")
                }
            }
        }
    }

    fun deleteStage(id: String) {
        viewModelScope.launch {
            runCatching { client.deleteStage(id) }
                .onSuccess { _state.update { s -> s.copy(stages = s.stages.filterNot { it.id == id }) } }
                .onFailure { e -> _state.update { it.copy(lastError = e.message) } }
        }
    }

    /* ---------------- 生成 ---------------- */

    /**
     * 提交生成任务并轮询。
     *
     * 轮询间隔取服务端返回的 pollIntervalMs；没给就用 3 秒。
     * 失败不吞：把服务端 error 原样带到界面，因为那通常是"模型没配好"
     * 这类用户自己能修的信息。
     */
    fun generate(requirement: String, materialIds: List<String>) {
        if (requirement.isBlank()) {
            _state.update { it.copy(job = JobState(error = "先说要学什么")) }
            return
        }
        _state.update {
            it.copy(job = JobState(running = true, step = "提交任务…"))
        }

        viewModelScope.launch {
            try {
                val job = client.startGeneration(requirement, materialIds)
                val jobId = job.jobId ?: job.runId
                if (jobId.isNullOrBlank()) {
                    _state.update {
                        it.copy(job = JobState(error = "服务端没有返回任务 id"))
                    }
                    return@launch
                }

                _state.update { it.copy(job = it.job.copy(step = job.step.ifBlank { "已排队" })) }
                val interval = if (job.pollIntervalMs in 500..60_000) job.pollIntervalMs else 3000L

                // 上限 20 分钟：远超正常生成时间，防止无限轮询
                val deadline = System.currentTimeMillis() + 20 * 60 * 1000
                while (System.currentTimeMillis() < deadline) {
                    delay(interval)
                    val st = client.pollJob(jobId)
                    _state.update {
                        it.copy(
                            job = it.job.copy(
                                step = st.step.ifBlank { st.status },
                                done = st.scenesGenerated,
                                total = st.totalScenes
                            )
                        )
                    }
                    when (st.status.lowercase()) {
                        "completed", "succeeded", "done", "finished" -> {
                            val stageId = st.result?.classroomId
                            _state.update {
                                it.copy(
                                    job = it.job.copy(
                                        running = false,
                                        step = "完成",
                                        finishedStageId = stageId
                                    )
                                )
                            }
                            refreshStages()
                            return@launch
                        }
                        "failed", "error", "cancelled", "canceled" -> {
                            _state.update {
                                it.copy(
                                    job = it.job.copy(
                                        running = false,
                                        error = st.error ?: "生成失败"
                                    )
                                )
                            }
                            return@launch
                        }
                    }
                }
                _state.update {
                    it.copy(job = it.job.copy(running = false, error = "等了 20 分钟还没完成，去服务端看看任务状态"))
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(job = it.job.copy(running = false, error = e.message ?: "提交失败"))
                }
            }
        }
    }

    fun consumeFinished() {
        _state.update { it.copy(job = it.job.copy(finishedStageId = null)) }
    }

    fun clearJobError() {
        _state.update { it.copy(job = it.job.copy(error = null)) }
    }

    /* ---------------- 材料 ---------------- */

    fun refreshMaterials() {
        viewModelScope.launch {
            runCatching { client.listMaterials() }
                .onSuccess { list -> _state.update { it.copy(materials = list) } }
                .onFailure { e -> _state.update { it.copy(lastError = e.message) } }
        }
    }

    fun uploadMaterial(uri: android.net.Uri, onDone: (String?) -> Unit = {}) {
        viewModelScope.launch {
            var staged: io.classdeck.data.UploadStaging.Staged? = null
            try {
                staged = staging.stage(uri)
                val dto = client.uploadMaterial(
                    bytes = staged.file.readBytes(),
                    fileName = staged.name,
                    mime = staged.mime
                )
                refreshMaterials()
                onDone(null)
            } catch (e: Exception) {
                onDone(e.message ?: "上传失败")
            } finally {
                staged?.let { staging.cleanup(it) }
            }
        }
    }

    fun deleteMaterial(id: String) {
        viewModelScope.launch {
            runCatching { client.deleteMaterial(id) }
                .onSuccess { _state.update { s -> s.copy(materials = s.materials.filterNot { it.key == id }) } }
                .onFailure { e -> _state.update { it.copy(lastError = e.message) } }
        }
    }

    fun clearError() {
        _state.update { it.copy(lastError = null) }
    }
}
