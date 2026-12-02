package io.classdeck.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.classdeck.ClassDeckApp
import io.classdeck.api.LlmClient
import io.classdeck.api.LlmResult
import io.classdeck.data.ApiConfig
import io.classdeck.data.Course
import io.classdeck.data.KnowledgeSource
import io.classdeck.data.Scene
import io.classdeck.gen.CourseGenerator
import io.classdeck.gen.GenerationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 生成任务的实时状态，用于在界面上显示进度而不是转圈。 */
data class GenState(
    val running: Boolean = false,
    val step: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val error: String? = null,
    /** 生成完成后指向新课程，界面据此跳转 */
    val finishedCourseId: String? = null
) {
    val fraction: Float get() = if (total <= 0) 0f else done.toFloat() / total
}

data class AppState(
    val courses: List<Course> = emptyList(),
    val sources: List<KnowledgeSource> = emptyList(),
    val api: ApiConfig = ApiConfig(),
    val gen: GenState = GenState(),
    val loaded: Boolean = false
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val deps = (app as ClassDeckApp)
    private val repo = deps.library
    private val settings = deps.settings
    private val llm = LlmClient()
    private val generator = CourseGenerator(llm)

    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val courses = repo.loadCourses()
            val sources = repo.loadSources()
            val api = settings.apiConfigOnce()
            _state.update { it.copy(courses = courses, sources = sources, api = api, loaded = true) }
        }
    }

    /* ---------------- 设置 ---------------- */

    fun saveApi(config: ApiConfig) {
        viewModelScope.launch {
            settings.saveApi(config)
            _state.update { it.copy(api = config) }
        }
    }

    fun testApi(config: ApiConfig, onResult: (String) -> Unit) {
        viewModelScope.launch {
            when (val r = llm.ping(config)) {
                is LlmResult.Ok -> onResult("连上了，模型可用")
                is LlmResult.Fail -> onResult(r.message)
            }
        }
    }

    /* ---------------- 知识库 ---------------- */

    fun addSource(source: KnowledgeSource) {
        viewModelScope.launch {
            val next = _state.value.sources + source
            repo.saveSources(next)
            _state.update { it.copy(sources = next) }
        }
    }

    fun removeSource(id: String) {
        viewModelScope.launch {
            val next = _state.value.sources.filterNot { it.id == id }
            repo.saveSources(next)
            _state.update { it.copy(sources = next) }
        }
    }

    /* ---------------- 生成 ---------------- */

    /**
     * 两段式生成：先大纲，再逐页。
     * 不用 async 包两层，直接顺序跑，让用户看到"先有大纲、再有一页页内容"。
     */
    fun generate(topic: String, sourceIds: List<String>, sceneTarget: Int = 8) {
        val cfg = _state.value.api
        if (!cfg.ready) {
            _state.update { it.copy(gen = GenState(error = "先去设置里填 API 地址、Key 和模型")) }
            return
        }
        if (topic.isBlank()) {
            _state.update { it.copy(gen = GenState(error = "先写个主题")) }
            return
        }

        val picked = _state.value.sources.filter { it.id in sourceIds }
        _state.update { it.copy(gen = GenState(running = true, step = "准备中…")) }

        viewModelScope.launch {
            var courseId: String? = null
            try {
                var outline = emptyList<io.classdeck.data.OutlineItem>()
                generator.outline(cfg, topic, picked, sceneTarget)
                    .catch { e -> throw GenerationException(e.message ?: "生成失败") }
                    .collect { p ->
                        outline = p.outline ?: outline
                        _state.update {
                            it.copy(gen = it.gen.copy(step = p.step, done = p.done, total = p.total))
                        }
                    }

                generator.build(cfg, topic, outline, picked)
                    .catch { e -> throw GenerationException(e.message ?: "生成失败") }
                    .collect { p ->
                        courseId = p.course?.id ?: courseId
                        _state.update { st ->
                            st.copy(
                                gen = st.gen.copy(
                                    step = p.step,
                                    done = p.done,
                                    total = p.total,
                                    running = p.course == null
                                ),
                                // 边生成边把当前课程放进列表，用户能中途点进去看
                                courses = p.course?.let { c -> upsert(st.courses, c) } ?: st.courses
                            )
                        }
                        if (p.course != null) {
                            repo.saveCourses(_state.value.courses)
                        }
                    }

                _state.update {
                    it.copy(
                        gen = it.gen.copy(
                            running = false,
                            step = "完成",
                            finishedCourseId = courseId
                        )
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(gen = it.gen.copy(running = false, error = e.message ?: "生成失败"))
                }
            }
        }
    }

    fun consumeFinished() {
        _state.update { it.copy(gen = it.gen.copy(finishedCourseId = null)) }
    }

    fun clearGenError() {
        _state.update { it.copy(gen = it.gen.copy(error = null)) }
    }

    /** 只重生成某一页，整节课不动。 */
    fun regenerateScene(courseId: String, sceneId: String, instruction: String) {
        val cfg = _state.value.api
        val course = _state.value.courses.find { it.id == courseId } ?: return
        val scene = course.scenes.find { it.id == sceneId } ?: return
        val sources = _state.value.sources.filter { it.id in course.sourceIds }

        _state.update { it.copy(gen = GenState(running = true, step = "正在重写这一页…")) }
        viewModelScope.launch {
            try {
                val fresh = generator.regenerateScene(cfg, course, scene, instruction, sources)
                val updated = course.copy(
                    scenes = course.scenes.map { if (it.id == sceneId) fresh else it },
                    updatedAt = System.currentTimeMillis()
                )
                val next = upsert(_state.value.courses, updated)
                repo.saveCourses(next)
                _state.update { it.copy(courses = next, gen = GenState(running = false, step = "已更新")) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(gen = it.gen.copy(running = false, error = e.message ?: "重写失败"))
                }
            }
        }
    }

    fun deleteCourse(id: String) {
        viewModelScope.launch {
            val next = _state.value.courses.filterNot { it.id == id }
            repo.saveCourses(next)
            _state.update { it.copy(courses = next) }
        }
    }

    fun renameCourse(id: String, title: String) {
        viewModelScope.launch {
            val next = _state.value.courses.map {
                if (it.id == id) it.copy(title = title, updatedAt = System.currentTimeMillis()) else it
            }
            repo.saveCourses(next)
            _state.update { it.copy(courses = next) }
        }
    }

    fun updateScene(courseId: String, scene: Scene) {
        viewModelScope.launch {
            val next = _state.value.courses.map { c ->
                if (c.id == courseId) c.copy(
                    scenes = c.scenes.map { if (it.id == scene.id) scene else it },
                    updatedAt = System.currentTimeMillis()
                ) else c
            }
            repo.saveCourses(next)
            _state.update { it.copy(courses = next) }
        }
    }

    private fun upsert(list: List<Course>, course: Course): List<Course> {
        val idx = list.indexOfFirst { it.id == course.id }
        return if (idx >= 0) list.toMutableList().also { it[idx] = course }
        else list + course
    }
}
