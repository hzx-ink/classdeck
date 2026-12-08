package io.classdeck.ui.kb

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.classdeck.ClassDeckApp
import io.classdeck.data.KnowledgeSource
import io.classdeck.data.SourceKind
import io.classdeck.ui.capture.PhotoCaptureActivity
import io.classdeck.ui.components.EmptyHint
import io.classdeck.ui.components.SectionLabel
import kotlinx.coroutines.launch

/**
 * 知识库：自己攒的材料，生成课时挂上去。
 *
 * 三个入口都指向同一件事——把"我手上的东西"变成能塞进 prompt 的文本。
 * 拍照/选图走原生相机与系统文件选择器，文本直接粘贴。
 */
@Composable
fun KnowledgeScreen(
    sources: List<KnowledgeSource>,
    onBack: () -> Unit,
    onAdd: (KnowledgeSource) -> Unit,
    onRemove: (String) -> Unit
) {
    val ctx = LocalContext.current
    val ingestor = remember { (ctx.applicationContext as ClassDeckApp).ingestor }
    val scope = rememberCoroutineScope()

    var showTextDialog by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            busy = true
            scope.launch {
                runCatching {
                    uris.forEach { onAdd(ingestor.fromUri(it)) }
                }.onFailure { error = it.message ?: "导入失败" }
                busy = false
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data ?: return@rememberLauncherForActivityResult
        val paths = data.getStringArrayListExtra(PhotoCaptureActivity.EXTRA_PATHS).orEmpty()
        val uris = data.getParcelableArrayListExtra<Uri>(PhotoCaptureActivity.EXTRA_URIS).orEmpty()
        if (paths.isEmpty() && uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            runCatching {
                uris.forEach { onAdd(ingestor.fromUri(it)) }
            }.onFailure { error = it.message ?: "导入失败" }
            busy = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Column(Modifier.weight(1f)) {
                Text("知识库", style = MaterialTheme.typography.titleLarge)
                Text(
                    "${sources.size} 份材料",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = { showTextDialog = true }) {
                Icon(Icons.Filled.Add, contentDescription = "粘贴文本")
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SmallAction("拍照") {
                    cameraLauncher.launch(PhotoCaptureActivity.intent(ctx))
                }
                SmallAction("选文件") { filePicker.launch(arrayOf("*/*")) }
                SmallAction("粘贴文本") { showTextDialog = true }
            }

            if (busy) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "正在读取…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            error?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
        }

        if (sources.isEmpty()) {
            EmptyHint(
                text = "还没有材料",
                hint = "拍几张书上的图，或者把笔记粘进来；生成课时勾上就会用"
            )
        } else {
            LazyColumn(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(sources.sortedByDescending { it.createdAt }, key = { it.id }) { s ->
                    SourceRow(s) { onRemove(s.id) }
                }
            }
        }
    }

    if (showTextDialog) {
        TextInputDialog(
            onDismiss = { showTextDialog = false },
            onConfirm = { title, text ->
                scope.launch {
                    onAdd(ingestor.fromText(title, text))
                    showTextDialog = false
                }
            }
        )
    }
}

@Composable
private fun SmallAction(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SourceRow(source: KnowledgeSource, onDelete: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center
        ) {
            Text(
                when (source.kind) {
                    SourceKind.IMAGE -> "🖼"
                    SourceKind.FILE -> "📄"
                    SourceKind.TEXT -> "📝"
                },
                style = MaterialTheme.typography.bodyLarge
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                source.title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (source.chars > 0) "${source.chars} 字 · ${source.chunks.size} 段"
                else "图片（生成时按图理解）",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
            Icon(
                Icons.Filled.Delete,
                contentDescription = "删除",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun TextInputDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("粘贴一段笔记") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("标题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("内容") },
                    minLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title, text) },
                enabled = text.isNotBlank()
            ) { Text("加入知识库") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
