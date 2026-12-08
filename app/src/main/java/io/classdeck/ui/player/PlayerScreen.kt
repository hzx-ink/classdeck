package io.classdeck.ui.player

import android.speech.tts.TextToSpeech
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.classdeck.data.Course
import io.classdeck.data.Scene
import io.classdeck.data.SceneKind
import java.util.Locale

/**
 * 课程播放器。
 *
 * 手机上的形态是"一页一屏 + 左右滑动"，不是把 PPT 缩到屏幕里。
 * 讲稿用系统 TTS 念出来，用户可以只听不看（通勤场景）。
 */
@Composable
fun PlayerScreen(
    course: Course,
    onBack: () -> Unit,
    onRegenerate: (Scene, String) -> Unit
) {
    val pager = rememberPagerState(pageCount = { course.scenes.size.coerceAtLeast(1) })
    val tts = rememberTts()
    var speaking by remember { mutableStateOf(false) }

    LaunchedEffect(pager.currentPage) {
        tts?.stop()
        speaking = false
    }
    DisposableEffect(Unit) { onDispose { tts?.stop() } }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Column(Modifier.weight(1f)) {
                Text(
                    course.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1
                )
                Text(
                    "${pager.currentPage + 1} / ${course.scenes.size}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val current = course.scenes.getOrNull(pager.currentPage)
            // 设备没有可用 TTS 引擎时不显示喇叭，而不是点了一点反应都没有
            if (tts != null && !current?.narration.isNullOrBlank()) {
                IconButton(onClick = {
                    if (speaking) {
                        tts.stop(); speaking = false
                    } else {
                        runCatching {
                            tts.speak(current!!.narration, TextToSpeech.QUEUE_FLUSH, null, "s")
                            speaking = true
                        }
                    }
                }) {
                    Icon(
                        if (speaking) Icons.Filled.Stop else Icons.Filled.VolumeUp,
                        contentDescription = if (speaking) "停止朗读" else "朗读讲稿",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // 顶部页码条
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            repeat(course.scenes.size) { i ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            if (i <= pager.currentPage) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline
                        )
                )
            }
        }

        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            pageSpacing = 16.dp
        ) { index ->
            val scene = course.scenes.getOrNull(index) ?: return@HorizontalPager
            ScenePage(
                scene = scene,
                index = index,
                total = course.scenes.size,
                onRegenerate = { instr -> onRegenerate(scene, instr) }
            )
        }
    }
}

@Composable
private fun ScenePage(
    scene: Scene,
    index: Int,
    total: Int,
    onRegenerate: (String) -> Unit
) {
    val scroll = rememberScrollState()
    val accent = kindAccent(scene.kind)

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
            .verticalScroll(scroll)
    ) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(accent.copy(alpha = 0.14f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    kindLabel(scene.kind),
                    style = MaterialTheme.typography.labelLarge,
                    color = accent,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                "${index + 1}/$total",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(scene.title, style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(20.dp))

        when (scene.kind) {
            SceneKind.QUIZ -> QuizBody(scene, accent)
            SceneKind.CARDS -> CardsBody(scene, accent)
            SceneKind.CODE -> CodeBody(scene, accent)
            else -> SlideBody(scene, accent)
        }

        Spacer(Modifier.height(24.dp))
        if (scene.narration.isNotBlank() && scene.kind != SceneKind.QUIZ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(16.dp)
            ) {
                Text(
                    "讲稿",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    scene.narration,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        RegenerateBar(onRegenerate)
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun SlideBody(scene: Scene, accent: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        scene.bullets.forEach { line ->
            Row {
                Box(
                    Modifier
                        .padding(top = 9.dp)
                        .size(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(accent)
                )
                Spacer(Modifier.width(12.dp))
                Text(line, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun QuizBody(scene: Scene, accent: Color) {
    var picked by remember(scene.id) { mutableStateOf<Int?>(null) }
    val answered = picked != null

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            scene.question.ifBlank { scene.title },
            style = MaterialTheme.typography.titleLarge
        )
        Spacer(Modifier.height(4.dp))
        scene.options.forEachIndexed { i, opt ->
            val isPicked = picked == i
            val reveal = answered
            val bg = when {
                reveal && opt.correct -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                reveal && isPicked && !opt.correct -> MaterialTheme.colorScheme.error.copy(alpha = 0.12f)
                isPicked -> accent.copy(alpha = 0.10f)
                else -> MaterialTheme.colorScheme.surfaceVariant
            }
            val borderColor = when {
                reveal && opt.correct -> MaterialTheme.colorScheme.primary
                reveal && isPicked && !opt.correct -> MaterialTheme.colorScheme.error
                else -> Color.Transparent
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(bg)
                    .border(1.5.dp, borderColor, RoundedCornerShape(14.dp))
                    .clickable(enabled = !answered) { picked = i }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    ('A' + i).toString(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.width(12.dp))
                Text(opt.text, style = MaterialTheme.typography.bodyLarge)
            }
        }
        if (answered && scene.narration.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                scene.narration,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CardsBody(scene: Scene, accent: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        scene.bullets.forEachIndexed { i, front ->
            var flipped by remember(scene.id, i) { mutableStateOf(false) }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { flipped = !flipped }
                    .padding(16.dp)
            ) {
                Text(front, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                if (flipped) {
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(MaterialTheme.colorScheme.outline)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        scene.answers.getOrNull(i) ?: "（没有背面内容）",
                        style = MaterialTheme.typography.bodyMedium,
                        color = accent
                    )
                } else {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "点一下看答案",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun CodeBody(scene: Scene, accent: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF0B0E13))
                .padding(16.dp)
        ) {
            Text(
                scene.code,
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                color = Color(0xFFCFE3FF)
            )
        }
        scene.bullets.forEach { line ->
            Row {
                Box(
                    Modifier
                        .padding(top = 9.dp)
                        .size(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(accent)
                )
                Spacer(Modifier.width(12.dp))
                Text(line, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun RegenerateBar(onRegenerate: (String) -> Unit) {
    var instruction by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }

    if (!expanded) {
        Text(
            "对这不满意？让 AI 重写",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable { expanded = true }
                .padding(vertical = 10.dp, horizontal = 4.dp)
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            androidx.compose.material3.OutlinedTextField(
                value = instruction,
                onValueChange = { instruction = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("比如：讲得再简单点，多举一个生活中的例子") },
                minLines = 2,
                shape = RoundedCornerShape(14.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                androidx.compose.material3.Button(
                    onClick = { onRegenerate(instruction); expanded = false; instruction = "" },
                    shape = RoundedCornerShape(12.dp)
                ) { Text("重写这一页") }
                androidx.compose.material3.TextButton(onClick = { expanded = false }) { Text("取消") }
            }
        }
    }
}

/* ---------------- TTS ---------------- */

@Composable
private fun rememberTts(): TextToSpeech? {
    val ctx = LocalContext.current
    val holder = remember {
        val h = arrayOfNulls<TextToSpeech>(1)
        runCatching {
            val engine = TextToSpeech(ctx) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    h[0]?.let { t ->
                        runCatching {
                            if (t.isLanguageAvailable(Locale.SIMPLIFIED_CHINESE) >=
                                TextToSpeech.LANG_AVAILABLE
                            ) {
                                t.language = Locale.SIMPLIFIED_CHINESE
                            }
                        }
                    }
                }
            }
            h[0] = engine
        }
        h[0]
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { holder?.stop() }
            runCatching { holder?.shutdown() }
        }
    }
    return holder
}

private fun kindLabel(kind: SceneKind) = when (kind) {
    SceneKind.SLIDE -> "讲解"
    SceneKind.QUIZ -> "测验"
    SceneKind.CARDS -> "记忆卡"
    SceneKind.CODE -> "代码"
    SceneKind.SUMMARY -> "小结"
}

@Composable
private fun kindAccent(kind: SceneKind): Color = when (kind) {
    SceneKind.QUIZ -> MaterialTheme.colorScheme.tertiary
    SceneKind.CARDS -> MaterialTheme.colorScheme.secondary
    SceneKind.CODE -> Color(0xFF6FA8FF)
    SceneKind.SUMMARY -> MaterialTheme.colorScheme.primary
    SceneKind.SLIDE -> MaterialTheme.colorScheme.primary
}
