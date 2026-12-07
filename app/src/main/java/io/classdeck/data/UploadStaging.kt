package io.classdeck.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 材料上传前的临时落盘。
 *
 * 只做三件事：拿到 Uri → 读元信息 → 复制进 cache（带上限）。
 * 切块、抽取、向量化都由服务端做，这里不碰内容。
 */
class UploadStaging(private val context: Context) {

    data class Staged(val file: File, val name: String, val mime: String, val bytes: Long)

    suspend fun stage(uri: android.net.Uri, maxBytes: Long = 25L * 1024 * 1024): Staged =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val name = displayName(uri) ?: "材料_${System.currentTimeMillis()}"
            val mime = resolver.getType(uri).orEmpty().ifBlank { guessMime(name.substringAfterLast('.', "")) }

            val dir = File(context.cacheDir, "upload").apply { mkdirs() }
            val out = File(dir, "${System.currentTimeMillis()}_${sanitize(name)}")

            var total = 0L
            try {
                resolver.openInputStream(uri)?.use { input ->
                    out.outputStream().use { sink ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            total += n
                            if (total > maxBytes) throw IllegalStateException("文件超过 ${maxBytes / 1024 / 1024}MB")
                            sink.write(buf, 0, n)
                        }
                    }
                } ?: throw IllegalStateException("读不到这个文件")
            } catch (e: Exception) {
                out.delete()
                throw e
            }

            Staged(out, name, mime, total)
        }

    fun cleanup(staged: Staged) {
        runCatching { staged.file.delete() }
    }

    private fun displayName(uri: android.net.Uri): String? = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        }
    }.getOrNull()

    private fun sanitize(name: String): String =
        name.replace(Regex("[^\\w.\\-\\u4e00-\\u9fa5]"), "_").take(80)

    private fun guessMime(ext: String): String = when (ext.lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "pdf" -> "application/pdf"
        "md", "txt" -> "text/plain"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        else -> "application/octet-stream"
    }
}
