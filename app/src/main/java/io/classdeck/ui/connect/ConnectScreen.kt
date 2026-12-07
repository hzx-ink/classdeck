package io.classdeck.ui.connect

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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.classdeck.ui.LinkState
import io.classdeck.ui.components.ErrorBar
import io.classdeck.ui.components.SectionLabel

/**
 * 连接配置：服务器地址（+ 需要时的访问码）。
 *
 * 这里没有 API Key、没有模型、没有生成参数——那些都在 OpenMAIC 服务端配好，
 * App 只是连过去。这是本版最大的简化。
 */
@Composable
fun ConnectScreen(
    link: LinkState,
    error: String?,
    initialUrl: String,
    needCode: Boolean,
    onConnect: (String) -> Unit,
    onSubmitCode: (String) -> Unit
) {
    var url by remember(initialUrl) { mutableStateOf(initialUrl.ifBlank { "http://" }) }
    var code by remember { mutableStateOf("") }
    val busy = link == LinkState.CHECKING

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
    ) {
        Spacer(Modifier.height(64.dp))
        Text("连接你的课堂", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(8.dp))
        Text(
            "填你部署的 OpenMAIC 地址。模型和知识库都在那台服务器上配好，这个 App 只是它的手机界面。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(28.dp))
        SectionLabel("服务器地址")
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("http://192.168.1.10:3000") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go)
        )

        if (needCode) {
            Spacer(Modifier.height(20.dp))
            SectionLabel("访问码")
            OutlinedTextField(
                value = code,
                onValueChange = { code = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("服务器设了访问码就填这里") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done)
            )
        }

        Spacer(Modifier.height(20.dp))
        ErrorBar(error)

        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = { onConnect(url.trim()) },
                enabled = !busy && url.isNotBlank(),
                modifier = Modifier.weight(1f).height(52.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.height(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Text("连接")
                }
            }
            if (needCode) {
                Button(
                    onClick = { onSubmitCode(code.trim()) },
                    enabled = code.isNotBlank(),
                    modifier = Modifier.weight(1f).height(52.dp),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("用访问码进入") }
            }
        }

        Spacer(Modifier.height(28.dp))
        Text(
            "不知道怎么部署？OpenMAIC 是清华开源的项目，用 Docker 一条命令就能跑起来。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(48.dp))
    }
}
