package io.classdeck.kb

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import io.classdeck.data.KnowledgeChunk
import io.classdeck.data.KnowledgeSource
import io.classdeck.data.LibraryRepo
import io.classdeck.data.SourceKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 材料入库。
 *
 * 手机端能稳定做到的是三种：纯文本、图片（先存下来，图片里的字靠模型看），
 * 以及文本类文件（md/txt/csv/json）。PDF/PPT 这类二进制不做本地解析——
 * 硬做会引入一堆依赖还不准，不如让用户截图或用纯文本，或者自己转好再导入。
 */
class MaterialIngestor(
    private val context: Context,
    private val library: LibraryRepo
) {

    suspend fun fromText(title: String, text: String): KnowledgeSource = withContext(Dispatchers.IO) {
        KnowledgeSource(
            title = title.ifBlank { "未命名笔记" },
            kind = SourceKind.TEXT,
            text = text,
            chars = text.length,
            chunks = chunk(text)
        )
    }

    /** 图片和文件都先把字节落到私有目录，返回可持久访问的路径。 */
    suspend fun fromUri(uri: Uri): KnowledgeSource = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val name = displayName(uri) ?: "材料_${System.currentTimeMillis()}"
        val mime = resolver.getType(uri).orEmpty()
        val ext = name.substringAfterLast('.', "").ifBlank { guessExt(mime) }
        val target = File(library.mediaDir, "${System.currentTimeMillis()}_${sanitize(name)}")
        resolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { out -> input.copyTo(out) }
        }

        val isImage = mime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "heic")
        val text = if (!isImage && isTextLike(ext, mime)) {
            runCatching { target.readText() }.getOrDefault("")
        } else ""

        KnowledgeSource(
            title = name,
            kind = if (isImage) SourceKind.IMAGE else SourceKind.FILE,
            text = text,
            localPath = target.name,
            mime = mime.ifBlank { guessMime(ext) },
            chars = text.length,
            chunks = chunk(text)
        )
    }

    /**
     * 切块。
     * 按段落聚到 ~600 字一块，保留一点上下文重叠，
     * 生成时按块挑选，不至于把一整本书塞进 prompt。
     */
    fun chunk(text: String, size: Int = 600, overlap: Int = 60): List<KnowledgeChunk> {
        if (text.isBlank()) return emptyList()
        val clean = text.replace("\r\n", "\n").trim()
        if (clean.length <= size) return listOf(KnowledgeChunk(text = clean))

        val out = mutableListOf<KnowledgeChunk>()
        var start = 0
        while (start < clean.length) {
            val end = (start + size).coerceAtMost(clean.length)
            // 尽量在段落或句号处断开
            val slice = clean.substring(start, end)
            val cut = slice.lastIndexOfAny(charArrayOf('\n', '。', '！', '？', '.', '!', '?'))
            val realEnd = if (cut > size / 2) start + cut + 1 else end
            out += KnowledgeChunk(text = clean.substring(start, realEnd.coerceAtMost(clean.length)).trim())
            if (realEnd >= clean.length) break
            start = (realEnd - overlap).coerceAtLeast(start + 1)
        }
        return out
    }

    /** 粗略的相关度：按块里命中关键词的数量排序。够用，且不用建索引。 */
    fun rankChunks(source: KnowledgeSource, topic: String, limit: Int = 6): List<String> {
        if (source.chunks.isEmpty()) return emptyList()
        val keywords = topic.split(' ', '，', ',', '、').filter { it.length >= 2 }
        return source.chunks
            .map { c -> c to keywords.count { k -> c.text.contains(k, ignoreCase = true) } }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first.text }
    }

    private fun isTextLike(ext: String, mime: String): Boolean =
        mime.startsWith("text/") ||
            ext in setOf("txt", "md", "markdown", "csv", "json", "log", "xml", "yaml", "yml")

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        }
    }.getOrNull()

    private fun sanitize(name: String): String =
        name.replace(Regex("[^\\w.\\-\\u4e00-\\u9fa5]"), "_").take(80)

    private fun guessExt(mime: String): String = when {
        mime.contains("jpeg") -> "jpg"
        mime.contains("png") -> "png"
        mime.contains("webp") -> "webp"
        mime.contains("pdf") -> "pdf"
        mime.contains("json") -> "json"
        mime.contains("text") -> "txt"
        else -> "bin"
    }

    private fun guessMime(ext: String): String = when (ext.lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "pdf" -> "application/pdf"
        "json" -> "application/json"
        "md", "txt" -> "text/plain"
        else -> "application/octet-stream"
    }
}
