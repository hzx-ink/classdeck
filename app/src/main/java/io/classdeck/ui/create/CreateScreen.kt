package io.classdeck.ui.create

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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.classdeck.data.ApiConfig
import io.classdeck.data.KnowledgeSource
import io.classdeck.ui.GenState
import io.classdeck.ui.components.GenProgressCard
import io.classdeck.ui.components.SectionLabel

/**
 * 开课页：一个主题输入框，可选挂载知识库材料，然后开始。
 *
 * 刻意不做成"多步向导"——手机上多一步就多一次放弃。
 * 主题必填，其它都有默认值，直接能按生成。
 */
@Composable
fun CreateScreen(
    api: ApiConfig,
    sources: List<KnowledgeSource>,
    gen: GenState,
    onBack: () -> Unit,
    onOpenKnowledge: () -> Unit,
    onGenerate: (topic: String, sourceIds: List<String>, pages: Int) -> Unit,
    onDismissGen: () -> Unit
) {
    var topic by remember { mutableStateOf("") }
    var pages by remember { mutableIntStateOf(8) }
    var picked by remember { mutableStateOf(setOf<String>()) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text("开新的一节", style = MaterialTheme.typography.titleLarge)
        }

        if (!api.ready) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f))
                    .padding(16.dp)
            ) {
                Text(
                    "还没配置 API",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.tertiary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "先去设置里填地址、Key 和模型，填完回来就能生成。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(20.dp))
        }

        SectionLabel("这节课讲什么")
        OutlinedTextField(
            value = topic,
            onValueChange = { topic = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("比如：用生活例子讲清楚复利，给完全没基础的人") },
            minLines = 3,
            shape = RoundedCornerShape(16.dp)
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "写得越具体，生成越贴你的需要。可以写清受众和想要的深度。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(24.dp))
        SectionLabel("大概几页")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$pages 页",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.width(64.dp)
            )
            Slider(
                value = pages.toFloat(),
                onValueChange = { pages = it.toInt() },
                valueRange = 4f..14f,
                steps = 9,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("参考材料", Modifier.weight(1f))
            Text(
                "去知识库",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable(onClick = onOpenKnowledge)
            )
        }

        if (sources.isEmpty()) {
            Text(
                "还没有材料。不挂材料也能生成，只是内容会泛一些。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        } else {
            sources.forEach { s ->
                val on = s.id in picked
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                        .clickable {
                            picked = if (on) picked - s.id else picked + s.id
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(20.dp)
                            .clip(RoundedCornerShape(6.dp))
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
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                        Text(
                            "${s.chars} 字",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(28.dp))
        Button(
            onClick = { onGenerate(topic.trim(), picked.toList(), pages) },
            enabled = topic.isNotBlank() && api.ready && !gen.running,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text(if (gen.running) "正在生成…" else "开始生成", fontWeight = FontWeight.Medium)
        }

        if (gen.running) {
            Spacer(Modifier.height(16.dp))
            GenProgressCard(gen)
            Spacer(Modifier.height(8.dp))
            Text(
                "可以退出这一页，生成会在后台继续；回首页能看到进度。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        gen.error?.let {
            Spacer(Modifier.height(12.dp))
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
        }

        Spacer(Modifier.height(40.dp))
    }
}
