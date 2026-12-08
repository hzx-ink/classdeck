package io.classdeck.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.classdeck.data.ApiConfig
import io.classdeck.ui.components.SectionLabel

/**
 * API 设置。
 *
 * 只认一种协议：OpenAI 兼容的 /v1/chat/completions。
 * 用户在别处拿到的 key 直接填进来，App 不碰他的账号、不内置任何服务。
 */
@Composable
fun SettingsScreen(
    api: ApiConfig,
    onBack: () -> Unit,
    onSave: (ApiConfig) -> Unit,
    onTest: (ApiConfig, (String) -> Unit) -> Unit
) {
    var baseUrl by remember(api.baseUrl) { mutableStateOf(api.baseUrl) }
    var key by remember(api.apiKey) { mutableStateOf(api.apiKey) }
    var model by remember(api.model) { mutableStateOf(api.model) }
    var showKey by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    fun current() = ApiConfig(
        baseUrl = baseUrl.trim(),
        apiKey = key.trim(),
        model = model.trim(),
        temperature = api.temperature
    )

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
            Text("设置", style = MaterialTheme.typography.titleLarge)
        }

        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(16.dp)
        ) {
            Text("用自己的 API", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                "填一个 OpenAI 兼容的服务即可：DeepSeek、通义、Kimi、Ollama 本地、你自己的网关都行。Key 只存在这台手机上。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(24.dp))
        SectionLabel("接口地址")
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("https://api.deepseek.com/v1") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next)
        )
        Spacer(Modifier.height(6.dp))
        val cfgNow = current()
        Text(
            when {
                cfgNow.isCleartext ->
                    "当前是明文 HTTP，Key 会在网络里裸奔。内网自建可以，公网请换 https。"
                cfgNow.normalizedBaseUrl() != null ->
                    "会自动请求 ${cfgNow.completionsUrl()}"
                else -> "填到 /v1 就行，会自动补 /chat/completions"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (cfgNow.isCleartext) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(20.dp))
        SectionLabel("API Key")
        OutlinedTextField(
            value = key,
            onValueChange = { key = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("sk-...") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
            trailingIcon = {
                TextButton(onClick = { showKey = !showKey }) {
                    Text(if (showKey) "隐藏" else "显示", style = MaterialTheme.typography.bodyMedium)
                }
            }
        )

        Spacer(Modifier.height(20.dp))
        SectionLabel("模型")
        OutlinedTextField(
            value = model,
            onValueChange = { model = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("deepseek-chat") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
        )

        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    onSave(current())
                    testResult = "已保存"
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp)
            ) { Text("保存") }

            Button(
                onClick = {
                    testing = true
                    testResult = null
                    onTest(current()) { msg ->
                        testResult = msg
                        testing = false
                    }
                },
                enabled = !testing,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp)
            ) { Text(if (testing) "测试中…" else "测一下") }
        }

        testResult?.let {
            Spacer(Modifier.height(12.dp))
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = if (it.startsWith("连上") || it == "已保存")
                    MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            )
        }

        Spacer(Modifier.height(28.dp))
        Spacer(Modifier.height(40.dp))
    }
}
