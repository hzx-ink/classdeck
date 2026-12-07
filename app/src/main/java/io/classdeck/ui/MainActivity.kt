package io.classdeck.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.classdeck.ui.classroom.ClassroomActivity
import io.classdeck.ui.connect.ConnectScreen
import io.classdeck.ui.create.CreateScreen
import io.classdeck.ui.list.StageListScreen
import io.classdeck.ui.theme.ClassDeckTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ClassDeckTheme {
                val vm: MainViewModel = viewModel()
                val state by vm.state.collectAsState()
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                        DeckNav(vm, state)
                    }
                }
            }
        }
    }
}

@Composable
private fun DeckNav(vm: MainViewModel, state: AppState) {
    val nav = rememberNavController()
    val ctx = LocalContext.current

    // 连通性决定落点：没配服务器 / 需要访问码 → 连接页；否则列表页
    val start = when (state.link) {
        LinkState.READY, LinkState.CHECKING -> "list"
        else -> "connect"
    }

    NavHost(navController = nav, startDestination = start, modifier = Modifier.fillMaxSize()) {
        composable("connect") {
            // 连接成功后自动进列表
            LaunchedEffect(state.link) {
                if (state.link == LinkState.READY) {
                    nav.navigate("list") { popUpTo("connect") { inclusive = true } }
                }
            }
            ConnectScreen(
                link = state.link,
                error = state.linkError,
                initialUrl = state.serverUrl,
                needCode = state.link == LinkState.NEED_CODE,
                onConnect = { url -> vm.probe(url) },
                onSubmitCode = { code -> vm.submitAccessCode(code) }
            )
        }

        composable("list") {
            StageListScreen(
                stages = state.stages,
                loading = state.loadingStages,
                error = state.lastError,
                onOpen = { stage ->
                    ctx.startActivity(
                        ClassroomActivity.intent(ctx, state.serverUrl, stage.id, stage.name)
                    )
                },
                onNew = { nav.navigate("create") },
                onDelete = { stage -> vm.deleteStage(stage.id) },
                onRefresh = { vm.refreshStages() }
            )
        }

        composable("create") {
            // 生成完成就打开课堂：这一课是服务端产出的，直接看
            val finished = state.job.finishedStageId
            LaunchedEffect(finished) {
                if (!finished.isNullOrBlank()) {
                    vm.consumeFinished()
                    val name = state.stages.firstOrNull { it.id == finished }?.name ?: "课堂"
                    ctx.startActivity(ClassroomActivity.intent(ctx, state.serverUrl, finished, name))
                    nav.popBackStack()
                }
            }
            CreateScreen(
                materials = state.materials,
                job = state.job,
                onBack = { nav.popBackStack() },
                onGenerate = { requirement, ids -> vm.generate(requirement, ids) },
                onUpload = { uri -> vm.uploadMaterial(uri) },
                onLoadMaterials = { vm.refreshMaterials() },
                onClearError = { vm.clearJobError() }
            )
        }
    }
}
