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
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.classdeck.ui.create.CreateScreen
import io.classdeck.ui.home.HomeScreen
import io.classdeck.ui.kb.KnowledgeScreen
import io.classdeck.ui.player.PlayerScreen
import io.classdeck.ui.settings.SettingsScreen
import io.classdeck.ui.theme.ClassDeckTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ClassDeckTheme {
                val vm: MainViewModel = viewModel()
                val state by vm.state.collectAsState()
                Surface(
                    Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    // edge-to-edge 下内容会顶到状态栏后面，统一在这里让出系统栏空间
                    Box(
                        Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.safeDrawing)
                    ) {
                        DeckNavHost(vm, state)
                    }
                }
            }
        }
    }
}

@Composable
private fun DeckNavHost(vm: MainViewModel, state: AppState) {
    val nav = rememberNavController()

    // 只在加载完成后决定一次落点，之后不再改变，避免 NavHost 重建
    val start = if (state.loaded && !state.api.ready) "settings" else "home"

    NavHost(navController = nav, startDestination = start, modifier = Modifier.fillMaxSize()) {
        composable("home") {
            HomeScreen(
                state = state,
                onNewCourse = { nav.navigate("create") },
                onOpenCourse = { course -> nav.navigate("player/${course.id}") },
                onDeleteCourse = { vm.deleteCourse(it.id) },
                onOpenSettings = { nav.navigate("settings") },
                onOpenKnowledge = { nav.navigate("kb") }
            )
        }
        composable("create") {
            // 生成完成就自动进课堂：用户在手机上不用多点一次
            val finished = state.gen.finishedCourseId
            LaunchedEffect(finished) {
                if (!finished.isNullOrBlank()) {
                    vm.consumeFinished()
                    nav.navigate("player/$finished") {
                        popUpTo("create") { inclusive = true }
                    }
                }
            }
            CreateScreen(
                api = state.api,
                sources = state.sources,
                gen = state.gen,
                onBack = { nav.popBackStack() },
                onOpenKnowledge = { nav.navigate("kb") },
                onGenerate = { topic, ids, pages -> vm.generate(topic, ids, pages) },
                onDismissGen = { vm.clearGenError() }
            )
        }
        composable("kb") {
            KnowledgeScreen(
                sources = state.sources,
                onBack = { nav.popBackStack() },
                onAdd = { vm.addSource(it) },
                onRemove = { vm.removeSource(it) }
            )
        }
        composable("settings") {
            SettingsScreen(
                api = state.api,
                onBack = {
                    if (!nav.popBackStack()) {
                        nav.navigate("home") { popUpTo(0) { inclusive = true } }
                    }
                },
                onSave = { vm.saveApi(it) },
                onTest = { cfg, cb -> vm.testApi(cfg, cb) }
            )
        }
        composable("player/{courseId}") { entry ->
            val courseId = entry.arguments?.getString("courseId")
            val course = state.courses.find { it.id == courseId }
            if (course == null) {
                LaunchedEffect(Unit) { nav.popBackStack() }
            } else {
                PlayerScreen(
                    course = course,
                    onBack = { nav.popBackStack() },
                    onRegenerate = { scene, instruction ->
                        vm.regenerateScene(course.id, scene.id, instruction)
                    }
                )
            }
        }
    }
}
