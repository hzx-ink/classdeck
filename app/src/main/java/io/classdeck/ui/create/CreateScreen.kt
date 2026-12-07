package io.classdeck.ui.create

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.classdeck.data.MaterialDto
import io.classdeck.ui.JobState
import io.classdeck.ui.components.ErrorBar
import io.classdeck.ui.components.JobProgressCard
import io.classdeck.ui.components.SectionLabel

/**
 * 新建课：一句需求 + 可选材料。
 *
 * 刻意只有这两项。页数、风格、时长、模型都在服务端的生成流水线里，
 * App 再暴露一遍只会和服务端策略打架（而且换服务端版本就失真）。
 */
@Composable
fun CreateScreen(
    materials: List<MaterialDto>,
    job: JobState,
    onBack: () -> Unit,
    onGenerate: (requirement: String, materialIds: List<String>) -> Unit,
    onUpload: (Uri) -> Unit,
    onLoadMaterials: () -> Unit,
    onClearError: () -> Unit
) {
    var requirement by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf(setOf<String>()) }
    var uploading by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            uploading = true
            var left = uris.size
            uris.forEach { u ->
                onUpload(u)
                left--
                if (left == 0) uploading = false
            }
        }
    }

    androidx.compose.runtime.LaunchedEffect(Unit) { onLoadMaterials() }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text("开新的一节", style = MaterialTheme.typography.titleLarge)
        }

        Spacer(Modifier.height(8.dp))
        SectionLabel("想学什么")
        OutlinedTextField(
            value = requirement,
            onValueChange = {
                requirement = it
                if (job.error != null) onClearError()
            },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("比如：用生活例子讲清楚复利，给完全没基础的人") },
            minLines = 3,
            shape = RoundedCornerShape(16.dp)
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "写清受众和想要的深度，生成会更贴。这里说的话会直接交给服务端的生成流水线。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("参考资料", Modifier.weight(1f))
            TextButton(onClick = { picker.launch(arrayOf("*/*")) }) {
                Icon(Icons.Filled.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (uploading) "上传中…" else "添加")
            }
        }

        if (materials.isEmpty()) {
            Text(
                "不用材料也能生成。上传的资料会进服务端的知识库，由它自己切块和检索。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 6.dp)
            )
        } else {
            materials.forEach { m ->
                val on = m.key in picked
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                        .clickable {
                            picked = if (on) picked - m.key else picked + m.key
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(18.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(
                                if (on) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.background
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (on) Icon(
                            Icons.Filled.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            m.name,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1
                        )
                        Text(
                            buildString {
                                append("${m.bytes / 1024} KB")
                                if (!m.ready && m.extraction != null) {
                                    append(" · ")
                                    append(
                                        when (m.extraction?.status) {
                                            "extracting" -> "解析中"
                                            "failed" -> "解析失败"
                                            else -> m.extraction?.status.orEmpty()
                                        }
                                    )
                                }
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        Button(
            onClick = { onGenerate(requirement.trim(), picked.toList()) },
            enabled = requirement.isNotBlank() && !job.running,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text(if (job.running) "生成中…" else "开始生成", fontWeight = FontWeight.Medium)
        }

        if (job.running || job.step.isNotBlank()) {
            Spacer(Modifier.height(14.dp))
            JobProgressCard(job)
        }
        if (job.error != null) {
            Spacer(Modifier.height(12.dp))
            ErrorBar(job.error)
        }

        Spacer(Modifier.height(40.dp))
    }
}
