package io.classdeck.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 课程与知识库的本地持久化。
 *
 * 全部落在 App 私有目录的 JSON 里：一部手机上几十门课也就几百 KB，
 * 不引 Room 是为了让数据结构一眼能看懂、能直接备份成一个文件。
 * 写入走 Mutex + 临时文件 rename，避免生成中途被杀导致课程损坏。
 */
class LibraryRepo(private val context: Context) {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val mutex = Mutex()

    private val root: File get() = File(context.filesDir, "library").apply { mkdirs() }
    private val coursesFile get() = File(root, "courses.json")
    private val sourcesFile get() = File(root, "sources.json")
    val mediaDir: File get() = File(context.filesDir, "media").apply { mkdirs() }

    suspend fun loadCourses(): List<Course> = withContext(Dispatchers.IO) {
        mutex.withLock { readList(coursesFile, Course.serializer()) }
    }

    suspend fun saveCourses(courses: List<Course>) = withContext(Dispatchers.IO) {
        mutex.withLock { writeList(coursesFile, Course.serializer(), courses) }
    }

    suspend fun loadSources(): List<KnowledgeSource> = withContext(Dispatchers.IO) {
        mutex.withLock { readList(sourcesFile, KnowledgeSource.serializer()) }
    }

    suspend fun saveSources(sources: List<KnowledgeSource>) = withContext(Dispatchers.IO) {
        mutex.withLock { writeList(sourcesFile, KnowledgeSource.serializer(), sources) }
    }

    private fun <T> readList(file: File, ser: kotlinx.serialization.KSerializer<T>): List<T> {
        if (!file.exists()) return emptyList()
        return runCatching {
            json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(ser), file.readText())
        }.getOrDefault(emptyList())
    }

    private fun <T> writeList(
        file: File,
        ser: kotlinx.serialization.KSerializer<T>,
        items: List<T>
    ) {
        val text = json.encodeToString(kotlinx.serialization.builtins.ListSerializer(ser), items)
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(text)
        if (file.exists()) file.delete()
        tmp.renameTo(file)
    }
}
